package com.arth.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.AlertKind
import com.arth.core.AlertStatus
import com.arth.core.LedgerState
import com.arth.core.Severity
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time

private val bankApps = mapOf(
    "HDFC Bank" to "com.snapwork.hdfc", "ICICI Bank" to "com.csam.icici.bank.imobile", "SBI" to "com.sbi.lotusintouch",
    "Axis Bank" to "com.axis.mobile", "Kotak Bank" to "com.msf.kbank.mobile",
)

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
fun AlertScreen(repo: Repository, state: LedgerState, nav: Nav, id: String) {
    val context = LocalContext.current
    val a = state.alerts.firstOrNull { it.id == id }
    if (a == null) {
        ScreenColumn {
            Header("Alert", onBack = { nav.back() })
            Text("This alert is no longer on this phone.", style = Body)
        }
        return
    }
    val t = a.txnId?.let { state.txn(it) }
    val institution = state.account(t?.accountId)?.institution
    val high = a.severity == Severity.HIGH
    val headColor = if (high) C.red else C.amberInk

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.fillMaxWidth().background(headColor).padding(start = 12.dp, end = 20.dp, top = 8.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.back() }) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
                Text("", modifier = Modifier.weight(1f))
                Pill(if (high) "HIGH RISK" else "CHECK THIS", fg = headColor, bg = Color.White)
            }
            Text(a.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
            Text(a.detail, color = Color(0xFFF6D9D5), fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
            if (a.status != AlertStatus.OPEN) Text("Marked: ${a.status.name.lowercase()}", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel {
                Text("Why this looks wrong", style = Label)
                a.reasons.forEach { Text("• $it", style = Body.copy(fontSize = 13.sp)) }
                Text("Flagged ${Time.day(a.createdAt)}, ${Time.clock(a.createdAt)}", style = Small)
            }
            Text(if (a.kind == AlertKind.SUSPICIOUS_PAYMENT) "If it was not you, act now" else "What to do", style = Label)
            if (a.kind == AlertKind.SUSPICIOUS_PAYMENT) {
                PrimaryButton("Block UPI and card in ${institution ?: "your bank"} app", color = C.red) {
                    val pkg = institution?.let { bankApps[it] }
                    val launch = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
                    if (launch != null) open(context, launch)
                    else open(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:1930")))
                    repo.update { LedgerOps.setAlertStatus(it, a.id, AlertStatus.REPORTED) }
                }
            } else {
                Text("Do not tap links, share OTPs or enter your UPI PIN. Delete the message.", style = Body)
            }
            SecondaryButton("Call 1930, cybercrime helpline", fg = C.red) { open(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:1930"))) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Report on cybercrime.gov.in", modifier = Modifier.weight(1f)) {
                    open(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://cybercrime.gov.in")))
                    repo.update { LedgerOps.setAlertStatus(it, a.id, AlertStatus.REPORTED) }
                }
                SecondaryButton("Report SMS on Chakshu", modifier = Modifier.weight(1f)) {
                    open(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://sancharsaathi.gov.in")))
                }
            }
            Text("Arth never opens links in suspicious messages and never moves money for you.", style = Small)
            if (a.kind == AlertKind.SUSPICIOUS_PAYMENT) {
                SecondaryButton("Yes, this was me") {
                    repo.update { LedgerOps.setAlertStatus(it, a.id, AlertStatus.SAFE) }
                    nav.back()
                }
            } else {
                SecondaryButton("Dismiss") {
                    repo.update { LedgerOps.setAlertStatus(it, a.id, AlertStatus.DISMISSED) }
                    nav.back()
                }
            }
        }
    }
}

@Composable
fun AlertsListScreen(state: LedgerState, nav: Nav) {
    val list = state.alerts.sortedByDescending { it.createdAt }
    ScreenColumn {
        Header("Alerts", subtitle = "${list.count { it.status == AlertStatus.OPEN }} open", onBack = { nav.back() })
        if (list.isEmpty()) Text("No alerts so far.", style = Body.copy(color = C.muted))
        list.forEach { a ->
            Panel(onClick = { nav.go(Screen.AlertDetail(a.id)) }, borderColor = if (a.status == AlertStatus.OPEN && a.severity == Severity.HIGH) C.red else C.border) {
                Row {
                    Text(a.title, style = Label, modifier = Modifier.weight(1f))
                    Text(a.severity.name.lowercase(), style = Small)
                }
                Text("${Time.day(a.createdAt)} · ${a.status.name.lowercase()}", style = Small)
            }
        }
    }
}
