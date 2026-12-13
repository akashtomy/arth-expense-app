package com.arth.core.engine

import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.Goal
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Txn
import kotlin.math.abs

/**
 * Finds goals in the payments themselves: a SIP or ETF autopay every month, a standing transfer to the person's own
 * savings account, or money sent to a joint account. Each becomes a suggested goal whose progress is the money
 * actually paid in.
 */
object GoalFinder {
    enum class Kind { SIP, ETF, DEPOSIT, OWN_ACCOUNT, TRANSFER }

    data class Candidate(
        val key: String,
        val name: String,
        val kind: Kind,
        val monthlyPaise: Long,
        val dayOfMonth: Int,
        val months: Int,
        /** Everything paid to it so far, all months. */
        val contributedPaise: Long,
        val firstAt: Long,
        val why: String,
    )

    data class Funding(val key: String, val payee: String, val paise: Long, val payments: Int)
    data class Progress(
        val goal: Goal, val contributedPaise: Long, val totalPaise: Long, val payments: Int, val monthsToTarget: Int?,
        /** Which payments fund the goal, e.g. two SIPs for retirement. */
        val funding: List<Funding> = emptyList(),
    )

    private val autopayWords = Regex("(?i)(\\bnach\\b|\\bach\\b|ach d|autopay|auto pay|auto-debit|e-?mandate|standing instruction|\\bsip\\b|systematic)")
    private val fundWords = Regex("(?i)(mutual fund|\\bmf\\b|iccl|indian clearing|bse ltd|bse limited|nse clearing|nsccl|zerodha|groww|kuvera|coin by|paytm money|upstox|indmoney|\\bcams\\b|kfin|amc\\b|asset management)")
    private val etfWords = Regex("(?i)\\b(etf|bees|nifty|sensex|gold etf|index fund)\\b")
    private val depositWords = Regex("(?i)(recurring deposit|\\brd\\b|r\\.d\\.|ppf|sukanya|nps|\\bfd\\b|fixed deposit)")
    private val jointWords = Regex("(?i)(joint|jt a/?c|\\bjt\\b|family|spouse|wife|husband)")

    private fun kindOf(list: List<Txn>): Kind? {
        val t = list.last()
        val text = listOfNotNull(t.payee, t.vpa, t.rawText).joinToString(" ")
        return when {
            etfWords.containsMatchIn(text) -> Kind.ETF
            depositWords.containsMatchIn(text) -> Kind.DEPOSIT
            t.categoryId == "investments" || fundWords.containsMatchIn(text) || (autopayWords.containsMatchIn(text) && Categories.get(t.categoryId).group != CategoryGroup.NEED) -> Kind.SIP
            t.categoryId == "savings_transfer" -> Kind.OWN_ACCOUNT
            jointWords.containsMatchIn(text) -> Kind.TRANSFER
            // A fixed monthly bank transfer to a person (not a bill or a purchase) may be a joint or family account.
            t.categoryId in setOf("family", "other", "income_other") && t.channel in setOf(Channel.IMPS, Channel.NEFT, Channel.RTGS, Channel.UPI, Channel.NETBANKING) -> Kind.TRANSFER
            else -> null
        }
    }

    /** Regular saving-like payments not yet linked to a goal or dismissed. */
    fun candidates(state: LedgerState, now: Long): List<Candidate> {
        val linked = linkedKeys(state)
        val dismissed = state.settings.dismissedGoalKeys.toSet()
        val since = now - 125 * Time.DAY
        return state.txns.filter { it.direction == Direction.DEBIT }
            .groupBy { it.counterpartyKey }
            .mapNotNull { (key, all) ->
                if (key in linked || key in dismissed) return@mapNotNull null
                val recent = all.filter { it.occurredAt >= since }.sortedBy { it.occurredAt }
                val months = recent.map { Time.month(it.occurredAt) }.toSet()
                if (months.size < 2) return@mapNotNull null
                // One payment a month (allow a top-up), similar amounts.
                if (recent.size > months.size * 2) return@mapNotNull null
                val perMonth = recent.groupBy { Time.month(it.occurredAt) }.values.map { m -> m.sumOf { it.amountPaise } }.sorted()
                val median = perMonth[perMonth.size / 2]
                if (median < Money.rupees(500)) return@mapNotNull null
                if (perMonth.count { abs(it - median) <= median / 5 } * 3 < perMonth.size * 2) return@mapNotNull null
                val kind = kindOf(recent) ?: return@mapNotNull null
                if (kind == Kind.TRANSFER && median < Money.rupees(2_000)) return@mapNotNull null
                val last = recent.last()
                val name = when (kind) {
                    Kind.SIP -> "${last.payee} SIP"
                    Kind.ETF -> "${last.payee} ETF"
                    Kind.DEPOSIT -> "${last.payee} deposit"
                    Kind.OWN_ACCOUNT -> "Savings: ${last.payee}"
                    Kind.TRANSFER -> "Transfer to ${last.payee}"
                }
                val why = when (kind) {
                    Kind.SIP, Kind.ETF -> "Same amount invested every month"
                    Kind.DEPOSIT -> "Monthly deposit"
                    Kind.OWN_ACCOUNT -> "Moved to your own account every month"
                    Kind.TRANSFER -> "Sent every month: a joint account, family or savings?"
                }
                Candidate(key, name, kind, median, Time.date(last.occurredAt).dayOfMonth, months.size,
                    all.sumOf { it.amountPaise }, all.minOf { it.occurredAt }, why)
            }
            .sortedWith(compareBy({ it.kind == Kind.TRANSFER }, { -it.monthlyPaise }))
    }

    /** Progress of a goal: opening amount plus payments to its linked counterparty since it started. */
    fun progress(state: LedgerState, goal: Goal, now: Long = System.currentTimeMillis()): Progress {
        val keys = goal.linkedKeys.toSet()
        val paid = if (keys.isEmpty()) emptyList()
        else state.txns.filter { it.direction == Direction.DEBIT && it.counterpartyKey in keys && it.occurredAt >= goal.startedAt && it.occurredAt <= now }
        val contributed = paid.sumOf { it.amountPaise }
        val total = goal.savedPaise + contributed
        val left = goal.targetPaise - total
        val months = if (goal.targetPaise > 0 && left > 0 && goal.monthlyPaise > 0) ((left + goal.monthlyPaise - 1) / goal.monthlyPaise).toInt() else null
        val byPayee = paid.groupBy { it.counterpartyKey }.map { (k, l) -> Funding(k, l.maxBy { it.occurredAt }.payee, l.sumOf { it.amountPaise }, l.size) }
            .sortedByDescending { it.paise }
        return Progress(goal, contributed, total, paid.size, months, byPayee)
    }

    /** Keys of goal-linked payments: these count as saving, not spending or transfers. */
    fun linkedKeys(state: LedgerState): Set<String> = state.goals.flatMap { it.linkedKeys }.toSet()

    /** Likely purpose of a regular payment (NPS → retirement, Sukanya → children), or null to let the person choose. */
    fun guessPurpose(state: LedgerState, c: Candidate): String? {
        val t = state.txns.lastOrNull { it.counterpartyKey == c.key }
        return com.arth.core.GoalPurposes.guess(listOfNotNull(c.name, t?.payee, t?.rawText).joinToString(" "))
    }
}
