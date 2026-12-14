package com.arth.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.Categories
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.TxnStatus
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.Time
import com.arth.core.engine.TxnQuery
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** ‹ December 2026 › with the day count; shared by Home and Payments, which follow the same month. */
@Composable
fun MonthSwitcher(nav: Nav, sub: String? = null, trailing: @Composable () -> Unit = {}) {
    val current = YearMonth.now()
    val month = nav.month
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { nav.month = month.minusMonths(1) }) { Icon(Icons.Filled.KeyboardArrowLeft, "Previous month", tint = C.ink) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Time.monthLabel(month), style = Title.copy(fontSize = 20.sp))
            Text(sub ?: if (month == current) "Day ${java.time.LocalDate.now().dayOfMonth} of ${month.lengthOfMonth()}" else "Full month", style = Small)
        }
        IconButton(onClick = { if (month.isBefore(current)) nav.month = month.plusMonths(1) }, enabled = month.isBefore(current)) {
            Icon(Icons.Filled.KeyboardArrowRight, "Next month", tint = if (month.isBefore(current)) C.ink else C.border)
        }
        trailing()
    }
}

/** A quarter or a year: arrows move one period; the close button goes back to the month. */
@Composable
fun SpanSwitcher(span: com.arth.core.engine.Span, sub: String, onShift: (Int) -> Unit, onClose: (() -> Unit)? = null) {
    val now = System.currentTimeMillis()
    val canNext = span.toMs <= now
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onShift(-1) }) { Icon(Icons.Filled.KeyboardArrowLeft, "Previous", tint = C.ink) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(span.shortName, style = Title.copy(fontSize = 20.sp))
            Text(sub, style = Small)
        }
        IconButton(onClick = { if (canNext) onShift(1) }, enabled = canNext) {
            Icon(Icons.Filled.KeyboardArrowRight, "Next", tint = if (canNext) C.ink else C.border)
        }
        if (onClose != null) TextButton(onClick = onClose) { Text("Month", color = C.green) }
    }
}

