package com.arth.android.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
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
import com.arth.core.GoalPurposes
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.GoalFinder
import com.arth.core.engine.PayCycle
import com.arth.core.SalaryRule
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time
import com.arth.core.engine.Periods
import com.arth.core.engine.PeriodBudget
import com.arth.core.BudgetPeriod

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
    val linkedGoals = state.goals.filter { it.linkedKeys.isNotEmpty() }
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
    var planGoal by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(nav.flash) }
    LaunchedEffect(Unit) { nav.flash = null }
    // Month, quarter or year: the same envelopes, seen over a longer stretch.
    val ys = state.settings.yearStartMonth
    var view by remember { mutableStateOf(nav.budgetView) }
    var span by remember(view, ys) { mutableStateOf(Periods.containing(view, Time.date(now), ys)) }
    val pv = PeriodBudget.view(state, span)
    val spanDaysLeft = span.daysLeft(Time.date(now))
    var editingPeriod by remember { mutableStateOf<BudgetPeriod?>(null) }

    ScreenColumn {
        Header("Budget", subtitle = if (view == BudgetPeriod.MONTH) Time.monthLabel(month) + " plan" else span.shortName + " · " + span.label) {
            TextButton(onClick = { nav.go(Screen.BudgetSuggest) }) { Text("Suggest ✨", color = C.green, fontWeight = FontWeight.SemiBold) }
        }
        flash?.let {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.greenTint).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(it, style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f))
                TextButton(onClick = { flash = null }) { Text("OK", color = C.green) }
            }
        }

        PeriodTabs(view) { view = it; nav.budgetView = it }

        if (view != BudgetPeriod.MONTH) {
            SpanSwitcher(span, sub = span.label + if (spanDaysLeft in 1 until span.totalDays()) " · $spanDaysLeft days left" else "", onShift = { span = Periods.shift(span, it) })
            PeriodSummary(state, pv, spanDaysLeft, onYearStart = { repo.update { LedgerOps.setYearStart(it, if (ys == 4) 1 else 4) } })
        }

        // The plan: income split into fixed bills, flexible spending, saving and what is still unassigned.
        if (view == BudgetPeriod.MONTH) Panel {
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

        SectionTitle("Envelopes", trailing = "Tap one to see its payments")
        if (pv.lines.isEmpty() && pv.longer.isEmpty()) {
            Panel {
                Text("No budget yet", style = Label)
                Text("Tap Suggest to see a plan built from your own spending, then choose which parts to keep. Or add categories one by one. " +
                    "Lumpy costs like insurance, school fees or festivals can have a quarterly or yearly budget.", style = Body.copy(color = C.muted))
            }
        } else if (pv.lines.isNotEmpty()) {
            BudgetLines(pv.lines, view, spanDaysLeft,
                onOpen = { l -> nav.paymentsFrom(Time.month(l.span.fromMs), PaymentFilter(categories = setOf(l.categoryId), span = l.span.takeIf { it.period != BudgetPeriod.MONTH })) },
                onEdit = { l -> editing = l.categoryId; editingPeriod = l.budget.period })
        }
        if (pv.longer.isNotEmpty()) {
            SectionTitle(if (view == BudgetPeriod.MONTH) "Quarterly and yearly" else "Yearly", trailing = "Their own quarter or year")
            BudgetLines(pv.longer, view, null,
                onOpen = { l -> nav.paymentsFrom(Time.month(l.span.fromMs), PaymentFilter(categories = setOf(l.categoryId), span = l.span)) },
                onEdit = { l -> editing = l.categoryId; editingPeriod = l.budget.period })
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
                    Column(Modifier.weight(1f)) {
                        Text(g.name, style = Label)
                        Text(GoalPurposes.get(g.purpose).label, style = Small)
                    }
                    Text(Money.format(p.totalPaise), style = Label)
                }
                if (g.targetPaise > 0) {
                    Bar(p.totalPaise.toFloat() / g.targetPaise, color = C.amber)
                    Text("${(p.totalPaise * 100 / g.targetPaise).coerceAtMost(100)}% of ${Money.format(g.targetPaise)}" +
                        (p.monthsToTarget?.let { " · about $it more month${if (it == 1) "" else "s"} at ${Money.format(g.monthlyPaise)}" } ?: ""), style = Small)
                } else {
                    Text("${Money.format(g.monthlyPaise)} a month · no target set", style = Small)
                }
                if (p.funding.isNotEmpty()) Text("Funded by " + p.funding.joinToString(", ") { "${it.payee} ${Money.format(it.paise)}" }, style = Small)
                else if (g.linkedKeys.isEmpty()) Text("No payment linked yet: link a SIP or transfer when Arth finds one", style = Small)
            }
        }
        SecondaryButton("Plan a goal: retirement, house, car, children…", fg = C.green) { planGoal = true }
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
            currentPeriod = editingPeriod ?: state.budgets.firstOrNull { it.categoryId == cat }?.period ?: BudgetPeriod.MONTH,
            lastMonthPaise = lastMonth[cat] ?: 0,
            averagePaise = averages[cat] ?: 0,
            custom = state.customCategories.any { it.id == cat },
            onDismiss = { editing = null },
            onSave = { v, per -> repo.update { LedgerOps.setBudget(it, cat, v, per) }; editing = null },
            onRemoveBudget = { repo.update { LedgerOps.setBudget(it, cat, 0) }; editing = null },
            onDeleteCategory = { repo.update { LedgerOps.removeCategory(it, cat) }; editing = null },
        )
    }
    if (adding) AddEnvelopeDialog(state, repo, view, onDismiss = { adding = false }) { cat, v, per ->
        repo.update { LedgerOps.setBudget(it, cat, v, per) }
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
        MakeGoalDialog(state, c, GoalFinder.guessPurpose(state, c), onDismiss = { makeGoal = null },
            onAddTo = { goalId -> repo.update { LedgerOps.linkToGoal(it, goalId, c) }; makeGoal = null },
        ) { purpose, name, target ->
            repo.update { LedgerOps.goalFromPayments(it, c, name, target, purpose) }
            makeGoal = null
        }
    }
    goalMenu?.let { g ->
        val p = GoalFinder.progress(state, g, now)
        GoalEditDialog(g, p, onDismiss = { goalMenu = null },
            onUnlink = { key -> repo.update { LedgerOps.unlinkFromGoal(it, g.id, key) }; goalMenu = null },
            onDelete = { repo.update { LedgerOps.deleteGoal(it, g.id) }; goalMenu = null },
        ) { name, target, monthly ->
            repo.update { LedgerOps.upsertGoal(it, g.copy(name = name.ifBlank { g.name }, targetPaise = target, monthlyPaise = monthly)) }
            goalMenu = null
        }
    }
    if (planGoal) PlanGoalDialog(onDismiss = { planGoal = false }) { purpose, name, target, monthly, saved ->
        repo.update { LedgerOps.createGoal(it, purpose, name, target, monthly, saved, System.currentTimeMillis()) }
        planGoal = false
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
    categoryId: String, currentPaise: Long, currentPeriod: BudgetPeriod, lastMonthPaise: Long, averagePaise: Long, custom: Boolean,
    onDismiss: () -> Unit, onSave: (Long, BudgetPeriod) -> Unit, onRemoveBudget: () -> Unit, onDeleteCategory: () -> Unit,
) {
    var text by remember { mutableStateOf(if (currentPaise > 0) (currentPaise / 100).toString() else "") }
    var period by remember { mutableStateOf(currentPeriod) }
    val months = when (period) { BudgetPeriod.MONTH -> 1; BudgetPeriod.QUARTER -> 3; BudgetPeriod.YEAR -> 12 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CategoryTag(categoryId) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PeriodChoice(period) { p ->
                    // Keep the same money per month when switching, so the amount stays sensible.
                    val per = when (p) { BudgetPeriod.MONTH -> 1; BudgetPeriod.QUARTER -> 3; BudgetPeriod.YEAR -> 12 }
                    text.toLongOrNull()?.let { v -> text = (v * per / months).toString() }
                    period = p
                }
                RupeeField(periodAmountLabel(period), text) { text = it }
                val entered = (text.toLongOrNull() ?: 0L) * 100
                if (period != BudgetPeriod.MONTH && entered > 0) Text("About ${Money.format(entered / months)} a month", style = Small)
                Text("Last month you spent ${Money.format(lastMonthPaise)}" + if (averagePaise > 0) "; your 3-month average is ${Money.format(averagePaise)} a month." else ".", style = Small)
                if (averagePaise > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(averagePaise * months, lastMonthPaise * months).filter { it > 0 }.distinct().forEach { v ->
                        Text("Use ${Money.format(roundUp500(v))}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.green,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(C.greenTint)
                                .clickable { text = (roundUp500(v) / 100).toString() }.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
                if (currentPaise > 0) TextButton(onClick = onRemoveBudget) { Text("Remove from budget", color = C.red) }
                if (custom) TextButton(onClick = onDeleteCategory) { Text("Delete this category (payments move to Other)", color = C.red) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave((text.toLongOrNull() ?: 0L) * 100, period) }) { Text("Save", color = C.green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

private fun periodAmountLabel(p: BudgetPeriod) = when (p) {
    BudgetPeriod.MONTH -> "Budget each month"
    BudgetPeriod.QUARTER -> "Budget each quarter"
    BudgetPeriod.YEAR -> "Budget each year"
}

/** "Resets every month / quarter / year", with what each suits. */
@Composable
private fun PeriodChoice(selected: BudgetPeriod, onPick: (BudgetPeriod) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Resets every", style = Small.copy(fontWeight = FontWeight.SemiBold))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(BudgetPeriod.MONTH to "Month", BudgetPeriod.QUARTER to "Quarter", BudgetPeriod.YEAR to "Year").forEach { (p, label) ->
                val on = p == selected
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.White else C.ink,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) C.green else C.divider).clickable { onPick(p) }
                        .padding(horizontal = 14.dp, vertical = 7.dp))
            }
        }
        Text(when (selected) {
            BudgetPeriod.MONTH -> "Day-to-day spending: groceries, dining, transport."
            BudgetPeriod.QUARTER -> "Costs that come every few months: quarterly fees, gas cylinders, trips."
            BudgetPeriod.YEAR -> "Once-a-year costs: insurance premiums, school fees, festivals, gifts, holidays."
        }, style = Small)
    }
}

