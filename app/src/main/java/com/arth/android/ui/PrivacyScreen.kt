package com.arth.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.capture.PaymentNotificationListener
import com.arth.app.BuildConfig
import com.arth.android.data.Repository
import com.arth.core.AlertStatus
import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.RawEvent
import com.arth.core.Source
import com.arth.core.engine.Pipeline
import com.arth.core.io.BackupCrypto
import com.arth.core.io.Exports
import com.arth.core.io.LedgerCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PrivacyScreen(repo: Repository, state: LedgerState, nav: Nav, resumeTick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val tick = resumeTick
    var message by remember { mutableStateOf<String?>(null) }
    var askBackupPass by remember { mutableStateOf(false) }
    var pendingPass by remember { mutableStateOf<CharArray?>(null) }
    var restoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showStatement by remember { mutableStateOf(false) }
    var retentionMenu by remember { mutableStateOf(false) }
    var hourMenu by remember { mutableStateOf(false) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) message = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(Exports.ledgerCsv(repo.state.value).toByteArray()) }
            "Exported ${repo.state.value.txns.size} payments as CSV."
        }.getOrElse { "Export failed: ${it.message}" }
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pass = pendingPass
        pendingPass = null
        if (uri != null && pass != null) scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = BackupCrypto.encrypt(LedgerCodec.encode(repo.state.value), pass)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    "Encrypted backup saved. Keep the passphrase safe: Arth cannot recover it."
                }.getOrElse { "Backup failed: ${it.message}" }
            }
            pass.fill(' ')
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreBytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    }

    val listenerOn = PaymentNotificationListener.isEnabled(context)
    ScreenColumn {
        Header("Privacy and settings", subtitle = "You are in control", onBack = if (nav.canGoBack) ({ nav.back() }) else null)
        Panel(color = C.green, borderColor = C.green) {
            Text("Everything is on this phone, encrypted", style = Label.copy(color = androidx.compose.ui.graphics.Color.White))
            Text("${state.txns.size} payments · ${state.accounts.size} accounts · ${"%.1f".format(repo.storedBytes() / 1024.0)} KB. " +
                if (com.arth.android.mail.GmailAccess.available) "Internet is used only to fetch bank emails from Gmail, if you connect it; your data is never uploaded."
                else "This app has no internet permission, so nothing can be sent anywhere.",
                style = Body.copy(color = C.greenTint, fontSize = 13.sp))
        }
        Panel(onClick = { nav.go(Screen.Investments) }) {
            Text("📈 Investments (CAS statement)", style = Label)
            Text("Your PAN is kept encrypted on this phone and used only to open the statement PDF.", style = Small)
        }
        Panel(onClick = { nav.go(Screen.WhatsNew) }) {
            Text("✨ What's new in ${BuildConfig.VERSION_NAME}", style = Label)
            Text("Release notes for every version", style = Small)
        }
        SectionTitle("What Arth can read")
        if (!BuildConfig.CAPTURE_ENABLED) Panel {
            Text("Arth Lite: no SMS or notification access", style = Body)
            Text("Reads bank emails from Gmail. Share or paste bank SMS, or import CSV statements. The full version also reads payment notifications and bank SMS.", style = Small)
        } else Panel(onClick = { nav.go(Screen.Sources) }) {
            Row { Text("Payment notifications", style = Body, modifier = Modifier.weight(1f)); Text(if (listenerOn && state.settings.notificationsEnabled) "On" else "Off", style = Small) }
            Row { Text("Bank SMS", style = Body, modifier = Modifier.weight(1f)); Text(if (state.settings.smsEnabled) "On" else "Off", style = Small) }
            Text("Change sources", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
        }
        if (com.arth.android.mail.GmailAccess.available) Panel(onClick = { nav.go(Screen.Email) }) {
            val accounts = state.settings.emailAccounts
            Row {
                Text("Bank emails (Gmail)", style = Body, modifier = Modifier.weight(1f))
                Text(if (accounts.isEmpty()) "Off" else "${accounts.size} account${if (accounts.size == 1) "" else "s"}", style = Small)
            }
            if (accounts.any { it.needsReconnect }) Text("Reconnect needed", style = Small.copy(color = C.red))
            Text(if (accounts.isEmpty()) "Connect Gmail" else "Manage accounts", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Keep message text", style = Body)
                    Text("For fixing mistakes, then deleted", style = Small)
                }
                Box {
                    TextButton(onClick = { retentionMenu = true }) {
                        Text(if (state.settings.rawRetentionDays == 0) "Never ▾" else "${state.settings.rawRetentionDays} days ▾", color = C.ink)
                    }
                    DropdownMenu(expanded = retentionMenu, onDismissRequest = { retentionMenu = false }) {
                        listOf(0, 7, 30).forEach { d ->
                            DropdownMenuItem(text = { Text(if (d == 0) "Never keep" else "$d days") }, onClick = {
                                retentionMenu = false
                                repo.update { s -> s.copy(settings = s.settings.copy(rawRetentionDays = d), txns = if (d == 0) s.txns.map { it.copy(rawText = null, rawExpiresAt = null) } else s.txns) }
                            })
                        }
                    }
                }
            }
            HorizontalDivider(color = C.divider)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Block screenshots", style = Body)
                    Text("Hides Arth in the recent-apps view too", style = Small)
                }
                Switch(state.settings.blockScreenshots, { on -> repo.update { it.copy(settings = it.settings.copy(blockScreenshots = on)) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.green))
            }
        }
        SectionTitle("Daily summary")
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Scan and notify every evening", style = Body)
                    Text(if (BuildConfig.CAPTURE_ENABLED) "Reads new bank SMS and bank emails, then tells you what was captured" else "Reads new bank emails, then tells you what was added that day", style = Small)
                }
                Switch(state.settings.dailySummary, { on ->
                    repo.update { it.copy(settings = it.settings.copy(dailySummary = on)) }
                    if (on) com.arth.android.capture.DailyScheduler.schedule(context, state.settings.summaryHour, replace = true)
                    else com.arth.android.capture.DailyScheduler.cancel(context)
                    if (on && android.os.Build.VERSION.SDK_INT >= 33) notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }, colors = SwitchDefaults.colors(checkedTrackColor = C.green))
            }
            if (state.settings.dailySummary) {
                HorizontalDivider(color = C.divider)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Time", style = Body, modifier = Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { hourMenu = true }) { Text(hourLabel(state.settings.summaryHour) + " ▾", color = C.ink) }
                        DropdownMenu(expanded = hourMenu, onDismissRequest = { hourMenu = false }) {
                            listOf(19, 20, 21, 22, 23).forEach { h ->
                                DropdownMenuItem(text = { Text(hourLabel(h)) }, onClick = {
                                    hourMenu = false
                                    repo.update { it.copy(settings = it.settings.copy(summaryHour = h)) }
                                    com.arth.android.capture.DailyScheduler.schedule(context, h, replace = true)
                                })
                            }
                        }
                    }
                }
                TextButton(onClick = {
                    com.arth.android.capture.DailyScheduler.runNow(context)
                    message = "Scanning now; the summary arrives as a notification in a moment."
                }) { Text("Scan now and send summary", color = C.green, fontWeight = FontWeight.SemiBold) }
            }
        }
        SectionTitle("Tools")
        val open = state.alerts.count { it.status == AlertStatus.OPEN }
        SecondaryButton("Alerts${if (open > 0) " ($open open)" else ""}") { nav.go(Screen.Alerts) }
        SecondaryButton("Test a bank SMS") { nav.go(Screen.TestMessage(null)) }
        SecondaryButton("Import a bank statement (CSV)") { showStatement = true }
        SectionTitle("Your copy")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Back up", modifier = Modifier.weight(1f)) { askBackupPass = true }
            SecondaryButton("Restore", modifier = Modifier.weight(1f)) { restoreLauncher.launch(arrayOf("*/*")) }
        }
        SecondaryButton("Export payments as CSV") { csvLauncher.launch("arth-payments.csv") }
        message?.let { Text(it, style = Small.copy(color = C.green)) }
        SecondaryButton("Delete everything", fg = C.red) { confirmDelete = true }
        Text("Wipes the data and destroys its key. It cannot be undone.", style = Small)
    }

    if (showStatement) StatementImportDialog(repo) { showStatement = false }
    if (askBackupPass) PasswordDialog(
        "Encrypted backup", "Choose a passphrase. You will need it to restore; Arth cannot recover it.", confirm = true,
        onDismiss = { askBackupPass = false },
    ) { pass ->
        askBackupPass = false
        pendingPass = pass
        backupLauncher.launch("arth-backup.arth")
    }
    restoreBytes?.let { bytes ->
        PasswordDialog("Restore backup", "This replaces the data on this phone with the backup.", confirm = false,
            onDismiss = { restoreBytes = null }) { pass ->
            restoreBytes = null
            scope.launch {
                message = withContext(Dispatchers.IO) {
                    try {
                        val restored = LedgerCodec.decode(BackupCrypto.decrypt(bytes, pass))
                        repo.replace(restored)
                        "Restored ${restored.txns.size} payments."
                    } catch (e: BackupCrypto.WrongPassphrase) {
                        "Wrong passphrase, or not an Arth backup."
                    } catch (e: Exception) {
                        "Restore failed: ${e.message}"
                    } finally {
                        pass.fill(' ')
                    }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete everything?") },
        text = { Text("All ${state.txns.size} payments, budgets, tax details and settings on this phone are deleted and the encryption key is destroyed. Backups you saved elsewhere are not touched. This cannot be undone.") },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                repo.wipeEverything()
                nav.replaceAll(Screen.Welcome)
            }) { Text("Delete everything", color = C.red) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = C.muted) } },
    )
}

