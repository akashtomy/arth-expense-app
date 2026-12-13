package com.arth.core

import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.GoalFinder
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.PayCycle
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

private fun at(y: Int, m: Int, d: Int, h: Int = 10) = Time.at(LocalDate.of(y, m, d), h, 0)

class CycleTest {
    private fun salary(s: LedgerState, y: Int, m: Int, d: Int) =
        Pipeline.ingest(s, RawEvent(Source.SMS, "VM-HDFCBK-S", "Your A/c XX4521 is credited with Rs.1,12,000.00 on $d-$m-$y by NEFT SALARY ACME TECHNOLOGIES PVT LTD. Avl Bal Rs.1,50,000.00", at(y, m, d))).state

    @Test fun monthEndSalaryCountsForTheNextMonthEvenWhenShiftedByHolidays() {
        var s = LedgerState()
        s = salary(s, 2026, 9, 30)   // for October
        s = salary(s, 2026, 10, 29)  // paid early (holiday): for November
        s = salary(s, 2026, 12, 1)   // paid late: for December
        val p = PayCycle.pattern(s)
        assertEquals(SalaryRule.NEXT_MONTH, p.detected)
        assertEquals(11200000L, BudgetEngine.summary(s, YearMonth.of(2026, 10)).incomePaise)
        assertEquals(11200000L, BudgetEngine.summary(s, YearMonth.of(2026, 11)).incomePaise)
        assertEquals(11200000L, BudgetEngine.summary(s, YearMonth.of(2026, 12)).incomePaise)
        assertEquals(0L, BudgetEngine.summary(s, YearMonth.of(2026, 9)).incomePaise)
        val early = s.txns.first { Time.date(it.occurredAt).dayOfMonth == 29 }
        assertTrue(PayCycle.note(s, early)!!.startsWith("Counts as November 2026 income"))
        assertNull(PayCycle.note(s, s.txns.first { Time.date(it.occurredAt).dayOfMonth == 1 }))
    }

    @Test fun midMonthSalaryStaysInItsMonthAndThePersonCanOverride() {
        var s = LedgerState()
        s = salary(s, 2026, 10, 7)
        s = salary(s, 2026, 11, 7)
        assertEquals(SalaryRule.SAME_MONTH, PayCycle.pattern(s).detected)
        assertEquals(11200000L, BudgetEngine.summary(s, YearMonth.of(2026, 11)).incomePaise)
        // A one-off late salary with the rule set to same month stays in its own month.
        s = salary(s, 2026, 11, 28)
        s = LedgerOps.setSalaryRule(s, SalaryRule.SAME_MONTH)
        assertEquals(22400000L, BudgetEngine.summary(s, YearMonth.of(2026, 11)).incomePaise)
        s = LedgerOps.setSalaryRule(s, SalaryRule.NEXT_MONTH)
        assertEquals(11200000L, BudgetEngine.summary(s, YearMonth.of(2026, 11)).incomePaise)
        assertEquals(11200000L, BudgetEngine.summary(s, YearMonth.of(2026, 12)).incomePaise)
    }

    @Test fun realHdfcSalaryMessage() {
        // The user's own salary SMS (13 Dec 2026). Nothing here is specific to this employer or bank.
        val text = "Update! INR 1,92,587.00 deposited in HDFC Bank A/c XX9972 on 30-OCT-26 for A2AINT01 - ARCONE.AI PRIVATE LIMITED - Salary - Oct-26 Salary.Avl bal INR 5,30,229.71. Cheque deposits in A/C are subject to clearing.."
        val r = Pipeline.ingest(LedgerState(), RawEvent(Source.SMS, "VM-HDFCBK-S", text, at(2026, 10, 30)))
        val t = (r.outcome as Pipeline.Outcome.Added).txn
        assertEquals(19258700L, t.amountPaise)
        assertEquals("salary", t.categoryId)
        assertEquals("Arcone.ai Private Limited", t.payee)
        assertEquals(TxnStatus.CONFIRMED, t.status)
        assertEquals(53022971L, r.state.accounts.single().lastBalancePaise)
        // Paid on 30 Oct: counts for November.
        assertEquals(19258700L, BudgetEngine.summary(r.state, YearMonth.of(2026, 11)).incomePaise)
        // Same shape from another bank and employer.
        val other = "Rs.85,000.00 credited to a/c XX1234 on 31-12-26 by NEFT-N36512345 GLOBEX TECHNOLOGIES PVT LTD SALARY DEC. Avl Bal Rs.1,02,000.00"
        val t2 = (Pipeline.ingest(LedgerState(), RawEvent(Source.SMS, "AX-ICICIB-S", other, at(2026, 12, 31))).outcome as Pipeline.Outcome.Added).txn
        assertEquals("salary", t2.categoryId)
        assertTrue(t2.payee.startsWith("Globex Technologies"))
    }