/** Month · Quarter · Year at the top of the budget. */
@Composable
private fun PeriodTabs(selected: BudgetPeriod, onPick: (BudgetPeriod) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(C.divider).padding(3.dp)) {
        listOf(BudgetPeriod.MONTH to "Month", BudgetPeriod.QUARTER to "Quarter", BudgetPeriod.YEAR to "Year").forEach { (p, label) ->
            val on = p == selected
            Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) C.card else Color.Transparent).clickable { onPick(p) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(label, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) C.green else C.muted)
            }
        }
    }
}

/** A quarter or a year at a glance: planned, spent, left, and how the time is going. */
@Composable
private fun PeriodSummary(state: LedgerState, pv: PeriodBudget.View, daysLeft: Int, onYearStart: () -> Unit) {
    val sp = pv.span
    val elapsed = (sp.totalDays() - daysLeft).coerceIn(0, sp.totalDays())
    val timeFraction = elapsed.toFloat() / sp.totalDays().coerceAtLeast(1)
    Panel {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Spent in ${if (sp.period == BudgetPeriod.QUARTER) "this quarter" else "this year"}", style = Small)
                Text(Money.format(pv.spentPaise), style = Label.copy(fontSize = 24.sp))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Planned", style = Small)
                Text(if (pv.plannedPaise > 0) Money.format(pv.plannedPaise) else "—", style = Label)
            }
        }
        if (pv.plannedPaise > 0) {
            val f = pv.spentPaise.toFloat() / pv.plannedPaise
            Bar(f, color = if (f > 1) C.red else C.green)
            Row {
                Text(if (pv.spentPaise <= pv.plannedPaise) "${Money.format(pv.plannedPaise - pv.spentPaise)} left" else "${Money.format(pv.spentPaise - pv.plannedPaise)} over",
                    style = Small.copy(color = if (pv.spentPaise > pv.plannedPaise) C.red else C.muted), modifier = Modifier.weight(1f))
                Text("${(timeFraction * 100).toInt()}% of the ${if (sp.period == BudgetPeriod.QUARTER) "quarter" else "year"} gone", style = Small)
            }
            val ahead = f - timeFraction
            if (daysLeft > 0 && kotlin.math.abs(ahead) > 0.1f) Text(
                if (ahead > 0) "Spending is ahead of time: ${(ahead * 100).toInt()} points more of the budget used than of the ${if (sp.period == BudgetPeriod.QUARTER) "quarter" else "year"}."
                else "On track: less of the budget used than of the ${if (sp.period == BudgetPeriod.QUARTER) "quarter" else "year"}.",
                style = Small.copy(color = if (ahead > 0) C.red else C.green))
        }
        Text("Monthly budgets count ${if (sp.period == BudgetPeriod.QUARTER) "3" else "12"} times here" +
            (if (sp.period == BudgetPeriod.YEAR) ", quarterly ones 4 times." else "."), style = Small)
        Row(Modifier.fillMaxWidth().clickable(onClick = onYearStart), verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.settings.yearStartMonth == 4) "Year runs April to March (financial year)" else "Year runs January to December", style = Small, modifier = Modifier.weight(1f))
            Text("Change", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
        }
    }
}

