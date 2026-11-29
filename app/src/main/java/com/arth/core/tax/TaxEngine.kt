package com.arth.core.tax

import com.arth.core.AgeBand
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.TaxProfile
import com.arth.core.TaxTag
import com.arth.core.engine.Time
import java.time.LocalDate

/** Rupee slab: income above [from] (up to the next slab) is taxed at [ratePct]. */
data class Slab(val fromRupees: Long, val ratePct: Int)

data class SurchargeBand(val aboveRupees: Long, val ratePct: Int)

/**
 * Tax rules as data, one pack per tax year. In the app these ship in the signed content feed so a
 * Budget change needs no app release. Values here: Budget 2025, unchanged by Budget 2026.
 */
data class TaxYearRules(
    val label: String,
    val law: String,
    val startYear: Int,
    val newSlabs: List<Slab>,
    val newStandardDeduction: Long,
    val newRebateTaxableLimit: Long,
    val newRebateMax: Long,
    val newSurcharge: List<SurchargeBand>,
    val oldSlabs: Map<AgeBand, List<Slab>>,
    val oldStandardDeduction: Long,
    val oldRebateTaxableLimit: Long,
    val oldRebateMax: Long,
    val oldSurcharge: List<SurchargeBand>,
    val cessPct: Int,
    val cap80C: Long,
    val cap80D: Long,
    val cap80DSenior: Long,
    val cap80CCD1B: Long,
    val capHomeLoanInterest: Long,
    val capProfessionalTax: Long,
)

object TaxRulesCatalog {
    private val newSlabs = listOf(
        Slab(0, 0), Slab(4_00_000, 5), Slab(8_00_000, 10), Slab(12_00_000, 15),
        Slab(16_00_000, 20), Slab(20_00_000, 25), Slab(24_00_000, 30),
    )
    private val oldSlabs = mapOf(
        AgeBand.BELOW_60 to listOf(Slab(0, 0), Slab(2_50_000, 5), Slab(5_00_000, 20), Slab(10_00_000, 30)),
        AgeBand.SENIOR_60_79 to listOf(Slab(0, 0), Slab(3_00_000, 5), Slab(5_00_000, 20), Slab(10_00_000, 30)),
        AgeBand.SUPER_SENIOR_80_PLUS to listOf(Slab(0, 0), Slab(5_00_000, 20), Slab(10_00_000, 30)),
    )
    private fun pack(label: String, law: String, startYear: Int) = TaxYearRules(
        label = label, law = law, startYear = startYear,
        newSlabs = newSlabs, newStandardDeduction = 75_000, newRebateTaxableLimit = 12_00_000, newRebateMax = 60_000,
        newSurcharge = listOf(SurchargeBand(50_00_000, 10), SurchargeBand(1_00_00_000, 15), SurchargeBand(2_00_00_000, 25)),
        oldSlabs = oldSlabs, oldStandardDeduction = 50_000, oldRebateTaxableLimit = 5_00_000, oldRebateMax = 12_500,
        oldSurcharge = listOf(SurchargeBand(50_00_000, 10), SurchargeBand(1_00_00_000, 15), SurchargeBand(2_00_00_000, 25), SurchargeBand(5_00_00_000, 37)),
        cessPct = 4, cap80C = 1_50_000, cap80D = 25_000, cap80DSenior = 50_000, cap80CCD1B = 50_000,
        capHomeLoanInterest = 2_00_000, capProfessionalTax = 2_500,
    )

    val FY2025_26 = pack("2025-26", "Income-tax Act, 1961 (AY 2026-27)", 2025)
    val TY2026_27 = pack("2026-27", "Income-tax Act, 2025", 2026)
    val CURRENT = TY2026_27
    val all = listOf(TY2026_27, FY2025_26)
    fun byLabel(label: String) = all.firstOrNull { it.label == label } ?: CURRENT
}

data class Line(val label: String, val paise: Long)

data class RegimeResult(
    val regime: String,
    val grossIncomePaise: Long,
    val deductions: List<Line>,
    val taxablePaise: Long,
    val slabTaxPaise: Long,
    val rebatePaise: Long,
    val surchargePaise: Long,
    val cessPaise: Long,
    val totalTaxPaise: Long,
    val tdsPaise: Long,
) {
    val balancePaise: Long get() = totalTaxPaise - tdsPaise
}

