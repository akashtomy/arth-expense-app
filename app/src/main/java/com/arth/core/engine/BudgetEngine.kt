package com.arth.core.engine

import com.arth.core.Budget
import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Txn
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToLong

object BudgetEngine {
    data class MonthSummary(
        val month: YearMonth,
        val incomePaise: Long,
        val spendPaise: Long,
        val savedPaise: Long,
        val byCategory: Map<String, Long>,
        val needsPaise: Long,
        val wantsPaise: Long,
    )

    data class Envelope(val categoryId: String, val plannedPaise: Long, val spentPaise: Long) {
        val fraction: Double get() = if (plannedPaise <= 0) 0.0 else spentPaise.toDouble() / plannedPaise
    }

    data class SafeToSpend(val todayPaise: Long, val flexiblePlannedPaise: Long, val flexibleSpentPaise: Long, val daysLeft: Int)

    data class Recurring(val counterpartyKey: String, val payee: String, val categoryId: String, val typicalPaise: Long, val dayOfMonth: Int)

    fun monthTxns(state: LedgerState, month: YearMonth): List<Txn> {
        val from = Time.startOfMonth(month)
        val to = Time.endOfMonthExclusive(month)
        return state.txns.filter { it.occurredAt in from until to }
    }

    fun summary(state: LedgerState, month: YearMonth): MonthSummary {
        val txns = monthTxns(state, month)
        // Salary counts for the month it funds (a salary on 29 Nov can be December's); other income by its date.
        val rule = PayCycle.rule(state)
        val from = Time.startOfMonth(month) - 15 * Time.DAY
        val to = Time.endOfMonthExclusive(month) + 15 * Time.DAY
        val income = state.txns.filter {
            it.direction == Direction.CREDIT && Categories.get(it.categoryId).group == CategoryGroup.INCOME &&
                it.occurredAt in from until to && PayCycle.incomeMonth(it, rule) == month
        }.sumOf { it.amountPaise }
        // Payments the person linked to a goal (a SIP, a joint account) are saving, not spending.
        val goalKeys = GoalFinder.linkedKeys(state)
        val spendTx = txns.filter { it.direction == Direction.DEBIT && Categories.isSpend(it.categoryId) && it.counterpartyKey !in goalKeys }
        val refunds = txns.filter { it.direction == Direction.CREDIT && it.categoryId == "refund" }.sumOf { it.amountPaise }
        val saved = txns.filter { it.direction == Direction.DEBIT && (Categories.get(it.categoryId).group == CategoryGroup.SAVING || it.counterpartyKey in goalKeys) }.sumOf { it.amountPaise }
        val byCat = spendTx.groupBy { it.categoryId }.mapValues { (_, v) -> v.sumOf { it.amountPaise } }
        return MonthSummary(
            month = month,
            incomePaise = income - refunds,
            spendPaise = spendTx.sumOf { it.amountPaise } - refunds,
            savedPaise = saved,
            byCategory = byCat,
            needsPaise = spendTx.filter { Categories.get(it.categoryId).group == CategoryGroup.NEED }.sumOf { it.amountPaise },
            wantsPaise = spendTx.filter { Categories.get(it.categoryId).group == CategoryGroup.WANT }.sumOf { it.amountPaise },
        )
    }

    fun envelopes(state: LedgerState, month: YearMonth): List<Envelope> {
        val s = summary(state, month)
        return state.budgets.filter { it.period == com.arth.core.BudgetPeriod.MONTH }.map { Envelope(it.categoryId, it.plannedPaise, s.byCategory[it.categoryId] ?: 0) }
            .sortedWith(compareBy({ Categories.get(it.categoryId).fixed }, { -it.plannedPaise }))
    }

    /** What can be spent today without breaking the flexible budget: remaining flexible money / days left. */
    fun safeToSpend(state: LedgerState, now: Long): SafeToSpend {
        val month = Time.month(now)
        val today = Time.date(now)
        val daysLeft = month.lengthOfMonth() - today.dayOfMonth + 1
        val s = summary(state, month)
        val flexBudgets = state.budgets.filter { Categories.isFlexible(it.categoryId) && it.period == com.arth.core.BudgetPeriod.MONTH }
        val planned = flexBudgets.sumOf { it.plannedPaise }
        val spent = flexBudgets.sumOf { s.byCategory[it.categoryId] ?: 0 }
        val remaining = (planned - spent).coerceAtLeast(0)
        return SafeToSpend(remaining / daysLeft, planned, spent, daysLeft)
    }

    /** Payees paid in at least two of the last three months at a similar amount: rent, EMIs, SIPs, subscriptions. */
    fun recurring(state: LedgerState, now: Long): List<Recurring> {
        val since = now - 100 * Time.DAY
        return state.txns.filter { it.direction == Direction.DEBIT && it.occurredAt >= since }
            .groupBy { it.counterpartyKey }
            .mapNotNull { (key, list) ->
                val months = list.map { Time.month(it.occurredAt) }.toSet()
                if (months.size < 2) return@mapNotNull null
                val amounts = list.map { it.amountPaise }.sorted()
                val median = amounts[amounts.size / 2]
                if (amounts.any { abs(it - median) > median / 10 }) return@mapNotNull null
                val last = list.maxBy { it.occurredAt }
                Recurring(key, last.payee, last.categoryId, median, Time.date(last.occurredAt).dayOfMonth)
            }
            .sortedBy { it.dayOfMonth }
    }

