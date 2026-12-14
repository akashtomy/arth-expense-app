package com.arth.core.engine

import com.arth.core.Account
import com.arth.core.AccountType
import com.arth.core.AlertStatus
import com.arth.core.Categories
import com.arth.core.Category
import com.arth.core.CategoryGroup
import com.arth.core.Budget
import com.arth.core.CategoryRule
import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.Goal
import com.arth.core.LedgerState
import com.arth.core.Source
import com.arth.core.TaxTag
import com.arth.core.Txn
import com.arth.core.Subcategories
import com.arth.core.Subcategory
import com.arth.core.TxnStatus
import java.util.UUID

/** Everything a person can do to their ledger. All pure: state in, state out. */
object LedgerOps {
    fun confirm(state: LedgerState, txnId: String, categoryId: String, always: Boolean, taxTag: TaxTag? = null): LedgerState {
        val t = state.txn(txnId) ?: return state
        val updated = t.copy(
            categoryId = categoryId,
            status = TxnStatus.CONFIRMED,
            taxTag = taxTag ?: if (t.categoryId != categoryId) Categorizer.tagFor(categoryId, t.payee) else t.taxTag,
            subcategoryId = if (t.categoryId == categoryId) t.subcategoryId else subFor(state, t.copy(categoryId = categoryId)),
        )
        var rules = state.rules
        if (always) {
            rules = rules.filterNot { it.counterpartyKey == t.counterpartyKey } +
                CategoryRule(t.counterpartyKey, categoryId, updated.subcategoryId?.takeIf { it.isNotEmpty() })
        }
        // A rule also re-files other unreviewed payments to the same payee.
        val txns = state.txns.map {
            when {
                it.id == txnId -> updated
                always && it.counterpartyKey == t.counterpartyKey && it.status == TxnStatus.NEEDS_REVIEW ->
                    it.copy(categoryId = categoryId, status = TxnStatus.CONFIRMED, taxTag = updated.taxTag, subcategoryId = updated.subcategoryId)
                else -> it
            }
        }
        return state.copy(txns = txns, rules = rules)
    }

    fun setTaxTag(state: LedgerState, txnId: String, tag: TaxTag): LedgerState =
        state.copy(txns = state.txns.map { if (it.id == txnId) it.copy(taxTag = tag) else it })

    fun delete(state: LedgerState, txnId: String): LedgerState {
        val s = TransferMatcher.unlink(state, txnId)
        return s.copy(txns = s.txns.filterNot { it.id == txnId }, alerts = s.alerts.filterNot { it.txnId == txnId })
    }

    fun setAlertStatus(state: LedgerState, alertId: String, status: AlertStatus): LedgerState {
        val alert = state.alerts.firstOrNull { it.id == alertId } ?: return state
        var next = state.copy(alerts = state.alerts.map { if (it.id == alertId) it.copy(status = status) else it })
        // "This was me" makes the payee known, so the same payee is not flagged again.
        if (status == AlertStatus.SAFE && alert.txnId != null) {
            val t = state.txn(alert.txnId)
            if (t != null && next.rules.none { it.counterpartyKey == t.counterpartyKey }) {
                next = next.copy(rules = next.rules + CategoryRule(t.counterpartyKey, t.categoryId))
            }
        }
        return next
    }

    /** One budget per category, for the period it resets on; keeps the current period when none is given. */
    fun setBudget(state: LedgerState, categoryId: String, plannedPaise: Long, period: com.arth.core.BudgetPeriod? = null): LedgerState {
        val old = state.budgets.firstOrNull { it.categoryId == categoryId }
        val others = state.budgets.filterNot { it.categoryId == categoryId }
        val per = period ?: old?.period ?: com.arth.core.BudgetPeriod.MONTH
        return state.copy(budgets = if (plannedPaise > 0) others + Budget(categoryId, plannedPaise, per) else others)
    }

    fun setYearStart(state: LedgerState, month: Int): LedgerState =
        state.copy(settings = state.settings.copy(yearStartMonth = month.coerceIn(1, 12)))

