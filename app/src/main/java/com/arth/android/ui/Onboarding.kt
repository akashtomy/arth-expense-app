package com.arth.android.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.arth.android.capture.PaymentNotificationListener
import com.arth.app.BuildConfig
import com.arth.android.capture.SmsInbox
import com.arth.android.data.Repository
import com.arth.core.AlertStatus
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.PlanStyle
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.io.SampleData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ScreenColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
fun WelcomeScreen(repo: Repository, nav: Nav) {
    var adult by remember { mutableStateOf(false) }
    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(C.green), contentAlignment = Alignment.Center) {
                Text("अ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
            Text("Arth", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = C.ink)
        }
        Spacer(Modifier.height(4.dp))
        Text("Know where every rupee goes. Without it leaving your phone.", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = C.ink, lineHeight = 32.sp)
        Text("Arth reads your bank and UPI alerts right here, builds your budget and gets your tax return ready.", style = Body.copy(color = C.muted, fontSize = 15.sp))
        Panel {
            Text("Stays on this phone", style = Label)
            Text("No bank login, no Arth account. This app has no internet permission, so it cannot send your data anywhere.", style = Body.copy(color = C.muted))
        }
        Panel {
            Text("No typing", style = Label)
            Text("Payments are logged and sorted as they happen, from your bank SMS and payment app alerts.", style = Body.copy(color = C.muted))
        }
        Panel {
            Text("Budget, tax and scam alerts", style = Label)
            Text("Plan the month, compare tax regimes, and get warned about suspicious payments.", style = Body.copy(color = C.muted))
        }
        Row(Modifier.fillMaxWidth().clickable { adult = !adult }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(adult, { adult = it }, colors = CheckboxDefaults.colors(checkedColor = C.green))
            Text("I am 18 or older", style = Body)
        }
        PrimaryButton("Get started", enabled = adult) {
            repo.update { it.copy(settings = it.settings.copy(adultConfirmed = true)) }
            nav.go(Screen.Sources)
        }
        SecondaryButton("Try with sample data", fg = C.green) {
            val now = System.currentTimeMillis()
            val sample = SampleData.build(now)
            repo.replace(sample.copy(settings = sample.settings.copy(onboarded = true, adultConfirmed = true)))
            nav.replaceAll(Screen.Home)
        }
        Text("Sample data is made up, so you can explore every screen first. Delete it any time in Privacy.", style = Small)
    }
}

@Composable
fun SourcesScreen(repo: Repository, state: LedgerState, nav: Nav, resumeTick: Int) {
    SourcesContent(repo, state, resumeTick, showContinue = !state.settings.onboarded, onContinue = { nav.go(Screen.Accounts) }, onBack = { nav.back() },
        onGmail = { nav.go(Screen.Email) })
}

