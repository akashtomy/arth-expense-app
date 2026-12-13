package com.arth.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.Categories
import com.arth.core.Goal
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.GoalFinder
import com.arth.core.engine.PayCycle
import com.arth.core.SalaryRule
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time

private const val MONTHLY_SAVING = "monthly_saving"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BudgetScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val now = System.currentTimeMillis()
    val month = Time.month(now)
    val summary = BudgetEngine.summary(state, month)
    val envelopes = BudgetEngine.envelopes(state, month)
    val averages = BudgetEngine.averages(state, now)
    val lastMonth = BudgetEngine.summary(state, month.minusMonths(1)).byCategory
    val daysLeft = month.lengthOfMonth() - Time.date(now).dayOfMonth + 1
    val pay = PayCycle.pattern(state)
    val planIncome = state.settings.salaryPaise.takeIf { it > 0 } ?: pay.lastSalaryPaise ?: summary.incomePaise
    val fixedPlanned = envelopes.filter { Categories.get(it.categoryId).fixed }.sumOf { it.plannedPaise }
    val flexPlanned = envelopes.filter { !Categories.get(it.categoryId).fixed }.sumOf { it.plannedPaise }
    val linkedGoals = state.goals.filter { it.linkedKey != null }
    val savingGoal = state.goals.firstOrNull { it.id == MONTHLY_SAVING }?.monthlyPaise ?: linkedGoals.sumOf { it.monthlyPaise }
    val unplanned = planIncome - fixedPlanned - flexPlanned - savingGoal
    val split = BudgetEngine.split(state, month)
    var editing by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var goalEdit by remember { mutableStateOf(false) }
    var incomeEdit by remember { mutableStateOf(false) }
    var savingEdit by remember { mutableStateOf(false) }
    var salaryRuleEdit by remember { mutableStateOf(false) }
    var makeGoal by remember { mutableStateOf<GoalFinder.Candidate?>(null) }
    var goalMenu by remember { mutableStateOf<Goal?>(null) }
    var flash by remember { mutableStateOf(nav.flash) }
    LaunchedEffect(Unit) { nav.flash = null }

    ScreenColumn {
        Header("Budget", subtitle = Time.monthLabel(month) + " plan") {
            TextButton(onClick = { nav.go(Screen.BudgetSuggest) }) { Text("Suggest ✨", color = C.green, fontWeight = FontWeight.SemiBold) }
        }
        flash?.let {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.greenTint).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(it, style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f))
                TextButton(onClick = { flash = null }) { Text("OK", color = C.green) }
            }
        }

        // The plan: income split into fixed bills, flexible spending, saving and what is still unassigned.
        Panel {
            Row(Modifier.fillMaxWidth().clickable { incomeEdit = true }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Monthly income to plan with", style = Small)
                    Text(if (planIncome > 0) Money.format(planIncome) else "Not set", style = Label.copy(fontSize = 20.sp))
                }
                Text("Edit", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
            }
            if (summary.incomePaise > 0 && summary.incomePaise != planIncome) Text("Counted for ${Time.monthLabel(month)} so far: ${Money.format(summary.incomePaise)}", style = Small)
            Row(Modifier.fillMaxWidth().clickable { salaryRuleEdit = true }, verticalAlignment = Alignment.CenterVertically) {
                Text(salaryRuleText(state, pay), style = Small, modifier = Modifier.weight(1f))
                Text("Change", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
            }
            if (planIncome > 0) {
                Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(fixedPlanned to C.slate, flexPlanned to C.green, savingGoal to C.amber, unplanned.coerceAtLeast(0) to C.border).forEach { (v, c) ->
                        if (v > 0) Box(Modifier.weight(v.toFloat()).fillMaxHeight().background(c))
                    }
                }
            }
            Legend(C.slate, "Fixed bills ${Money.format(fixedPlanned)}")
            Legend(C.green, "Flexible spending ${Money.format(flexPlanned)}")
            Row(Modifier.fillMaxWidth().clickable { savingEdit = true }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Legend(C.amber, "Saving each month ${Money.format(savingGoal)}" +
                        if (state.goals.none { it.id == MONTHLY_SAVING } && linkedGoals.isNotEmpty()) " (from your goals)" else "")
                }
                Text("Edit", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
            }
            if (unplanned >= 0) Legend(C.border, "Not yet assigned ${Money.format(unplanned)}")
            else Text("Planned ${Money.format(-unplanned)} more than your income: lower an envelope or the saving amount.", style = Small.copy(color = C.red))
            split?.let { (n, w, s) ->
                HorizontalDivider(color = C.divider)
                Text("This month so far: needs $n%, wants $w%, saving $s% of income (the 50/30/20 guide).", style = Small)
            }
        }

        SectionTitle("Envelopes", trailing = "$daysLeft days left · tap to change")
        if (envelopes.isEmpty()) {
            Panel {
                Text("No budget yet", style = Label)
                Text("Tap Suggest to see a plan built from your own spending, then choose which parts to keep. Or add categories one by one.", style = Body.copy(color = C.muted))
            }
        } else {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 14.dp, vertical = 4.dp)) {
                envelopes.forEachIndexed { i, e ->
                    val color = categoryColor(e.categoryId)
                    val left = e.plannedPaise - e.spentPaise
                    Column(Modifier.fillMaxWidth().clickable { editing = e.categoryId }.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CategoryTag(e.categoryId)
                            if (Categories.get(e.categoryId).fixed) Pill("Fixed", fg = C.muted, bg = C.divider)
                            Box(Modifier.weight(1f))
                            Text("${Money.format(e.spentPaise)} / ${Money.format(e.plannedPaise)}", style = Body.copy(fontWeight = FontWeight.SemiBold))
                        }
                        Bar(e.fraction.toFloat(), color = if (e.fraction > 1) C.red else color)
                        Text(
                            if (left >= 0) "${Money.format(left)} left" + (if (!Categories.get(e.categoryId).fixed && daysLeft > 0) " · about ${Money.format(left / daysLeft)} a day" else "")
                            else "${Money.format(-left)} over",
                            style = Small.copy(color = if (left < 0) C.red else C.muted),
                        )
                    }
                    if (i < envelopes.lastIndex) HorizontalDivider(color = C.divider)
                }
            }
        }
        SecondaryButton("Add a category to the budget", fg = C.green) { adding = true }

        if (state.customCategories.isNotEmpty()) {
            SectionTitle("Your own categories")
            Panel {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.customCategories.forEach { c -> CategoryTag(c.id) }
                }
                Text("To delete one, open it from the budget and tap Remove category.", style = Small)
            }
        }

        val recurring = BudgetEngine.recurring(state, now)
        if (recurring.isNotEmpty()) {
            SectionTitle("Regular payments", trailing = "Found automatically")
            Panel {
                recurring.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.payee, style = Body)
                            Text("Around the ${ordinal(r.dayOfMonth)} · ${Categories.name(r.categoryId)}", style = Small)
                        }
                        Text(Money.format(r.typicalPaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }

        SectionTitle("Goals", trailing = "Built from your payments")
        val candidates = GoalFinder.candidates(state, now)
        candidates.forEach { c ->
            Panel(color = C.amberTint, borderColor = C.amberTint) {
                Text("Found in your payments", style = Small.copy(fontWeight = FontWeight.SemiBold, color = C.amberInk))
                Text(c.name, style = Label)
                Text("${Money.format(c.monthlyPaise)} every month around the ${ordinal(c.dayOfMonth)} · ${c.months} months · ${Money.format(c.contributedPaise)} so far", style = Body.copy(fontSize = 13.sp))
                Text(c.why, style = Small)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { repo.update { LedgerOps.dismissGoalCandidate(it, c.key) } }, modifier = Modifier.weight(1f)) { Text("Not a goal", color = C.muted) }
                    TextButton(onClick = { makeGoal = c }, modifier = Modifier.weight(1f)) { Text("Make it a goal", color = C.green, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        state.goals.filter { it.id != "emergency" && it.id != MONTHLY_SAVING }.forEach { g ->
            val p = GoalFinder.progress(state, g, now)
            Panel(onClick = { goalMenu = g }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, style = Label, modifier = Modifier.weight(1f))
                    Text(Money.format(p.totalPaise), style = Label)
                }
                if (g.targetPaise > 0) {
                    Bar(p.totalPaise.toFloat() / g.targetPaise, color = C.amber)
                    Text("${(p.totalPaise * 100 / g.targetPaise).coerceAtMost(100)}% of ${Money.format(g.targetPaise)}" +
                        (p.monthsToTarget?.let { " · about $it more month${if (it == 1) "" else "s"} at ${Money.format(g.monthlyPaise)}" } ?: ""), style = Small)
                } else {
                    Text("${Money.format(g.monthlyPaise)} a month · no target set", style = Small)
                }
                if (g.linkedKey != null) Text("${p.payments} payment${if (p.payments == 1) "" else "s"} counted automatically", style = Small)
            }
        }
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
        EnvelopeDialog(
            categoryId = cat,
            currentPaise = state.budgets.firstOrNull { it.categoryId == cat }?.plannedPaise ?: 0,
            lastMonthPaise = lastMonth[cat] ?: 0,
            averagePaise = averages[cat] ?: 0,
            custom = state.customCategories.any { it.id == cat },
            onDismiss = { editing = null },
            onSave = { v -> repo.update { LedgerOps.setBudget(it, cat, v) }; editing = null },
            onRemoveBudget = { repo.update { LedgerOps.setBudget(it, cat, 0) }; editing = null },
            onDeleteCategory = { repo.update { LedgerOps.removeCategory(it, cat) }; editing = null },
        )
    }
    if (adding) AddEnvelopeDialog(state, repo, onDismiss = { adding = false }) { cat, v ->
        repo.update { LedgerOps.setBudget(it, cat, v) }
        adding = false
    }
    if (incomeEdit) AmountDialog("Monthly income to plan with", planIncome, onDismiss = { incomeEdit = false }) { v ->
        repo.update { LedgerOps.setPlanIncome(it, v) }
        incomeEdit = false
    }
    if (savingEdit) AmountDialog("Amount to save or invest each month", savingGoal, onDismiss = { savingEdit = false }) { v ->
        repo.update { LedgerOps.upsertGoal(it, Goal(MONTHLY_SAVING, "Monthly saving", 0, 0, v)) }
        savingEdit = false
    }
    makeGoal?.let { c ->
        GoalDialog("Make it a goal", c.name, 0, c.why, onDismiss = { makeGoal = null }) { name, target ->
            repo.update { LedgerOps.goalFromPayments(it, c, name, target) }
            makeGoal = null
        }
    }
    goalMenu?.let { g ->
        GoalDialog("Edit goal", g.name, g.targetPaise, null, onDelete = { repo.update { LedgerOps.deleteGoal(it, g.id) }; goalMenu = null },
            onDismiss = { goalMenu = null }) { name, target ->
            repo.update { LedgerOps.upsertGoal(it, g.copy(name = name.ifBlank { g.name }, targetPaise = target)) }
            goalMenu = null
        }
    }
    if (salaryRuleEdit) SalaryRuleDialog(state.settings.salaryRule, pay, onDismiss = { salaryRuleEdit = false }) { r ->
        repo.update { LedgerOps.setSalaryRule(it, r) }
        salaryRuleEdit = false
    }
    if (goalEdit) {
        val avgNeeds = averages.filterKeys { Categories.get(it).group == com.arth.core.CategoryGroup.NEED }.values.sum()
        AmountDialog("Money already in your emergency fund", state.goals.firstOrNull { it.id == "emergency" }?.savedPaise ?: 0, onDismiss = { goalEdit = false }) { v ->
            val target = if (avgNeeds > 0) avgNeeds * 6 else state.settings.salaryPaise * 3
            repo.update { LedgerOps.upsertGoal(it, Goal("emergency", "Emergency fund", target, v, it.goals.firstOrNull { g -> g.id == "emergency" }?.monthlyPaise ?: 0)) }
            goalEdit = false
        }
    }
}

