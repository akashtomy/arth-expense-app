package com.arth.core.engine

import com.arth.core.Account
import com.arth.core.AccountType
import com.arth.core.Alert
import com.arth.core.AlertKind
import com.arth.core.Channel
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.ParsedTxn
import com.arth.core.RawEvent
import com.arth.core.Severity
import com.arth.core.Source
import com.arth.core.Txn
import com.arth.core.TxnStatus
import com.arth.core.mail.EmailGate
import com.arth.core.parse.NotificationParser
import com.arth.core.parse.SenderGate
import com.arth.core.parse.SmsParser
import java.util.UUID
import kotlin.math.abs

/**
 * The ingestion pipeline: gate -> parse -> dedupe -> categorise -> account -> scam check -> commit.
 * Pure function of (state, event); the Android layer only persists the returned state.
 */
object Pipeline {
    const val AUTO_CONFIRM_CONFIDENCE = 0.75
    private const val DEDUPE_WINDOW = 15 * Time.MINUTE
    /** Bank alert emails can arrive well after the SMS for the same payment. */
    private const val EMAIL_DEDUPE_WINDOW = 3 * Time.HOUR

    sealed class Outcome {
        data class Added(val txn: Txn, val alert: Alert?) : Outcome()
        data class Merged(val txn: Txn) : Outcome()
        data class AlertOnly(val alert: Alert) : Outcome()
        data class Ignored(val reason: String) : Outcome()
        /** A bank message that only reported a balance. */
        data class BalanceUpdated(val accountLast4: String, val balancePaise: Long) : Outcome()
    }

    data class Result(val state: LedgerState, val outcome: Outcome)

    fun ingest(state: LedgerState, e: RawEvent, idGen: () -> String = { UUID.randomUUID().toString() }): Result {
        val sender = e.sender.trim()
        val text = e.text.trim()
        val key = e.fingerprint
        if (state.txns.any { key in it.msgKeys }) return Result(state, Outcome.Ignored("already read"))
        if (text.isEmpty() && (e.source != Source.NOTIFICATION || sender.isEmpty())) return Result(state, Outcome.Ignored("empty"))

        // Notifications from UPI and bank apps have their own format; SMS apps carry the bank's SMS.
        val pkgKind = e.packageName?.let { NotificationParser.kind(it) }
        if (e.source == Source.NOTIFICATION && e.packageName != null && pkgKind == null) {
            return Result(state, Outcome.Ignored("app not on allow-list"))
        }
        // Bank alert emails: only known bank domains; the text is read like an SMS, never scam-checked
        // (a bank newsletter is not a threat, and look-alike domains never pass the gate).
        if (e.source == Source.EMAIL) {
            val institution = EmailGate.institution(sender) ?: return Result(state, Outcome.Ignored("not a bank email"))
            return when (SenderGate.textVerdict(text)) {
                SenderGate.Verdict.DROP -> Result(state, Outcome.Ignored("otp, failed, future or statement"))
                SenderGate.Verdict.CHECK_FOR_SCAM ->
                    balanceUpdate(state, institution, text, e.receivedAt, idGen) ?: Result(state, Outcome.Ignored("not a payment"))
                SenderGate.Verdict.TRANSACTION -> {
                    val p = SmsParser.parse(text, institution) ?: return Result(state, Outcome.Ignored("no payment found"))
                    commit(state, p, e, idGen)
                }
            }
        }

        val treatAsSms = e.source != Source.NOTIFICATION || pkgKind == NotificationParser.Kind.SMS_APP

        val parsed: ParsedTxn?
        if (treatAsSms) {
            when (SenderGate.verdict(sender, text)) {
                SenderGate.Verdict.DROP -> return Result(state, Outcome.Ignored("otp, failed, future or statement"))
                SenderGate.Verdict.CHECK_FOR_SCAM -> {
                    val bank = SenderGate.inspect(sender)
                    if (bank.isKnownBank) balanceUpdate(state, bank.institution!!, text, e.receivedAt, idGen)?.let { return it }
                    return checkMessage(state, sender, text, e.receivedAt, idGen)
                }
                SenderGate.Verdict.TRANSACTION -> {
                    parsed = SmsParser.parse(text, SenderGate.inspect(sender).institution)
                }
            }
        } else {
            if (ScamGuard.isCollectRequest(text)) return checkMessage(state, sender, text, e.receivedAt, idGen)
            parsed = NotificationParser.parse(sender, text, e.packageName!!)
        }
        if (parsed == null) return Result(state, Outcome.Ignored("no payment found"))
        return commit(state, parsed, e, idGen)
    }

    /** "Avl Bal for A/c XX3310 is Rs 52,310" from a bank: keep the balance, nothing else. */
    private fun balanceUpdate(state: LedgerState, institution: String, text: String, at: Long, idGen: () -> String): Result? {
        val (last4, bal) = SmsParser.balanceOnly(text) ?: return null
        val existing = state.accounts.firstOrNull { it.last4 == last4 && it.institution == institution }
            ?: state.accounts.firstOrNull { it.last4 == last4 }
        if (existing != null && (existing.lastBalanceAt ?: 0) > at) return Result(state, Outcome.Ignored("older balance"))
        val acc = (existing ?: Account(idGen(), institution, AccountType.SAVINGS, last4))
            .copy(lastBalancePaise = bal, lastBalanceAt = at)
        val accounts = if (existing == null) state.accounts + acc else state.accounts.map { if (it.id == acc.id) acc else it }
        return Result(state.copy(accounts = accounts), Outcome.BalanceUpdated(last4, bal))
    }

