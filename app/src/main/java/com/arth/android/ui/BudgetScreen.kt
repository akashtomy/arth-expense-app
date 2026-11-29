package com.arth.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import com.arth.android.data.Repository
import com.arth.core.Categories
import com.arth.core.Goal
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time

@Composable
fun BudgetScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val now = System.currentTimeMillis()
    val month = Time.month(now)
    val summary = BudgetEngine.summary(state, month)
    val envelopes = BudgetEngine.envelopes(state, month)
    val safe = BudgetEngine.safeToSpend(state, now)
    val income = if (summary.incomePaise > 0) summary.incomePaise else state.settings.salaryPaise
    val fixedPlanned = envelopes.filter { Categories.get(it.categoryId).fixed }.sumOf { it.plannedPaise }
    val flexPlanned = envelopes.filter { !Categories.get(it.categoryId).fixed }.sumOf { it.plannedPaise }
    val saving = state.goals.sumOf { it.monthlyPaise }.takeIf { it > 0 } ?: summary.savedPaise
    val unplanned = (income - fixedPlanned - flexPlanned - saving).coerceAtLeast(0)
    val split = BudgetEngine.split(state, month)
    var editing by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var goalEdit by remember { mutableStateOf(false) }

    ScreenColumn {
        Header("Budget", subtitle = Time.monthLabel(month) + " plan") {
            TextButton(onClick = { repo.update { it.copy(budgets = BudgetEngine.suggestPlan(it, now)) } }) { Text("Suggest", color = C.green) }
        }
        Panel {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Income", style = Small.copy(fontWeight = FontWeight.Normal), modifier = Modifier.weight(1f))
                Text(Money.format(income), style = Label)
            }
            if (income > 0) {
                Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(fixedPlanned to C.slate, flexPlanned to C.green, saving to C.amber, unplanned to C.border).forEach { (v, c) ->
                        if (v > 0) Box(Modifier.weight(v.toFloat()).fillMaxHeight().background(c))
                    }
                }
            }
            Legend(C.slate, "Fixed bills ${Money.format(fixedPlanned)}")
            Legend(C.green, "Flexible ${Money.format(flexPlanned)}")
            Legend(C.amber, "Saving ${Money.format(saving)}")
            Legend(C.border, "Unplanned ${Money.format(unplanned)}")
            split?.let { (n, w, s) ->
                HorizontalDivider(color = C.divider)
                Text("This month against 50/30/20: needs $n%, wants $w%, saving $s%.", style = Small)
            }
        }

        SectionTitle("Envelopes", trailing = "${safe.daysLeft} days left")
        if (envelopes.isEmpty()) {
            Panel {
                Text("No budget yet", style = Label)
                Text("Tap Suggest for a plan from your spending, or add a category.", style = Body.copy(color = C.muted))
            }
        } else {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 14.dp, vertical = 4.dp)) {
                envelopes.forEachIndexed { i, e ->
                    val over = e.fraction >= 0.8 && !Categories.get(e.categoryId).fixed
                    Column(Modifier.fillMaxWidth().clickable { editing = e.categoryId }.padding(vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(Categories.name(e.categoryId), style = Body, modifier = Modifier.weight(1f))
                            if (over) Pill("${(e.fraction * 100).toInt()}%", fg = C.amberInk, bg = C.amberTint)
                            Text("${Money.format(e.spentPaise)} / ${Money.format(e.plannedPaise)}", style = Body.copy(fontWeight = FontWeight.SemiBold))
                        }
                        Bar(e.fraction.toFloat(), color = if (e.fraction > 1) C.red else if (over) C.amber else C.green)
                    }
                    if (i < envelopes.lastIndex) HorizontalDivider(color = C.divider)
                }
            }
        }
        SecondaryButton("Add a category", fg = C.green) { adding = true }

        val recurring = BudgetEngine.recurring(state, now)
        if (recurring.isNotEmpty()) {
            SectionTitle("Regular payments", trailing = "Found automatically")
            Panel {
                recurring.forEach { r ->
                    Row {
                        Text("${r.payee} · around the ${ordinal(r.dayOfMonth)}", style = Body, modifier = Modifier.weight(1f))
                        Text(Money.format(r.typicalPaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }

        SectionTitle("Goals")
        val fund = state.goals.firstOrNull { it.id == "emergency" }
        Panel(onClick = { goalEdit = true }) {
            Text("Emergency fund", style = Label)
            if (fund == null) Text("Tap to set how much you already have aside.", style = Body.copy(color = C.muted))
            else {
                Text("${Money.format(fund.savedPaise)} of ${Money.format(fund.targetPaise)}", style = Body)
                Bar(if (fund.targetPaise > 0) fund.savedPaise.toFloat() / fund.targetPaise else 0f, color = C.amber)
            }
        }
    }

    editing?.let { cat ->
        val current = state.budgets.firstOrNull { it.categoryId == cat }?.plannedPaise ?: 0
        AmountDialog("Budget for ${Categories.name(cat)}", current, onDismiss = { editing = null }) { v ->
            repo.update { LedgerOps.setBudget(it, cat, v) }
            editing = null
        }
    }
    if (adding) CategoryAmountDialog(onDismiss = { adding = false }) { cat, v ->
        repo.update { LedgerOps.setBudget(it, cat, v) }
        adding = false
    }
    if (goalEdit) {
        val avgNeeds = BudgetEngine.averages(state, now).filterKeys { Categories.get(it).group == com.arth.core.CategoryGroup.NEED }.values.sum()
        AmountDialog("Money already in your emergency fund", state.goals.firstOrNull { it.id == "emergency" }?.savedPaise ?: 0, onDismiss = { goalEdit = false }) { v ->
            val target = if (avgNeeds > 0) avgNeeds * 6 else state.settings.salaryPaise * 3
            repo.update { LedgerOps.upsertGoal(it, Goal("emergency", "Emergency fund", target, v, it.goals.firstOrNull { g -> g.id == "emergency" }?.monthlyPaise ?: 0)) }
            goalEdit = false
        }
    }
}

@Composable
fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Dot(color)
        Text(text, style = Small.copy(color = C.ink))
    }
}

fun ordinal(n: Int): String = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}
