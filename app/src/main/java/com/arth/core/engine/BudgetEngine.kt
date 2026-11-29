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
        val income = txns.filter { it.direction == Direction.CREDIT && Categories.get(it.categoryId).group == CategoryGroup.INCOME }.sumOf { it.amountPaise }
        val spendTx = txns.filter { it.direction == Direction.DEBIT && Categories.isSpend(it.categoryId) }
        val refunds = txns.filter { it.direction == Direction.CREDIT && it.categoryId == "refund" }.sumOf { it.amountPaise }
        val saved = txns.filter { it.direction == Direction.DEBIT && Categories.get(it.categoryId).group == CategoryGroup.SAVING }.sumOf { it.amountPaise }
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
        return state.budgets.map { Envelope(it.categoryId, it.plannedPaise, s.byCategory[it.categoryId] ?: 0) }
            .sortedWith(compareBy({ Categories.get(it.categoryId).fixed }, { -it.plannedPaise }))
    }

    /** What can be spent today without breaking the flexible budget: remaining flexible money / days left. */
    fun safeToSpend(state: LedgerState, now: Long): SafeToSpend {
        val month = Time.month(now)
        val today = Time.date(now)
        val daysLeft = month.lengthOfMonth() - today.dayOfMonth + 1
        val s = summary(state, month)
        val flexBudgets = state.budgets.filter { Categories.isFlexible(it.categoryId) }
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

    /** Share of income going to needs, wants and saving, for the 50/30/20 check. */
    fun split(state: LedgerState, month: YearMonth): Triple<Int, Int, Int>? {
        val s = summary(state, month)
        val income = if (s.incomePaise > 0) s.incomePaise else state.settings.salaryPaise
        if (income <= 0) return null
        fun pct(v: Long) = ((v * 100.0) / income).roundToLong().toInt()
        return Triple(pct(s.needsPaise), pct(s.wantsPaise), pct(s.savedPaise))
    }
}