data class TaxComparison(
    val rules: TaxYearRules,
    val newRegime: RegimeResult,
    val oldRegime: RegimeResult,
    val hraExemptPaise: Long,
    val rentUsedPaise: Long,
    val sec80CFoundPaise: Long,
    /** Extra old-regime deductions needed before the old regime would cost less; 0 if it already does. */
    val oldBreakEvenExtraPaise: Long,
) {
    val recommended: RegimeResult get() = if (newRegime.totalTaxPaise <= oldRegime.totalTaxPaise) newRegime else oldRegime
    val savingPaise: Long get() = kotlin.math.abs(newRegime.totalTaxPaise - oldRegime.totalTaxPaise)
}

object TaxCalculator {
    /** Tax year containing [now]: 1 April to 31 March. */
    fun taxYearStart(now: Long): LocalDate {
        val d = Time.date(now)
        return if (d.monthValue >= 4) LocalDate.of(d.year, 4, 1) else LocalDate.of(d.year - 1, 4, 1)
    }

    /** Debits tagged for tax in the tax year containing [now]. */
    fun ledgerTotal(state: LedgerState, tag: TaxTag, now: Long): Long {
        val start = taxYearStart(now)
        val from = Time.at(start, 0, 0)
        val to = Time.at(start.plusYears(1), 0, 0)
        return state.txns.filter { it.taxTag == tag && it.direction == Direction.DEBIT && it.occurredAt in from until to }.sumOf { it.amountPaise }
    }

    fun slabTax(taxableRupees: Long, slabs: List<Slab>): Long {
        var tax = 0.0
        for (i in slabs.indices) {
            val from = slabs[i].fromRupees
            val to = if (i + 1 < slabs.size) slabs[i + 1].fromRupees else Long.MAX_VALUE
            if (taxableRupees <= from) break
            tax += (minOf(taxableRupees, to) - from) * slabs[i].ratePct / 100.0
        }
        return Math.round(tax)
    }

    private fun surcharge(taxableRupees: Long, tax: Long, bands: List<SurchargeBand>): Long {
        val band = bands.lastOrNull { taxableRupees > it.aboveRupees } ?: return 0
        return Math.round(tax * band.ratePct / 100.0)
    }

    private fun r(paise: Long) = paise / 100

    fun hraExemption(p: TaxProfile, rentPaidPaise: Long): Long {
        if (p.hraReceivedPaise <= 0 || rentPaidPaise <= 0) return 0
        val rentMinusTenth = rentPaidPaise - p.basicSalaryPaise / 10
        val pctOfBasic = p.basicSalaryPaise * (if (p.metroCity) 50 else 40) / 100
        return maxOf(0, minOf(p.hraReceivedPaise, rentMinusTenth, pctOfBasic))
    }

    fun compare(state: LedgerState, now: Long): TaxComparison {
        val p = state.taxProfile
        val rules = TaxRulesCatalog.byLabel(p.taxYear)
        val rent = p.rentPaidOverridePaise ?: ledgerTotal(state, TaxTag.RENT, now)
        val found80C = ledgerTotal(state, TaxTag.SEC80C, now)
        val found80D = ledgerTotal(state, TaxTag.SEC80D, now)
        val nps1b = maxOf(p.nps80ccd1bPaise, ledgerTotal(state, TaxTag.NPS_80CCD1B, now))
        return compute(p, rules, rent, found80C, found80D, nps1b)
    }

