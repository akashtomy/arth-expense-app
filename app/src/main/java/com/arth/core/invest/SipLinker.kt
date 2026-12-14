package com.arth.core.invest

import com.arth.core.AssetType
import com.arth.core.CasTxnKind
import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Direction
import com.arth.core.Holding
import com.arth.core.LedgerState
import com.arth.core.Txn
import com.arth.core.engine.GoalFinder
import kotlin.math.abs

/**
 * Which mutual fund a SIP or purchase payment went to.
 *
 * Bank messages rarely name the fund (a SIP bought through Groww or Zerodha is a debit to ICCL or "BSE"), but the
 * statement lists every purchase with its date and amount. A bank debit and a statement purchase of the same amount
 * (less stamp duty) within a few days are the same money. Later payments of the same amount to the same payee are the
 * same SIP. Payments that name a fund house ("HDFC Mutual Fund") are linked to that house when nothing better is known.
 */
object SipLinker {
    enum class How { STATEMENT, SAME_SIP, FUND_HOUSE }

    data class Link(val txnId: String, val isin: String?, val fundName: String, val amc: String?, val how: How)

    /** A regular investment: one fund (or fund house), its usual amount and day, and the payments that made it. */
    data class Sip(
        val isin: String?,
        val fundName: String,
        val amc: String?,
        val monthlyPaise: Long,
        val dayOfMonth: Int,
        val payments: List<Txn>,
        val payee: String,
        val accountId: String?,
        val how: How,
    ) {
        val lastPaidAt: Long get() = payments.maxOf { it.occurredAt }
        val totalPaise: Long get() = payments.sumOf { it.amountPaise }
    }

    private val investWords = Regex("(?i)\\b(sip|mutual ?fund|\\bmf\\b|iccl|indian clearing|bse ?star|bse ltd|nse clearing|nsccl|groww|zerodha|coin|kuvera|paytm money|cams|kfin|amc|nach|ach d)\\b")
    private const val DAY = 24L * 3600 * 1000

    /** Debits that look like money going into investments. */
    fun candidates(state: LedgerState): List<Txn> {
        val goalKeys = GoalFinder.linkedKeys(state)
        return state.txns.filter { t ->
            t.direction == Direction.DEBIT && (
                Categories.get(t.categoryId).group == CategoryGroup.SAVING && t.categoryId != "savings_transfer" ||
                    investWords.containsMatchIn(t.payee + " " + (t.vpa ?: "")) && t.categoryId != "card_payment" ||
                    t.counterpartyKey in goalKeys && investWords.containsMatchIn(t.payee + " " + (t.rawText ?: "")))
        }
    }

    private fun fundOf(state: LedgerState, isin: String): Holding? = state.portfolio?.holdings?.firstOrNull { it.isin == isin }
    private fun nameOf(h: Holding?, isin: String) = h?.let { Names.scheme(it.name).first } ?: isin

    fun links(state: LedgerState): Map<String, Link> {
        val pf = state.portfolio ?: return emptyMap()
        val debits = candidates(state).sortedBy { it.occurredAt }
        val out = LinkedHashMap<String, Link>()

        // 1. Statement purchase ↔ bank debit: same amount (stamp duty is 0.005%), statement date 0–10 days after the debit.
        for (c in pf.txns.filter { it.kind == CasTxnKind.SIP || it.kind == CasTxnKind.PURCHASE }) {
            val best = debits.filter { it.id !in out }
                .filter { abs(it.amountPaise - c.amountPaise) <= maxOf(200L, it.amountPaise / 300) }
                .filter { c.date - it.occurredAt in -2 * DAY..10 * DAY }
                .minByOrNull { abs(c.date - it.occurredAt) + abs(it.amountPaise - c.amountPaise) * 1000 } ?: continue
            val h = fundOf(state, c.isin)
            out[best.id] = Link(best.id, c.isin, nameOf(h, c.isin), h?.amc, How.STATEMENT)
        }

        // 2. The same SIP in other months: same payee, amount within 1%, already linked once.
        val known = out.values.filter { it.how == How.STATEMENT }.mapNotNull { l -> debits.firstOrNull { it.id == l.txnId }?.let { it to l } }
        for (t in debits) {
            if (t.id in out) continue
            val match = known.filter { (k, _) -> k.counterpartyKey == t.counterpartyKey && abs(k.amountPaise - t.amountPaise) <= k.amountPaise / 100 }
                .minByOrNull { (k, _) -> abs(k.occurredAt - t.occurredAt) } ?: continue
            out[t.id] = match.second.copy(txnId = t.id, how = How.SAME_SIP)
        }

        // 3. A payment that names a fund house: its only fund there, or just the house.
        for (t in debits) {
            if (t.id in out) continue
            val amc = Names.fundHouse(t.payee) ?: continue
            val funds = pf.holdings.filter { it.amc == amc && it.type == AssetType.MUTUAL_FUND }
            val only = funds.singleOrNull()
            out[t.id] = Link(t.id, only?.isin, only?.let { Names.scheme(it.name).first } ?: "$amc Mutual Fund", amc, How.FUND_HOUSE)
        }
        return out
    }

    /** SIPs seen in the last 13 months, largest first. Unlinked recurring investment payments are listed too, without a fund. */
    fun sips(state: LedgerState, now: Long): List<Sip> {
        val links = links(state)
        val since = now - 400 * DAY
        val recent = candidates(state).filter { it.occurredAt >= since }
        val grouped = recent.groupBy { t -> links[t.id]?.let { l -> "f:" + (l.isin ?: l.amc ?: l.fundName) } ?: "p:" + t.counterpartyKey + ":" + t.amountPaise / 100_00 }
        return grouped.mapNotNull { (key, list) ->
            val months = list.map { java.time.Instant.ofEpochMilli(it.occurredAt).atZone(java.time.ZoneId.of("Asia/Kolkata")).let { d -> d.year * 12 + d.monthValue } }.toSet()
            val l = links[list.first().id]
            if (l == null && months.size < 2) return@mapNotNull null
            val amounts = list.map { it.amountPaise }.sorted()
            val days = list.map { java.time.Instant.ofEpochMilli(it.occurredAt).atZone(java.time.ZoneId.of("Asia/Kolkata")).dayOfMonth }.sorted()
            Sip(
                isin = l?.isin, fundName = l?.fundName ?: "Fund not known yet", amc = l?.amc,
                monthlyPaise = amounts[amounts.size / 2], dayOfMonth = days[days.size / 2],
                payments = list.sortedByDescending { it.occurredAt }, payee = list.first().payee,
                accountId = list.first().accountId, how = l?.how ?: How.SAME_SIP,
            ).takeIf { key.isNotEmpty() }
        }.sortedWith(compareBy<Sip> { it.isin == null && it.amc == null }.thenByDescending { it.monthlyPaise })
    }
}
