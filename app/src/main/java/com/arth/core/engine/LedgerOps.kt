package com.arth.core.engine

import com.arth.core.AlertStatus
import com.arth.core.Budget
import com.arth.core.CategoryRule
import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.Goal
import com.arth.core.LedgerState
import com.arth.core.Source
import com.arth.core.TaxTag
import com.arth.core.Txn
import com.arth.core.TxnStatus
import java.util.UUID

/** Everything a person can do to their ledger. All pure: state in, state out. */
object LedgerOps {
    fun confirm(state: LedgerState, txnId: String, categoryId: String, always: Boolean, taxTag: TaxTag? = null): LedgerState {
        val t = state.txn(txnId) ?: return state
        val updated = t.copy(
            categoryId = categoryId,
            status = TxnStatus.CONFIRMED,
            taxTag = taxTag ?: if (t.categoryId != categoryId) Categorizer.tagFor(categoryId, t.payee) else t.taxTag,
        )
        var rules = state.rules
        if (always) {
            rules = rules.filterNot { it.counterpartyKey == t.counterpartyKey } + CategoryRule(t.counterpartyKey, categoryId)
        }
        // A rule also re-files other unreviewed payments to the same payee.
        val txns = state.txns.map {
            when {
                it.id == txnId -> updated
                always && it.counterpartyKey == t.counterpartyKey && it.status == TxnStatus.NEEDS_REVIEW ->
                    it.copy(categoryId = categoryId, status = TxnStatus.CONFIRMED, taxTag = updated.taxTag)
                else -> it
            }
        }
        return state.copy(txns = txns, rules = rules)
    }

    fun setTaxTag(state: LedgerState, txnId: String, tag: TaxTag): LedgerState =
        state.copy(txns = state.txns.map { if (it.id == txnId) it.copy(taxTag = tag) else it })

    fun delete(state: LedgerState, txnId: String): LedgerState {
        val s = TransferMatcher.unlink(state, txnId)
        return s.copy(txns = s.txns.filterNot { it.id == txnId }, alerts = s.alerts.filterNot { it.txnId == txnId })
    }

    fun setAlertStatus(state: LedgerState, alertId: String, status: AlertStatus): LedgerState {
        val alert = state.alerts.firstOrNull { it.id == alertId } ?: return state
        var next = state.copy(alerts = state.alerts.map { if (it.id == alertId) it.copy(status = status) else it })
        // "This was me" makes the payee known, so the same payee is not flagged again.
        if (status == AlertStatus.SAFE && alert.txnId != null) {
            val t = state.txn(alert.txnId)
            if (t != null && next.rules.none { it.counterpartyKey == t.counterpartyKey }) {
                next = next.copy(rules = next.rules + CategoryRule(t.counterpartyKey, t.categoryId))
            }
        }
        return next
    }

    fun setBudget(state: LedgerState, categoryId: String, plannedPaise: Long): LedgerState {
        val others = state.budgets.filterNot { it.categoryId == categoryId }
        return state.copy(budgets = if (plannedPaise > 0) others + Budget(categoryId, plannedPaise) else others)
    }

    fun upsertGoal(state: LedgerState, goal: Goal): LedgerState =
        state.copy(goals = state.goals.filterNot { it.id == goal.id } + goal)

    fun addManual(state: LedgerState, amountPaise: Long, direction: Direction, payee: String, categoryId: String, at: Long): LedgerState {
        val t = Txn(
            id = UUID.randomUUID().toString(), accountId = null, amountPaise = amountPaise, direction = direction,
            channel = Channel.CASH, occurredAt = at, payee = payee.ifBlank { "Cash" }, vpa = null, reference = null,
            categoryId = categoryId, status = TxnStatus.CONFIRMED, sources = setOf(Source.MANUAL), confidence = 1.0,
            taxTag = Categorizer.tagFor(categoryId, payee),
        )
        return state.copy(txns = state.txns + t)
    }

    /** Deletes stored message text once its retention period is over. */
    fun purgeExpiredRawText(state: LedgerState, now: Long): LedgerState {
        if (state.txns.none { it.rawExpiresAt != null && it.rawExpiresAt <= now }) return state
        return state.copy(txns = state.txns.map {
            if (it.rawExpiresAt != null && it.rawExpiresAt <= now) it.copy(rawText = null, rawExpiresAt = null) else it
        })
    }

    fun confirmAccount(state: LedgerState, accountId: String, mine: Boolean): LedgerState =
        if (mine) state.copy(accounts = state.accounts.map { if (it.id == accountId) it.copy(confirmed = true) else it })
        else state.copy(
            accounts = state.accounts.filterNot { it.id == accountId },
            txns = state.txns.filterNot { it.accountId == accountId },
        )
}