/** Paste or share a bank SMS: see what Arth reads from it, then add it if it looks right. */
@Composable
fun TestMessageScreen(repo: Repository, nav: Nav, prefill: String?) {
    var sender by remember { mutableStateOf("VM-HDFCBK-S") }
    var text by remember { mutableStateOf(prefill ?: "") }
    var result by remember { mutableStateOf<String?>(null) }
    ScreenColumn {
        Header("Test a bank SMS", subtitle = "Paste or share a message", onBack = { nav.back() })
        Text("Copy a bank or UPI message from your SMS app and paste it here, or use Share › Arth. Nothing is saved until you tap Add.", style = Body.copy(color = C.muted))
        OutlinedTextField(sender, { sender = it }, label = { Text("Sender, e.g. VM-HDFCBK-S") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(text, { text = it }, label = { Text("Message") }, minLines = 4, modifier = Modifier.fillMaxWidth())
        PrimaryButton("Read it", enabled = text.isNotBlank()) {
            val r = Pipeline.ingest(repo.state.value, RawEvent(Source.MANUAL, sender, text, System.currentTimeMillis()))
            result = describe(r.outcome)
        }
        result?.let { Panel { Text(it, style = Body) } }
        if (result != null && !result!!.startsWith("Not saved")) {
            SecondaryButton("Add to my payments", fg = C.green) {
                repo.ingest(RawEvent(Source.MANUAL, sender, text, System.currentTimeMillis()))
                nav.back()
            }
        }
    }
}

private fun describe(o: Pipeline.Outcome): String = when (o) {
    is Pipeline.Outcome.Added -> {
        val t = o.txn
        buildString {
            append(if (t.direction == Direction.DEBIT) "Payment of ${Money.format(t.amountPaise)}" else "Money in: ${Money.format(t.amountPaise)}")
            append(" · ${t.payee}\nCategory: ${Categories.name(t.categoryId)} (${if (t.status.name == "CONFIRMED") "sure" else "you will be asked"})")
            append("\nChannel: ${t.channel.name}")
            t.reference?.let { append(" · Ref $it") }
            append("\nConfidence ${(t.confidence * 100).toInt()}%")
            o.alert?.let { append("\n\nAlert: ${it.title}\n" + it.reasons.joinToString("\n") { r -> "• $r" }) }
        }
    }
    is Pipeline.Outcome.Merged -> "Already in your payments (same payment from another source)."
    is Pipeline.Outcome.AlertOnly -> "Not a payment, but it looks risky:\n" + o.alert.reasons.joinToString("\n") { "• $it" }
    is Pipeline.Outcome.Ignored -> "Not saved: ${o.reason}."
    is Pipeline.Outcome.BalanceUpdated -> "Balance message: account ••${o.accountLast4} now shows ${Money.format(o.balancePaise)}."
}

private fun hourLabel(h: Int): String = if (h > 12) "${h - 12}:00 pm" else if (h == 12) "12:00 pm" else "$h:00 am"
