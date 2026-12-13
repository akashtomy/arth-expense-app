package com.arth.core.engine

import com.arth.core.Categories
import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Txn
import com.arth.core.TxnStatus
import java.time.DayOfWeek
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Everything about one month's money: totals, where it went, who was paid, how it moved day by day,
 * and how it compares with the month before and the usual level. Pure function of the ledger.
 */
data class MonthReport(
    val month: YearMonth,
    val incomePaise: Long,
    val spendPaise: Long,
    val savedPaise: Long,
    val paymentsCount: Int,
    val reviewCount: Int,
    val prevSpendPaise: Long?,
    val categories: List<CategoryLine>,
    val payees: List<PayeeLine>,
    /** Spend per day of the month, index 0 = the 1st. */
    val daily: List<Long>,
    val biggest: List<Txn>,
    val byChannel: List<Pair<Channel, Long>>,
    val needsPaise: Long,
    val wantsPaise: Long,
    val observations: List<String>,
    val daysCounted: Int,
) {
    data class CategoryLine(val categoryId: String, val paise: Long, val count: Int, val sharePct: Int, val usualPaise: Long?)
    data class PayeeLine(val name: String, val paise: Long, val count: Int, val categoryId: String)

    val netPaise: Long get() = incomePaise - spendPaise - savedPaise
    val savingRatePct: Int? get() = if (incomePaise > 0) ((savedPaise * 100.0) / incomePaise).roundToInt() else null
    val avgPerDayPaise: Long get() = if (daysCounted > 0) spendPaise / daysCounted else 0
    val changeVsPrevPct: Int?
        get() = prevSpendPaise?.takeIf { it > 0 }?.let { (((spendPaise - it) * 100.0) / it).roundToInt() }
    val isEmpty: Boolean get() = paymentsCount == 0

    companion object {
        fun build(state: LedgerState, month: YearMonth, now: Long): MonthReport {
            val txns = BudgetEngine.monthTxns(state, month)
            val summary = BudgetEngine.summary(state, month)
            val prevTxns = BudgetEngine.monthTxns(state, month.minusMonths(1))
            val prevSpend = if (prevTxns.isEmpty()) null else BudgetEngine.summary(state, month.minusMonths(1)).spendPaise

            // "Usual" = average of the three months before this one that have data.
            val usual = HashMap<String, Long>()
            var usualMonths = 0
            for (i in 1..3) {
                val m = month.minusMonths(i.toLong())
                if (BudgetEngine.monthTxns(state, m).isEmpty()) continue
                usualMonths++
                BudgetEngine.summary(state, m).byCategory.forEach { (k, v) -> usual[k] = (usual[k] ?: 0) + v }
            }
            val usualAvg = if (usualMonths > 0) usual.mapValues { it.value / usualMonths } else emptyMap()

            val goalKeys = GoalFinder.linkedKeys(state)
            val spendTxns = txns.filter { it.direction == Direction.DEBIT && Categories.isSpend(it.categoryId) && it.counterpartyKey !in goalKeys }
            val total = summary.spendPaise.coerceAtLeast(1)
            val categories = summary.byCategory.entries.sortedByDescending { it.value }.map { (cat, v) ->
                MonthReport.CategoryLine(cat, v, spendTxns.count { it.categoryId == cat }, ((v * 100.0) / total).roundToInt(), usualAvg[cat])
            }
            val payees = spendTxns.groupBy { it.counterpartyKey }.map { (_, list) ->
                MonthReport.PayeeLine(list.last().payee, list.sumOf { it.amountPaise }, list.size, list.last().categoryId)
            }.sortedByDescending { it.paise }.take(8)

            val days = month.lengthOfMonth()
            val daily = MutableList(days) { 0L }
            spendTxns.forEach { t -> daily[Time.date(t.occurredAt).dayOfMonth - 1] += t.amountPaise }

            // Days that count for the daily average: the whole month if it is over, else up to today.
            val current = Time.month(now)
            val daysCounted = when {
                month.isBefore(current) -> days
                month == current -> Time.date(now).dayOfMonth
                else -> 0
            }

            val byChannel = spendTxns.groupBy { it.channel }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
                .entries.sortedByDescending { it.value }.map { it.key to it.value }

            val report = MonthReport(
                month = month,
                incomePaise = summary.incomePaise,
                spendPaise = summary.spendPaise,
                savedPaise = summary.savedPaise,
                paymentsCount = txns.size,
                reviewCount = txns.count { it.status == TxnStatus.NEEDS_REVIEW },
                prevSpendPaise = prevSpend,
                categories = categories,
                payees = payees,
                daily = daily,
                biggest = spendTxns.sortedByDescending { it.amountPaise }.take(5),
                byChannel = byChannel,
                needsPaise = summary.needsPaise,
                wantsPaise = summary.wantsPaise,
                observations = emptyList(),
                daysCounted = daysCounted,
            )
            return report.copy(observations = observe(report, spendTxns, state))
        }

        private fun observe(r: MonthReport, spendTxns: List<Txn>, state: LedgerState): List<String> {
            val out = ArrayList<String>()
            if (r.isEmpty) return out
            r.changeVsPrevPct?.let { pct ->
                if (kotlin.math.abs(pct) >= 10) out += "You spent ${kotlin.math.abs(pct)}% ${if (pct > 0) "more" else "less"} than the month before (${Money.format(r.prevSpendPaise ?: 0)})."
            }
            r.categories.firstOrNull()?.let { top ->
                out += "${Categories.name(top.categoryId)} was the biggest expense: ${Money.format(top.paise)}, ${top.sharePct}% of spending."
            }
            r.categories.filter { c -> !Categories.get(c.categoryId).fixed && c.categoryId != "other" }.forEach { c ->
                val usual = c.usualPaise ?: return@forEach
                if (usual > 0 && c.paise - usual >= Money.rupees(1000)) {
                    val up = (((c.paise - usual) * 100.0) / usual).roundToInt()
                    if (up >= 25) out += "${Categories.name(c.categoryId)} was $up% above your usual ${Money.format(usual)}."
                }
            }
            val small = spendTxns.filter { it.amountPaise < Money.rupees(500) }
            if (small.size >= 15) {
                out += "${small.size} small payments under ₹500 added up to ${Money.format(small.sumOf { it.amountPaise })}."
            }
            if (r.daysCounted > 0) {
                val weekend = spendTxns.filter { Time.date(it.occurredAt).dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) && !Categories.get(it.categoryId).fixed }
                val weekday = spendTxns.filter { Time.date(it.occurredAt).dayOfWeek !in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) && !Categories.get(it.categoryId).fixed }
                val weekendDays = (1..r.daysCounted).count { d -> r.month.atDay(d).dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) }
                val weekdayDays = r.daysCounted - weekendDays
                if (weekendDays > 0 && weekdayDays > 0) {
                    val we = weekend.sumOf { it.amountPaise } / weekendDays
                    val wd = weekday.sumOf { it.amountPaise } / weekdayDays
                    if (wd > 0 && we >= wd * 3 / 2) out += "Weekend days cost ${Money.format(we)} on average, against ${Money.format(wd)} on weekdays."
                }
            }
            // Biggest day for flexible spending only: rent day is expected, not news.
            val flexDaily = MutableList(r.daily.size) { 0L }
            spendTxns.filter { !Categories.get(it.categoryId).fixed }.forEach { flexDaily[Time.date(it.occurredAt).dayOfMonth - 1] += it.amountPaise }
            val flexAvg = if (r.daysCounted > 0) flexDaily.sum() / r.daysCounted else 0
            flexDaily.withIndex().maxByOrNull { it.value }?.let { (i, v) ->
                if (v > 0 && flexAvg > 0 && v >= flexAvg * 3) {
                    val day = r.month.atDay(i + 1)
                    out += "Your biggest day was ${day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${i + 1} ${r.month.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}: ${Money.format(v)}."
                }
            }
            r.savingRatePct?.let { rate ->
                out += if (rate >= 20) "You saved $rate% of income. That meets the 20% guideline." else "You saved $rate% of income; a common target is 20%."
            }
            val flagged = state.alerts.count { a -> a.txnId != null && spendTxns.any { it.id == a.txnId } && a.status == com.arth.core.AlertStatus.OPEN }
            if (flagged > 0) out += "$flagged payment${if (flagged == 1) " is" else "s are"} flagged as suspicious and still open."
            if (r.reviewCount > 0) out += "${r.reviewCount} payment${if (r.reviewCount == 1) " still needs" else "s still need"} a category, so some totals may move."
            return out
        }
    }
}

/** Shares of income for the month's needs, wants and saving, as a quick 50/30/20 check. */
fun MonthReport.split(): Triple<Int, Int, Int>? {
    if (incomePaise <= 0) return null
    fun pct(v: Long) = ((v * 100.0) / incomePaise).roundToInt()
    return Triple(pct(needsPaise), pct(wantsPaise), pct(savedPaise))
}

/** Months that have any payments, newest first, for the month picker. */
fun monthsWithData(state: LedgerState): List<YearMonth> =
    state.txns.map { Time.month(it.occurredAt) }.distinct().sortedDescending()
