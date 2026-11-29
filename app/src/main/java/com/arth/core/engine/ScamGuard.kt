package com.arth.core.engine

import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.ParsedTxn
import com.arth.core.Severity
import com.arth.core.parse.SenderGate

/** Scores messages and payments for fraud risk. Every score comes with plain-language reasons. */
object ScamGuard {
    data class Assessment(val score: Int, val reasons: List<String>) {
        val severity: Severity
            get() = when {
                score >= 55 -> Severity.HIGH
                score >= 30 -> Severity.MEDIUM
                else -> Severity.LOW
            }
    }

    private val link = Regex("(?i)(https?://|www\\.|bit\\.ly|tinyurl|t\\.co/|\\b[a-z0-9-]+\\.(xyz|top|click|online|site|link|info|in|com)/)")
    private val apk = Regex("(?i)\\.apk\\b")
    private val urgency = Regex("(?i)(kyc|blocked|block(ed)? today|suspend|expire|expiring|update (your )?(pan|kyc|account)|verify|disconnect|electricity|power (will be )?cut|reward points|redeem|lottery|prize|customs|parcel|courier|refund (of|for)|income tax refund|last (date|day)|immediately|within 24 hours|arrest|digital arrest|police|cbi|fedex)")
    private val bankish = Regex("(?i)(bank|a/c|account|sbi|hdfc|icici|axis|kotak|upi|card)")
    private val collectPin = Regex("(?i)(enter (your )?(upi )?pin to (receive|get|accept)|collect request|requested (money|₹|rs)|request(ed)? you to pay|approve (the )?request)")
    private val creditWords = Regex("(?i)(credited|received|deposited)")

    fun assessMessage(sender: String, text: String): Assessment {
        val info = SenderGate.inspect(sender)
        var score = 0
        val reasons = ArrayList<String>()
        val hasLink = link.containsMatchIn(text)
        val hasUrgency = urgency.containsMatchIn(text)

        if (info.isPhoneNumber && bankish.containsMatchIn(text)) {
            score += 40
            reasons += "Looks like a bank message but came from a mobile number. Real bank alerts come from registered names ending in -S or -T."
        }
        if (info.isPhoneNumber && creditWords.containsMatchIn(text) && Regex("(?i)(rs\\.?|inr|₹)\\s*[\\d,]+").containsMatchIn(text)) {
            score += 45
            reasons += "Says money was credited, but it did not come from your bank. Check your balance in the bank app before sending anything back."
        }
        if (hasLink && hasUrgency) {
            score += 35
            reasons += "Has a link and pressure to act fast (KYC, blocked account, bill, refund or prize)."
        } else if (hasUrgency) {
            score += 10
            reasons += "Uses pressure words often seen in scams."
        }
        if (apk.containsMatchIn(text)) {
            score += 40
            reasons += "Asks you to install an app file (.apk). Banks never do this."
        }
        if (collectPin.containsMatchIn(text)) {
            score += 30
            reasons += "Asks you to approve a request or enter your PIN. You never need a PIN to receive money."
        }
        if (info.isPromotional && score < 30) score = minOf(score, 10)
        return Assessment(score, reasons)
    }

    fun isCollectRequest(text: String) = collectPin.containsMatchIn(text)

    /** Risk of a payment that has already happened, judged against the person's own history. */
    fun assessPayment(state: LedgerState, p: ParsedTxn, at: Long, counterpartyKey: String): Assessment {
        if (p.direction != Direction.DEBIT) return Assessment(0, emptyList())
        var score = 0
        val reasons = ArrayList<String>()
        val history = state.txns.filter { it.direction == Direction.DEBIT && it.occurredAt in (at - 90 * Time.DAY) until at }
        val known = state.txns.any { it.counterpartyKey == counterpartyKey && it.occurredAt < at } ||
            state.rules.any { it.counterpartyKey == counterpartyKey }

        if (!known && history.isNotEmpty()) {
            score += 25
            reasons += "First payment ever to this payee."
        }
        val amounts = history.map { it.amountPaise }.sorted()
        if (known) {
            val payeeMax = state.txns.filter { it.counterpartyKey == counterpartyKey && it.direction == Direction.DEBIT && it.occurredAt < at }
                .maxOfOrNull { it.amountPaise } ?: 0
            if (payeeMax > 0 && p.amountPaise >= 3 * payeeMax && p.amountPaise >= Money.rupees(5_000)) {
                score += 25
                reasons += "${p.amountPaise / payeeMax} times the most you have paid this payee before (${Money.format(payeeMax)})."
            }
        } else if (amounts.size >= 5) {
            val median = amounts[amounts.size / 2]
            if (p.amountPaise >= 5 * median && p.amountPaise >= Money.rupees(5_000)) {
                val times = (p.amountPaise / median.coerceAtLeast(1)).toInt()
                score += 30
                reasons += "About $times times your usual payment of ${Money.format(median)}."
            }
        }
        if (!known && p.amountPaise >= Money.rupees(25_000)) {
            score += 15
            reasons += "Large amount (${Money.format(p.amountPaise)}) to someone new."
        }
        val h = Time.hour(at)
        if (h >= 23 || h < 5) {
            score += 15
            reasons += "At ${Time.clock(at)}, outside normal hours."
        }
        val recentSuspicious = state.suspiciousMessageTimes.filter { at - it in 0..(30 * Time.MINUTE) }
        if (recentSuspicious.isNotEmpty()) {
            val mins = ((at - recentSuspicious.max()) / Time.MINUTE).coerceAtLeast(1)
            score += 30
            reasons += "$mins minutes after a suspicious message on this phone."
        }
        if (p.foreign) {
            score += 20
            reasons += "Looks like a foreign or international charge."
        }
        return Assessment(score, reasons)
    }
}