/** Change one envelope, seeing last month and the 3-month average while doing it. */
@Composable
private fun EnvelopeDialog(
    categoryId: String, currentPaise: Long, lastMonthPaise: Long, averagePaise: Long, custom: Boolean,
    onDismiss: () -> Unit, onSave: (Long) -> Unit, onRemoveBudget: () -> Unit, onDeleteCategory: () -> Unit,
) {
    var text by remember { mutableStateOf(if (currentPaise > 0) (currentPaise / 100).toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CategoryTag(categoryId) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RupeeField("Monthly budget", text) { text = it }
                Text("Last month you spent ${Money.format(lastMonthPaise)}" + if (averagePaise > 0) "; your 3-month average is ${Money.format(averagePaise)}." else ".", style = Small)
                if (averagePaise > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(averagePaise, lastMonthPaise).filter { it > 0 }.distinct().forEach { v ->
                        Text("Use ${Money.format(roundUp500(v))}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.green,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(C.greenTint)
                                .clickable { text = (roundUp500(v) / 100).toString() }.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
                if (currentPaise > 0) TextButton(onClick = onRemoveBudget) { Text("Remove from budget", color = C.red) }
                if (custom) TextButton(onClick = onDeleteCategory) { Text("Delete this category (payments move to Other)", color = C.red) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave((text.toLongOrNull() ?: 0L) * 100) }) { Text("Save", color = C.green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

private fun roundUp500(v: Long): Long = ((v + 49_999) / 50_000) * 50_000

/** Pick a category (or create one) and give it a monthly amount. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddEnvelopeDialog(state: LedgerState, repo: Repository, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    val taken = state.budgets.map { it.categoryId }.toSet()
    val choices = Categories.all.filter { (Categories.isSpend(it.id) || it.group == com.arth.core.CategoryGroup.SAVING) && it.id !in taken }
    var cat by remember { mutableStateOf(choices.firstOrNull()?.id) }
    var text by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to the budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    choices.forEach { c -> CategoryTag(c.id, selected = c.id == cat, onClick = { cat = c.id }) }
                    Box(Modifier.clip(RoundedCornerShape(50)).background(C.divider)) {
                        TextButton(onClick = { creating = true }) { Text("+ New category", color = C.green, fontSize = 13.sp) }
                    }
                }
                RupeeField("Monthly amount", text) { text = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { cat?.let { onSave(it, (text.toLongOrNull() ?: 0L) * 100) } }, enabled = cat != null && (text.toLongOrNull() ?: 0) > 0) {
                Text("Add", color = C.green)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
    if (creating) NewCategoryDialog(onDismiss = { creating = false }) { name, group, color ->
        var newId: String? = null
        repo.update { s -> val (s2, id) = LedgerOps.addCategory(s, name, group, color); newId = id; s2 }
        cat = newId
        creating = false
    }
}

/** What Suggest would change, line by line, with the reason; the person ticks which changes to apply. */
@Composable
fun BudgetSuggestScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val now = System.currentTimeMillis()
    val sug = remember { BudgetEngine.suggest(state, now) }
    val actionable = sug.actionable
    var picked by remember { mutableStateOf(actionable.map { it.categoryId }.toSet()) }
    val before = state.budgets.sumOf { it.plannedPaise }
    val after = before + actionable.filter { it.categoryId in picked }.sumOf { it.suggestedPaise - (it.currentPaise ?: 0) }

    ScreenColumn {
        Header("Suggested budget", subtitle = "Nothing changes until you apply", onBack = { nav.back() })
        Panel(color = C.greenTint, borderColor = C.greenTint) {
            Text("How this was worked out", style = Label)
            Text(sug.explanation, style = Body.copy(fontSize = 13.sp))
        }
        if (actionable.isEmpty()) {
            Panel {
                Text(if (sug.changes.isEmpty()) "No suggestion yet" else "Your budget already matches your spending", style = Label)
                Text(if (sug.changes.isEmpty()) "Set your monthly income on the Budget screen, or wait for a month of payments." else "Nothing to change right now.", style = Body.copy(color = C.muted))
            }
        } else {
            val counts = actionable.groupingBy { it.kind }.eachCount()
            Text(listOfNotNull(
                counts[BudgetEngine.ChangeKind.ADD]?.let { "$it new" }, counts[BudgetEngine.ChangeKind.RAISE]?.let { "$it raised" },
                counts[BudgetEngine.ChangeKind.LOWER]?.let { "$it lowered" }, counts[BudgetEngine.ChangeKind.REMOVE]?.let { "$it removed" },
            ).joinToString(" · ") + ". Untick anything you want to keep as it is.", style = Small)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                actionable.forEachIndexed { i, c ->
                    val on = c.categoryId in picked
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = if (on) picked - c.categoryId else picked + c.categoryId }.padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, { picked = if (on) picked - c.categoryId else picked + c.categoryId }, colors = CheckboxDefaults.colors(checkedColor = C.green))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CategoryTag(c.categoryId, small = true)
                                ChangePill(c.kind)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                c.currentPaise?.let {
                                    Text(Money.format(it), style = Body.copy(color = C.muted, textDecoration = TextDecoration.LineThrough))
                                    Text("→", style = Body.copy(color = C.muted))
                                }
                                Text(if (c.kind == BudgetEngine.ChangeKind.REMOVE) "Remove" else Money.format(c.suggestedPaise),
                                    style = Body.copy(fontWeight = FontWeight.SemiBold, color = if (c.kind == BudgetEngine.ChangeKind.REMOVE) C.red else C.ink))
                            }
                            Text(c.basis, style = Small)
                        }
                    }
                    if (i < actionable.lastIndex) HorizontalDivider(color = C.divider)
                }
            }
            Text("Total planned: ${Money.format(before)} now → ${Money.format(after)} after", style = Small.copy(color = C.ink))
            PrimaryButton(if (picked.isEmpty()) "Nothing selected" else "Apply ${picked.size} change${if (picked.size == 1) "" else "s"}", enabled = picked.isNotEmpty()) {
                val chosen = actionable.filter { it.categoryId in picked }
                repo.update { LedgerOps.applyBudgetChanges(it, chosen) }
                nav.flash = "Updated ${chosen.size} envelope${if (chosen.size == 1) "" else "s"}: " +
                    chosen.joinToString(", ") { Categories.name(it.categoryId) + if (it.kind == BudgetEngine.ChangeKind.REMOVE) " removed" else " " + Money.format(it.suggestedPaise) }
                nav.back()
            }
        }
        val kept = sug.changes.filter { it.kind == BudgetEngine.ChangeKind.KEEP }
        if (kept.isNotEmpty()) {
            SectionTitle("Already right", trailing = "${kept.size}")
            Panel {
                kept.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { CategoryTag(c.categoryId, small = true) }
                        Text(Money.format(c.suggestedPaise), style = Body)
                    }
                }
            }
        }
        SecondaryButton("Cancel") { nav.back() }
    }
}

