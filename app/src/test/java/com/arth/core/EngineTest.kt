package com.arth.core

import com.arth.core.engine.AdvisorEngine
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.io.Exports
import com.arth.core.io.Json
import com.arth.core.io.LedgerCodec
import com.arth.core.io.SampleData
import com.arth.core.io.StatementCsv
import com.arth.core.tax.TaxCalculator
import com.arth.core.tax.TaxRulesCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

private val NOW = Time.at(LocalDate.of(2026, 11, 29), 13, 0)
private fun at(day: Int, h: Int, m: Int = 0) = Time.at(LocalDate.of(2026, 11, day), h, m)
private fun sms(sender: String, text: String, t: Long) = RawEvent(Source.SMS, sender, text, t)

class PipelineTest {
    @Test fun addsAndCategorisesKnownMerchant() {
        val r = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.486.00 From HDFC Bank A/C *4521 To SWIGGY On 28/11/26 Ref 433812345601", at(28, 20)))
        val added = r.outcome as Pipeline.Outcome.Added
        assertEquals("dining", added.txn.categoryId)
        assertEquals(TxnStatus.CONFIRMED, added.txn.status)
        assertEquals(1, r.state.accounts.size)
        assertEquals("4521", r.state.accounts[0].last4)
    }

    @Test fun mergesSmsAndUpiAppNotificationForSamePayment() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.486.00 From HDFC Bank A/C *4521 To SWIGGY On 28/11/26 Ref 433812345601", at(28, 20))).state
        val r = Pipeline.ingest(s, RawEvent(Source.NOTIFICATION, "₹486 paid to Swiggy", "", at(28, 20, 1), "com.google.android.apps.nbu.paisa.user"))
        assertTrue(r.outcome is Pipeline.Outcome.Merged)
        s = r.state
        assertEquals(1, s.txns.size)
        assertEquals(setOf(Source.SMS, Source.NOTIFICATION), s.txns[0].sources)
    }

    @Test fun twoIdenticalSmsWithDifferentRefsAreTwoPayments() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.20.00 From HDFC Bank A/C *4521 To TEA STALL On 28/11/26 Ref 433812345601", at(28, 10))).state
        s = Pipeline.ingest(s, sms("VM-HDFCBK-S", "Sent Rs.20.00 From HDFC Bank A/C *4521 To TEA STALL On 28/11/26 Ref 433812345602", at(28, 10, 2))).state
        assertEquals(2, s.txns.size)
    }

    @Test fun sameReferenceIsDeduplicated() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.20.00 From HDFC Bank A/C *4521 To TEA STALL On 28/11/26 Ref 433812345601", at(28, 10))).state
        s = Pipeline.ingest(s, sms("VM-HDFCBK-S", "Sent Rs.20.00 From HDFC Bank A/C *4521 To TEA STALL On 28/11/26 Ref 433812345601", at(28, 10))).state
        assertEquals(1, s.txns.size)
    }

    @Test fun unknownPersonGoesToReviewAndRuleIsLearned() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.2,400.00 From HDFC Bank A/C *4521 To ramesh.k@okaxis On 28/11/26 Ref 433812345601", at(28, 19))).state
        val t = s.txns.single()
        assertEquals(TxnStatus.NEEDS_REVIEW, t.status)
        s = LedgerOps.confirm(s, t.id, "household", always = true)
        val r = Pipeline.ingest(s, sms("VM-HDFCBK-S", "Sent Rs.2,400.00 From HDFC Bank A/C *4521 To ramesh.k@okaxis On 28/12/26 Ref 433812345699", at(29, 19)))
        val added = (r.outcome as Pipeline.Outcome.Added).txn
        assertEquals("household", added.categoryId)
        assertEquals(TxnStatus.CONFIRMED, added.status)
    }

    @Test fun otpIsNeverStored() {
        val r = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "482913 is your OTP to log in. Do not share.", at(28, 9)))
        assertTrue(r.outcome is Pipeline.Outcome.Ignored)
        assertTrue(r.state.txns.isEmpty())
    }

    @Test fun notificationFromAppOffAllowListIsIgnored() {
        val r = Pipeline.ingest(LedgerState(), RawEvent(Source.NOTIFICATION, "Mom", "Paid ₹500 to the vegetable vendor", at(28, 9), "com.whatsapp"))
        assertTrue(r.outcome is Pipeline.Outcome.Ignored)
    }

    @Test fun scamSequenceRaisesHighAlert() {
        val s0 = SampleData.build(Time.at(LocalDate.of(2026, 11, 28), 23, 0))
        val withSms = Pipeline.ingest(s0, sms("+919876543210", "Dear customer your HDFC Bank account will be blocked today. Update KYC immediately at http://hdfc-kyc.xyz/verify", at(29, 1, 8)))
        assertTrue(withSms.outcome is Pipeline.Outcome.AlertOnly)
        val r = Pipeline.ingest(withSms.state, sms("VM-HDFCBK-S", "Sent Rs.48,000.00 From HDFC Bank A/C *4521 To refund.helpdesk9@ybl On 29/11/26 Ref 433899999999", at(29, 1, 12)))
        val alert = (r.outcome as Pipeline.Outcome.Added).alert
        assertNotNull(alert)
        assertEquals(Severity.HIGH, alert!!.severity)
        assertTrue(alert.reasons.any { it.contains("First payment") })
        assertTrue(alert.reasons.any { it.contains("suspicious message") })
    }

    @Test fun collectRequestRaisesAlertWithoutTransaction() {
        val r = Pipeline.ingest(LedgerState(), sms("JD-PAYTMB-S", "Rahul has requested money Rs 4,999 from you. Enter your UPI PIN to receive cashback.", at(28, 15)))
        val o = r.outcome as Pipeline.Outcome.AlertOnly
        assertEquals(AlertKind.COLLECT_REQUEST, o.alert.kind)
        assertTrue(r.state.txns.isEmpty())
    }

    @Test fun rawTextExpires() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.486.00 From HDFC Bank A/C *4521 To SWIGGY On 28/11/26 Ref 433812345601", at(1, 20))).state
        assertNotNull(s.txns[0].rawText)
        s = LedgerOps.purgeExpiredRawText(s, at(9, 0))
        assertNull(s.txns[0].rawText)
    }
}

