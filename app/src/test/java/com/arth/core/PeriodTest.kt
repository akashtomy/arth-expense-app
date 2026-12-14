package com.arth.core

import com.arth.core.engine.LedgerOps
import com.arth.core.engine.PeriodBudget
import com.arth.core.engine.Periods
import com.arth.core.engine.Time
import com.arth.core.io.LedgerCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PeriodTest {
    init { Categories.register(emptyList()); Subcategories.register(emptyList()) }

    @Test fun financialQuartersAndYears() {
        val d = LocalDate.of(2026, 12, 14)
        val q = Periods.containing(BudgetPeriod.QUARTER, d, 4)
        assertEquals(LocalDate.of(2026, 10, 1), q.start)
        assertEquals("Oct–Dec 2026", q.label)
        assertEquals("Q3 FY 2026-27", q.shortName)
        val y = Periods.containing(BudgetPeriod.YEAR, LocalDate.of(2027, 2, 1), 4)
        assertEquals(LocalDate.of(2026, 4, 1), y.start)
        assertEquals("Apr 2026 – Mar 2027", y.label)
        val q4 = Periods.containing(BudgetPeriod.QUARTER, LocalDate.of(2027, 2, 10), 4)
        assertEquals("Q4 FY 2026-27", q4.shortName)
        assertEquals(LocalDate.of(2027, 1, 1), q4.start)
        // Calendar year.
        assertEquals("Q4 2026", Periods.containing(BudgetPeriod.QUARTER, d, 1).shortName)
        assertEquals(LocalDate.of(2027, 1, 1), Periods.shift(q, 1).start)
        assertEquals(LocalDate.of(2026, 7, 1), Periods.shift(q, -1).start)
    }

    @Test fun monthlyBudgetsScaleAndYearlyOnesStandApart() {
        fun spend(s: LedgerState, cat: String, rs: Long, day: LocalDate) = s.copy(txns = s.txns + Txn(
            id = "t" + s.txns.size, accountId = null, amountPaise = rs * 100, direction = Direction.DEBIT, channel = Channel.UPI,
            occurredAt = Time.at(day, 12, 0), payee = "P", vpa = null, reference = null, categoryId = cat,
            status = TxnStatus.CONFIRMED, sources = setOf(Source.MANUAL), confidence = 1.0))
        var s = LedgerState()
        s = LedgerOps.setBudget(s, "groceries", 8_500_00)
        s = LedgerOps.setBudget(s, "insurance", 40_000_00, BudgetPeriod.YEAR)
        s = spend(s, "groceries", 4_500, LocalDate.of(2026, 12, 5))
        s = spend(s, "groceries", 3_000, LocalDate.of(2026, 11, 5))
        s = spend(s, "insurance", 12_000, LocalDate.of(2026, 6, 1))
        val month = PeriodBudget.view(s, Periods.containing(BudgetPeriod.MONTH, LocalDate.of(2026, 12, 14), 4))
        assertEquals(4_500_00L, month.lines.single().spentPaise)
        assertEquals(12_000_00L, month.longer.single().spentPaise)
        val quarter = PeriodBudget.view(s, Periods.containing(BudgetPeriod.QUARTER, LocalDate.of(2026, 12, 14), 4))
        assertEquals(25_500_00L, quarter.lines.single().plannedPaise)
        assertEquals(7_500_00L, quarter.lines.single().spentPaise)
        val year = PeriodBudget.view(s, Periods.containing(BudgetPeriod.YEAR, LocalDate.of(2026, 12, 14), 4))
        assertEquals(2, year.lines.size)
        assertEquals(102_000_00L + 40_000_00L, year.plannedPaise)
        assertTrue(year.longer.isEmpty())
        // Saved and read back; monthly suggestions leave the yearly one alone; editing keeps its period.
        val back = LedgerCodec.decode(LedgerCodec.encode(s))
        assertEquals(BudgetPeriod.YEAR, back.budgets.first { it.categoryId == "insurance" }.period)
        assertEquals(BudgetPeriod.YEAR, LedgerOps.setBudget(back, "insurance", 45_000_00).budgets.first { it.categoryId == "insurance" }.period)
    }
}
