package com.arth.android.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.AlertStatus
import com.arth.core.Categories
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Severity
import com.arth.core.TxnStatus
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.Overview
import com.arth.core.engine.Time
import com.arth.core.engine.TxnQuery
import com.arth.core.engine.LedgerOps

@Composable
fun HomeScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val now = System.currentTimeMillis()
    val current = Time.month(now)
    val month = nav.month
    val o = Overview.build(state, month, now)
    val openAlerts = state.alerts.filter { it.status == AlertStatus.OPEN && it.severity != Severity.LOW }.sortedByDescending { it.createdAt }
    val flaggedThisMonth = BudgetEngine.monthTxns(state, month)
        .filter { t -> state.alerts.any { it.txnId == t.id && it.status == AlertStatus.OPEN && it.severity == Severity.HIGH } }
        .sumOf { it.amountPaise }
    val review = state.txns.count { it.status == TxnStatus.NEEDS_REVIEW }
    val recent = BudgetEngine.monthTxns(state, month).sortedByDescending { it.occurredAt }.take(6)
    val monthName = month.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
    var showAdd by remember { mutableStateOf(false) }
    var addCard by remember { mutableStateOf(false) }
    val spentFilter = PaymentFilter(kind = TxnQuery.Kind.SPENT)

    Box(Modifier.fillMaxSize()) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val unseenNotes = androidx.compose.runtime.remember(state.settings.seenVersion) { ReleaseNotes.unseen(ctx, state) }
        // A first install starts with the notes already seen.
        androidx.compose.runtime.LaunchedEffect(state.settings.onboarded) {
            if (state.settings.onboarded && state.settings.seenVersion.isEmpty())
                repo.update { com.arth.core.engine.LedgerOps.markSeen(it, com.arth.app.BuildConfig.VERSION_NAME) }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Month switcher.
            item {
                MonthSwitcher(nav, sub = if (o.isCurrentMonth) "Day ${o.dayOfMonth} of ${month.lengthOfMonth()} · on this phone" else "Full month") {
                    IconButton(onClick = { nav.go(Screen.Privacy) }) { Icon(Icons.Filled.Lock, "Privacy and settings", tint = C.muted) }
                }
            }

            // Once after an update: what changed.
            if (unseenNotes.isNotEmpty()) item {
                Panel(color = C.greenTint, borderColor = C.greenTint, onClick = { nav.go(Screen.WhatsNew) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("✨ Updated to ${unseenNotes.first().version}", style = Label)
                            Text(unseenNotes.first().groups.firstOrNull()?.items?.take(2)?.joinToString(" · ") { it.substringBefore(':').take(60) } ?: "See what's new", style = Small, maxLines = 2)
                        }
                        Text("See what's new", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
                    }
                }
            }

            if (o.isCurrentMonth) items(openAlerts.take(2), key = { it.id }) { a ->
                val high = a.severity == Severity.HIGH
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (high) C.redTint else C.amberTint)
                        .clickable { nav.go(Screen.AlertDetail(a.id)) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = if (high) C.red else C.amberInk)
                    Text((if (high) "High risk: " else "Check: ") + a.title + " " + (a.reasons.firstOrNull() ?: ""),
                        style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f), maxLines = 3)
                }
            }

            // Hero: spend and pace.
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.green).clickable { nav.payments(month, spentFilter) }.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("SPENT IN ${monthName.uppercase()}", color = Color(0xFFCDE7DA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(Money.format(o.spendPaise), color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.SemiBold)
                    o.paceDeltaPaise?.let { d ->
                        val prevLabel = if (o.isCurrentMonth) "by ${o.dayOfMonth} ${shortMonth(month.minusMonths(1))}" else "in ${shortMonth(month.minusMonths(1))}"
                        val more = d > 0
                        Text(
                            (if (more) "▲ ${Money.format(d)} more" else "▼ ${Money.format(-d)} less") + " than $prevLabel",
                            color = if (more) Color(0xFFFFE2B8) else Color(0xFFCDF3DF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (flaggedThisMonth > 0) Text("Includes ${Money.format(flaggedThisMonth)} flagged as suspicious", color = Color(0xFFFFD2CC), fontSize = 12.sp)
                    val count = BudgetEngine.monthTxns(state, month).count { TxnQuery.kindOf(it) == TxnQuery.Kind.SPENT }
                    if (count > 0) Text("$count payments · ${Money.format(o.spendPaise / (if (o.isCurrentMonth) o.dayOfMonth else month.lengthOfMonth()).coerceAtLeast(1))} a day on average · Tap to see them",
                        color = Color(0xFFE3F1EA), fontSize = 12.sp)
                }
            }

            // Income, saved, left over.
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("Income", Money.format(o.incomePaise), C.ink, Modifier.weight(1f).clickable { nav.payments(month, PaymentFilter(kind = TxnQuery.Kind.RECEIVED)) })
                    Stat("Saved", Money.format(o.savedPaise), C.green, Modifier.weight(1f).clickable { nav.payments(month, PaymentFilter(categories = setOf("investments"))) })
                    val left = o.incomePaise - o.spendPaise - o.savedPaise
                    Stat("Left over", Money.format(left), if (left < 0) C.red else C.ink, Modifier.weight(1f))
                }
            }

            // Available balance.
            if (o.balances.isNotEmpty() && o.isCurrentMonth) item {
                Panel {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text("AVAILABLE BALANCE", style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp))
                            Text(Money.format(o.totalBalancePaise), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
                        }
                        Text("${o.balances.size} account${if (o.balances.size == 1) "" else "s"}", style = Small)
                    }
                    o.balances.forEach { b ->
                        HorizontalDivider(color = C.divider)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(accountLabel(b.account), style = Body)
                                Text(
                                    if (b.movesSince == 0) "Bank balance on ${Time.day(b.reportedAt)}"
                                    else "Estimated: ${Time.day(b.reportedAt)} balance + ${b.movesSince} payment${if (b.movesSince == 1) "" else "s"} since",
                                    style = Small,
                                )
                            }
                            Text(Money.format(b.estimatedPaise), style = Body.copy(fontWeight = FontWeight.SemiBold, color = if (b.estimatedPaise < 0) C.red else C.ink))
                        }
                    }
                    MealCardRows(o, nav, month) { addCard = true }
                }
            }
            if (o.isCurrentMonth && o.balances.isEmpty()) item {
                Panel { MealCardRows(o, nav, month) { addCard = true } }
            }

            // Investments from the CAS statement.
            if (o.isCurrentMonth) item {
                val pf = state.portfolio
                Panel(onClick = { nav.go(Screen.Investments) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("📈 INVESTMENTS", style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp))
                            if (pf != null) {
                                Text(Money.format(pf.totalPaise), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
                                Text("Stocks, ETFs and funds · as on ${Time.day(pf.asOf)}", style = Small)
                            } else Text("See all your stocks and mutual funds from your monthly CAS statement", style = Body.copy(fontSize = 13.sp))
                        }
                        Text(if (pf != null) "Open" else "Set up", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
                    }
                }
            }

            if (!o.hasData) item {
                Panel {
                    Text("No payments in ${Time.monthLabel(month)} yet", style = Label)
                    Text("Scan this month's messages from the Monthly report, or wait for bank alerts to arrive.", style = Body.copy(color = C.muted))
                    TextButton(onClick = { nav.go(Screen.Monthly(month.toString())) }) { Text("Open monthly report", color = C.green) }
                }
            }

            // Pace chart.
            if (o.hasData) item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Spending pace", style = Label, modifier = Modifier.weight(1f))
                        o.prevMonthTotalPaise?.let { Text("${shortMonth(month.minusMonths(1))} total ${Money.compact(it)}", style = Small) }
                    }
                    PaceChart(o.cumulative, o.prevCumulative, month.lengthOfMonth(), month)
                }
            }

            // Top 3 categories.
            if (o.top.isNotEmpty()) item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Top categories", style = Label, modifier = Modifier.weight(1f))
                        Text("vs ${shortMonth(month.minusMonths(1))} · tap to see payments", style = Small)
                    }
                    o.top.forEachIndexed { i, c ->
                        Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { nav.payments(month, PaymentFilter(categories = setOf(c.categoryId))) }.padding(top = 6.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(categoryColor(c.categoryId).copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", color = categoryColor(c.categoryId), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CategoryTag(c.categoryId)
                                    Box(Modifier.weight(1f))
                                    DeltaChip(c.paise, c.prevPaise)
                                    Text(Money.format(c.paise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                                }
                                val budget = c.budgetPaise
                                if (budget != null && budget > 0) {
                                    Bar(c.paise.toFloat() / budget, color = if (c.paise > budget) C.red else categoryColor(c.categoryId))
                                    Text("${c.sharePct}% of spending · ${Money.format(c.paise)} of ${Money.format(budget)} budget", style = Small)
                                } else {
                                    Bar(c.sharePct / 100f, color = categoryColor(c.categoryId))
                                    Text("${c.sharePct}% of spending · ${Money.format(c.prevPaise)} last month", style = Small)
                                }
                            }
                        }
                    }
                }
            }

            // Category ring.
            if (o.shares.isNotEmpty()) item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Where it went", style = Label, modifier = Modifier.weight(1f))
                        Text("Tap a category", style = Small)
                    }
                    DonutWithLegend(o.shares, o.spendPaise, { id -> if (id == null) "Others" else Categories.name(id) }) { id ->
                        nav.payments(month, if (id == null) spentFilter else PaymentFilter(categories = setOf(id)))
                    }
                }
            }

            // Six months.
            if (o.trend.size >= 2) item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Month by month", style = Label, modifier = Modifier.weight(1f))
                        val avg = o.trend.filter { it.month != month || !o.isCurrentMonth }.map { it.spendPaise }.let { if (it.isEmpty()) 0L else it.sum() / it.size }
                        if (avg > 0) Text("Avg spend ${Money.compact(avg)}", style = Small)
                    }
                    TrendBars(o.trend, month) { m -> nav.month = m }
                }
            }

            // Bills coming up.
            if (o.upcoming.isNotEmpty()) item {
                Panel {
                    Text("Due in the next 10 days", style = Label)
                    o.upcoming.forEach { r ->
                        Row(Modifier.clickable { nav.payments(month.minusMonths(1), PaymentFilter(text = r.payee)) }.padding(vertical = 4.dp)) {
                            Text("${r.payee} · around the ${ordinal(r.dayOfMonth)}", style = Body, modifier = Modifier.weight(1f))
                            Text(Money.format(r.typicalPaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
            }

            if (o.transfersPaise > 0) item {
                Text("${Money.format(o.transfersPaise)} of card bill payments and transfers between your own accounts is not counted as spending or income.",
                    style = Small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickLink("Monthly report", "Scan & analyse", Modifier.weight(1f)) { nav.go(Screen.Monthly(month.toString())) }
                    if (review > 0) QuickLink("Review", "$review waiting", Modifier.weight(1f), highlight = true) { nav.go(Screen.Review(null)) }
                    else QuickLink("All payments", "Filter by category", Modifier.weight(1f)) { nav.payments(month) }
                }
            }

            if (recent.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("Recent in ${shortMonth(month)}", style = Label, modifier = Modifier.weight(1f))
                        Text("See all", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold), modifier = Modifier.clickable { nav.payments(month) }.padding(4.dp))
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                        recent.forEachIndexed { i, t ->
                            TxnRow(t) { nav.go(Screen.Txn(t.id)) }
                            if (i < recent.lastIndex) HorizontalDivider(color = C.divider)
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { showAdd = true }, containerColor = C.green, contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Filled.Add, contentDescription = "Add a payment") }
    }
    if (addCard) AddAccountDialog(onDismiss = { addCard = false }) { inst, type, last4, bal ->
        repo.update { LedgerOps.addAccount(it, inst, type, last4, bal, System.currentTimeMillis()).first }
        addCard = false
    }
    if (showAdd) AddChoiceDialog(
        onDismiss = { showAdd = false },
        onManual = { showAdd = false; nav.go(Screen.TestMessage(null)) },
        repo = repo,
    )
}

@Composable
private fun QuickLink(title: String, sub: String, modifier: Modifier, highlight: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(if (highlight) C.amberTint else C.card).clickable(onClick = onClick).padding(12.dp),
    ) {
        Text(title, style = Body.copy(fontWeight = FontWeight.SemiBold, color = if (highlight) C.amberInk else C.ink))
        Text(sub, style = Small)
    }
}

@Composable
fun Stat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(C.card).padding(10.dp)) {
        Text(label, style = Small)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

@Composable
fun AllTxnsScreen(state: LedgerState, nav: Nav) {
    val list = state.txns.sortedByDescending { it.occurredAt }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item { Header("All payments", subtitle = "${list.size} on this phone", onBack = { nav.back() }) }
        items(list, key = { it.id }) { t ->
            Column(Modifier.background(C.card)) {
                TxnRow(t) { nav.go(Screen.Txn(t.id)) }
                HorizontalDivider(color = C.divider)
            }
        }
    }
}

/** Meal card balances (food-only money) under the bank balance, or a prompt to add the card. */
@Composable
private fun MealCardRows(o: Overview, nav: Nav, month: java.time.YearMonth, onAdd: () -> Unit) {
    if (o.mealCards.isEmpty()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onAdd).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Have a Pluxee or Sodexo meal card?", style = Small, modifier = Modifier.weight(1f))
            Text("+ Add it", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
        }
        return
    }
    o.mealCards.forEach { b ->
        HorizontalDivider(color = C.divider)
        Row(Modifier.fillMaxWidth().clickable { nav.payments(month, PaymentFilter(text = b.account.institution)) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (b.account.last4.isBlank()) "${b.account.institution} meal wallet" else "${b.account.institution} meal card ••${b.account.last4}", style = Body)
                Text("Food only · not part of the balance above", style = Small)
            }
            Text(Money.format(b.estimatedPaise), style = Body.copy(fontWeight = FontWeight.SemiBold, color = categoryColor("meal_allowance")))
        }
    }
}