class TaxTest {
    private val rules = TaxRulesCatalog.TY2026_27

    @Test fun designSampleNumbers() {
        val p = TaxProfile(
            grossSalaryPaise = Money.rupees(16_00_000), basicSalaryPaise = Money.rupees(6_40_000),
            hraReceivedPaise = Money.rupees(2_56_000), epfPaise = Money.rupees(76_800), other80CPaise = Money.rupees(84_000),
            sec80DPaise = Money.rupees(25_000),
        )
        val c = TaxCalculator.compute(p, rules, Money.rupees(3_00_000), 0, 0, 0)
        assertEquals(Money.rupees(2_36_000), c.hraExemptPaise)
        assertEquals(Money.rupees(15_25_000), c.newRegime.taxablePaise)
        assertEquals(Money.rupees(1_13_100), c.newRegime.totalTaxPaise)
        assertEquals(Money.rupees(11_39_000), c.oldRegime.taxablePaise)
        assertEquals(Money.rupees(1_60_368), c.oldRegime.totalTaxPaise)
        assertEquals("New", c.recommended.regime)
        assertEquals(Money.rupees(47_268), c.savingPaise)
        assertEquals(Money.rupees(1_57_750), c.oldBreakEvenExtraPaise)
    }

    @Test fun twelveLakhTaxableIsTaxFreeUnderNewRegime() {
        val p = TaxProfile(grossSalaryPaise = Money.rupees(12_75_000))
        assertEquals(0L, TaxCalculator.compute(p, rules, 0, 0, 0, 0).newRegime.totalTaxPaise)
    }

