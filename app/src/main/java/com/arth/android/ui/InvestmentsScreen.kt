package com.arth.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

/** Investments from the monthly consolidated account statement (CAS): every broker and fund house in one place. */
@Composable
fun InvestmentsScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var secrets by remember { mutableStateOf(CasSecrets.load(context)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(!secrets.hasAny) }
    var typeFilter by remember { mutableStateOf<AssetType?>(null) }
    var providerFilter by remember { mutableStateOf<String?>(null) }
    var openHolding by remember { mutableStateOf<com.arth.core.Holding?>(null) }
    var openSip by remember { mutableStateOf<com.arth.core.invest.SipLinker.Sip?>(null) }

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
            val byType = p.holdings.groupBy { it.type }
            // Hero: value, date, gain, and how many of each.
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.green).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("PORTFOLIO VALUE", color = Color(0xFFCDE7DA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                Text(Money.format(p.totalPaise), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                if (invested != null && invested > 0) {
                    val gain = withCost - invested
                    val pct = gain * 1000 / invested / 10.0
                    Text((if (gain >= 0) "▲ " else "▼ ") + "${Money.format(kotlin.math.abs(gain))} (${"%.1f".format(kotlin.math.abs(pct))}%) on ${Money.format(invested)} put into funds",
                        color = if (gain >= 0) Color(0xFFCDF3DF) else Color(0xFFFFD2CC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(listOf(AssetType.EQUITY, AssetType.ETF, AssetType.MUTUAL_FUND, AssetType.BOND).mapNotNull { t ->
                    byType[t]?.map { it.isin }?.distinct()?.size?.let { n -> "$n ${assetName(t, plural = n != 1).lowercase()}" }
                }.joinToString(" · ") + "  ·  as on ${Time.day(p.asOf)}", color = Color(0xFFE3F1EA), fontSize = 12.sp)
            }

            // Tiles by type: tap to show only that kind below.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AssetType.EQUITY, AssetType.ETF, AssetType.MUTUAL_FUND, AssetType.BOND).filter { byType.containsKey(it) || it != AssetType.BOND }.forEach { t ->
                    val list = byType[t].orEmpty()
                    val v = list.sumOf { it.valuePaise }
                    val on = typeFilter == t
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) assetColor(t).copy(alpha = 0.12f) else C.card)
                            .border(1.5.dp, if (on) assetColor(t) else C.border, RoundedCornerShape(16.dp))
                            .clickable { typeFilter = if (on) null else t }.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AssetGlyph(t, 30)
                        Text("${list.map { it.isin }.distinct().size}", style = Label.copy(fontSize = 20.sp))
                        Text(assetName(t).substringBefore(" and"), style = Small, maxLines = 1)
                        Text(if (v > 0) Money.compact(v) else "—", style = Small.copy(fontWeight = FontWeight.SemiBold, color = C.ink), maxLines = 1)
                    }
                }
            }

            // Where it is held: demat accounts by broker, funds by fund house.
            val providers = p.holdings.groupBy { it.account ?: it.amc ?: "Other" }
                .map { (k, l) -> Triple(k, l, l.sumOf { it.valuePaise }) }.sortedByDescending { it.third }
            if (providers.size > 1 || providers.any { it.first != "Other" }) {
                SectionTitle("Where it's held", trailing = "Tap to filter")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                    providers.forEachIndexed { i, (name, list, v) ->
                        val on = providerFilter == name
                        val demat = list.any { it.account != null }
                        Row(Modifier.fillMaxWidth().background(if (on) C.greenTint else Color.Transparent).clickable { providerFilter = if (on) null else name }
                            .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Monogram(name, 38)
                            Column(Modifier.weight(1f)) {
                                Text(name, style = Body.copy(fontWeight = FontWeight.SemiBold))
                                val kinds = list.groupBy { it.type }.map { (t, l) -> "${l.size} ${assetName(t, plural = l.size != 1).lowercase().substringBefore(" and")}" }
                                Text((if (demat) "Demat · " else "Fund house · ") + kinds.joinToString(", "), style = Small, maxLines = 1)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(Money.format(v), style = Body.copy(fontWeight = FontWeight.SemiBold))
                                Text("${v * 100 / p.totalPaise.coerceAtLeast(1)}%", style = Small)
                            }
                        }
                        if (i < providers.lastIndex) HorizontalDivider(color = C.divider, modifier = Modifier.padding(start = 64.dp))
                    }
                }
            }

            // SIPs: which payment goes into which fund.
            val sips = com.arth.core.invest.SipLinker.sips(state, System.currentTimeMillis())
            if (sips.isNotEmpty()) {
                SectionTitle("SIPs", trailing = "${Money.format(sips.sumOf { it.monthlyPaise })} a month")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                    sips.forEachIndexed { i, sp ->
                        Row(Modifier.fillMaxWidth().clickable { openSip = sp }.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SipGlyph(38, if (sp.isin == null && sp.amc == null) C.muted else CategoryPalette.blue)
                            Column(Modifier.weight(1f)) {
                                Text(sp.fundName, style = Body.copy(fontWeight = FontWeight.SemiBold, color = if (sp.isin == null && sp.amc == null) C.muted else C.ink), maxLines = 2)
                                Text("Around the ${ordinal(sp.dayOfMonth)} · via ${sp.payee.take(22)}" +
                                    (state.account(sp.accountId ?: "")?.let { " · ${accountLabel(it)}" } ?: ""), style = Small, maxLines = 1)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(Money.format(sp.monthlyPaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                                Text("${sp.payments.size} paid", style = Small)
                            }
                        }
                        if (i < sips.lastIndex) HorizontalDivider(color = C.divider, modifier = Modifier.padding(start = 64.dp))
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

            // Holdings, filtered by the tiles and providers above.
            val shown = p.holdings.filter { (typeFilter == null || it.type == typeFilter) && (providerFilter == null || (it.account ?: it.amc ?: "Other") == providerFilter) }
                .sortedByDescending { it.valuePaise }
            SectionTitle(listOfNotNull(typeFilter?.let { assetName(it) }, providerFilter).joinToString(" · ").ifEmpty { "All holdings" }, trailing = "${shown.size}")
            if (typeFilter != null || providerFilter != null) TextButton(onClick = { typeFilter = null; providerFilter = null }) { Text("Show all holdings", color = C.green) }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                shown.forEachIndexed { i, h ->
                    Row(Modifier.fillMaxWidth().clickable { openHolding = h }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Monogram(holdingName(h), 38)
                        Column(Modifier.weight(1f)) {
                            Text(holdingName(h), style = Body.copy(fontWeight = FontWeight.Medium), maxLines = 2)
                            Text(listOfNotNull(h.account ?: h.amc, unitsText(h)).joinToString(" · "), style = Small, maxLines = 1)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Money.format(h.valuePaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                            val c = h.investedPaise?.takeIf { it > 0 }
                            if (c != null) {
                                val g = h.valuePaise - c
                                Text((if (g >= 0) "+" else "−") + "${"%.1f".format(kotlin.math.abs(g * 100.0 / c))}%",
                                    style = Small.copy(color = if (g >= 0) C.green else C.red, fontWeight = FontWeight.SemiBold))
                            } else Text(assetName(h.type, plural = false), style = Small.copy(color = assetColor(h.type), fontWeight = FontWeight.SemiBold))
                        }
                    }
                    if (i < shown.lastIndex) HorizontalDivider(color = C.divider, modifier = Modifier.padding(start = 64.dp))
                }
            }
        } else {
            Panel(color = C.greenTint, borderColor = C.greenTint) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(AssetType.EQUITY, AssetType.ETF, AssetType.MUTUAL_FUND, AssetType.BOND).forEach { AssetGlyph(it, 30) }
                }
                Text("All your investments, free", style = Label)
                Text("Every month CDSL or NSDL email you a Consolidated Account Statement (CAS): your stocks, ETFs and mutual funds " +
                    "across Zerodha, Groww, Coin, banks and fund houses, linked to your PAN. Arth opens it on this phone and shows what you own, " +
                    "where it is held, and which fund each SIP payment goes to.",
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
    openHolding?.let { h -> HoldingDialog(h, state, state.portfolio?.asOf ?: 0, onDismiss = { openHolding = null }) { id -> openHolding = null; nav.go(Screen.Txn(id)) } }
    openSip?.let { sp -> SipDialog(sp, state, onDismiss = { openSip = null }) { id -> openSip = null; nav.go(Screen.Txn(id)) } }
}
