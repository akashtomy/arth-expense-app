package com.arth.android.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.arth.android.capture.SmsInbox
import com.arth.android.data.Repository
import com.arth.android.mail.MailSync
import com.arth.app.BuildConfig
import com.arth.core.AlertStatus
import com.arth.core.Categories
import com.arth.core.Channel
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.engine.MonthReport
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.engine.split
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

/** Scans one month of bank messages, then shows where that month's money went. */
@Composable
fun MonthlyScreen(repo: Repository, state: LedgerState, nav: Nav, monthKey: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = System.currentTimeMillis()
    val current = Time.month(now)
    var month by remember(monthKey) { mutableStateOf(runCatching { YearMonth.parse(monthKey) }.getOrDefault(current)) }
    var scanning by remember { mutableStateOf(false) }
    var scanResult by remember(month) { mutableStateOf<String?>(null) }
    var showStatement by remember { mutableStateOf(false) }

    fun scan() {
        scanning = true
        scanResult = null
        val m = month
        scope.launch {
            scanResult = withContext(Dispatchers.IO) {
                try {
                    val events = if (BuildConfig.CAPTURE_ENABLED) SmsInbox.readRange(context, scanFrom(m), Time.endOfMonthExclusive(m)) else emptyList()
                    val outcomes = repo.ingestAll(events)
                    // Old warnings from a past month are history: keep them listed without alarming.
                    if (m.isBefore(current)) repo.update { s ->
                        s.copy(alerts = s.alerts.map { a ->
                            if (a.status == AlertStatus.OPEN && a.createdAt < now - 2 * Time.DAY && a.createdAt >= Time.startOfMonth(m)) a.copy(status = AlertStatus.DISMISSED) else a
                        })
                    }
                    val added = outcomes.count { it is Pipeline.Outcome.Added }
                    val known = outcomes.count { it is Pipeline.Outcome.Merged || (it is Pipeline.Outcome.Ignored && it.reason == "already read") }
                    val warnings = outcomes.count { it is Pipeline.Outcome.AlertOnly }
                    if (!BuildConfig.CAPTURE_ENABLED) null
                    else "Read ${events.size} messages from ${Time.monthLabel(m)}: $added new payment${if (added == 1) "" else "s"}, $known already in Arth" +
                        (if (warnings > 0) ", $warnings suspicious message${if (warnings == 1) "" else "s"}" else "") + "."
                } catch (e: SecurityException) {
                    "SMS access is off. Allow it to scan messages."
                } catch (e: Exception) {
                    "Scan failed: ${e.message}"
                }
            }
            // Bank alert emails for the same month, from every connected Gmail account.
            if (repo.state.value.settings.emailAccounts.isNotEmpty()) {
                val mail = withContext(Dispatchers.IO) {
                    runCatching { MailSync.syncRange(context, repo, scanFrom(m), Time.endOfMonthExclusive(m)) }.getOrElse { emptyList() }
                }
                if (mail.isNotEmpty()) scanResult = listOfNotNull(scanResult, MailSync.summary(mail)).joinToString("\n")
            }
            scanning = false
        }
    }

    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) {
            repo.update { it.copy(settings = it.settings.copy(smsEnabled = true)) }
            scan()
        } else scanResult = "SMS access was not allowed, so messages cannot be scanned. You can import a statement instead."
    }

    val r = MonthReport.build(state, month, now)

    ScreenColumn {
        Header("Monthly report", subtitle = "Scan and analyse a month", onBack = if (nav.canGoBack) ({ nav.back() }) else null)

        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.card), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "Previous month", tint = C.ink) }
            Text(Time.monthLabel(month), style = Label, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            IconButton(onClick = { if (month.isBefore(current)) month = month.plusMonths(1) }, enabled = month.isBefore(current)) {
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Next month", tint = if (month.isBefore(current)) C.ink else C.border)
            }
        }

        Panel {
            if (BuildConfig.CAPTURE_ENABLED) {
                Text("Scan bank messages for ${Time.monthLabel(month)}", style = Label)
                Text("Reads this month's SMS on the phone" + (if (state.settings.emailAccounts.isNotEmpty()) " and bank emails from your connected Gmail" else "") +
                    ". It also reads the last $SCAN_EXTRA_DAYS days of the month before, so a salary paid early for this month is found. Only bank and card alerts are kept; payments already in Arth are not added twice.",
                    style = Body.copy(color = C.muted, fontSize = 13.sp))
                if (scanning) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = C.green, strokeWidth = 2.dp, modifier = Modifier.height(20.dp))
                        Text("Scanning…", style = Body)
                    }
                } else {
                    PrimaryButton(if (r.isEmpty) "Scan messages" else "Scan again") {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            if (!state.settings.smsEnabled) repo.update { it.copy(settings = it.settings.copy(smsEnabled = true)) }
                            scan()
                        } else smsPermission.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                    }
                }
            } else {
                Text("Add this month's payments", style = Label)
                Text("Arth Lite cannot read SMS. Read your bank emails from Gmail, import your bank's CSV statement for ${Time.monthLabel(month)}, or share bank SMS to Arth one by one.",
                    style = Body.copy(color = C.muted, fontSize = 13.sp))
                if (scanning) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = C.green, strokeWidth = 2.dp, modifier = Modifier.height(20.dp))
                        Text("Reading bank emails…", style = Body)
                    }
                } else if (state.settings.emailAccounts.isNotEmpty()) {
                    PrimaryButton("Read bank emails for ${Time.monthLabel(month)}") { scan() }
                } else {
                    SecondaryButton("Connect Gmail", fg = C.green) { nav.go(Screen.Email) }
                }
                SecondaryButton("Import a statement", fg = C.green) { showStatement = true }
            }
            scanResult?.let { Text(it, style = Body.copy(color = C.green, fontSize = 13.sp)) }
        }

        if (r.isEmpty) {
            Panel {
                Text("No payments for ${Time.monthLabel(month)} yet", style = Label)
                Text(if (BuildConfig.CAPTURE_ENABLED) "Scan the month's messages to build its report." else "Import a statement to build its report.",
                    style = Body.copy(color = C.muted))
            }
            return@ScreenColumn
        }

        // Totals.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val change = r.changeVsPrevPct
            BigStat("Spent", Money.format(r.spendPaise),
                change?.let { "${if (it > 0) "+" else ""}$it% vs ${month.minusMonths(1).month.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() }}" },
                if ((change ?: 0) > 10) C.red else C.muted, Modifier.weight(1f))
            BigStat("Income", Money.format(r.incomePaise), null, C.muted, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigStat("Saved", Money.format(r.savedPaise), r.savingRatePct?.let { "$it% of income" }, if ((r.savingRatePct ?: 0) >= 20) C.green else C.muted, Modifier.weight(1f))
            BigStat("Left over", Money.format(r.netPaise), "${Money.format(r.avgPerDayPaise)} spent a day", C.muted, Modifier.weight(1f))
        }

        if (r.observations.isNotEmpty()) {
            SectionTitle("What stands out")
            Panel {
                r.observations.forEach { Text("• $it", style = Body.copy(fontSize = 13.sp)) }
            }
        }

        SectionTitle("Where it went", trailing = "${r.paymentsCount} payments")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 14.dp, vertical = 6.dp)) {
            val top = r.categories.firstOrNull()?.paise ?: 1
            r.categories.forEachIndexed { i, c ->
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Categories.name(c.categoryId), style = Body, modifier = Modifier.weight(1f))
                        Text("${c.sharePct}%  ", style = Small)
                        Text(Money.format(c.paise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                    }
                    Bar(c.paise.toFloat() / top, color = if (Categories.get(c.categoryId).fixed) C.slate else C.green)
                    c.usualPaise?.let { u ->
                        val diff = c.paise - u
                        val text = when {
                            u == 0L -> "New this month"
                            kotlin.math.abs(diff) < Money.rupees(200) -> "About usual (${Money.format(u)})"
                            diff > 0 -> "${Money.format(diff)} above usual ${Money.format(u)}"
                            else -> "${Money.format(-diff)} below usual ${Money.format(u)}"
                        }
                        Text(text, style = Small.copy(color = if (diff > Money.rupees(1000)) C.amberInk else C.muted))
                    }
                }
                if (i < r.categories.lastIndex) HorizontalDivider(color = C.divider)
            }
        }

        SectionTitle("Day by day", trailing = "Highest ${Money.format(r.daily.maxOrNull() ?: 0)}")
        Panel { DailyBars(r.daily) }

        r.split()?.let { (n, w, s) ->
            SectionTitle("Needs, wants, saving")
            Panel {
                Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(n to C.slate, w to C.green, s to C.amber).forEach { (v, col) ->
                        if (v > 0) androidx.compose.foundation.layout.Box(Modifier.weight(v.toFloat()).height(12.dp).background(col))
                    }
                    val rest = 100 - n - w - s
                    if (rest > 0) androidx.compose.foundation.layout.Box(Modifier.weight(rest.toFloat()).height(12.dp).background(C.border))
                }
                Legend(C.slate, "Needs $n% (guideline 50%)")
                Legend(C.green, "Wants $w% (guideline 30%)")
                Legend(C.amber, "Saving $s% (guideline 20%)")
            }
        }

        SectionTitle("Who you paid most")
        Panel {
            r.payees.forEach { p ->
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = Body, maxLines = 1)
                        Text("${Categories.name(p.categoryId)} · ${p.count} payment${if (p.count == 1) "" else "s"}", style = Small)
                    }
                    Text(Money.format(p.paise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }

        SectionTitle("Biggest payments")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
            r.biggest.forEachIndexed { i, t ->
                TxnRow(t) { nav.go(Screen.Txn(t.id)) }
                if (i < r.biggest.lastIndex) HorizontalDivider(color = C.divider)
            }
        }

        if (r.byChannel.isNotEmpty()) {
            SectionTitle("How you paid")
            Panel {
                r.byChannel.forEach { (ch, v) ->
                    Row {
                        Text(channelName(ch), style = Body, modifier = Modifier.weight(1f))
                        Text(Money.format(v), style = Body)
                    }
                }
            }
        }
        if (r.reviewCount > 0) SecondaryButton("Review ${r.reviewCount} payment${if (r.reviewCount == 1) "" else "s"}") { nav.go(Screen.Review(null)) }
    }
    if (showStatement) StatementImportDialog(repo) { showStatement = false }
}