    fun compute(p: TaxProfile, rules: TaxYearRules, rentPaid: Long, found80C: Long, found80D: Long, nps1b: Long): TaxComparison {
        val gross = p.grossSalaryPaise + p.otherIncomePaise
        val hra = hraExemption(p, rentPaid)

        // New regime: standard deduction and employer NPS only.
        val newDed = listOfNotNull(
            Line("Standard deduction", minOf(Money.rupees(rules.newStandardDeduction), p.grossSalaryPaise)),
            p.employerNps80ccd2Paise.takeIf { it > 0 }?.let { Line("Employer NPS, 80CCD(2)", it) },
        )
        val newRes = regime("New", gross, newDed, rules.newSlabs, rules.newRebateTaxableLimit, rules.newRebateMax, true, rules.newSurcharge, rules.cessPct, p.tdsPaise)

        // Old regime.
        val sec80C = minOf(Money.rupees(rules.cap80C), p.epfPaise + p.other80CPaise + found80C)
        val cap80D = if (p.ageBand == AgeBand.BELOW_60) rules.cap80D else rules.cap80DSenior
        val sec80D = minOf(Money.rupees(cap80D), p.sec80DPaise + found80D)
        val oldDed = listOfNotNull(
            Line("Standard deduction", minOf(Money.rupees(rules.oldStandardDeduction), p.grossSalaryPaise)),
            hra.takeIf { it > 0 }?.let { Line("HRA exemption", it) },
            p.professionalTaxPaise.takeIf { it > 0 }?.let { Line("Professional tax", minOf(it, Money.rupees(rules.capProfessionalTax))) },
            sec80C.takeIf { it > 0 }?.let { Line("80C (EPF, ELSS, PPF, life cover)", it) },
            sec80D.takeIf { it > 0 }?.let { Line("80D health insurance", it) },
            nps1b.takeIf { it > 0 }?.let { Line("80CCD(1B) NPS", minOf(it, Money.rupees(rules.cap80CCD1B))) },
            p.homeLoanInterestPaise.takeIf { it > 0 }?.let { Line("Home loan interest, 24(b)", minOf(it, Money.rupees(rules.capHomeLoanInterest))) },
            p.employerNps80ccd2Paise.takeIf { it > 0 }?.let { Line("Employer NPS, 80CCD(2)", it) },
        )
        val oldSlabs = rules.oldSlabs.getValue(p.ageBand)
        val oldRes = regime("Old", gross, oldDed, oldSlabs, rules.oldRebateTaxableLimit, rules.oldRebateMax, false, rules.oldSurcharge, rules.cessPct, p.tdsPaise)

        // How much more the old regime would need in deductions to cost no more than the new one.
        var breakEven = 0L
        if (oldRes.totalTaxPaise > newRes.totalTaxPaise) {
            var lo = 0L
            var hi = oldRes.taxablePaise
            while (lo < hi) {
                val mid = (lo + hi) / 2
                val t = regime("Old", gross, oldDed + Line("extra", mid), oldSlabs, rules.oldRebateTaxableLimit, rules.oldRebateMax, false, rules.oldSurcharge, rules.cessPct, 0).totalTaxPaise
                if (t <= newRes.totalTaxPaise) hi = mid else lo = mid + Money.rupees(1)
            }
            breakEven = ((lo + Money.rupees(250) - 1) / Money.rupees(250)) * Money.rupees(250)
        }
        return TaxComparison(rules, newRes, oldRes, hra, rentPaid, found80C, breakEven)
    }

    private fun regime(
        name: String, gross: Long, deductions: List<Line>, slabs: List<Slab>,
        rebateLimit: Long, rebateMax: Long, marginalRelief: Boolean,
        surchargeBands: List<SurchargeBand>, cessPct: Int, tds: Long,
    ): RegimeResult {
        val taxable = maxOf(0, gross - deductions.sumOf { it.paise })
        val taxableR = (r(taxable) / 10) * 10 // returns round taxable income to the nearest ₹10 below
        val tax = slabTax(taxableR, slabs)
        var rebate = 0L
        if (taxableR <= rebateLimit) {
            rebate = minOf(tax, rebateMax)
        } else if (marginalRelief) {
            // Tax may not exceed the income above the rebate limit.
            val excess = taxableR - rebateLimit
            if (tax > excess) rebate = tax - excess
        }
        val afterRebate = tax - rebate
        val sur = surcharge(taxableR, afterRebate, surchargeBands)
        val cess = Math.round((afterRebate + sur) * cessPct / 100.0)
        val total = afterRebate + sur + cess
        return RegimeResult(
            regime = name, grossIncomePaise = gross, deductions = deductions, taxablePaise = Money.rupees(taxableR),
            slabTaxPaise = Money.rupees(tax), rebatePaise = Money.rupees(rebate), surchargePaise = Money.rupees(sur),
            cessPaise = Money.rupees(cess), totalTaxPaise = Money.rupees(total), tdsPaise = tds,
        )
    }
}
