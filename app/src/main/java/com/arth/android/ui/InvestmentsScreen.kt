package com.arth.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.android.invest.CasImport
import com.arth.android.invest.CasSecrets
import com.arth.core.AssetType
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.engine.Time
import kotlinx.coroutines.launch

private fun assetName(t: AssetType) = when (t) {
    AssetType.MUTUAL_FUND -> "Mutual funds"
    AssetType.EQUITY -> "Stocks"
    AssetType.ETF -> "ETFs"
    AssetType.BOND -> "Bonds and SGBs"
    AssetType.OTHER -> "Other"
}

private fun assetIcon(t: AssetType) = when (t) {
    AssetType.MUTUAL_FUND -> "📊"; AssetType.EQUITY -> "📈"; AssetType.ETF -> "🧺"; AssetType.BOND -> "🏛️"; AssetType.OTHER -> "📦"
}

private fun assetColor(t: AssetType) = when (t) {
    AssetType.MUTUAL_FUND -> CategoryPalette.blue
    AssetType.EQUITY -> CategoryPalette.green
    AssetType.ETF -> CategoryPalette.orange
    AssetType.BOND -> CategoryPalette.violet
    AssetType.OTHER -> Color(0xFF9AA39E)
}

/** Investments from the monthly consolidated account statement (CAS): every broker and fund house in one place. */
@Composable
fun InvestmentsScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var secrets by remember { mutableStateOf(CasSecrets.load(context)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(!secrets.hasAny) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            message = when (val o = CasImport.fromFile(context, repo, uri)) {
                is CasImport.Outcome.Read -> "Read ${o.holdings} holdings (${o.source})."
                CasImport.Outcome.NoPassword -> "Add your PAN first: the statement is locked with it."
                CasImport.Outcome.WrongPassword -> "The PDF did not open with the saved PAN or password."
                is CasImport.Outcome.NotUsable -> o.why
            }
            busy = false
        }
    }

    ScreenColumn {
        Header("Investments", subtitle = "From your consolidated account statement", onBack = { nav.back() })
        val p = state.portfolio

        if (p != null) {
            val invested = p.investedPaise
            val withCost = p.valueWithCostPaise
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.green).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("PORTFOLIO VALUE", color = Color(0xFFCDE7DA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(Money.format(p.totalPaise), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                Text("As on ${Time.day(p.asOf)} · ${p.source}", color = Color(0xFFE3F1EA), fontSize = 12.sp)
                if (invested != null && invested > 0) {
                    val gain = withCost - invested
                    val pct = gain * 1000 / invested / 10.0
                    Text((if (gain >= 0) "▲ " else "▼ ") + "${Money.format(kotlin.math.abs(gain))} (${"%.1f".format(kotlin.math.abs(pct))}%) on ${Money.format(invested)} invested in funds",
                        color = if (gain >= 0) Color(0xFFCDF3DF) else Color(0xFFFFD2CC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Split by asset type.
            val byType = p.holdings.groupBy { it.type }.mapValues { (_, l) -> l.sumOf { it.valuePaise } }.entries.sortedByDescending { it.value }
            Panel {
                Text("What you hold", style = Label)
                Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    byType.forEach { (t, v) -> if (v > 0) Box(Modifier.weight(v.toFloat()).fillMaxHeight().background(assetColor(t))) }
                }
                byType.forEach { (t, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(assetColor(t)))
                        Text("${assetIcon(t)} ${assetName(t)}", style = Body, modifier = Modifier.weight(1f))
                        Text("${(v * 100 / p.totalPaise.coerceAtLeast(1))}%", style = Small)
                        Text(Money.format(v), style = Body.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }

            // Value statement by statement.
            if (state.portfolioHistory.size >= 2) Panel {
                Text("Value by statement", style = Label)
                val pts = state.portfolioHistory.takeLast(8)
                val max = pts.maxOf { it.valuePaise }.coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                    pts.forEach { pt ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Money.compact(pt.valuePaise).removePrefix("₹"), style = Small.copy(fontSize = 10.sp), maxLines = 1)
                            Box(Modifier.fillMaxWidth(0.6f).height((80f * pt.valuePaise / max).dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(C.green))
                            Text(Time.day(pt.asOf).substringAfter(' ').take(3), style = Small.copy(fontSize = 10.sp), maxLines = 1)
                        }
                    }
                }
            }

            // Holdings.
            AssetType.values().forEach { t ->
                val list = p.holdings.filter { it.type == t }.sortedByDescending { it.valuePaise }
                if (list.isEmpty()) return@forEach
                SectionTitle("${assetIcon(t)} ${assetName(t)}", trailing = "${list.size}")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                    list.forEachIndexed { i, h ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(h.name, style = Body.copy(fontWeight = FontWeight.Medium), maxLines = 2)
                                Text("${"%,.3f".format(h.units)} units × ₹${"%,.2f".format(h.price)}", style = Small)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(Money.format(h.valuePaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                                h.investedPaise?.takeIf { it > 0 }?.let { c ->
                                    val g = h.valuePaise - c
                                    Text((if (g >= 0) "+" else "−") + "${"%.1f".format(kotlin.math.abs(g * 100.0 / c))}%",
                                        style = Small.copy(color = if (g >= 0) C.green else C.red, fontWeight = FontWeight.SemiBold))
                                }
                            }
                        }
                        if (i < list.lastIndex) HorizontalDivider(color = C.divider)
                    }
                }
            }
        } else {
            Panel(color = C.greenTint, borderColor = C.greenTint) {
                Text("All your investments, free", style = Label)
                Text("Every month CDSL or NSDL email you a Consolidated Account Statement (CAS): your stocks, ETFs and mutual funds " +
                    "across Zerodha, Groww, Coin, banks and fund houses, linked to your PAN. Arth opens it on this phone and shows what you own.",
                    style = Body.copy(fontSize = 13.sp))
            }
        }

        // Passwords.
        if (editing) Panel {
            Text("Statement passwords", style = Label)
            Text("CDSL and NSDL lock the CAS PDF with your PAN in capitals. It is kept encrypted on this phone and used only to open the statement.", style = Small)
            var pan by remember { mutableStateOf(secrets.pan) }
            var other by remember { mutableStateOf(secrets.otherPassword) }
            OutlinedTextField(pan, { pan = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(10) }, label = { Text("PAN") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth())
            if (pan.isNotEmpty() && !CasSecrets.looksLikePan(pan)) Text("A PAN has 5 letters, 4 digits and a letter, e.g. ABCDE1234F", style = Small.copy(color = C.red))
            OutlinedTextField(other, { other = it.take(40) }, label = { Text("CAMS / KFintech statement password (optional)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            PrimaryButton("Save", enabled = CasSecrets.looksLikePan(pan) || other.isNotBlank()) {
                val s = CasSecrets.Secrets(pan, other)
                CasSecrets.save(context, s)
                secrets = s
                editing = false
                message = "Saved. Now read your latest statement."
            }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PAN saved (${secrets.pan.take(2)}•••••${secrets.pan.takeLast(1)})", style = Small, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = true }) { Text("Change", color = C.green) }
            TextButton(onClick = { CasSecrets.forget(context); secrets = CasSecrets.Secrets("", ""); editing = true }) { Text("Forget", color = C.red) }
        }

        if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(color = C.green, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            Text("Opening your statement…", style = Body)
        }
        message?.let { Text(it, style = Body.copy(color = C.green, fontSize = 13.sp)) }

        if (state.settings.emailAccounts.isNotEmpty()) PrimaryButton(if (p == null) "Read my CAS from Gmail" else "Check Gmail for a newer statement", enabled = !busy && secrets.hasAny) {
            scope.launch { busy = true; message = CasImport.fromGmail(context, repo); busy = false }
        }
        SecondaryButton("Open a CAS PDF from this phone", fg = C.green) { picker.launch(arrayOf("application/pdf")) }
        Text("No statement yet? Ask CDSL (cdslindia.com → CAS) or CAMS (camsonline.com → Mailback) to email one. " +
            "Values are as on the statement date; new statements arrive monthly and Arth reads them in the daily scan.", style = Small)
    }
}