    @Test fun marginalReliefJustAboveTwelveLakh() {
        // Taxable 12,10,000: slab tax 61,500, capped at the 10,000 above 12 lakh, plus 4% cess.
        val p = TaxProfile(grossSalaryPaise = Money.rupees(12_85_000))
        val r = TaxCalculator.compute(p, rules, 0, 0, 0, 0).newRegime
        assertEquals(Money.rupees(12_10_000), r.taxablePaise)
        assertEquals(Money.rupees(10_400), r.totalTaxPaise)
    }

    @Test fun oldRegimeRebateUpToFiveLakh() {
        val p = TaxProfile(grossSalaryPaise = Money.rupees(5_50_000))
        assertEquals(0L, TaxCalculator.compute(p, rules, 0, 0, 0, 0).oldRegime.totalTaxPaise)
    }

    @Test fun eightyCIsCapped() {
        val p = TaxProfile(grossSalaryPaise = Money.rupees(20_00_000), epfPaise = Money.rupees(1_00_000), other80CPaise = Money.rupees(1_00_000))
        val c = TaxCalculator.compute(p, rules, 0, 0, 0, 0)
        assertEquals(Money.rupees(1_50_000), c.oldRegime.deductions.first { it.label.startsWith("80C") }.paise)
    }
}

class BudgetTest {
    @Test fun safeToSpendIsRemainingFlexibleOverDaysLeft() {
        var s = LedgerState(budgets = listOf(Budget("dining", Money.rupees(8_000)), Budget("rent", Money.rupees(25_000))))
        s = Pipeline.ingest(s, sms("VM-HDFCBK-S", "Sent Rs.2,000.00 From HDFC Bank A/C *4521 To SWIGGY On 10/11/26 Ref 433812345601", at(10, 20))).state
        s = Pipeline.ingest(s, sms("VM-HDFCBK-S", "Sent Rs.25,000.00 From HDFC Bank A/C *4521 To rent.sharma@oksbi On 05/11/26 Ref 433812345602", at(5, 9))).state
        val safe = BudgetEngine.safeToSpend(s, NOW)
        assertEquals(2, safe.daysLeft)
        assertEquals(Money.rupees(3_000), safe.todayPaise)
    }

    @Test fun sampleDataProducesBudgetsRecurringAndInsights() {
        val s = SampleData.build(NOW)
        assertTrue(s.txns.size > 150)
        assertTrue(s.budgets.isNotEmpty())
        val rec = BudgetEngine.recurring(s, NOW).map { it.categoryId }
        assertTrue("rent" in rec)
        assertTrue("subscriptions" in rec)
        val insights = AdvisorEngine.insights(s, NOW)
        assertTrue(insights.any { it.id == "emergency" })
        assertTrue(s.alerts.any { it.severity == Severity.HIGH && it.kind == AlertKind.SUSPICIOUS_PAYMENT })
        val nov = BudgetEngine.summary(s, Time.month(NOW))
        assertEquals(Money.rupees(1_12_000), nov.incomePaise)
    }

    @Test fun sampleTaxComparisonMatchesDesign() {
        val c = TaxCalculator.compare(SampleData.build(NOW), NOW)
        assertEquals(Money.rupees(1_13_100), c.newRegime.totalTaxPaise)
        assertEquals(Money.rupees(1_60_368), c.oldRegime.totalTaxPaise)
    }
}

class CodecTest {
    @Test fun jsonRoundTripWithEscapes() {
        val v = mapOf("a" to "x\"y\\z\n₹", "n" to 12L, "d" to 1.5, "l" to listOf(true, null, "q"))
        assertEquals(v, Json.decode(Json.encode(v)))
    }

    @Test fun ledgerRoundTrip() {
        val s = SampleData.build(NOW)
        val back = LedgerCodec.decode(LedgerCodec.encode(s))
        assertEquals(s, back)
    }

    @Test fun csvExportHasRowPerTxn() {
        val s = SampleData.build(NOW)
        assertEquals(s.txns.size + 1, Exports.ledgerCsv(s).trim().lines().size)
    }
}

class StatementCsvTest {
    private val csv = """
        HDFC BANK Ltd. Statement of account
        Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
        28/11/26,UPI-SWIGGY-swiggy@icici-433812345601,433812345601,28/11/26,486.00,,10000.00
        01/11/26,"NEFT-ACME TECH PVT LTD-SALARY NOV",N123456789,01/11/26,,"1,12,000.00",1,22,000.00
        ,,,,,,
    """.trimIndent()