    private fun checkMessage(state: LedgerState, sender: String, text: String, at: Long, idGen: () -> String): Result {
        val a = ScamGuard.assessMessage(sender, text)
        if (a.severity == Severity.LOW) return Result(state, Outcome.Ignored("not a payment"))
        // The same message can arrive by SMS and as a notification: one alert is enough.
        if (state.alerts.any { it.detail == text.take(240) && kotlin.math.abs(it.createdAt - at) < 10 * Time.MINUTE }) {
            return Result(state, Outcome.Ignored("alert already raised"))
        }
        val kind = if (ScamGuard.isCollectRequest(text)) AlertKind.COLLECT_REQUEST else AlertKind.SUSPICIOUS_MESSAGE
        val alert = Alert(
            id = idGen(),
            kind = kind,
            severity = a.severity,
            title = if (kind == AlertKind.COLLECT_REQUEST) "Payment request: do not enter your PIN" else "Suspicious message from $sender",
            detail = text.take(240),
            reasons = a.reasons,
            txnId = null,
            createdAt = at,
        )
        val times = (state.suspiciousMessageTimes + at).filter { at - it < Time.DAY }
        return Result(state.copy(alerts = state.alerts + alert, suspiciousMessageTimes = times), Outcome.AlertOnly(alert))
    }

    private fun commit(state: LedgerState, p: ParsedTxn, e: RawEvent, idGen: () -> String): Result {
        // 1. Dedupe across sources: one payment can arrive as SMS, app notification and statement row.
        findDuplicate(state, p, e)?.let { existing ->
            val merged = existing.copy(
                sources = existing.sources + e.source,
                reference = existing.reference ?: p.reference,
                vpa = existing.vpa ?: p.vpa,
                accountId = existing.accountId ?: accountFor(state, p)?.id,
                confidence = maxOf(existing.confidence, p.confidence),
                msgKeys = (existing.msgKeys + e.fingerprint).takeLast(4),
            )
            val next = state.copy(txns = state.txns.map { if (it.id == existing.id) merged else it })
            return Result(next, Outcome.Merged(merged))
        }

        // 2. Account: find or create from institution + last 4 digits.
        var accounts = state.accounts
        var account = accountFor(state, p)
        if (account == null && p.mealCard) {
            account = Account(id = idGen(), institution = p.institution ?: "Pluxee", type = AccountType.MEAL_CARD, last4 = p.accountLast4 ?: "")
            accounts = accounts + account
        } else if (account == null && p.accountLast4 != null) {
            account = Account(
                id = idGen(),
                institution = p.institution ?: "Bank",
                type = when {
                    p.mealCard -> AccountType.MEAL_CARD
                    p.channel == Channel.CARD || p.cardAccount -> AccountType.CREDIT_CARD
                    else -> AccountType.SAVINGS
                },
                last4 = p.accountLast4,
            )
            accounts = accounts + account
        }
        if (account != null && p.balancePaise != null && (account.lastBalanceAt ?: 0) <= e.receivedAt) {
            val updated = account.copy(lastBalancePaise = p.balancePaise, lastBalanceAt = e.receivedAt)
            accounts = accounts.map { if (it.id == updated.id) updated else it }
            account = updated
        }

        // 3. Categorise.
        val payee = p.payee ?: p.vpa ?: when {
            p.mealCard && p.direction == com.arth.core.Direction.CREDIT -> "${p.institution ?: "Meal card"} top-up"
            p.mealCard -> "${p.institution ?: "Meal card"} payment"
            p.direction == com.arth.core.Direction.CREDIT -> "Money received"
            else -> "Payment"
        }
        val key = (p.vpa ?: payee).lowercase().trim()
        var cat = Categorizer.categorize(state, p.direction, p.channel, payee, p.vpa, key, e.text, p.amountPaise)
        // Money arriving on a credit card is a bill payment (or a refund), never income.
        if (p.direction == com.arth.core.Direction.CREDIT && account?.type == AccountType.CREDIT_CARD && cat.categoryId != "refund") {
            cat = Categorizer.Result("card_payment", true, "Payment received on your card")
        }
        // Meal cards only buy food: money in is the employer's top-up, money out is food unless a rule says otherwise.
        if (account?.type == AccountType.MEAL_CARD || p.mealCard) {
            cat = if (p.direction == com.arth.core.Direction.CREDIT) {
                if (cat.categoryId == "refund") cat else Categorizer.Result("meal_allowance", true, "Meal card top-up")
            } else if (cat.categoryId in setOf("dining", "groceries") || state.rules.any { it.counterpartyKey == key }) cat
            else Categorizer.Result("dining", false, "Paid with your meal card")
        }
        // A meal card top-up with its balance is unambiguous even without a card number or payee.
        val sure = cat.sure && (p.confidence >= AUTO_CONFIRM_CONFIDENCE || (p.mealCard && cat.categoryId == "meal_allowance"))
        val retentionMs = state.settings.rawRetentionDays * Time.DAY

        val txn = Txn(
            id = idGen(),
            accountId = account?.id,
            amountPaise = p.amountPaise,
            direction = p.direction,
            channel = p.channel,
            occurredAt = e.receivedAt,
            payee = payee,
            vpa = p.vpa,
            reference = p.reference,
            categoryId = cat.categoryId,
            status = if (sure || e.source == Source.SAMPLE && cat.sure) TxnStatus.CONFIRMED else TxnStatus.NEEDS_REVIEW,
            sources = setOf(e.source),
            confidence = p.confidence,
            taxTag = cat.taxTag,
            rawText = if (retentionMs > 0) e.text else null,
            rawExpiresAt = if (retentionMs > 0) e.receivedAt + retentionMs else null,
            foreign = p.foreign,
            msgKeys = listOf(e.fingerprint),
        ).let { it.copy(subcategoryId = LedgerOps.subFor(state, it)) }

        // 4. Scam check against the person's own history.
        val risk = ScamGuard.assessPayment(state, p, e.receivedAt, key)
        val alert = if (risk.severity != Severity.LOW) Alert(
            id = idGen(),
            kind = AlertKind.SUSPICIOUS_PAYMENT,
            severity = risk.severity,
            title = "Did you send ${Money.format(p.amountPaise)}?",
            detail = "To $payee${account?.let { " from ${it.institution} ••${it.last4}" } ?: ""} at ${Time.clock(e.receivedAt)}, ${Time.day(e.receivedAt)}",
            reasons = risk.reasons,
            txnId = txn.id,
            createdAt = e.receivedAt,
        ) else null

        val dup = duplicateCharge(state, txn)
        val alerts = state.alerts + listOfNotNull(alert, dup?.let { d ->
            Alert(idGen(), AlertKind.DUPLICATE_CHARGE, Severity.MEDIUM, "Charged twice by ${txn.payee}?",
                "${Money.format(txn.amountPaise)} on ${Time.day(d.occurredAt)} and again on ${Time.day(txn.occurredAt)}",
                listOf("Same payee and amount within 24 hours by card."), txn.id, e.receivedAt)
        })
        // Pair the two legs of a transfer between own accounts (e.g. card bill paid from savings).
        val next = TransferMatcher.linkFor(state.copy(accounts = accounts, txns = state.txns + txn, alerts = alerts), txn.id)
        return Result(next, Outcome.Added(next.txn(txn.id) ?: txn, alert))
    }

