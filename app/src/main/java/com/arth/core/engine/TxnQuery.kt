package com.arth.core.engine

import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Txn
import java.time.LocalDate
import java.time.YearMonth

/** The Payments tab: one month's payments, filtered by kind, category, account and text. */
object TxnQuery {
    enum class Kind { ALL, SPENT, RECEIVED, TRANSFERS }

    data class Filter(
        val month: YearMonth,
        val kind: Kind = Kind.ALL,
        /** Empty = every category. */
        val categories: Set<String> = emptySet(),
        val accountId: String? = null,
        val text: String = "",
    )

    data class DayGroup(val date: LocalDate, val txns: List<Txn>, val spentPaise: Long, val receivedPaise: Long)

    /** A category chip: how much went to it this month (within the chosen kind) and how many payments. */
    data class CategoryCount(val categoryId: String, val paise: Long, val count: Int)

    data class Result(
        val groups: List<DayGroup>,
        val count: Int,
        val spentPaise: Long,
        val receivedPaise: Long,
        /** For the category chips: ignores the category filter so every chip stays visible. */
        val categories: List<CategoryCount>,
    )

    fun kindOf(t: Txn): Kind {
        val group = Categories.get(t.categoryId).group
        return when {
            group == CategoryGroup.TRANSFER || t.linkedTxnId != null -> Kind.TRANSFERS
            t.direction == Direction.CREDIT -> Kind.RECEIVED
            else -> Kind.SPENT
        }
    }

    /** Counts as spending: needs, wants and money put into savings/investments. */
    private fun spent(t: Txn) = t.direction == Direction.DEBIT && kindOf(t) == Kind.SPENT
    private fun received(t: Txn) = t.direction == Direction.CREDIT && kindOf(t) == Kind.RECEIVED

    fun run(state: LedgerState, f: Filter): Result {
        val needle = f.text.trim().lowercase()
        val base = BudgetEngine.monthTxns(state, f.month).filter { t ->
            (f.kind == Kind.ALL || kindOf(t) == f.kind) &&
                (f.accountId == null || t.accountId == f.accountId) &&
                (needle.isEmpty() || t.payee.lowercase().contains(needle) || (t.vpa?.contains(needle) == true) ||
                    Categories.name(t.categoryId).lowercase().contains(needle) || t.note.lowercase().contains(needle))
        }
        val categories = base.groupBy { it.categoryId }
            .map { (id, list) -> CategoryCount(id, list.sumOf { it.amountPaise }, list.size) }
            .sortedByDescending { it.paise }
        val shown = if (f.categories.isEmpty()) base else base.filter { it.categoryId in f.categories }
        val groups = shown.sortedByDescending { it.occurredAt }
            .groupBy { Time.date(it.occurredAt) }
            .map { (d, list) -> DayGroup(d, list, list.filter(::spent).sumOf { it.amountPaise }, list.filter(::received).sumOf { it.amountPaise }) }
        return Result(groups, shown.size, shown.filter(::spent).sumOf { it.amountPaise }, shown.filter(::received).sumOf { it.amountPaise }, categories)
    }
}
