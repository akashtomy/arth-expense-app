package com.arth.android.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.app.BuildConfig
import com.arth.app.R
import com.arth.core.AlertStatus
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Severity
import com.arth.core.TxnStatus
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time

// ---------------------------------------------------------------- Brand

/** The Arth mark: the launcher icon's rupee stroke on brand green. */
@Composable
fun ArthMark(size: Int = 36) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.3f).dp)).background(C.green), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.arth_mark), contentDescription = "Arth", modifier = Modifier.size((size * 0.72f).dp))
    }
}

/** Top of Home: brand and greeting on the left, notifications and the menu on the right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArthTopBar(state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    val notices = notices(context, state)
    val urgent = notices.any { it.tone == Tone.HIGH }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ArthMark()
        Column(Modifier.weight(1f)) {
            Text("arth", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = C.green, letterSpacing = (-0.5).sp, lineHeight = 24.sp)
            Text(greeting(state), style = Small, maxLines = 1)
        }
        IconButton(onClick = { nav.go(Screen.Notifications) }) {
            BadgedBox(badge = {
                if (notices.isNotEmpty()) Badge(containerColor = if (urgent) C.red else C.amber, contentColor = Color.White) {
                    Text(if (notices.size > 9) "9+" else notices.size.toString())
                }
            }) { Icon(Icons.Filled.Notifications, "Notifications", tint = C.ink) }
        }
        IconButton(onClick = { nav.go(Screen.Menu) }) { Icon(Icons.Filled.Menu, "Menu and settings", tint = C.ink) }
    }
}

private fun greeting(state: LedgerState): String {
    val h = java.time.LocalTime.now().hour
    val part = when (h) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
    val name = state.settings.userName.substringBefore(' ')
    return if (name.isBlank()) "$part · private, on this phone" else "$part, $name"
}

// ---------------------------------------------------------------- Notifications

enum class Tone { HIGH, MEDIUM, INFO, GOOD }

data class Notice(val key: String, val icon: String, val title: String, val body: String, val at: Long?, val tone: Tone, val go: Screen)

/** Everything that needs the person's attention. Each item goes away once it is dealt with. */
fun notices(context: Context, state: LedgerState): List<Notice> {
    val out = mutableListOf<Notice>()
    state.alerts.filter { it.status == AlertStatus.OPEN && it.severity != Severity.LOW }.sortedByDescending { it.createdAt }.forEach { a ->
        val high = a.severity == Severity.HIGH
        out += Notice("alert-${a.id}", if (high) "🚨" else "⚠️", (if (high) "High risk: " else "Check: ") + a.title,
            a.reasons.firstOrNull() ?: a.detail, a.createdAt, if (high) Tone.HIGH else Tone.MEDIUM, Screen.AlertDetail(a.id))
    }
    state.settings.emailAccounts.filter { it.needsReconnect }.forEach { e ->
        out += Notice("mail-${e.email}", "✉️", "Reconnect Gmail", "${e.email} stopped syncing. Bank emails are not being read until you sign in again.", null, Tone.MEDIUM, Screen.Email)
    }
    val review = state.txns.count { it.status == TxnStatus.NEEDS_REVIEW }
    if (review > 0) out += Notice("review", "🗂️", "$review payment${if (review == 1) "" else "s"} to check",
        "Swipe right to accept the category, left to change it.", state.txns.filter { it.status == TxnStatus.NEEDS_REVIEW }.maxOfOrNull { it.occurredAt }, Tone.INFO, Screen.Review(null))
    state.portfolio?.takeIf { it.readAt > state.settings.notifSeenAt }?.let { p ->
        out += Notice("cas-${p.asOf}", "📈", "New investment statement", "${Money.format(p.totalPaise)} as on ${Time.day(p.asOf)}, from ${p.source}.", p.readAt, Tone.GOOD, Screen.Investments)
    }
    ReleaseNotes.unseen(context, state).firstOrNull()?.let { r ->
        out += Notice("release-${r.version}", "✨", "Arth updated to ${r.version}",
            r.groups.firstOrNull()?.items?.take(2)?.joinToString(" · ") { it.substringBefore(':').take(50) } ?: "See what changed.", null, Tone.GOOD, Screen.WhatsNew)
    }
    return out
}

@Composable
fun NotificationsScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    val list = notices(context, state)
    LaunchedEffect(Unit) { repo.update { LedgerOps.markNotificationsSeen(it, System.currentTimeMillis()) } }
    ScreenColumn {
        Header("Notifications", subtitle = if (list.isEmpty()) null else "${list.size} need${if (list.size == 1) "s" else ""} a look", onBack = { nav.back() })
        if (list.isEmpty()) Panel {
            Text("🎉 You're all caught up", style = Label)
            Text("Risky messages, payments to check, Gmail problems, new investment statements and app updates show up here.", style = Small)
        }
        list.forEach { n ->
            val (bg, edge) = when (n.tone) {
                Tone.HIGH -> C.redTint to C.red
                Tone.MEDIUM -> C.amberTint to C.amber
                Tone.INFO -> C.card to C.border
                Tone.GOOD -> C.greenTint to C.greenTint
            }
            Panel(color = bg, borderColor = edge, onClick = { nav.go(n.go) }) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(n.icon, fontSize = 22.sp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(n.title, style = Label.copy(fontSize = 14.sp))
                        Text(n.body, style = Body.copy(fontSize = 13.sp), maxLines = 3)
                        n.at?.let { Text("${Time.day(it)}, ${Time.clock(it)}", style = Small) }
                    }
                }
            }
        }
        val past = state.alerts.count { it.status != AlertStatus.OPEN }
        if (past > 0) TextButton(onClick = { nav.go(Screen.Alerts) }) { Text("All alerts, including $past dealt with", color = C.green) }
    }
}