/** Budget lines: tap to see the payments, Edit to change the amount or how often it resets. */
@Composable
private fun BudgetLines(lines: List<PeriodBudget.Line>, view: BudgetPeriod, daysLeft: Int?, onOpen: (PeriodBudget.Line) -> Unit, onEdit: (PeriodBudget.Line) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
        lines.forEachIndexed { i, l ->
            val color = categoryColor(l.categoryId)
            val left = l.leftPaise
            val fixed = Categories.get(l.categoryId).fixed
            val days = daysLeft ?: l.span.daysLeft(java.time.LocalDate.now())
            Column(Modifier.fillMaxWidth().clickable { onOpen(l) }.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryTag(l.categoryId)
                    when (l.budget.period) {
                        BudgetPeriod.QUARTER -> Pill("Quarterly", fg = C.slate, bg = C.divider)
                        BudgetPeriod.YEAR -> Pill("Yearly", fg = C.slate, bg = C.divider)
                        BudgetPeriod.MONTH -> if (fixed) Pill("Fixed", fg = C.muted, bg = C.divider)
                    }
                    Box(Modifier.weight(1f))
                    Text("${Money.format(l.spentPaise)} of ${Money.format(l.plannedPaise)}", style = Body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(end = 10.dp))
                }
                Box(Modifier.padding(end = 10.dp)) { Bar(l.fraction.toFloat(), color = if (l.fraction > 1) C.red else color) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (left >= 0) "${Money.format(left)} left" + (if (!fixed && l.budget.period == BudgetPeriod.MONTH && view == BudgetPeriod.MONTH && days > 0) " · about ${Money.format(left / days)} a day" else "")
                            else "${Money.format(-left)} over",
                            style = Small.copy(color = if (left < 0) C.red else C.muted),
                        )
                        val per = when (l.budget.period) { BudgetPeriod.MONTH -> "a month"; BudgetPeriod.QUARTER -> "a quarter"; BudgetPeriod.YEAR -> "a year" }
                        if (l.times > 1) Text("${Money.format(l.budget.plannedPaise)} $per × ${l.times}", style = Small)
                        else if (l.budget.period != view) Text("${l.span.shortName} · ${l.span.label}", style = Small)
                    }
                    TextButton(onClick = { onEdit(l) }) { Text("Edit", color = C.green, fontSize = 13.sp) }
                }
            }
            if (i < lines.lastIndex) HorizontalDivider(color = C.divider)
        }
    }
}