/** Shared by onboarding and the Privacy centre. */
@Composable
fun SourcesContent(repo: Repository, state: LedgerState, resumeTick: Int, showContinue: Boolean, onContinue: () -> Unit, onBack: (() -> Unit)?, onGmail: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val tick = resumeTick // re-read system state when returning from Settings
    val listenerOn = PaymentNotificationListener.isEnabled(context)
    val smsGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    var importMsg by remember { mutableStateOf<String?>(null) }
    var showStatement by remember { mutableStateOf(false) }

    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) {
            repo.update { it.copy(settings = it.settings.copy(smsEnabled = true)) }
            importMsg = "Reading the last 12 months of bank SMS…"
            scope.launch {
                val count = withContext(Dispatchers.IO) { importSmsHistory(context, repo) }
                importMsg = "Added $count payments from SMS history."
            }
        } else {
            importMsg = "SMS access was not allowed. Arth still works with notifications and statements."
        }
    }
    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    ScreenColumn {
        Header("Choose what Arth can read", subtitle = if (showContinue) "Step 1 of 2" else "Data sources", onBack = onBack)
        Text("Turn on at least one. Everything is read on this phone, and you can switch it off any time.", style = Body.copy(color = C.muted))

        if (!BuildConfig.CAPTURE_ENABLED) Panel(color = C.amberTint, borderColor = C.amberTint) {
            Text("This is Arth Lite", style = Label)
            Text("Lite has no SMS or notification access, so it installs from a browser. It reads bank alert emails from Gmail; you can also share a bank SMS to Arth or import a CSV statement.",
                style = Body.copy(fontSize = 13.sp))
        }

        if (BuildConfig.CAPTURE_ENABLED) Panel(borderColor = if (listenerOn && state.settings.notificationsEnabled) C.green else C.border) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Payment notifications", style = Label)
                        Pill("Recommended")
                    }
                    Text("Logs payments the moment your bank, UPI or SMS app shows an alert.", style = Body.copy(color = C.muted, fontSize = 13.sp))
                }
                Switch(
                    checked = listenerOn && state.settings.notificationsEnabled,
                    onCheckedChange = { on ->
                        repo.update { it.copy(settings = it.settings.copy(notificationsEnabled = on)) }
                        if (on && !listenerOn) context.startActivity(PaymentNotificationListener.settingsIntent(context))
                        if (on && Build.VERSION.SDK_INT >= 33) notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.green),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(C.greenTint).padding(8.dp)) {
                    Text("Reads", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
                    Text("Amount, payee, account last 4, time. Only from bank, UPI and SMS apps.", style = Small.copy(color = C.ink))
                }
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(C.redTint).padding(8.dp)) {
                    Text("Never reads", style = Small.copy(color = C.red, fontWeight = FontWeight.SemiBold))
                    Text("OTPs, chats, WhatsApp, email or any other app.", style = Small.copy(color = C.ink))
                }
            }
            if (state.settings.notificationsEnabled && !listenerOn) {
                Text("Turn on \"Arth payment alerts\" on the next screen. If Android says \"Restricted setting\", open App info, tap ⋮, choose \"Allow restricted settings\", then try again.",
                    style = Small.copy(color = C.amberInk))
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
                }) { Text("Open App info", color = C.green) }
            }
        }

        if (BuildConfig.CAPTURE_ENABLED) Panel(borderColor = if (smsGranted && state.settings.smsEnabled) C.green else C.border) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Bank SMS", style = Label)
                        Pill("Optional", fg = C.muted, bg = C.divider)
                    }
                    Text("Adds up to 12 months of history. Only messages from banks are kept; OTPs are dropped.", style = Body.copy(color = C.muted, fontSize = 13.sp))
                }
                Switch(
                    checked = smsGranted && state.settings.smsEnabled,
                    onCheckedChange = { on ->
                        if (on) smsLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                        else repo.update { it.copy(settings = it.settings.copy(smsEnabled = false)) }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.green),
                )
            }
            importMsg?.let { Text(it, style = Small.copy(color = C.green)) }
        }

        Panel(borderColor = if (state.settings.emailAccounts.isNotEmpty()) C.green else C.border) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bank emails (Gmail)", style = Label)
                    Text(if (state.settings.emailAccounts.isEmpty()) "Alerts and card spends your banks email you. Read-only; other emails are never opened."
                        else "${state.settings.emailAccounts.size} Gmail account${if (state.settings.emailAccounts.size == 1) "" else "s"} connected",
                        style = Body.copy(color = C.muted, fontSize = 13.sp))
                }
                TextButton(onClick = onGmail) { Text(if (state.settings.emailAccounts.isEmpty()) "Connect" else "Manage", color = C.green, fontWeight = FontWeight.SemiBold) }
            }
        }

        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bank statements", style = Label)
                    Text("CSV export from your bank, for past months.", style = Body.copy(color = C.muted, fontSize = 13.sp))
                }
                TextButton(onClick = { showStatement = true }) { Text("Add file", color = C.green, fontWeight = FontWeight.SemiBold) }
            }
        }
        if (showStatement) StatementImportDialog(repo) { showStatement = false }

        if (showContinue) {
            PrimaryButton("Continue", enabled = !BuildConfig.CAPTURE_ENABLED || state.settings.notificationsEnabled || state.settings.smsEnabled || state.txns.isNotEmpty()) { onContinue() }
            TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Skip for now", color = C.muted) }
        }
    }
}