// ---------------------------------------------------------------- Menu

/** Profile and everything that is not a tab: accounts and cards, sources, categories, privacy. */
@Composable
fun MenuScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    var editName by remember { mutableStateOf(false) }
    var importCsv by remember { mutableStateOf(false) }
    fun count(g: AccountGroup) = state.accounts.count { AccountGroup.of(it.type) == g }

    ScreenColumn {
        Header("Menu", onBack = { nav.back() })

        // Profile.
        Panel(onClick = { editName = true }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val name = state.settings.userName
                Box(Modifier.size(52.dp).clip(CircleShape).background(C.green), contentAlignment = Alignment.Center) {
                    Text(if (name.isBlank()) "👤" else name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.weight(1f)) {
                    Text(name.ifBlank { "Add your name" }, style = Label.copy(fontSize = 17.sp, color = if (name.isBlank()) C.green else C.ink))
                    Text("${state.txns.size} payments · ${state.accounts.size} accounts · all on this phone", style = Small)
                }
                Text("Edit", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
            }
        }

        MenuSection("Money") {
            MenuRow("🏦", "Bank accounts", "${count(AccountGroup.BANK)}") { nav.go(Screen.AccountList(AccountGroup.BANK)) }
            MenuRow("💳", "Cards", "${count(AccountGroup.CARD)}") { nav.go(Screen.AccountList(AccountGroup.CARD)) }
            MenuRow("🍱", "Meal cards and wallets", "${count(AccountGroup.MEAL)}") { nav.go(Screen.AccountList(AccountGroup.MEAL)) }
            MenuRow("📈", "Investments", state.portfolio?.let { Money.compact(it.totalPaise) } ?: "Set up", last = true) { nav.go(Screen.Investments) }
        }

        MenuSection("Organise") {
            MenuRow("🏷️", "Categories and types", "${com.arth.core.Categories.all.size}") { nav.go(Screen.Categories) }
            val open = state.alerts.count { it.status == AlertStatus.OPEN }
            MenuRow("🛡️", "Scam alerts", if (open > 0) "$open open" else "None open", last = true) { nav.go(Screen.Alerts) }
        }

        MenuSection("Where Arth reads from") {
            if (BuildConfig.CAPTURE_ENABLED) {
                val on = state.settings.smsEnabled || state.settings.notificationsEnabled
                MenuRow("💬", "SMS and payment notifications", if (on) "On" else "Off") { nav.go(Screen.Sources) }
            } else MenuRow("💬", "SMS and payment notifications", "Full version only") { }
            if (com.arth.android.mail.GmailAccess.available) {
                val mails = state.settings.emailAccounts
                MenuRow("✉️", "Gmail", when {
                    mails.any { it.needsReconnect } -> "Reconnect"
                    mails.isEmpty() -> "Off"
                    else -> "${mails.size} account${if (mails.size == 1) "" else "s"}"
                }) { nav.go(Screen.Email) }
            }
            MenuRow("📄", "Import a bank statement (CSV)", "") { importCsv = true }
            MenuRow("🧪", "Test a bank SMS", "", last = true) { nav.go(Screen.TestMessage(null)) }
        }

        MenuSection("Notifications") {
            MenuRow("🌙", "Daily summary", if (state.settings.dailySummary) hourText(state.settings.summaryHour) else "Off", last = true) { nav.go(Screen.DailySummary) }
        }

        MenuSection("Privacy") {
            MenuRow("🔒", "Privacy and your data", "Backup, export, delete", last = true) { nav.go(Screen.Privacy) }
        }

        MenuSection("About") {
            MenuRow("✨", "What's new", BuildConfig.VERSION_NAME, last = true) { nav.go(Screen.WhatsNew) }
        }

        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            ArthMark(22)
            Text("  arth · अर्थ · version ${BuildConfig.VERSION_NAME}", style = Small)
        }
    }

    if (editName) {
        var name by remember { mutableStateOf(state.settings.userName) }
        AlertDialog(
            onDismissRequest = { editName = false },
            title = { Text("Your name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Used only for the greeting on Home. Kept on this phone.", style = Small)
                }
            },
            confirmButton = { TextButton(onClick = { repo.update { LedgerOps.setUserName(it, name) }; editName = false }) { Text("Save", color = C.green) } },
            dismissButton = { TextButton(onClick = { editName = false }) { Text("Cancel", color = C.muted) } },
        )
    }
    if (importCsv) StatementImportDialog(repo) { importCsv = false }
}

private fun hourText(h: Int): String = if (h > 12) "${h - 12} pm" else if (h == 12) "12 pm" else "$h am"

@Composable
private fun MenuSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title.uppercase(), style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp), modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) { content() }
    }
}

@Composable
private fun MenuRow(icon: String, title: String, value: String, last: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(C.greenTint), contentAlignment = Alignment.Center) { Text(icon, fontSize = 17.sp) }
        Text(title, style = Body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Text(value, style = Small)
        Text("›", style = Body.copy(color = C.muted, fontSize = 18.sp))
    }
    if (!last) HorizontalDivider(color = C.divider, modifier = Modifier.padding(start = 60.dp))
}
