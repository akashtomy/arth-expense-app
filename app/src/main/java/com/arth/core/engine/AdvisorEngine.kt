package com.arth.core.engine

import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.TaxTag
import com.arth.core.TxnStatus
import com.arth.core.tax.TaxCalculator
import kotlin.math.ceil

/**
 * Rule-based advice. Each insight carries the evidence and one action. General guidance only:
 * no named funds or securities.
 */
object AdvisorEngine {
    enum class Target { BUDGET, TAX, REVIEW, GOALS, NONE }

    data class Insight(
        val id: String,
        val priority: Int,
        val tag: String,
        val title: String,
        val body: String,
        val action: String?,
        val target: Target,
    )

    fun insights(state: LedgerState, now: Long): List<Insight> {
        val out = ArrayList<Insight>()
        val month = Time.month(now)
        val current = BudgetEngine.summary(state, month)
        val avg = BudgetEngine.averages(state, now)
        val daysLeft = month.lengthOfMonth() - Time.date(now).dayOfMonth + 1

        // 1. Emergency fund.
        val avgNeeds = avg.filterKeys { Categories.get(it).group == com.arth.core.CategoryGroup.NEED }.values.sum()
        if (avgNeeds > 0) {
            val target = avgNeeds * 6
            val fund = state.goals.firstOrNull { it.name.contains("emergency", ignoreCase = true) }
            val saved = fund?.savedPaise ?: 0
            val months = saved.toDouble() / avgNeeds
            if (months < 6) {
                val monthly = maxOf(Money.rupees(1000), ((target - saved) / 15 / Money.rupees(500)) * Money.rupees(500))
                val reach = ceil((target - saved).toDouble() / monthly).toInt()
                out += Insight(
                    "emergency", if (months < 3) 100 else 75, "Safety net",
                    "Your emergency fund covers ${"%.1f".format(months)} months of needs",
                    "${Money.format(saved)} set aside; 6 months of needs is ${Money.format(target)}. ${Money.format(monthly)} a month gets you there in $reach months.",
                    "Start ${Money.format(monthly)} a month", Target.GOALS,
                )
            }
        }

        // 2. Category running well above its usual level.
        current.byCategory.forEach { (cat, spent) ->
            val usual = avg[cat] ?: return@forEach
            if (usual <= 0) return@forEach
            val up = (spent - usual) * 100 / usual
            if (up >= 25 && spent - usual >= Money.rupees(1000) && !Categories.get(cat).fixed && cat !in setOf("other", "cash", "fees")) {
                val cap = ((usual * 6 / 5) / Money.rupees(500)) * Money.rupees(500)
                out += Insight(
                    "up_$cat", 70, "Spending",
                    "${Categories.name(cat)} is up $up%",
                    "${Money.format(spent)} so far against a 3-month average of ${Money.format(usual)}. A ${Money.format(cap)} cap keeps it closer to normal.",
                    "Set a cap", Target.BUDGET,
                )
            }
        }

        // 3. Envelope nearly used with many days left.
        BudgetEngine.envelopes(state, month).forEach { e ->
            if (e.fraction >= 0.8 && daysLeft > 7 && !Categories.get(e.categoryId).fixed) {
                out += Insight(
                    "env_${e.categoryId}", 65, "Budget",
                    "${Categories.name(e.categoryId)} is at ${(e.fraction * 100).toInt()}% with $daysLeft days left",
                    "${Money.format(e.plannedPaise - e.spentPaise)} left for the rest of the month.",
                    "See budget", Target.BUDGET,
                )
            }
        }

        // 4. Several subscriptions.
        val subs = BudgetEngine.monthTxns(state, month).filter { it.categoryId == "subscriptions" && it.direction == Direction.DEBIT }
            .distinctBy { it.counterpartyKey }
        if (subs.size >= 3) {
            out += Insight(
                "subs", 50, "Subscriptions",
                "${subs.size} subscriptions renewed this month",
                "${subs.joinToString(", ") { it.payee }}: ${Money.format(subs.sumOf { it.amountPaise })} in total. Cancel any you no longer use.",
                null, Target.NONE,
            )
        }

        // 5. Low saving rate.
        if (current.incomePaise > 0 && daysLeft <= 7) {
            val rate = current.savedPaise * 100 / current.incomePaise
            if (rate < 10) {
                out += Insight(
                    "saving_rate", 60, "Saving",
                    "You saved $rate% of income this month",
                    "A common target is 20%. Moving money to savings on payday makes it automatic.",
                    "Plan saving", Target.GOALS,
                )
            }
        }

        // 6. Rent found but not in the tax profile.
        val rentYear = TaxCalculator.ledgerTotal(state, TaxTag.RENT, now)
        if (rentYear > 0 && state.taxProfile.hraReceivedPaise == 0L) {
            out += Insight(
                "hra", 55, "Tax",
                "Rent can lower your tax",
                "${Money.format(rentYear)} rent found this tax year. Add your HRA to see the claim under the old regime.",
                "Add to tax profile", Target.TAX,
            )
        }

        // 7. Payments waiting for review.
        val review = state.txns.count { it.status == TxnStatus.NEEDS_REVIEW }
        if (review > 0) {
            out += Insight(
                "review", 40, "Accuracy",
                "$review payments need a quick look",
                "Sorting them keeps your budget and tax figures right.",
                "Review", Target.REVIEW,
            )
        }
        return out.sortedByDescending { it.priority }
    }
}