    @Test fun parsesHdfcStyleStatement() {
        val r = StatementCsv.parse(csv)
        assertNull(r.error)
        assertEquals(2, r.rows.size)
        assertEquals(486_00L, r.rows[0].amountPaise)
        assertEquals(Direction.CREDIT, r.rows[1].direction)
        assertEquals(1_12_000_00L, r.rows[1].amountPaise)
    }

    @Test fun statementRowMergesWithSmsOfSamePayment() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.486.00 From HDFC Bank A/C *4521 To SWIGGY On 28/11/26 Ref 433812345601", at(28, 20))).state
        val rows = StatementCsv.parse(csv).rows
        rows.forEach { s = Pipeline.ingest(s, StatementCsv.toEvent(it, "HDFC Bank", "4521")).state }
        assertEquals(2, s.txns.size)
        assertEquals("salary", s.txns.first { it.direction == Direction.CREDIT }.categoryId)
    }
}

class BackupTest {
    @Test fun roundTripAndWrongPassphrase() {
        val data = com.arth.core.io.BackupCrypto.encrypt("ledger ₹ data", "correct horse".toCharArray())
        assertEquals("ledger ₹ data", com.arth.core.io.BackupCrypto.decrypt(data, "correct horse".toCharArray()))
        var failed = false
        try { com.arth.core.io.BackupCrypto.decrypt(data, "wrong".toCharArray()) } catch (e: com.arth.core.io.BackupCrypto.WrongPassphrase) { failed = true }
        assertTrue(failed)
    }

    @Test fun sameScamMessageFromSmsAndNotificationGivesOneAlert() {
        val text = "Your SBI account is blocked. Update KYC at http://sbi-kyc.xyz/u now"
        var s = Pipeline.ingest(LedgerState(), sms("+919000000000", text, at(20, 10))).state
        s = Pipeline.ingest(s, RawEvent(Source.NOTIFICATION, "+919000000000", text, at(20, 10, 1), "com.google.android.apps.messaging")).state
        assertEquals(1, s.alerts.size)
    }
}

class TaxSummaryTest {
    @Test fun summaryIsValidJsonWithBothRegimes() {
        val s = SampleData.build(NOW)
        val c = TaxCalculator.compare(s, NOW)
        @Suppress("UNCHECKED_CAST")
        val m = Json.decode(com.arth.core.io.TaxSummary.json(c, s.taxProfile)) as Map<String, Any?>
        assertEquals("New", m["recommended_regime"])
        assertEquals(47268L, m["saving_inr"])
        assertEquals(113100L, (m["new_regime"] as Map<String, Any?>)["total_tax_inr"])
    }
}

class MonthReportTest {
    @Test fun rescanningSameMessagesAddsNothing() {
        val events = listOf(
            sms("AD-ICICIT-S", "INR 649.00 spent on ICICI Bank Card XX9087 on 15-Nov-26 at NETFLIX. Avl Lmt: INR 1,20,000.00.", at(15, 7)),
            sms("VM-HDFCBK-S", "Sent Rs.486.00 From HDFC Bank A/C *4521 To SWIGGY On 28/11/26 Ref 433812345601", at(28, 20)),
        )
        var s = LedgerState()
        events.forEach { s = Pipeline.ingest(s, it).state }
        val first = s.txns.size
        events.forEach { s = Pipeline.ingest(s, it).state }
        assertEquals(first, s.txns.size)
        assertEquals(2, first)
        // Round trip keeps the fingerprints, so a scan after restarting the app is safe too.
        s = LedgerCodec.decode(LedgerCodec.encode(s))
        events.forEach { s = Pipeline.ingest(s, it).state }
        assertEquals(2, s.txns.size)
    }