@Composable
private fun BigStat(label: String, value: String, note: String?, noteColor: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(C.card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Small)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.ink, maxLines = 1)
        if (note != null) Text(note, style = Small.copy(color = noteColor))
    }
}

/** One bar per day; the tallest day is the accent colour. */
@Composable
private fun DailyBars(daily: List<Long>) {
    val max = (daily.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val peak = daily.indexOf(daily.maxOrNull() ?: -1L)
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val n = daily.size
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        daily.forEachIndexed { i, v ->
            val h = if (v <= 0) 2.dp.toPx() else (v.toFloat() / max) * size.height
            drawRect(
                color = when {
                    v <= 0 -> C.divider
                    i == peak -> C.amber
                    else -> C.green
                },
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h),
            )
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text("1", style = Small, modifier = Modifier.weight(1f))
        Text("${(daily.size + 1) / 2}", style = Small, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text("${daily.size}", style = Small, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

private fun channelName(c: Channel) = when (c) {
    Channel.UPI -> "UPI"
    Channel.CARD -> "Card"
    Channel.ATM -> "Cash (ATM)"
    Channel.NETBANKING -> "Net banking"
    Channel.CASH -> "Cash"
    else -> c.name
}

/** A month scan also reads the end of the previous month: salaries for this month often arrive then. */
const val SCAN_EXTRA_DAYS = 10
fun scanFrom(m: java.time.YearMonth): Long = Time.startOfMonth(m) - SCAN_EXTRA_DAYS * Time.DAY