/** Reads the SMS inbox for the last 12 months through the normal pipeline. Returns payments added. */
fun importSmsHistory(context: android.content.Context, repo: Repository): Int {
    val now = System.currentTimeMillis()
    val events = SmsInbox.read(context, now - 365 * Time.DAY)
    val outcomes = repo.ingestAll(events)
    // Old suspicious messages are history, not emergencies: keep them listed but do not alarm.
    repo.update { s ->
        s.copy(alerts = s.alerts.map { if (it.status == AlertStatus.OPEN && it.createdAt < now - 2 * Time.DAY) it.copy(status = AlertStatus.DISMISSED) else it })
    }
    return outcomes.count { it is Pipeline.Outcome.Added }
}

@Composable
fun AccountsScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val detectedSalary = state.txns.filter { it.direction == Direction.CREDIT && it.categoryId == "salary" }.maxByOrNull { it.occurredAt }?.amountPaise
    var salaryText by remember { mutableStateOf(((state.settings.salaryPaise.takeIf { it > 0 } ?: detectedSalary ?: 0L) / 100).takeIf { it > 0 }?.toString() ?: "") }
    var plan by remember { mutableStateOf(state.settings.planStyle) }
    val mine = remember { mutableStateMapOf<String, Boolean>().apply { state.accounts.forEach { put(it.id, true) } } }

    ScreenColumn {
        Header(if (state.accounts.isEmpty()) "Your money, your plan" else "We found ${state.accounts.size} account${if (state.accounts.size == 1) "" else "s"}",
            subtitle = "Step 2 of 2", onBack = { nav.back() })
        if (state.accounts.isEmpty()) {
            Text("No accounts yet. They appear here as soon as the first bank alert arrives.", style = Body.copy(color = C.muted))
        } else {
            Text("From ${state.txns.size} payments. Untick any that are not yours.", style = Body.copy(color = C.muted))
            Panel {
                state.accounts.forEach { a ->
                    Row(Modifier.fillMaxWidth().clickable { mine[a.id] = !(mine[a.id] ?: true) }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${a.institution} ••${a.last4}", style = Label)
                            Text(if (a.type.name == "CREDIT_CARD") "Card" else "Bank account", style = Small)
                        }
                        Checkbox(mine[a.id] ?: true, { mine[a.id] = it }, colors = CheckboxDefaults.colors(checkedColor = C.green))
                    }
                }
            }
        }
        OutlinedTextField(
            value = salaryText, onValueChange = { v -> salaryText = v.filter { it.isDigit() } },
            label = { Text("Monthly take-home salary (₹)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
        )
        Text("How should we start your budget?", style = Label)
        listOf(
            PlanStyle.FIFTY_THIRTY_TWENTY to "50 / 30 / 20: needs, wants, saving",
            PlanStyle.ENVELOPES to "Envelopes: a limit per category",
            PlanStyle.PAY_YOURSELF_FIRST to "Pay yourself first: goals on payday",
        ).forEach { (p, label) ->
            Row(Modifier.fillMaxWidth().clickable { plan = p }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(plan == p, { plan = p }, colors = RadioButtonDefaults.colors(selectedColor = C.green))
                Text(label, style = Body)
            }
        }
        PrimaryButton("See my month") {
            val now = System.currentTimeMillis()
            repo.update { s0 ->
                var s = s0
                state.accounts.forEach { a -> s = LedgerOps.confirmAccount(s, a.id, mine[a.id] ?: true) }
                val salary = (salaryText.toLongOrNull() ?: 0L) * 100
                s = s.copy(settings = s.settings.copy(onboarded = true, salaryPaise = salary, planStyle = plan))
                if (s.budgets.isEmpty()) s = s.copy(budgets = BudgetEngine.suggestPlan(s, now))
                s
            }
            nav.replaceAll(Screen.Home)
        }
        Text("Salary ${if (detectedSalary != null) "found in your messages: ${Money.format(detectedSalary)}" else "is used to suggest a budget"}.", style = Small)
    }
}
