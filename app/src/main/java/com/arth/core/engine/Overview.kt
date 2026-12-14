package com.arth.core.engine

import com.arth.core.Account
import com.arth.core.AccountType
import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Txn
import java.time.YearMonth

/**
 * The numbers behind the Home overview for one month: spend and its pace against last month, balances,
 * the top categories with their change, category shares, and the last six months side by side.
 */
data class Overview(
    val month: YearMonth,
    val isCurrentMonth: Boolean,
    val dayOfMonth: Int,
    val spendPaise: Long,
    val incomePaise: Long,
    val savedPaise: Long,
    /** Spend in the previous month up to the same day of the month (whole month for past months). */
    val prevSpendToDatePaise: Long?,
    val prevMonthTotalPaise: Long?,
    /** Running total of spend per day; this month (up to today) and last month (whole month). */
    val cumulative: List<Long>,
    val prevCumulative: List<Long>,
    val top: List<TopCategory>,
    val shares: List<Share>,
    val trend: List<MonthPoint>,
    val balances: List<BalanceLine>,
    val transfersPaise: Long,
    val upcoming: List<BudgetEngine.Recurring>,
    /** Pluxee / Sodexo meal cards: not part of the cash total. */
    val mealCards: List<BalanceLine> = emptyList(),
) {
    data class TopCategory(val categoryId: String, val paise: Long, val prevPaise: Long, val budgetPaise: Long?, val sharePct: Int)
    data class Share(val categoryId: String?, val paise: Long, val pct: Int)
    data class MonthPoint(val month: YearMonth, val incomePaise: Long, val spendPaise: Long, val savedPaise: Long)
    data class BalanceLine(val account: Account, val reportedPaise: Long, val reportedAt: Long, val estimatedPaise: Long, val movesSince: Int)

    /** Positive = spending more than last month at this point. */
    val paceDeltaPaise: Long? get() = prevSpendToDatePaise?.let { spendPaise - it }
    val totalBalancePaise: Long get() = balances.sumOf { it.estimatedPaise }
    val hasData: Boolean get() = spendPaise > 0 || incomePaise > 0

    companion object {
        fun build(state: LedgerState, month: YearMonth, now: Long): Overview {
            val current = Time.month(now)
            val isCurrent = month == current
            val days = month.lengthOfMonth()
            val day = if (isCurrent) Time.date(now).dayOfMonth else days
            val s = BudgetEngine.summary(state, month)

            val goalKeys = GoalFinder.linkedKeys(state)
            val cumulative = cumulative(BudgetEngine.monthTxns(state, month).filter { it.counterpartyKey !in goalKeys }, days).take(day)
            val prev = month.minusMonths(1)
            val prevTx = BudgetEngine.monthTxns(state, prev)
            val prevCum = if (prevTx.isEmpty()) emptyList() else cumulative(prevTx.filter { it.counterpartyKey !in goalKeys }, prev.lengthOfMonth())
            val prevToDate = if (prevCum.isEmpty()) null else prevCum[minOf(day, prevCum.size) - 1]
            val prevSummary = if (prevTx.isEmpty()) null else BudgetEngine.summary(state, prev)

            val total = s.spendPaise.coerceAtLeast(1)
            val sorted = s.byCategory.entries.sortedByDescending { it.value }
            val top = sorted.take(3).map { (cat, v) ->
                Overview.TopCategory(cat, v, prevSummary?.byCategory?.get(cat) ?: 0, state.budgets.firstOrNull { it.categoryId == cat && it.period == com.arth.core.BudgetPeriod.MONTH }?.plannedPaise,
                    Math.round(v * 100.0 / total).toInt())
            }
            val shares = sorted.take(5).map { (cat, v) -> Overview.Share(cat, v, Math.round(v * 100.0 / total).toInt()) }.toMutableList()
            val rest = sorted.drop(5).sumOf { it.value }
            if (rest > 0) shares += Overview.Share(null, rest, Math.round(rest * 100.0 / total).toInt())

            val trend = (5 downTo 0).map { i ->
                val m = month.minusMonths(i.toLong())
                val ms = BudgetEngine.summary(state, m)
                Overview.MonthPoint(m, ms.incomePaise, ms.spendPaise, ms.savedPaise)
            }.dropWhile { it.incomePaise == 0L && it.spendPaise == 0L }

            val upcoming = if (!isCurrent) emptyList() else {
                val today = Time.date(now).dayOfMonth
                BudgetEngine.recurring(state, now).filter { r ->
                    val paidThisMonth = BudgetEngine.monthTxns(state, month).any { it.counterpartyKey == r.counterpartyKey }
                    !paidThisMonth && r.dayOfMonth >= today && r.dayOfMonth <= today + 10
                }
            }

            return Overview(
                month = month, isCurrentMonth = isCurrent, dayOfMonth = day,
                spendPaise = s.spendPaise, incomePaise = s.incomePaise, savedPaise = s.savedPaise,
                prevSpendToDatePaise = prevToDate, prevMonthTotalPaise = prevSummary?.spendPaise,
                cumulative = cumulative, prevCumulative = prevCum, top = top, shares = shares, trend = trend,
                balances = balances(state, now),
                mealCards = mealBalances(state, now), transfersPaise = TransferMatcher.monthTotal(state, month), upcoming = upcoming,
            )
        }

        private fun cumulative(txns: List<Txn>, days: Int): List<Long> {
            val daily = LongArray(days)
            txns.filter { it.direction == Direction.DEBIT && Categories.isSpend(it.categoryId) }
                .forEach { daily[Time.date(it.occurredAt).dayOfMonth - 1] += it.amountPaise }
            var run = 0L
            return daily.map { run += it; run }
        }

        /**
         * Bank balances: the last balance a bank message reported, moved forward by the payments seen since then
         * on that account, so the figure stays close to the real one between balance messages.
         */
        fun balances(state: LedgerState, now: Long): List<Overview.BalanceLine> =
            withBalance(state, now) { it.type != AccountType.CREDIT_CARD && it.type != AccountType.MEAL_CARD }

        /** Meal card balances: food-only money, shown apart from bank balances. */
        fun mealBalances(state: LedgerState, now: Long): List<Overview.BalanceLine> =
            withBalance(state, now) { it.type == AccountType.MEAL_CARD }

        private fun withBalance(state: LedgerState, now: Long, keep: (com.arth.core.Account) -> Boolean): List<Overview.BalanceLine> =
            state.accounts.filter { keep(it) && it.lastBalancePaise != null && it.lastBalanceAt != null }
                .map { a ->
                    val since = state.txns.filter { it.accountId == a.id && it.occurredAt > a.lastBalanceAt!! && it.occurredAt <= now }
                    val delta = since.sumOf { if (it.direction == Direction.CREDIT) it.amountPaise else -it.amountPaise }
                    Overview.BalanceLine(a, a.lastBalancePaise!!, a.lastBalanceAt!!, a.lastBalancePaise + delta, since.size)
                }
                .sortedByDescending { it.estimatedPaise }
    }
}