    private fun sms(s: LedgerState, text: String, time: Long) = Pipeline.ingest(s, RawEvent(Source.SMS, "VM-HDFCBK-S", text, time)).state

    @Test fun regularSipOwnTransferAndJointAccountBecomeGoalCandidates() {
        var s = LedgerState()
        for (m in 9..12) {
            s = sms(s, "Rs.10000.00 debited from A/c XX4521 on 05-$m-26 towards ACH D- INDIAN CLEARING CORP-GROWW SIP. Avl Bal Rs.90,000", at(2026, m, 5))
            s = sms(s, "Rs.20000.00 sent from A/c XX4521 to PRIYA JOINT AC via IMPS on 03-$m-26 Ref 6345120000$m. Avl Bal Rs.70,000", at(2026, m, 3))
            s = sms(s, "Rs.250.00 debited from A/c XX4521 to SWIGGY on 06-$m-26 UPI Ref 6345121111$m", at(2026, m, 6))
        }
        val c = GoalFinder.candidates(s, at(2026, 12, 13))
        val sip = c.single { it.kind == GoalFinder.Kind.SIP }
        assertEquals(1000000L, sip.monthlyPaise)
        assertEquals(4000000L, sip.contributedPaise)
        val joint = c.single { it.kind == GoalFinder.Kind.TRANSFER }
        assertEquals(2000000L, joint.monthlyPaise)
        assertTrue(c.none { it.monthlyPaise == 25000L })

        // Make the SIP a goal: past payments count, and the payments now count as saving.
        s = LedgerOps.goalFromPayments(s, sip, "Retirement SIP", 50_000_00L * 10)
        val g = s.goals.single()
        val p = GoalFinder.progress(s, g, at(2026, 12, 13))
        assertEquals(4000000L, p.totalPaise)
        assertEquals(4, p.payments)
        assertEquals(46, p.monthsToTarget)
        assertEquals(1000000L, BudgetEngine.summary(s, YearMonth.of(2026, 12)).savedPaise)
        assertTrue(GoalFinder.candidates(s, at(2026, 12, 13)).none { it.key == sip.key })

        // "Not a goal" hides the joint-account suggestion; linking it moves it out of spending.
        val before = BudgetEngine.summary(s, YearMonth.of(2026, 12)).spendPaise
        val linked = LedgerOps.goalFromPayments(s, joint, "Joint account", 0)
        assertEquals(before - 2000000L, BudgetEngine.summary(linked, YearMonth.of(2026, 12)).spendPaise)
        s = LedgerOps.dismissGoalCandidate(s, joint.key)
        assertTrue(GoalFinder.candidates(s, at(2026, 12, 13)).isEmpty())
    }

    @Test fun goalsHavePurposesAndSeveralPaymentsCanFundOne() {
        var s = LedgerState()
        for (m in 9..12) {
            s = sms(s, "Rs.5000.00 debited from A/c XX4521 on 05-$m-26 towards ACH D- ICCL-ZERODHA COIN SIP. Avl Bal Rs.90,000", at(2026, m, 5))
            s = sms(s, "Rs.4000.00 debited from A/c XX4521 on 10-$m-26 towards ACH D- NPS TRUST PENSION. Avl Bal Rs.80,000", at(2026, m, 10))
        }
        val c = GoalFinder.candidates(s, at(2026, 12, 13))
        assertEquals(2, c.size)
        val nps = c.single { it.monthlyPaise == 400000L }
        assertEquals("retirement", GoalFinder.guessPurpose(s, nps))
        // Plan "Retirement" first, then link both payments to it.
        s = LedgerOps.createGoal(s, "retirement", "", 1_00_00_000_00L, 0, 0, at(2026, 12, 13))
        val id = s.goals.single().id
        assertEquals("Retirement", s.goals.single().name)
        c.forEach { s = LedgerOps.linkToGoal(s, id, it) }
        val p = GoalFinder.progress(s, s.goals.single(), at(2026, 12, 13))
        assertEquals(3600000L, p.totalPaise)
        assertEquals(900000L, s.goals.single().monthlyPaise)
        assertEquals(2, p.funding.size)
        assertEquals(2000000L, p.funding.first().paise)
        assertTrue(GoalFinder.candidates(s, at(2026, 12, 13)).isEmpty())
        // Survives save and load.
        val back = com.arth.core.io.LedgerCodec.decode(com.arth.core.io.LedgerCodec.encode(s))
        assertEquals(s.goals, back.goals)
        s = LedgerOps.unlinkFromGoal(s, id, nps.key)
        assertEquals(2000000L, GoalFinder.progress(s, s.goals.single(), at(2026, 12, 13)).totalPaise)
    }
}
