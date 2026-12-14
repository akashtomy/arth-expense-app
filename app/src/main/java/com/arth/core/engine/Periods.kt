package com.arth.core.engine

import com.arth.core.Budget
import com.arth.core.BudgetPeriod
import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Direction
import com.arth.core.LedgerState
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** A month, a quarter or a year of the budget. Quarters and years start at the person's year start (April by default). */
data class Span(val period: BudgetPeriod, val start: LocalDate, val endExclusive: LocalDate, val yearStartMonth: Int) {
    val fromMs: Long get() = Time.at(start, 0, 0)
    val toMs: Long get() = Time.at(endExclusive, 0, 0)
    val months: Int get() = when (period) { BudgetPeriod.MONTH -> 1; BudgetPeriod.QUARTER -> 3; BudgetPeriod.YEAR -> 12 }

    /** "Dec 2026", "Oct–Dec 2026", "Apr 2026 – Mar 2027". */
    val label: String get() {
        val last = endExclusive.minusDays(1)
        fun m(d: LocalDate) = d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
        return when (period) {
            BudgetPeriod.MONTH -> "${m(start)} ${start.year}"
            else -> if (start.year == last.year) "${m(start)}–${m(last)} ${start.year}" else "${m(start)} ${start.year} – ${m(last)} ${last.year}"
        }
    }

    /** "Q3 FY 2026-27", "FY 2026-27", or "Q4 2026" / "2026" for a January year. */
    val shortName: String get() {
        val fyStart = Periods.yearStartOf(start, yearStartMonth)
        val year = if (yearStartMonth == 1) "${fyStart.year}" else "FY ${fyStart.year}-${(fyStart.year + 1) % 100}"
        return when (period) {
            BudgetPeriod.MONTH -> label
            BudgetPeriod.QUARTER -> "Q${(monthsBetween(fyStart, start) / 3) + 1} $year"
            BudgetPeriod.YEAR -> year
        }
    }

    fun contains(ms: Long) = ms in fromMs until toMs
    fun daysLeft(today: LocalDate): Int = if (today < start) java.time.temporal.ChronoUnit.DAYS.between(start, endExclusive).toInt()
        else java.time.temporal.ChronoUnit.DAYS.between(today, endExclusive).toInt().coerceAtLeast(0)
    fun totalDays(): Int = java.time.temporal.ChronoUnit.DAYS.between(start, endExclusive).toInt()

    private fun monthsBetween(a: LocalDate, b: LocalDate) = (b.year - a.year) * 12 + (b.monthValue - a.monthValue)
}

object Periods {
    fun yearStartOf(d: LocalDate, yearStartMonth: Int): LocalDate {
        val y = if (d.monthValue >= yearStartMonth) d.year else d.year - 1
        return LocalDate.of(y, yearStartMonth, 1)
    }

    fun containing(period: BudgetPeriod, d: LocalDate, yearStartMonth: Int): Span {
        val ys = yearStartOf(d, yearStartMonth)
        return when (period) {
            BudgetPeriod.MONTH -> d.withDayOfMonth(1).let { Span(period, it, it.plusMonths(1), yearStartMonth) }
            BudgetPeriod.QUARTER -> {
                val offset = ((d.year - ys.year) * 12 + d.monthValue - ys.monthValue) / 3 * 3
                ys.plusMonths(offset.toLong()).let { Span(period, it, it.plusMonths(3), yearStartMonth) }
            }
            BudgetPeriod.YEAR -> Span(period, ys, ys.plusYears(1), yearStartMonth)
        }
    }

    fun shift(s: Span, by: Int): Span = containing(s.period, s.start.plusMonths(s.months.toLong() * by), s.yearStartMonth)

    /** How many of [budget]'s periods fit in [view]: a monthly budget counts 3 times in a quarter; null when it does not fit. */
    fun factor(budget: BudgetPeriod, view: BudgetPeriod): Int? {
        val months = mapOf(BudgetPeriod.MONTH to 1, BudgetPeriod.QUARTER to 3, BudgetPeriod.YEAR to 12)
        val b = months.getValue(budget); val v = months.getValue(view)
        return if (b <= v) v / b else null
    }
}

/** Budgets seen over a month, a quarter or a year. */
object PeriodBudget {
    data class Line(
        val categoryId: String,
        /** The budget as set, for its own period. */
        val budget: Budget,
        /** The budget for [span]: a monthly ₹8,500 is ₹25,500 in a quarter. */
        val plannedPaise: Long,
        val spentPaise: Long,
        val span: Span,
        /** How many budget periods make up [plannedPaise] (1 when not scaled). */
        val times: Int,
    ) {
        val fraction: Double get() = if (plannedPaise <= 0) 0.0 else spentPaise.toDouble() / plannedPaise
        val leftPaise: Long get() = plannedPaise - spentPaise
    }

    data class View(
        val span: Span,
        /** Budgets that fit in the span, scaled to it. */
        val lines: List<Line>,
        /** Quarterly and yearly budgets when looking at a shorter span, each over its own current quarter or year. */
        val longer: List<Line>,
    ) {
        val plannedPaise: Long get() = lines.sumOf { it.plannedPaise }
        val spentPaise: Long get() = lines.sumOf { it.spentPaise }
    }

    /** Spend per category in a time range: the same rules as the month summary, plus saving categories for saving envelopes. */
    fun spent(state: LedgerState, from: Long, to: Long): Map<String, Long> {
        val goalKeys = GoalFinder.linkedKeys(state)
        return state.txns.filter {
            it.occurredAt in from until to && it.direction == Direction.DEBIT &&
                ((Categories.isSpend(it.categoryId) && it.counterpartyKey !in goalKeys) || Categories.get(it.categoryId).group == CategoryGroup.SAVING)
        }.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
    }

    fun view(state: LedgerState, span: Span): View {
        val inSpan = spent(state, span.fromMs, span.toMs)
        val order = compareBy<Line>({ Categories.get(it.categoryId).fixed }, { -it.plannedPaise })
        val lines = state.budgets.mapNotNull { b ->
            val f = Periods.factor(b.period, span.period) ?: return@mapNotNull null
            Line(b.categoryId, b, b.plannedPaise * f, inSpan[b.categoryId] ?: 0, span, f)
        }.sortedWith(order)
        val longer = state.budgets.filter { Periods.factor(it.period, span.period) == null }.map { b ->
            val own = Periods.containing(b.period, span.start, span.yearStartMonth)
            Line(b.categoryId, b, b.plannedPaise, spent(state, own.fromMs, own.toMs)[b.categoryId] ?: 0, own, 1)
        }.sortedWith(order)
        return View(span, lines, longer)
    }
}
