package com.arth.core.engine

import com.arth.core.AccountType
import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Txn
import com.arth.core.TxnStatus
import kotlin.math.abs

/**
 * Money moving between the person's own accounts is neither spending nor income. Paying a ₹10,000 card bill
 * from savings shows up twice (a debit in savings, a credit on the card); this pairs the two legs and files both
 * as a transfer, so the month's totals count the card purchases once and the bill payment not at all.
 */
object TransferMatcher {
    private const val WINDOW = 3 * Time.DAY
    private val transferCategories = setOf("card_payment", "savings_transfer")

    fun isTransfer(t: Txn) = Categories.get(t.categoryId).group == CategoryGroup.TRANSFER

    /** Looks for the other leg of [txnId]; links both when found. */
    fun linkFor(state: LedgerState, txnId: String): LedgerState {
        val t = state.txn(txnId) ?: return state
        if (t.linkedTxnId != null) return state
        val other = findCounterpart(state, t) ?: return state
        return link(state, t, other)
    }

    /** Re-checks every unlinked payment, e.g. after a bulk import. */
    fun linkAll(state: LedgerState): LedgerState {
        var s = state
        for (t in state.txns.sortedBy { it.occurredAt }) {
            if (s.txn(t.id)?.linkedTxnId == null) s = linkFor(s, t.id)
        }
        return s
    }

    private fun findCounterpart(state: LedgerState, t: Txn): Txn? {
        val accT = state.account(t.accountId)
        val candidates = state.txns.filter { o ->
            o.id != t.id && o.linkedTxnId == null && o.direction != t.direction && o.amountPaise == t.amountPaise &&
                abs(o.occurredAt - t.occurredAt) <= WINDOW
        }
        if (candidates.isEmpty()) return null

        // 1. The same bank reference on a debit and a credit is one transfer (IMPS/NEFT between own accounts).
        if (t.reference != null) candidates.firstOrNull { it.reference == t.reference }?.let { return it }

        val tStrong = t.categoryId in transferCategories || accT?.type == AccountType.CREDIT_CARD
        return candidates.filter { o ->
            val accO = state.account(o.accountId)
            val differentOwnAccounts = t.accountId != null && o.accountId != null && t.accountId != o.accountId
            val oStrong = o.categoryId in transferCategories || accO?.type == AccountType.CREDIT_CARD
            // Never turn real income or a refund into a transfer, or a known merchant purchase.
            val credit = if (t.direction == Direction.CREDIT) t else o
            val debit = if (t.direction == Direction.DEBIT) t else o
            val creditOk = credit.categoryId !in setOf("salary", "refund")
            val debitOk = debit.categoryId in setOf("other", "family", "card_payment", "savings_transfer") ||
                debit.status == TxnStatus.NEEDS_REVIEW
            val sameAccount = t.accountId != null && t.accountId == o.accountId
            // Without a card or transfer signal, only near-instant moves of real size count (own IMPS/UPI transfers),
            // so a friend paying back the same amount later is not mistaken for a transfer.
            val weakOk = differentOwnAccounts && abs(o.occurredAt - t.occurredAt) <= Time.HOUR && t.amountPaise >= 1_000_00
            !sameAccount && creditOk && debitOk && (tStrong || oStrong || weakOk)
        }.minByOrNull { abs(it.occurredAt - t.occurredAt) }
    }

    private fun link(state: LedgerState, a: Txn, b: Txn): LedgerState {
        val card = state.account(a.accountId)?.type == AccountType.CREDIT_CARD ||
            state.account(b.accountId)?.type == AccountType.CREDIT_CARD ||
            a.categoryId == "card_payment" || b.categoryId == "card_payment"
        val cat = if (card) "card_payment" else "savings_transfer"
        return state.copy(txns = state.txns.map {
            when (it.id) {
                a.id -> it.copy(categoryId = cat, linkedTxnId = b.id, status = TxnStatus.CONFIRMED, taxTag = com.arth.core.TaxTag.NONE)
                b.id -> it.copy(categoryId = cat, linkedTxnId = a.id, status = TxnStatus.CONFIRMED, taxTag = com.arth.core.TaxTag.NONE)
                else -> it
            }
        })
    }

    /** "This is not a transfer": separates the two legs and sends both to review. */
    fun unlink(state: LedgerState, txnId: String): LedgerState {
        val t = state.txn(txnId) ?: return state
        val otherId = t.linkedTxnId ?: return state
        return state.copy(txns = state.txns.map {
            if (it.id == t.id || it.id == otherId) it.copy(
                linkedTxnId = null,
                categoryId = if (it.direction == Direction.CREDIT) "income_other" else "other",
                status = TxnStatus.NEEDS_REVIEW,
            ) else it
        })
    }

    /** Money moved between own accounts in a month: shown so the person knows why it is not counted. */
    fun monthTotal(state: LedgerState, month: java.time.YearMonth): Long =
        BudgetEngine.monthTxns(state, month).filter { isTransfer(it) && it.direction == Direction.DEBIT }.sumOf { it.amountPaise }
}
