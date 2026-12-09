package com.arth.core.io

import com.arth.core.Goal
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.RawEvent
import com.arth.core.Settings
import com.arth.core.Source
import com.arth.core.TaxProfile
import com.arth.core.TaxTag
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.tax.TaxCalculator
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/**
 * Builds a realistic demo ledger by feeding bank-style SMS through the real pipeline, from the start of
 * the tax year to [now]. Used for "Try with sample data" and in tests.
 */
object SampleData {
    private val ddMMyy = DateTimeFormatter.ofPattern("dd/MM/yy")
    private val ddMonYY = DateTimeFormatter.ofPattern("dd-MMM-yy", java.util.Locale.ENGLISH)

    private fun amt(paise: Long): String {
        val r = paise / 100
        return Money.groupIndian(r.toString()) + "." + (paise % 100).toString().padStart(2, '0')
    }

    fun build(now: Long, seed: Int = 42): LedgerState {
        val rnd = Random(seed)
        val events = ArrayList<RawEvent>()
        val today = Time.date(now)
        val start = TaxCalculator.taxYearStart(now)
        var refCounter = 433812000000L + rnd.nextInt(100000)
        fun ref() = (++refCounter).toString()
        var balance = Money.rupees(45_000)
        var sbiBalance = Money.rupees(40_000)
        var cardDue = 0L

        fun hdfcUpi(d: LocalDate, h: Int, m: Int, paise: Long, to: String) {
            balance -= paise
            events += RawEvent(Source.SAMPLE, "VM-HDFCBK-S",
                "Sent Rs.${amt(paise)} From HDFC Bank A/C *4521 To $to On ${d.format(ddMMyy)} Ref ${ref()} Not You? Call 18002586161/SMS BLOCK UPI to 7308080808",
                Time.at(d, h, m))
        }
        fun iciciCard(d: LocalDate, h: Int, m: Int, paise: Long, at: String) {
            cardDue += paise
            events += RawEvent(Source.SAMPLE, "AD-ICICIT-S",
                "INR ${amt(paise)} spent on ICICI Bank Card XX9087 on ${d.format(ddMonYY)} at $at. Avl Lmt: INR 1,20,000.00. To dispute, call 18002662.",
                Time.at(d, h, m))
        }
        fun sbiUpi(d: LocalDate, h: Int, m: Int, paise: Long, to: String) {
            sbiBalance -= paise
            events += RawEvent(Source.SAMPLE, "JD-SBIUPI-S",
                "Dear UPI user A/C X3310 debited by ${amt(paise).replace(",", "")} on date ${d.format(ddMonYY)} trf to $to Refno ${ref()}. If not u? call 1800111109. -SBI",
                Time.at(d, h, m))
        }

        val groceries = listOf("Blinkit", "Zepto", "Ramesh Kirana Store", "Dmart")
        val dining = listOf("Swiggy", "Zomato", "Chaayos", "Dominos")
        val rides = listOf("Uber", "Rapido", "Namma Yatri")
        val shops = listOf("Amazon", "Myntra", "Flipkart")

        var d = start
        while (!d.isAfter(today)) {
            val ts = Time.at(d, 23, 0)
            val dom = d.dayOfMonth
            if (dom == 1) {
                balance += Money.rupees(1_12_000)
                events += RawEvent(Source.SAMPLE, "VM-HDFCBK-S",
                    "Rs.1,12,000.00 credited to HDFC Bank A/c XX4521 on ${d.format(ddMMyy)} by NEFT from ACME TECH PVT LTD SALARY. Avl Bal Rs.${amt(balance)}",
                    Time.at(d, 10, 5))
            }
            if (dom == 2) {
                // Own-account transfer: one IMPS reference on both legs.
                val r = ref()
                balance -= Money.rupees(45_000)
                sbiBalance += Money.rupees(45_000)
                events += RawEvent(Source.SAMPLE, "VM-HDFCBK-S",
                    "Rs.45000.00 transferred from A/c XX4521 to A/c XX3310 on ${d.format(ddMMyy)}. IMPS Ref No $r. Avl Bal Rs.${amt(balance)}",
                    Time.at(d, 10, 0))
                events += RawEvent(Source.SAMPLE, "JD-SBIINB-S",
                    "Your A/c X3310 is credited by Rs.45,000.00 on ${d.format(ddMonYY)} by IMPS transfer (Ref no $r). -SBI",
                    Time.at(d, 10, 1))
            }
            if (dom == 12 && cardDue > 0) {
                // Card bill paid from savings via CRED, then the card confirms it next morning.
                val due = cardDue
                sbiUpi(d, 20, 15, due, "CRED CLUB")
                events += RawEvent(Source.SAMPLE, "AD-ICICIT-S",
                    "Payment of INR ${amt(due)} has been received towards your ICICI Bank Credit Card XX9087 on ${d.plusDays(1).format(ddMonYY)}. Thank you.",
                    Time.at(d.plusDays(1), 9, 0))
                cardDue = 0
            }
            if (d.dayOfWeek == java.time.DayOfWeek.SUNDAY) {
                events += RawEvent(Source.SAMPLE, "JD-SBIINB-S",
                    "Avl Bal for A/c XX3310 is Rs.${amt(sbiBalance)} as on ${d.format(ddMonYY)}. -SBI", Time.at(d, 8, 0))
            }
            if (dom == 3) sbiUpi(d, 9, 30, Money.rupees(10_000), "GROWW ELSS SIP")
            if (dom == 5) sbiUpi(d, 8, 15, Money.rupees(25_000), "rent.sharma@oksbi")
            if (dom == 10) iciciCard(d, 11, 20, Money.rupees(999), "AIRTEL")
            if (dom == 15) iciciCard(d, 7, 0, Money.rupees(649), "NETFLIX")
            if (dom == 20) iciciCard(d, 7, 0, Money.rupees(119), "SPOTIFY")
            if (dom == 28) hdfcUpi(d, 19, 5, Money.rupees(2_400), "ramesh.k@okaxis")
            if (dom % 5 == 2) hdfcUpi(d, 18, 10 + rnd.nextInt(40), Money.rupees(400L + rnd.nextInt(1400)), groceries[rnd.nextInt(groceries.size)])
            if (rnd.nextInt(100) < 30) hdfcUpi(d, 20, rnd.nextInt(59), Money.rupees(250L + rnd.nextInt(450)), dining[rnd.nextInt(dining.size)])
            if (rnd.nextInt(100) < 35) hdfcUpi(d, 9, rnd.nextInt(59), Money.rupees(120L + rnd.nextInt(330)), rides[rnd.nextInt(rides.size)])
            if (rnd.nextInt(100) < 10) iciciCard(d, 21, rnd.nextInt(59), Money.rupees(800L + rnd.nextInt(2200)), shops[rnd.nextInt(shops.size)])
            if (dom == 18 && d.monthValue % 2 == 0) hdfcUpi(d, 13, 0, Money.rupees(1_500), "anil.kumar@ybl")
            if (ts > now) break
            d = d.plusDays(1)
        }

        // The scam from the design: a fake KYC SMS, then a large late-night payment to a new UPI ID.
        val scamDay = if (Time.hour(now) >= 2) today else today.minusDays(1)
        events += RawEvent(Source.SAMPLE, "+919876543210",
            "Dear customer your HDFC Bank account will be blocked today. Update KYC immediately at http://hdfc-kyc-update.xyz/verify",
            Time.at(scamDay, 1, 8))
        hdfcUpi(scamDay, 1, 12, Money.rupees(48_000), "refund.helpdesk7@ybl")

        var state = LedgerState(settings = Settings(salaryPaise = Money.rupees(1_12_000), payday = 1))
        events.filter { it.receivedAt <= now }.sortedBy { it.receivedAt }.forEach { e ->
            state = Pipeline.ingest(state, e).state
            // The demo person files household help and the SIP once; later payments then follow automatically.
            state.txns.lastOrNull()?.let { t ->
                if (t.status == com.arth.core.TxnStatus.NEEDS_REVIEW && t.counterpartyKey == "ramesh.k@okaxis" && t.occurredAt < now - 20 * Time.DAY) {
                    state = LedgerOps.confirm(state, t.id, "household", always = true)
                }
            }
        }
        state = state.copy(txns = state.txns.map {
            if (it.payee.contains("Groww", true)) it.copy(categoryId = "investments", taxTag = TaxTag.SEC80C, status = com.arth.core.TxnStatus.CONFIRMED) else it
        })
        state = state.copy(
            accounts = state.accounts.map { it.copy(confirmed = true) },
            goals = listOf(Goal("emergency", "Emergency fund", Money.rupees(3_30_000), Money.rupees(1_15_000), 0)),
            taxProfile = TaxProfile(
                grossSalaryPaise = Money.rupees(16_00_000), basicSalaryPaise = Money.rupees(6_40_000),
                hraReceivedPaise = Money.rupees(2_56_000), rentPaidOverridePaise = Money.rupees(3_00_000),
                epfPaise = Money.rupees(76_800), sec80DPaise = Money.rupees(25_000), tdsPaise = Money.rupees(1_13_100),
            ),
        )
        state = state.copy(budgets = BudgetEngine.suggestPlan(state, now))
        // Earlier alerts were already answered "This was me" by the demo person.
        state.alerts.filter { it.createdAt < now - 3 * Time.DAY }.forEach {
            state = LedgerOps.setAlertStatus(state, it.id, com.arth.core.AlertStatus.SAFE)
        }
        return state
    }
}