@Composable
private fun ChangePill(kind: BudgetEngine.ChangeKind) {
    val (label, fg, bg) = when (kind) {
        BudgetEngine.ChangeKind.ADD -> Triple("New", C.green, C.greenTint)
        BudgetEngine.ChangeKind.RAISE -> Triple("Raise", C.amberInk, C.amberTint)
        BudgetEngine.ChangeKind.LOWER -> Triple("Lower", Color(0xFF1B64BE), Color(0xFFE3EEFB))
        BudgetEngine.ChangeKind.REMOVE -> Triple("Remove", C.red, C.redTint)
        BudgetEngine.ChangeKind.KEEP -> Triple("Same", C.muted, C.divider)
    }
    Pill(label, fg = fg, bg = bg)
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

private fun salaryRuleText(state: LedgerState, p: PayCycle.Pattern): String {
    val day = p.typicalDay?.let { "around the ${ordinal(it)}" } ?: "not seen yet"
    val rule = PayCycle.rule(state)
    val counts = if (rule == SalaryRule.NEXT_MONTH) "counts for the next month" else "counts for the month it arrives"
    val how = if (state.settings.salaryRule == SalaryRule.AUTO) " (worked out)" else " (your choice)"
    return "Salary arrives $day · $counts$how"
}

/** Which month a salary belongs to: worked out, the month it arrives, or the next month. */
@Composable
private fun SalaryRuleDialog(current: SalaryRule, p: PayCycle.Pattern, onDismiss: () -> Unit, onPick: (SalaryRule) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Which month is your salary for?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Paid at the end of the month, or a day or two early or late around holidays, a salary usually pays for the next month.", style = Small)
                listOf(
                    SalaryRule.AUTO to "Work it out (now: " + (if (p.detected == SalaryRule.NEXT_MONTH) "next month" else "same month") + ", from ${p.samples} salar${if (p.samples == 1) "y" else "ies"})",
                    SalaryRule.NEXT_MONTH to "Next month: a salary from the 20th on counts for the following month",
                    SalaryRule.SAME_MONTH to "The month it arrives in",
                ).forEach { (r, label) ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(r) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(current == r, { onPick(r) }, colors = RadioButtonDefaults.colors(selectedColor = C.green))
                        Text(label, style = Body)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = C.muted) } },
    )
}

/** Name and optional target for a goal. */
@Composable
private fun GoalDialog(title: String, name0: String, target0: Long, note: String?, onDelete: (() -> Unit)? = null, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var name by remember { mutableStateOf(name0) }
    var target by remember { mutableStateOf(if (target0 > 0) (target0 / 100).toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                note?.let { Text(it, style = Small) }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Goal name, e.g. Retirement, House, Joint account") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                RupeeField("Target amount (optional)", target) { target = it }
                Text("Every payment to it, past and future, counts towards the goal and as saving, not spending.", style = Small)
                onDelete?.let { TextButton(onClick = it) { Text("Delete goal", color = C.red) } }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, (target.toLongOrNull() ?: 0L) * 100) }) { Text("Save", color = C.green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}