    /** Average monthly spend per category over the last [months] full months. */
    fun averages(state: LedgerState, now: Long, months: Int = 3): Map<String, Long> {
        val current = Time.month(now)
        val totals = HashMap<String, Long>()
        var counted = 0
        for (i in 1..months) {
            val m = current.minusMonths(i.toLong())
            if (monthTxns(state, m).isEmpty()) continue
            counted++
            summary(state, m).byCategory.forEach { (k, v) -> totals[k] = (totals[k] ?: 0) + v }
        }
        if (counted == 0) return emptyMap()
        return totals.mapValues { it.value / counted }
    }

    /**
     * A starting budget. With history: last 3 months' averages rounded up to ₹500.
     * Without: a 50/30/20 split of salary across common categories.
     */
    fun suggestPlan(state: LedgerState, now: Long): List<Budget> {
        val avg = averages(state, now)
        if (avg.isNotEmpty()) {
            return avg.filter { it.value >= Money.rupees(300) }.map { (cat, v) -> Budget(cat, roundUp(v, Money.rupees(500))) }
        }
        val salary = state.settings.salaryPaise
        if (salary <= 0) return emptyList()
        val shares = linkedMapOf(
            "groceries" to 0.10, "transport" to 0.045, "household" to 0.035, "bills" to 0.05, "health" to 0.02,
            "dining" to 0.07, "shopping" to 0.08, "entertainment" to 0.03, "other" to 0.07,
        )
        return shares.map { (cat, share) -> Budget(cat, roundUp((salary * share).roundToLong(), Money.rupees(500))) }
    }

    private fun roundUp(v: Long, step: Long): Long = ((v + step - 1) / step) * step

    enum class ChangeKind { ADD, RAISE, LOWER, KEEP, REMOVE }

    /** One line on the Suggest screen: what the budget is now, what is suggested, and why. */
    data class BudgetChange(
        val categoryId: String,
        val currentPaise: Long?,
        val suggestedPaise: Long,
        val kind: ChangeKind,
        val basis: String,
    )

    /** How the suggestion was made, shown above the list. */
    data class Suggestion(val explanation: String, val changes: List<BudgetChange>) {
        val actionable: List<BudgetChange> get() = changes.filter { it.kind != ChangeKind.KEEP }
    }

    /**
     * Compares the current plan with a fresh suggestion, category by category, so the person sees exactly
     * what would change and picks which changes to apply. Nothing is changed here.
     */
    fun suggest(state: LedgerState, now: Long): Suggestion {
        val current = Time.month(now)
        val used = (1..3).map { current.minusMonths(it.toLong()) }.filter { monthTxns(state, it).isNotEmpty() }.sorted()
        val avg = averages(state, now)
        val proposed = suggestPlan(state, now).associate { it.categoryId to it.plannedPaise }
        // Quarterly and yearly budgets are the person's own plan for lumpy costs; suggestions leave them alone.
        val longer = state.budgets.filter { it.period != com.arth.core.BudgetPeriod.MONTH }.map { it.categoryId }.toSet()
        val existing = state.budgets.filter { it.period == com.arth.core.BudgetPeriod.MONTH }.associate { it.categoryId to it.plannedPaise }
        val monthNames = used.joinToString(", ") { it.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) }
        val explanation = when {
            avg.isNotEmpty() -> "Based on what you actually spent in $monthNames: each category's monthly average, rounded up to the next ₹500. " +
                "Categories under ₹300 a month are left out."
            state.settings.salaryPaise > 0 -> "No spending history yet, so this splits your income of ${Money.format(state.settings.salaryPaise)} " +
                "the 50/30/20 way across common categories."
            else -> "Add your monthly income first, or let Arth collect a month of payments, to get a suggestion."
        }
        val changes = ArrayList<BudgetChange>()
        for ((cat, sug) in proposed) {
            if (cat in longer) continue
            val now0 = existing[cat]
            val basis = avg[cat]?.let { "Average ${Money.format(it)} a month" } ?: "Share of your income"
            val kind = when {
                now0 == null -> ChangeKind.ADD
                sug > now0 -> ChangeKind.RAISE
                sug < now0 -> ChangeKind.LOWER
                else -> ChangeKind.KEEP
            }
            changes += BudgetChange(cat, now0, sug, kind, basis)
        }
        if (avg.isNotEmpty()) for ((cat, amt) in existing) {
            if (cat in proposed) continue
            val a = avg[cat] ?: 0
            // Fixed bills and budgets with some spending stay; only unused flexible envelopes are offered for removal.
            if (a == 0L && !Categories.get(cat).fixed) changes += BudgetChange(cat, amt, 0, ChangeKind.REMOVE, "Nothing spent in $monthNames")
            else changes += BudgetChange(cat, amt, amt, ChangeKind.KEEP, if (a > 0) "Average ${Money.format(a)} a month" else "Fixed bill")
        }
        val order = listOf(ChangeKind.ADD, ChangeKind.RAISE, ChangeKind.LOWER, ChangeKind.REMOVE, ChangeKind.KEEP)
        return Suggestion(explanation, changes.sortedWith(compareBy({ order.indexOf(it.kind) }, { -it.suggestedPaise })))
    }

    /** Share of income going to needs, wants and saving, for the 50/30/20 check. */
    fun split(state: LedgerState, month: YearMonth): Triple<Int, Int, Int>? {
        val s = summary(state, month)
        val income = if (s.incomePaise > 0) s.incomePaise else state.settings.salaryPaise
        if (income <= 0) return null
        fun pct(v: Long) = ((v * 100.0) / income).roundToLong().toInt()
        return Triple(pct(s.needsPaise), pct(s.wantsPaise), pct(s.savedPaise))
    }
}