    /** Applies the budget changes the person ticked on the Suggest screen. Amount 0 removes the category. */
    fun applyBudgetChanges(state: LedgerState, changes: List<BudgetEngine.BudgetChange>): LedgerState =
        changes.fold(state) { s, c -> setBudget(s, c.categoryId, c.suggestedPaise) }

    /** The income the plan is built on (used before salary shows up in the month). */
    fun setPlanIncome(state: LedgerState, paise: Long): LedgerState =
        state.copy(settings = state.settings.copy(salaryPaise = paise.coerceAtLeast(0)))

    /** A category of the person's own, e.g. "Pet care" or "Gym". Returns the new state and the category's id. */
    fun addCategory(state: LedgerState, name: String, group: CategoryGroup, colorArgb: Long?, icon: String? = null): Pair<LedgerState, String> {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(30)
        Categories.all.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return state to it.id }
        val id = Categories.newId(clean, state.customCategories.map { it.id }.toSet())
        val cat = Category(id, clean, group, fixed = false, colorArgb = colorArgb, custom = true, icon = icon)
        val list = state.customCategories + cat
        Categories.register(list)
        return state.copy(customCategories = list) to id
    }

    /** Removes a custom category: its payments and budget move to "Other". */
    fun removeCategory(state: LedgerState, id: String): LedgerState {
        if (state.customCategories.none { it.id == id }) return state
        val list = state.customCategories.filterNot { it.id == id }
        Categories.register(list)
        return state.copy(
            customCategories = list,
            txns = state.txns.map { if (it.categoryId == id) it.copy(categoryId = "other") else it },
            budgets = state.budgets.filterNot { it.categoryId == id },
            rules = state.rules.map { if (it.categoryId == id) it.copy(categoryId = "other") else it },
        )
    }

    /** Files a payment under a different account, e.g. a lunch paid with the Pluxee meal card. */
    fun moveToAccount(state: LedgerState, txnId: String, accountId: String?): LedgerState =
        state.copy(txns = state.txns.map { if (it.id == txnId) it.copy(accountId = accountId) else it })

    /** An account the person adds by hand, e.g. a Pluxee meal card that sends no SMS. */
    fun addAccount(state: LedgerState, institution: String, type: AccountType, last4: String, balancePaise: Long?, now: Long, nickname: String = ""): Pair<LedgerState, String> {
        val digits = last4.filter { it.isDigit() }.takeLast(4).ifEmpty { if (type == AccountType.MEAL_CARD || type == AccountType.WALLET) "" else "0000" }
        state.accounts.firstOrNull { it.institution.equals(institution, true) && it.last4 == digits }?.let { return state to it.id }
        val a = Account(UUID.randomUUID().toString(), institution.trim().ifEmpty { "Account" }, type, digits, confirmed = true,
            lastBalancePaise = balancePaise, lastBalanceAt = balancePaise?.let { now }, nickname = nickname.trim())
        return state.copy(accounts = state.accounts + a) to a.id
    }

    /** Turns a regular payment into a goal: its past and future payments count as progress. */
    fun goalFromPayments(state: LedgerState, c: GoalFinder.Candidate, name: String, targetPaise: Long, purpose: String = "other"): LedgerState {
        val g = Goal("auto:" + c.key, name.trim().ifEmpty { c.name }, targetPaise, 0, c.monthlyPaise, linkedKeys = listOf(c.key), startedAt = c.firstAt, purpose = purpose)
        return state.copy(goals = state.goals.filterNot { it.id == g.id } + g)
    }

    /** A goal planned ahead (a house, a car), before any payment funds it. */
    fun createGoal(state: LedgerState, purpose: String, name: String, targetPaise: Long, monthlyPaise: Long, savedPaise: Long, now: Long): LedgerState {
        val g = Goal("g:" + UUID.randomUUID().toString().take(8), name.trim().ifEmpty { com.arth.core.GoalPurposes.get(purpose).defaultName },
            targetPaise, savedPaise, monthlyPaise, emptyList(), now, purpose)
        return state.copy(goals = state.goals + g)
    }

    /** Adds a regular payment (e.g. a second SIP) to an existing goal; its past payments count too. */
    fun linkToGoal(state: LedgerState, goalId: String, c: GoalFinder.Candidate): LedgerState = state.copy(goals = state.goals.map { g ->
        if (g.id != goalId || c.key in g.linkedKeys) g
        else g.copy(linkedKeys = g.linkedKeys + c.key, monthlyPaise = g.monthlyPaise + c.monthlyPaise,
            startedAt = if (g.linkedKeys.isEmpty()) c.firstAt else minOf(g.startedAt, c.firstAt))
    })

    fun unlinkFromGoal(state: LedgerState, goalId: String, key: String): LedgerState =
        state.copy(goals = state.goals.map { if (it.id == goalId) it.copy(linkedKeys = it.linkedKeys - key) else it })

    fun dismissGoalCandidate(state: LedgerState, key: String): LedgerState =
        state.copy(settings = state.settings.copy(dismissedGoalKeys = (state.settings.dismissedGoalKeys + key).distinct()))

    fun deleteGoal(state: LedgerState, id: String): LedgerState = state.copy(goals = state.goals.filterNot { it.id == id })

    fun setSalaryRule(state: LedgerState, rule: com.arth.core.SalaryRule): LedgerState =
        state.copy(settings = state.settings.copy(salaryRule = rule))

    // ---- Sub-categories ----

    /** Words that describe a payment, for guessing its sub-category. */
    private fun words(t: Txn) = listOfNotNull(t.payee, t.vpa?.substringBefore('@'), t.note, t.rawText).joinToString(" ")

    /** The person's rule for this payee if it is in the same category, else a guess from the words; "" when nothing fits. */
    fun subFor(state: LedgerState, t: Txn): String {
        state.rules.firstOrNull { it.counterpartyKey == t.counterpartyKey && it.categoryId == t.categoryId && it.subcategoryId != null }
            ?.let { r -> if (Subcategories.get(r.subcategoryId)?.parentId == t.categoryId) return r.subcategoryId!! }
        // Same as the last payment to this payee, when the person had set it.
        state.txns.lastOrNull { it.id != t.id && it.counterpartyKey == t.counterpartyKey && it.categoryId == t.categoryId && !it.subcategoryId.isNullOrEmpty() && it.status == TxnStatus.CONFIRMED }
            ?.subcategoryId?.let { if (Subcategories.get(it)?.parentId == t.categoryId) return it }
        return Subcategories.guess(t.categoryId, words(t)) ?: ""
    }

    /** Fills sub-categories not looked at yet, and re-guesses ones left over from a different category. Leaves "" (none chosen) alone. */
    fun fillSubcategories(state: LedgerState): LedgerState {
        var changed = false
        val txns = state.txns.map { t ->
            val s = t.subcategoryId
            val stale = !s.isNullOrEmpty() && Subcategories.get(s)?.parentId != t.categoryId
            if (s == null || stale) { changed = true; t.copy(subcategoryId = subFor(state, t)) } else t
        }
        return if (changed) state.copy(txns = txns) else state
    }

    /** Sets the sub-category ("" for none). With [always], later and unreviewed payments to this payee follow it. */
    fun setSubcategory(state: LedgerState, txnId: String, subId: String, always: Boolean): LedgerState {
        val t = state.txn(txnId) ?: return state
        if (subId.isNotEmpty() && Subcategories.get(subId)?.parentId != t.categoryId) return state
        var rules = state.rules
        if (always) rules = rules.filterNot { it.counterpartyKey == t.counterpartyKey } +
            CategoryRule(t.counterpartyKey, t.categoryId, subId.ifEmpty { null })
        return state.copy(
            rules = rules,
            txns = state.txns.map {
                when {
                    it.id == txnId -> it.copy(subcategoryId = subId)
                    always && it.counterpartyKey == t.counterpartyKey && it.categoryId == t.categoryId -> it.copy(subcategoryId = subId)
                    else -> it
                }
            },
        )
    }

    fun addSubcategory(state: LedgerState, parentId: String, name: String, icon: String): Pair<LedgerState, String> {
        val clean = name.trim().ifEmpty { return state to "" }
        Subcategories.of(parentId).firstOrNull { it.name.equals(clean, true) }?.let { return state to it.id }
        val s = Subcategory(Subcategories.newId(parentId, clean), parentId, clean, icon.ifEmpty { "🏷️" }, custom = true)
        val list = state.customSubcategories + s
        Subcategories.register(list)
        return state.copy(customSubcategories = list) to s.id
    }

    fun removeSubcategory(state: LedgerState, id: String): LedgerState {
        if (state.customSubcategories.none { it.id == id }) return state
        val list = state.customSubcategories.filterNot { it.id == id }
        Subcategories.register(list)
        return state.copy(
            customSubcategories = list,
            txns = state.txns.map { if (it.subcategoryId == id) it.copy(subcategoryId = "") else it },
            rules = state.rules.map { if (it.subcategoryId == id) it.copy(subcategoryId = null) else it },
        )
    }

    // ---- Accounts and profile ----

    fun updateAccount(state: LedgerState, id: String, institution: String, type: AccountType, last4: String, nickname: String): LedgerState =
        state.copy(accounts = state.accounts.map {
            if (it.id == id) it.copy(
                institution = institution.trim().ifEmpty { it.institution }, type = type,
                last4 = last4.filter { c -> c.isDigit() }.takeLast(4), nickname = nickname.trim(), confirmed = true,
            ) else it
        })

    /** Removes an account; its payments stay, without an account. */
    fun removeAccount(state: LedgerState, id: String): LedgerState = state.copy(
        accounts = state.accounts.filterNot { it.id == id },
        txns = state.txns.map { if (it.accountId == id) it.copy(accountId = null) else it },
    )

    fun setUserName(state: LedgerState, name: String): LedgerState =
        state.copy(settings = state.settings.copy(userName = name.trim().take(40)))

    fun markNotificationsSeen(state: LedgerState, now: Long): LedgerState =
        state.copy(settings = state.settings.copy(notifSeenAt = now))

    fun markSeen(state: LedgerState, version: String): LedgerState =
        state.copy(settings = state.settings.copy(seenVersion = version))

    fun upsertGoal(state: LedgerState, goal: Goal): LedgerState =
        state.copy(goals = state.goals.filterNot { it.id == goal.id } + goal)

    fun addManual(state: LedgerState, amountPaise: Long, direction: Direction, payee: String, categoryId: String, at: Long, accountId: String? = null): LedgerState {
        val t = Txn(
            id = UUID.randomUUID().toString(), accountId = accountId, amountPaise = amountPaise, direction = direction,
            channel = Channel.CASH, occurredAt = at, payee = payee.ifBlank { "Cash" }, vpa = null, reference = null,
            categoryId = categoryId, status = TxnStatus.CONFIRMED, sources = setOf(Source.MANUAL), confidence = 1.0,
            taxTag = Categorizer.tagFor(categoryId, payee),
        )
        return state.copy(txns = state.txns + t)
    }

    /** Deletes stored message text once its retention period is over. */
    fun purgeExpiredRawText(state: LedgerState, now: Long): LedgerState {
        if (state.txns.none { it.rawExpiresAt != null && it.rawExpiresAt <= now }) return state
        return state.copy(txns = state.txns.map {
            if (it.rawExpiresAt != null && it.rawExpiresAt <= now) it.copy(rawText = null, rawExpiresAt = null) else it
        })
    }

    fun confirmAccount(state: LedgerState, accountId: String, mine: Boolean): LedgerState =
        if (mine) state.copy(accounts = state.accounts.map { if (it.id == accountId) it.copy(confirmed = true) else it })
        else state.copy(
            accounts = state.accounts.filterNot { it.id == accountId },
            txns = state.txns.filterNot { it.accountId == accountId },
        )
}
