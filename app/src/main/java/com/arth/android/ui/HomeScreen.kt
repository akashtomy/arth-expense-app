package com.arth.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.AlertStatus
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Severity
import com.arth.core.TxnStatus
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.Time

@Composable
fun HomeScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val now = System.currentTimeMillis()
    val month = Time.month(now)
    val summary = BudgetEngine.summary(state, month)
    val safe = BudgetEngine.safeToSpend(state, now)
    val openAlerts = state.alerts.filter { it.status == AlertStatus.OPEN && it.severity != Severity.LOW }.sortedByDescending { it.createdAt }
    val review = state.txns.count { it.status == TxnStatus.NEEDS_REVIEW }
    val recent = state.txns.sortedByDescending { it.occurredAt }.take(12)
    var showAdd by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Header("Your month", subtitle = Time.monthLabel(month)) { Pill("On this phone") }
            }
            items(openAlerts.take(2), key = { it.id }) { a ->
                val high = a.severity == Severity.HIGH
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (high) C.redTint else C.amberTint)
                        .clickable { nav.go(Screen.AlertDetail(a.id)) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = if (high) C.red else C.amberInk)
                    Text(
                        (if (high) "High risk: " else "Check: ") + a.title + " " + (a.reasons.firstOrNull() ?: ""),
                        style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f), maxLines = 3,
                    )
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.green).clickable { nav.replaceAll(Screen.Budget) }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("SAFE TO SPEND TODAY", color = Color(0xFFCDE7DA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (safe.flexiblePlannedPaise > 0) Money.format(safe.todayPaise) else "Set a budget", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                    if (safe.flexiblePlannedPaise > 0) {
                        Bar((safe.flexibleSpentPaise.toFloat() / safe.flexiblePlannedPaise), color = Color.White, track = Color(0xFF2E8564), height = 8)
                        Text("${Money.format(safe.flexibleSpentPaise)} of ${Money.format(safe.flexiblePlannedPaise)} flexible budget used · ${safe.daysLeft} days left",
                            color = Color(0xFFE3F1EA), fontSize = 12.sp)
                    } else {
                        Text("Tap to plan your month", color = Color(0xFFE3F1EA), fontSize = 12.sp)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("In", Money.format(summary.incomePaise), C.ink, Modifier.weight(1f))
                    Stat("Out", Money.format(summary.spendPaise), C.ink, Modifier.weight(1f))
                    Stat("Saved", Money.format(summary.savedPaise), C.green, Modifier.weight(1f))
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.card)
                        .clickable { nav.go(Screen.Monthly(month.toString())) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Monthly report", style = Body.copy(fontWeight = FontWeight.SemiBold))
                        Text("Scan a month's messages and see where the money went", style = Small)
                    }
                    Text("Open", color = C.green, fontWeight = FontWeight.SemiBold)
                }
            }
            if (review > 0) item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.amberTint).clickable { nav.go(Screen.Review(null)) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("$review payment${if (review == 1) "" else "s"} need a quick look", style = Body, modifier = Modifier.weight(1f))
                    Text("Review", color = C.amberInk, fontWeight = FontWeight.SemiBold)
                }
            }
            item { SectionTitle("Recent", trailing = "Sorted automatically") }
            if (recent.isEmpty()) item {
                Panel {
                    Text("No payments yet", style = Label)
                    Text("They appear here as your bank and UPI alerts arrive. You can also paste a bank SMS with the + button to try it.", style = Body.copy(color = C.muted))
                }
            } else item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                    recent.forEachIndexed { i, t ->
                        TxnRow(t) { nav.go(Screen.Review(t.id)) }
                        if (i < recent.lastIndex) HorizontalDivider(color = C.divider)
                    }
                }
            }
            if (state.txns.size > recent.size) item {
                TextButton(onClick = { nav.go(Screen.AllTxns) }, modifier = Modifier.fillMaxWidth()) { Text("See all ${state.txns.size} payments", color = C.green) }
            }
        }
        FloatingActionButton(
            onClick = { showAdd = true }, containerColor = C.green, contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Filled.Add, contentDescription = "Add a payment") }
    }
    if (showAdd) AddChoiceDialog(
        onDismiss = { showAdd = false },
        onManual = { showAdd = false; nav.go(Screen.TestMessage(null)) },
        repo = repo,
    )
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item { Header("All payments", subtitle = "${list.size} on this phone", onBack = { nav.back() }) }
        items(list, key = { it.id }) { t ->
            Column(Modifier.background(C.card)) {
                TxnRow(t) { nav.go(Screen.Review(t.id)) }
                HorizontalDivider(color = C.divider)
            }
        }
    }
}