private fun roundUp500(v: Long): Long = ((v + 49_999) / 50_000) * 50_000

/** Pick a category (or create one) and give it a monthly amount. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddEnvelopeDialog(state: LedgerState, repo: Repository, initialPeriod: BudgetPeriod, onDismiss: () -> Unit, onSave: (String, Long, BudgetPeriod) -> Unit) {
    var period by remember { mutableStateOf(initialPeriod) }
    val taken = state.budgets.map { it.categoryId }.toSet()
    val choices = Categories.all.filter { (Categories.isSpend(it.id) || it.group == com.arth.core.CategoryGroup.SAVING) && it.id !in taken }
    var cat by remember { mutableStateOf(choices.firstOrNull()?.id) }
    var text by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to the budget") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    choices.forEach { c -> CategoryTag(c.id, selected = c.id == cat, onClick = { cat = c.id }) }
                    Box(Modifier.clip(RoundedCornerShape(50)).background(C.divider)) {
                        TextButton(onClick = { creating = true }) { Text("+ New category", color = C.green, fontSize = 13.sp) }
                    }
                }
                PeriodChoice(period) { period = it }
                RupeeField(periodAmountLabel(period), text) { text = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { cat?.let { onSave(it, (text.toLongOrNull() ?: 0L) * 100, period) } }, enabled = cat != null && (text.toLongOrNull() ?: 0) > 0) {
                Text("Add", color = C.green)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
    if (creating) NewCategoryDialog(onDismiss = { creating = false }) { name, group, color, icon ->
        var newId: String? = null
        repo.update { s -> val (s2, id) = LedgerOps.addCategory(s, name, group, color, icon); newId = id; s2 }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PurposeChips(selected: String?, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GoalPurposes.all.forEach { p ->
            val on = p.id == selected
            Text(p.label, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) Color.White else C.ink,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) C.green else C.divider).clickable { onPick(p.id) }
                    .padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
}

/** A regular payment becomes a new goal (with a purpose) or funds a goal that already exists. */
@Composable
private fun MakeGoalDialog(
    state: LedgerState, c: GoalFinder.Candidate, guess: String?, onDismiss: () -> Unit,
    onAddTo: (String) -> Unit, onCreate: (purpose: String, name: String, target: Long) -> Unit,
) {
    var purpose by remember { mutableStateOf(guess) }
    var name by remember { mutableStateOf(guess?.let { GoalPurposes.get(it).defaultName } ?: "") }
    var target by remember { mutableStateOf("") }
    val existing = state.goals.filter { it.id != MONTHLY_SAVING }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What is ${c.name} for?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${Money.format(c.monthlyPaise)} a month · ${Money.format(c.contributedPaise)} so far. Past and future payments count towards the goal.", style = Small)
                if (existing.isNotEmpty()) {
                    Text("Add to a goal you have", style = Small.copy(fontWeight = FontWeight.SemiBold))
                    existing.forEach { g ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.divider).clickable { onAddTo(g.id) }.padding(10.dp)) {
                            Text(g.name, style = Body, modifier = Modifier.weight(1f))
                            Text("Add", style = Body.copy(color = C.green, fontWeight = FontWeight.SemiBold))
                        }
                    }
                    Text("Or start a new goal", style = Small.copy(fontWeight = FontWeight.SemiBold))
                }
                PurposeChips(purpose) { purpose = it; name = GoalPurposes.get(it).defaultName }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Goal name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                RupeeField("Target amount (optional)", target) { target = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(purpose ?: "other", name.ifBlank { c.name }, (target.toLongOrNull() ?: 0L) * 100) }, enabled = purpose != null) {
                Text("Create goal", color = C.green)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

/** A goal planned ahead: purpose, target, what goes in each month, what is already saved. */
@Composable
private fun PlanGoalDialog(onDismiss: () -> Unit, onSave: (purpose: String, name: String, target: Long, monthly: Long, saved: Long) -> Unit) {
    var purpose by remember { mutableStateOf("retirement") }
    var name by remember { mutableStateOf(GoalPurposes.get("retirement").defaultName) }
    var target by remember { mutableStateOf("") }
    var monthly by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plan a goal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PurposeChips(purpose) { purpose = it; name = GoalPurposes.get(it).defaultName }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Goal name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                RupeeField("Target amount", target) { target = it }
                RupeeField("Each month (optional)", monthly) { monthly = it }
                RupeeField("Already saved (optional)", saved) { saved = it }
                Text("When Arth finds a SIP or transfer for it, tap Make it a goal and add it here.", style = Small)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(purpose, name, (target.toLongOrNull() ?: 0L) * 100, (monthly.toLongOrNull() ?: 0L) * 100, (saved.toLongOrNull() ?: 0L) * 100)
            }) { Text("Save", color = C.green) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

/** Edit a goal and see which payments fund it; unlink one, or delete the goal. */
@Composable
private fun GoalEditDialog(
    g: Goal, p: GoalFinder.Progress, onDismiss: () -> Unit, onUnlink: (String) -> Unit, onDelete: () -> Unit,
    onSave: (name: String, target: Long, monthly: Long) -> Unit,
) {
    var name by remember { mutableStateOf(g.name) }
    var target by remember { mutableStateOf(if (g.targetPaise > 0) (g.targetPaise / 100).toString() else "") }
    var monthly by remember { mutableStateOf(if (g.monthlyPaise > 0) (g.monthlyPaise / 100).toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(GoalPurposes.get(g.purpose).label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Goal name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                RupeeField("Target amount", target) { target = it }
                RupeeField("Each month", monthly) { monthly = it }
                Text("Saved so far ${Money.format(p.totalPaise)}" + (if (g.savedPaise > 0) " (including ${Money.format(g.savedPaise)} you had before)" else ""), style = Small)
                if (p.funding.isNotEmpty()) {
                    Text("Payments that fund it", style = Small.copy(fontWeight = FontWeight.SemiBold))
                    p.funding.forEach { f ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(f.payee, style = Body)
                                Text("${f.payments} payment${if (f.payments == 1) "" else "s"} · ${Money.format(f.paise)}", style = Small)
                            }
                            TextButton(onClick = { onUnlink(f.key) }) { Text("Unlink", color = C.red) }
                        }
                    }
                }
                TextButton(onClick = onDelete) { Text("Delete goal", color = C.red) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, (target.toLongOrNull() ?: 0L) * 100, (monthly.toLongOrNull() ?: 0L) * 100) }) { Text("Save", color = C.green) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}
