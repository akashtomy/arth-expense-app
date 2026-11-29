package com.arth.android.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.TaxProfile
import com.arth.core.io.TaxSummary
import com.arth.core.tax.RegimeResult
import com.arth.core.tax.TaxCalculator

@Composable
fun TaxScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val p = state.taxProfile
    var exported by remember { mutableStateOf<String?>(null) }

    if (p.grossSalaryPaise <= 0) {
        ScreenColumn {
            Header("Tax", subtitle = "Tax year ${p.taxYear}")
            Panel {
                Text("Compare the old and new regimes", style = Label)
                Text("Add your salary details from your payslip or Form 16. Rent, insurance and investments found in your payments are added for you.", style = Body.copy(color = C.muted))
            }
            PrimaryButton("Add salary details") { nav.go(Screen.TaxProfileEdit) }
        }
        return
    }
    val c = TaxCalculator.compare(state, now)
    val summaryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(TaxSummary.json(c, p).toByteArray()) }
            }.onSuccess { exported = "Summary saved. Share it with your CA or keep it with your records." }
                .onFailure { exported = "Could not save: ${it.message}" }
        }
    }

    ScreenColumn {
        Header("Tax", subtitle = "Tax year ${c.rules.label} · estimate")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RegimeCard(c.newRegime, best = c.recommended === c.newRegime, modifier = Modifier.weight(1f))
            RegimeCard(c.oldRegime, best = c.recommended === c.oldRegime, modifier = Modifier.weight(1f))
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.greenTint).padding(12.dp)) {
            val text = if (c.recommended === c.newRegime) {
                "New regime saves ${Money.format(c.savingPaise)}." + if (c.oldBreakEvenExtraPaise > 0) " The old one wins only with ${Money.format(c.oldBreakEvenExtraPaise)} more in deductions." else ""
            } else "Old regime saves ${Money.format(c.savingPaise)} with your deductions."
            Text(text + " Includes 4% cess.", style = Body.copy(fontSize = 13.sp))
        }
        SectionTitle("Old regime deductions", trailing = "From payments + profile")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 14.dp, vertical = 4.dp)) {
            c.oldRegime.deductions.forEachIndexed { i, d ->
                Row(Modifier.padding(vertical = 10.dp)) {
                    Text(d.label, style = Body, modifier = Modifier.weight(1f))
                    Text(Money.format(d.paise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                }
                if (i < c.oldRegime.deductions.lastIndex) HorizontalDivider(color = C.divider)
            }
        }
        Text("Rent used: ${Money.format(c.rentUsedPaise)}${if (p.rentPaidOverridePaise == null) " (found in your payments)" else ""}. 80C found in payments: ${Money.format(c.sec80CFoundPaise)}.", style = Small)
        Panel {
            val best = c.recommended
            Row { Text("Tax with cess", style = Body, modifier = Modifier.weight(1f)); Text(Money.format(best.totalTaxPaise), style = Label) }
            Row { Text("TDS by employer", style = Body, modifier = Modifier.weight(1f)); Text(Money.format(best.tdsPaise), style = Label) }
            HorizontalDivider(color = C.divider)
            Row {
                Text(if (best.balancePaise >= 0) "Still to pay" else "Refund due", style = Body, modifier = Modifier.weight(1f))
                Text(Money.format(kotlin.math.abs(best.balancePaise)), style = Label.copy(color = if (best.balancePaise > 0) C.red else C.green))
            }
        }
        SecondaryButton("Edit salary and deductions") { nav.go(Screen.TaxProfileEdit) }
        PrimaryButton("Save return summary") { summaryLauncher.launch("arth-tax-summary-${c.rules.label}.json") }
        exported?.let { Text(it, style = Small.copy(color = C.green)) }
        Panel {
            Text("Filing your return", style = Label)
            Text("1. Check this summary against Form 16 and AIS.\n2. On the e-filing portal, choose ITR-1 and the regime above; most salary fields are pre-filled.\n3. Submit and e-verify with Aadhaar OTP.", style = Body.copy(fontSize = 13.sp))
            Text("Arth prepares; you file. Your portal password and OTP are typed only on the government site.", style = Small)
            Text("Open incometax.gov.in", style = Body.copy(color = C.green, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.incometax.gov.in/iec/foportal/"))) }.padding(vertical = 6.dp))
        }
        Text("Estimate under ${c.rules.law}. Not tax advice; check with a CA for complex cases (capital gains, business income, foreign assets).", style = Small)
    }
}

@Composable
private fun RegimeCard(r: RegimeResult, best: Boolean, modifier: Modifier) {
    Panel(modifier = modifier, borderColor = if (best) C.green else C.border) {
        Text(if (best) "BEST FOR YOU" else "COMPARE", style = Small.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (best) C.green else C.muted))
        Text("${r.regime} regime", style = Label)
        Text(Money.format(r.totalTaxPaise), style = Title.copy(color = if (best) C.ink else C.muted))
        Text("Taxable ${Money.format(r.taxablePaise)}", style = Small)
    }
}

@Composable
fun TaxProfileScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val p = state.taxProfile
    fun rs(v: Long) = if (v > 0) (v / 100).toString() else ""
    var gross by remember { mutableStateOf(rs(p.grossSalaryPaise)) }
    var basic by remember { mutableStateOf(rs(p.basicSalaryPaise)) }
    var hra by remember { mutableStateOf(rs(p.hraReceivedPaise)) }
    var metro by remember { mutableStateOf(p.metroCity) }
    var rent by remember { mutableStateOf(p.rentPaidOverridePaise?.let { rs(it) } ?: "") }
    var epf by remember { mutableStateOf(rs(p.epfPaise)) }
    var c80 by remember { mutableStateOf(rs(p.other80CPaise)) }
    var d80 by remember { mutableStateOf(rs(p.sec80DPaise)) }
    var nps by remember { mutableStateOf(rs(p.nps80ccd1bPaise)) }
    var nps2 by remember { mutableStateOf(rs(p.employerNps80ccd2Paise)) }
    var hli by remember { mutableStateOf(rs(p.homeLoanInterestPaise)) }
    var pt by remember { mutableStateOf(rs(p.professionalTaxPaise)) }
    var other by remember { mutableStateOf(rs(p.otherIncomePaise)) }
    var tds by remember { mutableStateOf(rs(p.tdsPaise)) }
    val rentFound = TaxCalculator.ledgerTotal(state, com.arth.core.TaxTag.RENT, System.currentTimeMillis())

    ScreenColumn {
        Header("Salary and deductions", subtitle = "Yearly amounts, from Form 16 or payslips", onBack = { nav.back() })
        RupeeField("Gross salary for the year", gross) { gross = it }
        RupeeField("Basic salary (yearly)", basic) { basic = it }
        RupeeField("HRA received (yearly)", hra) { hra = it }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("I live in Delhi, Mumbai, Kolkata or Chennai", style = Body, modifier = Modifier.weight(1f))
            Switch(metro, { metro = it }, colors = SwitchDefaults.colors(checkedTrackColor = C.green))
        }
        RupeeField("Rent paid this year (blank = ${Money.format(rentFound)} found)", rent) { rent = it }
        RupeeField("Employee PF (80C)", epf) { epf = it }
        RupeeField("Other 80C: ELSS, PPF, life cover, tuition", c80) { c80 = it }
        RupeeField("80D health insurance premium", d80) { d80 = it }
        RupeeField("Own NPS, 80CCD(1B)", nps) { nps = it }
        RupeeField("Employer NPS, 80CCD(2)", nps2) { nps2 = it }
        RupeeField("Home loan interest", hli) { hli = it }
        RupeeField("Professional tax", pt) { pt = it }
        RupeeField("Other income: interest, rent received", other) { other = it }
        RupeeField("TDS deducted (Form 16 / AIS)", tds) { tds = it }
        PrimaryButton("Save") {
            fun pz(s: String) = (s.toLongOrNull() ?: 0L) * 100
            repo.update {
                it.copy(taxProfile = TaxProfile(
                    taxYear = p.taxYear, ageBand = p.ageBand,
                    grossSalaryPaise = pz(gross), basicSalaryPaise = pz(basic), hraReceivedPaise = pz(hra), metroCity = metro,
                    rentPaidOverridePaise = rent.toLongOrNull()?.let { r -> r * 100 }, epfPaise = pz(epf), other80CPaise = pz(c80),
                    sec80DPaise = pz(d80), nps80ccd1bPaise = pz(nps), employerNps80ccd2Paise = pz(nps2), homeLoanInterestPaise = pz(hli),
                    professionalTaxPaise = pz(pt), otherIncomePaise = pz(other), tdsPaise = pz(tds),
                ))
            }
            nav.back()
        }
    }
}

@Composable
fun RupeeField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { v -> onChange(v.filter { it.isDigit() }) },
        label = { Text(label) }, singleLine = true, prefix = { Text("₹") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
    )
}