/** Every payment of the selected month, filtered by kind and category, grouped by day. */
@Composable
fun PaymentsScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val f = nav.paymentFilter
    val month = nav.month
    val result = TxnQuery.run(state, TxnQuery.Filter(month, f.kind, f.categories, accountId = f.accountId, text = f.text, subcategory = f.subcategory, span = f.span))
    val toReview = BudgetEngine.monthTxns(state, month).count { it.status == TxnStatus.NEEDS_REVIEW }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            val sp = f.span
            if (sp == null) MonthSwitcher(nav, sub = "${result.count} payment${if (result.count == 1) "" else "s"}")
            else SpanSwitcher(sp, sub = "${sp.label} · ${result.count} payment${if (result.count == 1) "" else "s"}",
                onShift = { nav.paymentFilter = f.copy(span = com.arth.core.engine.Periods.shift(sp, it)) },
                onClose = { nav.paymentFilter = f.copy(span = null) })
        }

        // Totals for what is shown.
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Spent", Money.format(result.spentPaise), C.ink, Modifier.weight(1f))
                Stat("Received", Money.format(result.receivedPaise), C.green, Modifier.weight(1f))
            }
        }

        // Kind: All / Spent / Received / Transfers.
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(TxnQuery.Kind.ALL to "All", TxnQuery.Kind.SPENT to "Spent", TxnQuery.Kind.RECEIVED to "Received", TxnQuery.Kind.TRANSFERS to "Transfers").forEach { (k, label) ->
                    val sel = f.kind == k
                    Text(
                        label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else C.ink,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) C.green else C.card)
                            .border(1.dp, if (sel) C.green else C.border, RoundedCornerShape(50))
                            .clickable { nav.paymentFilter = f.copy(kind = k, categories = emptySet(), subcategory = null) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }

        // Search.
        item {
            OutlinedTextField(
                f.text, { nav.paymentFilter = f.copy(text = it) },
                placeholder = { Text("Search payee, UPI ID or category") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = C.muted) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = C.card, focusedContainerColor = C.card,
                    unfocusedBorderColor = C.border, focusedBorderColor = C.green),
            )
        }

        // Category filter: tap to show only that category (tap more than one to combine).
        if (result.categories.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Filter by category", style = Small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    if (f.categories.isNotEmpty()) Text("Clear", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.clickable { nav.paymentFilter = f.copy(categories = emptySet(), subcategory = null) }.padding(4.dp))
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(result.categories, key = { it.categoryId }) { c ->
                        val sel = c.categoryId in f.categories
                        CategoryFilterChip(c, sel) {
                            nav.paymentFilter = f.copy(categories = if (sel) f.categories - c.categoryId else f.categories + c.categoryId, subcategory = null)
                        }
                    }
                }
            }
        }

        // One category chosen: its sub-categories (Electricity, Mobile recharge…).
        if (result.subcategories.size > 1 || result.subcategories.any { it.categoryId.isNotEmpty() }) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(result.subcategories, key = { "sub-" + it.categoryId }) { s ->
                    val sel = f.subcategory == s.categoryId
                    val sc = com.arth.core.Subcategories.get(s.categoryId)
                    Text(
                        "${sc?.icon ?: "•"} ${sc?.name ?: "Not set"} · ${Money.format(s.paise)}",
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else C.ink,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) C.green else C.card)
                            .border(1.dp, if (sel) C.green else C.border, RoundedCornerShape(50))
                            .clickable { nav.paymentFilter = f.copy(subcategory = if (sel) null else s.categoryId) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Filtered to one account (from Accounts).
        f.accountId?.let { id ->
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Only ${state.account(id)?.let { accountLabel(it) } ?: "one account"}", style = Small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    Text("Show all", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.clickable { nav.paymentFilter = f.copy(accountId = null) }.padding(4.dp))
                }
            }
        }

        if (toReview > 0) item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.amberTint).clickable { nav.go(Screen.Review(null)) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$toReview payment${if (toReview == 1) "" else "s"} this month need a category check", style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f))
                Text("Review", style = Body.copy(color = C.amberInk, fontWeight = FontWeight.SemiBold))
            }
        }

        if (result.groups.isEmpty()) item {
            Panel {
                Text(if (f.categories.isEmpty() && f.text.isBlank()) "No payments in ${Time.monthLabel(month)}" else "Nothing matches this filter", style = Label)
                Text("Try another month, or clear the filters.", style = Body.copy(color = C.muted))
                if (f != PaymentFilter()) TextButton(onClick = { nav.paymentFilter = PaymentFilter() }) { Text("Clear filters", color = C.green) }
            }
        }

        result.groups.forEach { g ->
            item(key = g.date.toString()) {
                Row(Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.Bottom) {
                    Text(
                        g.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + ", " + g.date.dayOfMonth + " " +
                            g.date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                        style = Small.copy(fontWeight = FontWeight.SemiBold, color = C.ink), modifier = Modifier.weight(1f),
                    )
                    val parts = listOfNotNull(
                        g.spentPaise.takeIf { it > 0 }?.let { "−" + Money.format(it) },
                        g.receivedPaise.takeIf { it > 0 }?.let { "+" + Money.format(it) },
                    )
                    if (parts.isNotEmpty()) Text(parts.joinToString("  "), style = Small)
                }
            }
            item(key = g.date.toString() + "-list") {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                    g.txns.forEachIndexed { i, t ->
                        TxnRow(t, showDate = false) { nav.go(Screen.Txn(t.id)) }
                        if (i < g.txns.lastIndex) HorizontalDivider(color = C.divider)
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(c: TxnQuery.CategoryCount, selected: Boolean, onClick: () -> Unit) {
    val color = categoryColor(c.categoryId)
    Column(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) color.copy(alpha = 0.22f).compositeOver(Color.White) else categoryTint(c.categoryId))
            .border(if (selected) 1.5.dp else 0.dp, if (selected) color else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(Categories.icon(c.categoryId), fontSize = 14.sp)
            Text(Categories.name(c.categoryId), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${Money.format(c.paise)} · ${c.count}", fontSize = 11.sp, color = C.muted)
    }
}