    @Test fun reportForSampleMonth() {
        val s = SampleData.build(NOW)
        val oct = java.time.YearMonth.of(2026, 10)
        val r = com.arth.core.engine.MonthReport.build(s, oct, NOW)
        assertEquals(Money.rupees(1_12_000), r.incomePaise)
        assertEquals(31, r.daily.size)
        assertEquals(r.spendPaise, r.daily.sum())
        assertEquals("rent", r.categories.first().categoryId)
        assertEquals(100, r.categories.sumOf { it.sharePct }.let { if (it in 98..102) 100 else it })
        assertTrue(r.payees.isNotEmpty())
        assertTrue(r.observations.any { it.contains("biggest expense") })
        assertEquals(31, r.daysCounted)
        assertNotNull(r.changeVsPrevPct)
    }

    @Test fun emptyMonthIsEmpty() {
        val r = com.arth.core.engine.MonthReport.build(LedgerState(), java.time.YearMonth.of(2026, 3), NOW)
        assertTrue(r.isEmpty)
        assertTrue(r.observations.isEmpty())
    }
}

class TransferTest {
    private val billDebit = sms("JD-SBIUPI-S", "Dear UPI user A/C X3310 debited by 10000.0 on date 12Nov26 trf to CRED CLUB Refno 433812349999. If not u? call 1800111109. -SBI", at(12, 20))
    private val billCredit = sms("AD-ICICIT-S", "Payment of INR 10,000.00 has been received towards your ICICI Bank Credit Card XX9087 on 13-Nov-26. Thank you.", at(13, 9))
    private val cardSpend = sms("AD-ICICIT-S", "INR 649.00 spent on ICICI Bank Card XX9087 on 10-Nov-26 at NETFLIX. Avl Lmt: INR 1,20,000.00.", at(10, 7))

    @Test fun cardBillPaidFromSavingsIsOneTransferNotSpendOrIncome() {
        var s = LedgerState()
        listOf(cardSpend, billDebit, billCredit).forEach { s = Pipeline.ingest(s, it).state }
        val debit = s.txns.first { it.direction == Direction.DEBIT && it.amountPaise == 10_000_00L }
        val credit = s.txns.first { it.direction == Direction.CREDIT }
        assertEquals("card_payment", debit.categoryId)
        assertEquals("card_payment", credit.categoryId)
        assertEquals(credit.id, debit.linkedTxnId)
        assertEquals(debit.id, credit.linkedTxnId)
        val nov = BudgetEngine.summary(s, java.time.YearMonth.of(2026, 11))
        assertEquals(649_00L, nov.spendPaise)   // only the Netflix purchase
        assertEquals(0L, nov.incomePaise)       // the card credit is not income
        assertEquals(10_000_00L, com.arth.core.engine.TransferMatcher.monthTotal(s, java.time.YearMonth.of(2026, 11)))
    }

    @Test fun creditArrivingFirstStillLinks() {
        var s = Pipeline.ingest(LedgerState(), cardSpend).state
        s = Pipeline.ingest(s, billCredit).state
        s = Pipeline.ingest(s, billDebit).state
        assertTrue(s.txns.filter { it.amountPaise == 10_000_00L }.all { it.linkedTxnId != null })
    }

