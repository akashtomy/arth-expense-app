package com.arth.core.engine

import com.arth.core.AlertStatus
import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Severity
import com.arth.core.TxnStatus

/** The end-of-day message: what was captured since the last summary, in a few lines. */
object DailyDigest {
    data class Digest(val title: String, val lines: List<String>, val count: Int)

    fun build(state: LedgerState, sinceMs: Long, now: Long): Digest {
        val captured = state.txns.filter { it.occurredAt > sinceMs && it.occurredAt <= now }
        val spends = captured.filter { it.direction == Direction.DEBIT && Categories.isSpend(it.categoryId) }
        val received = captured.filter { it.direction == Direction.CREDIT && Categories.get(it.categoryId).group == com.arth.core.CategoryGroup.INCOME }
        val transfers = captured.count { TransferMatcher.isTransfer(it) }
        val review = captured.count { it.status == TxnStatus.NEEDS_REVIEW }
        val risky = state.alerts.count { it.status == AlertStatus.OPEN && it.severity == Severity.HIGH }

        if (captured.isEmpty()) {
            val lines = ArrayList<String>()
            if (risky > 0) lines += "$risky high-risk alert${if (risky == 1) "" else "s"} still open."
            lines += monthLine(state, now)
            return Digest("No new payments today", lines, 0)
        }
        val lines = ArrayList<String>()
        if (spends.isNotEmpty()) {
            val top = spends.sortedByDescending { it.amountPaise }.take(3).joinToString(", ") { "${it.payee} ${Money.format(it.amountPaise)}" }
            lines += "Spent ${Money.format(spends.sumOf { it.amountPaise })}: $top"
            val byCat = spends.groupBy { it.categoryId }.mapValues { e -> e.value.sumOf { it.amountPaise } }.maxByOrNull { it.value }
            byCat?.let { lines += "Most on ${Categories.name(it.key)} (${Money.format(it.value)})" }
        }
        if (received.isNotEmpty()) lines += "Received ${Money.format(received.sumOf { it.amountPaise })}"
        if (transfers > 0) lines += "$transfers transfer${if (transfers == 1) "" else "s"} between your accounts, not counted as spending"
        lines += monthLine(state, now)
        if (review > 0) lines += "$review need a category: tap to review"
        if (risky > 0) lines += "$risky high-risk alert${if (risky == 1) "" else "s"} open"
        val n = captured.size
        return Digest("Arth captured $n payment${if (n == 1) "" else "s"} today", lines, n)
    }

    /** "December so far ₹29,390, ₹1,860 less than by this day in November." */
    private fun monthLine(state: LedgerState, now: Long): String {
        val o = Overview.build(state, Time.month(now), now)
        val name = o.month.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        val d = o.paceDeltaPaise ?: return "$name so far: ${Money.format(o.spendPaise)} spent"
        val prev = o.month.minusMonths(1).month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        return "$name so far: ${Money.format(o.spendPaise)}, " + (if (d > 0) "${Money.format(d)} more" else "${Money.format(-d)} less") + " than by this day in $prev"
    }
}
