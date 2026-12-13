package com.arth.core.engine

import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.SalaryRule
import com.arth.core.Txn
import java.time.YearMonth

/**
 * Which month a salary pays for. Many employers pay at the end of the month (and a day or two earlier or later
 * around holidays): a salary on 28 Nov or 1 Dec both fund December. Others pay mid-month, which funds the same month.
 */
object PayCycle {
    /** Salaries from this day of the month on count for the next month when the person is paid at month end. */
    const val MONTH_END_FROM_DAY = 20

    data class Pattern(
        /** What Arth works out from past salaries (AUTO resolves to one of the other two). */
        val detected: SalaryRule,
        /** Typical day the salary arrives, e.g. 30, or 1 when it usually lands on the 1st. */
        val typicalDay: Int?,
        val samples: Int,
        val lastSalaryPaise: Long?,
    )

    fun salaries(state: LedgerState): List<Txn> =
        state.txns.filter { it.direction == Direction.CREDIT && it.categoryId == "salary" }.sortedBy { it.occurredAt }

    fun pattern(state: LedgerState): Pattern {
        val sal = salaries(state)
        if (sal.isEmpty()) return Pattern(SalaryRule.SAME_MONTH, null, 0, null)
        val days = sal.map { Time.date(it.occurredAt).dayOfMonth }
        // Paid around the turn of the month: late in the month, or on the first few days.
        val nearTurn = days.count { it >= MONTH_END_FROM_DAY || it <= 5 }
        val late = days.count { it >= MONTH_END_FROM_DAY }
        val monthEnd = late > 0 && nearTurn * 2 > days.size
        val typical = if (monthEnd) {
            // Day 1–5 shown as just after month end; use the late days when there are any.
            days.filter { it >= MONTH_END_FROM_DAY }.sorted().let { it[it.size / 2] }
        } else days.sorted()[days.size / 2]
        return Pattern(if (monthEnd) SalaryRule.NEXT_MONTH else SalaryRule.SAME_MONTH, typical, sal.size, sal.last().amountPaise)
    }

    /** The rule in force: the person's choice, else the detected one. */
    fun rule(state: LedgerState): SalaryRule =
        if (state.settings.salaryRule != SalaryRule.AUTO) state.settings.salaryRule else pattern(state).detected

    /** Month this income counts for. Only salary moves; other money counts in the month it arrives. */
    fun incomeMonth(t: Txn, rule: SalaryRule): YearMonth {
        val m = Time.month(t.occurredAt)
        if (t.categoryId != "salary" || rule != SalaryRule.NEXT_MONTH) return m
        return if (Time.date(t.occurredAt).dayOfMonth >= MONTH_END_FROM_DAY) m.plusMonths(1) else m
    }

    /** Short note for a salary that counts for another month than its date, else null. */
    fun note(state: LedgerState, t: Txn): String? {
        val counts = incomeMonth(t, rule(state))
        if (counts == Time.month(t.occurredAt)) return null
        return "Counts as ${Time.monthLabel(counts)} income: salary paid at the end of the month funds the next one."
    }
}