    @Test fun ownAccountImpsTransferWithSameReference() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Rs.30000.00 transferred from A/c XX4521 to A/c XX3310 on 02-11-26. IMPS Ref No 433811112222. Avl Bal Rs.50,000.00", at(2, 10))).state
        s = Pipeline.ingest(s, sms("JD-SBIINB-S", "Your A/c X3310 is credited by Rs.30,000.00 on 02Nov26 by IMPS transfer (Ref no 433811112222). -SBI", at(2, 10, 1))).state
        assertEquals(2, s.txns.size)
        assertTrue(s.txns.all { it.categoryId == "savings_transfer" && it.linkedTxnId != null })
        assertEquals(0L, BudgetEngine.summary(s, java.time.YearMonth.of(2026, 11)).incomePaise)
    }

    @Test fun friendPayingBackLaterIsNotATransfer() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.2,000.00 From HDFC Bank A/C *4521 To anil.kumar@ybl On 10/11/26 Ref 433812300001", at(10, 13))).state
        s = Pipeline.ingest(s, sms("JD-SBIINB-S", "Your A/c X3310 is credited by Rs.2,000.00 on 11Nov26 by UPI from ANIL KUMAR (Ref no 433812300002). -SBI", at(11, 18))).state
        assertTrue(s.txns.all { it.linkedTxnId == null })
    }

    @Test fun unlinkSendsBothLegsToReview() {
        var s = LedgerState()
        listOf(cardSpend, billDebit, billCredit).forEach { s = Pipeline.ingest(s, it).state }
        val d = s.txns.first { it.direction == Direction.DEBIT && it.amountPaise == 10_000_00L }
        s = com.arth.core.engine.TransferMatcher.unlink(s, d.id)
        assertTrue(s.txns.filter { it.amountPaise == 10_000_00L }.all { it.linkedTxnId == null && it.status == TxnStatus.NEEDS_REVIEW })
    }

    @Test fun balanceOnlyMessageUpdatesAccount() {
        var s = Pipeline.ingest(LedgerState(), sms("VM-HDFCBK-S", "Sent Rs.500.00 From HDFC Bank A/C *4521 To SWIGGY On 01/11/26 Ref 433812345601", at(1, 9))).state
        val r = Pipeline.ingest(s, sms("VM-HDFCBK-S", "Avl Bal for A/c XX4521 is Rs.52,310.20 as on 05-11-26.", at(5, 8)))
        assertTrue(r.outcome is Pipeline.Outcome.BalanceUpdated)
        s = r.state
        assertEquals(52_310_20L, s.accounts.single().lastBalancePaise)
        s = Pipeline.ingest(s, sms("VM-HDFCBK-S", "Sent Rs.310.20 From HDFC Bank A/C *4521 To UBER On 06/11/26 Ref 433812345602", at(6, 9))).state
        val b = com.arth.core.engine.Overview.balances(s, at(7, 9)).single()
        assertEquals(52_000_00L, b.estimatedPaise)
        assertEquals(1, b.movesSince)
    }
}

class OverviewTest {
    @Test fun overviewForCurrentSampleMonth() {
        val s = SampleData.build(NOW)
        val o = com.arth.core.engine.Overview.build(s, Time.month(NOW), NOW)
        assertTrue(o.isCurrentMonth)
        assertEquals(29, o.cumulative.size)
        assertEquals(o.spendPaise, o.cumulative.last())
        assertEquals(31, o.prevCumulative.size)   // October
        assertNotNull(o.paceDeltaPaise)
        assertEquals(3, o.top.size)
        assertTrue(o.top.zipWithNext().all { (a, b) -> a.paise >= b.paise })
        assertTrue(o.shares.sumOf { it.pct } in 98..102)
        assertTrue(o.trend.size in 2..6)
        assertTrue(o.balances.isNotEmpty())
        assertTrue(o.transfersPaise >= Money.rupees(45_000))
        // Card bill payments never count as income.
        assertEquals(Money.rupees(1_12_000), o.incomePaise)
    }

    @Test fun dailyDigestSummarisesCapturedPayments() {
        val s = SampleData.build(NOW)
        val d = com.arth.core.engine.DailyDigest.build(s, NOW - Time.DAY, NOW)
        assertTrue(d.count >= 0)
        assertTrue(d.title.isNotEmpty())
        val empty = com.arth.core.engine.DailyDigest.build(LedgerState(), NOW - Time.DAY, NOW)
        assertEquals("No new payments today", empty.title)
    }
}

class GenericPayeeTest {
    @Test fun unnamedCreditsDoNotInheritCardPaymentCategory() {
        val s = SampleData.build(NOW)
        val cardLegs = s.txns.filter { it.categoryId == "card_payment" }
        val transferLegs = s.txns.filter { it.categoryId == "savings_transfer" }
        assertTrue(cardLegs.isNotEmpty() && cardLegs.size % 2 == 0)
        assertEquals(cardLegs.size, transferLegs.size)   // one card bill and one own transfer per month in the sample
        assertTrue((cardLegs + transferLegs).all { it.linkedTxnId != null })
    }
}