    private fun accountFor(state: LedgerState, p: ParsedTxn): Account? {
        // Pluxee SMS often name no card number: use the meal card Arth already knows.
        if (p.mealCard && p.accountLast4 == null) {
            val meal = state.accounts.filter { it.type == AccountType.MEAL_CARD }
            return meal.firstOrNull { it.institution == p.institution } ?: meal.firstOrNull()
        }
        val last4 = p.accountLast4 ?: return null
        return state.accounts.firstOrNull { it.last4 == last4 && (p.institution == null || it.institution == p.institution) }
            ?: state.accounts.firstOrNull { it.last4 == last4 }
    }

    private fun findDuplicate(state: LedgerState, p: ParsedTxn, e: RawEvent): Txn? {
        // Statement rows carry only a date, so they match on the same calendar day instead of a time window.
        val dayMatch = e.source == Source.STATEMENT
        val candidates = state.txns.filter {
            it.amountPaise == p.amountPaise && it.direction == p.direction && (
                if (dayMatch || Source.STATEMENT in it.sources) Time.date(it.occurredAt) == Time.date(e.receivedAt)
                else abs(it.occurredAt - e.receivedAt) <= (if (e.source == Source.EMAIL || Source.EMAIL in it.sources) EMAIL_DEDUPE_WINDOW else DEDUPE_WINDOW)
            )
        }
        // Same bank reference = same payment, whatever the source.
        if (p.reference != null) candidates.firstOrNull { it.reference == p.reference }?.let { return it }
        // Otherwise only merge across different sources; two identical SMS can be two real payments.
        return candidates.firstOrNull { existing ->
            e.source !in existing.sources &&
                (existing.reference == null || p.reference == null) &&
                (p.accountLast4 == null || existing.accountId == null || state.account(existing.accountId)?.last4 == p.accountLast4)
        }
    }

    private fun duplicateCharge(state: LedgerState, t: Txn): Txn? {
        if (t.channel != Channel.CARD || t.direction != com.arth.core.Direction.DEBIT) return null
        return state.txns.lastOrNull {
            it.channel == Channel.CARD && it.counterpartyKey == t.counterpartyKey && it.amountPaise == t.amountPaise &&
                t.occurredAt - it.occurredAt in (DEDUPE_WINDOW + 1)..Time.DAY
        }
    }
}
