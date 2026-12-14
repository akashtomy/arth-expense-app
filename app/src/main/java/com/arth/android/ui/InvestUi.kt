package com.arth.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.core.AssetType
import com.arth.core.Holding
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.engine.Time
import com.arth.core.invest.Names
import com.arth.core.invest.SipLinker

fun assetName(t: AssetType, plural: Boolean = true) = when (t) {
    AssetType.MUTUAL_FUND -> if (plural) "Mutual funds" else "Mutual fund"
    AssetType.EQUITY -> if (plural) "Stocks" else "Stock"
    AssetType.ETF -> if (plural) "ETFs" else "ETF"
    AssetType.BOND -> if (plural) "Bonds and SGBs" else "Bond"
    AssetType.OTHER -> "Other"
}

fun assetColor(t: AssetType) = when (t) {
    AssetType.MUTUAL_FUND -> CategoryPalette.blue
    AssetType.EQUITY -> CategoryPalette.green
    AssetType.ETF -> CategoryPalette.orange
    AssetType.BOND -> CategoryPalette.violet
    AssetType.OTHER -> Color(0xFF7A8580)
}

/** Readable name of a holding: "Infosys", "Parag Parikh Flexi Cap Fund". */
fun holdingName(h: Holding): String = when (h.type) {
    AssetType.MUTUAL_FUND -> Names.scheme(h.name).first
    AssetType.ETF -> Names.scheme(h.name).first
    else -> Names.company(h.name)
}

fun unitsText(h: Holding): String = when (h.type) {
    AssetType.EQUITY -> "${trimNum(h.units)} share${if (h.units == 1.0) "" else "s"} × ₹${"%,.2f".format(h.price)}"
    AssetType.ETF -> "${trimNum(h.units)} units × ₹${"%,.2f".format(h.price)}"
    else -> "${"%,.3f".format(h.units)} units · NAV ₹${"%,.2f".format(h.price)}"
}

private fun trimNum(v: Double) = if (v % 1.0 == 0.0) "%,d".format(v.toLong()) else "%,.3f".format(v)

/**
 * Drawn icons for each kind of investment, so they read the same on every phone (emoji differ between makers):
 * a rising line for stocks, a stack for ETFs, a pie for funds, pillars for bonds.
 */
@Composable
fun AssetGlyph(type: AssetType, size: Int = 36, tint: Color = assetColor(type)) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.3f).dp)).background(tint.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size((size * 0.58f).dp)) {
            val w = this.size.width; val h = this.size.height
            val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (type) {
                AssetType.EQUITY -> {
                    val p = Path().apply { moveTo(0f, h * 0.8f); lineTo(w * 0.32f, h * 0.45f); lineTo(w * 0.55f, h * 0.65f); lineTo(w, h * 0.12f) }
                    drawPath(p, tint, style = stroke)
                    val a = Path().apply { moveTo(w * 0.68f, h * 0.1f); lineTo(w, h * 0.12f); lineTo(w * 0.98f, h * 0.44f) }
                    drawPath(a, tint, style = stroke)
                }
                AssetType.ETF -> listOf(0.12f to 1f, 0.45f to 0.8f, 0.78f to 0.6f).forEach { (y, f) ->
                    drawRoundRect(tint, topLeft = Offset(w * (1 - f) / 2, h * y - h * 0.1f), size = Size(w * f, h * 0.2f), cornerRadius = CornerRadius(h * 0.1f))
                }
                AssetType.MUTUAL_FUND -> {
                    drawCircle(tint, radius = w * 0.45f, style = Stroke(width = w * 0.1f))
                    drawArc(tint, startAngle = -90f, sweepAngle = 110f, useCenter = true, topLeft = Offset(w * 0.05f, h * 0.05f), size = Size(w * 0.9f, h * 0.9f))
                }
                AssetType.BOND -> {
                    val roof = Path().apply { moveTo(w * 0.5f, 0f); lineTo(w, h * 0.28f); lineTo(0f, h * 0.28f); close() }
                    drawPath(roof, tint)
                    listOf(0.15f, 0.5f, 0.85f).forEach { x -> drawLine(tint, Offset(w * x, h * 0.38f), Offset(w * x, h * 0.82f), strokeWidth = w * 0.11f, cap = StrokeCap.Round) }
                    drawRoundRect(tint, topLeft = Offset(0f, h * 0.88f), size = Size(w, h * 0.12f), cornerRadius = CornerRadius(h * 0.06f))
                }
                AssetType.OTHER -> drawCircle(tint, radius = w * 0.42f, style = stroke)
            }
        }
    }
}

/** Circular arrows: a SIP, money that goes in again every month. */
@Composable
fun SipGlyph(size: Int = 36, tint: Color = CategoryPalette.blue) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.3f).dp)).background(tint.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size((size * 0.56f).dp)) {
            val w = this.size.width
            drawArc(tint, startAngle = 20f, sweepAngle = 290f, useCenter = false, topLeft = Offset(w * 0.08f, w * 0.08f), size = Size(w * 0.84f, w * 0.84f),
                style = Stroke(width = w * 0.12f, cap = StrokeCap.Round))
            val head = Path().apply { moveTo(w * 0.98f, w * 0.18f); lineTo(w * 0.9f, w * 0.56f); lineTo(w * 0.58f, w * 0.34f); close() }
            drawPath(head, tint)
        }
    }
}

private val monoColors = listOf(CategoryPalette.blue, CategoryPalette.green, CategoryPalette.orange, CategoryPalette.violet, CategoryPalette.aqua, CategoryPalette.magenta, CategoryPalette.red, CategoryPalette.yellow)

/** A company or fund house badge: its initials on a colour that stays the same for that name. */
@Composable
fun Monogram(name: String, size: Int = 40) {
    val words = name.split(' ', '-', '&').filter { it.isNotBlank() && it.first().isLetterOrDigit() }
    val letters = (if (words.size >= 2) "${words[0].first()}${words[1].first()}" else name.take(2)).uppercase()
    val color = monoColors[(name.lowercase().hashCode() and 0x7fffffff) % monoColors.size]
    Box(Modifier.size(size.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
        Text(letters, color = color, fontSize = (size * 0.36f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Everything about one holding, and the SIP payments that went into it. */
@Composable
fun HoldingDialog(h: Holding, state: LedgerState, asOf: Long, onDismiss: () -> Unit, onPayment: (String) -> Unit) {
    val links = SipLinker.links(state).values.filter { it.isin == h.isin }
    val payments = links.mapNotNull { l -> state.txn(l.txnId) }.sortedByDescending { it.occurredAt }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Monogram(holdingName(h), 40)
                Column {
                    Text(holdingName(h), style = Label)
                    Text(listOfNotNull(assetName(h.type, plural = false), Names.scheme(h.name).second.takeIf { h.type == AssetType.MUTUAL_FUND && it.isNotEmpty() }).joinToString(" · "), style = Small)
                }
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(Money.format(h.valuePaise), style = Label.copy(fontSize = 24.sp))
                h.investedPaise?.takeIf { it > 0 }?.let { c ->
                    val g = h.valuePaise - c
                    Text((if (g >= 0) "▲ " else "▼ ") + "${Money.format(kotlin.math.abs(g))} (${"%.1f".format(kotlin.math.abs(g * 100.0 / c))}%) on ${Money.format(c)} invested",
                        style = Body.copy(color = if (g >= 0) C.green else C.red, fontWeight = FontWeight.SemiBold))
                }
                HorizontalDivider(color = C.divider)
                Fact("Holding", unitsText(h))
                h.account?.let { Fact("Held with", "$it (demat)") }
                h.amc?.let { Fact("Fund house", it) }
                h.folio?.let { Fact("Folio", it) }
                Fact("ISIN", h.isin)
                Fact("Value as on", Time.day(asOf))
                if (payments.isNotEmpty()) {
                    HorizontalDivider(color = C.divider)
                    Text("SIP AND PURCHASE PAYMENTS", style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp))
                    payments.take(12).forEach { t ->
                        Row(Modifier.fillMaxWidth().clickable { onPayment(t.id) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${Time.day(t.occurredAt)} · ${t.payee}", style = Body.copy(fontSize = 13.sp))
                                Text(state.account(t.accountId ?: "")?.let { accountLabel(it) } ?: "Account not known", style = Small)
                            }
                            Text(Money.format(t.amountPaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                    Text("${payments.size} payment${if (payments.size == 1) "" else "s"}, ${Money.format(payments.sumOf { it.amountPaise })} in all", style = Small)
                } else if (h.type == AssetType.MUTUAL_FUND) Text("No SIP payments matched to this fund yet. They are matched when a statement lists the purchase.", style = Small)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = C.green) } },
    )
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = Small, modifier = Modifier.weight(0.4f))
        Text(value, style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(0.6f))
    }
}

/** One SIP: the fund, how much and when, from which account, and every payment. */
@Composable
fun SipDialog(sip: SipLinker.Sip, state: LedgerState, onDismiss: () -> Unit, onPayment: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SipGlyph(40)
                Column {
                    Text(sip.fundName, style = Label)
                    Text(sip.amc?.let { "$it · SIP" } ?: "SIP", style = Small)
                }
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${Money.format(sip.monthlyPaise)} around the ${ordinal(sip.dayOfMonth)} of each month", style = Label)
                Text("Paid to ${sip.payee}" + (state.account(sip.accountId ?: "")?.let { " from ${accountLabel(it)}" } ?: ""), style = Body.copy(fontSize = 13.sp))
                Text(when (sip.how) {
                    SipLinker.How.STATEMENT -> "Matched: your statement lists a purchase of this fund for the same amount, a few days after the payment."
                    SipLinker.How.SAME_SIP -> if (sip.isin == null && sip.amc == null) "The fund is not known yet. It is matched when a statement lists this purchase."
                        else "Matched by amount and payee to a payment your statement confirmed."
                    SipLinker.How.FUND_HOUSE -> "The payment names the fund house. The exact fund is matched when a statement lists it."
                }, style = Small)
                HorizontalDivider(color = C.divider)
                sip.payments.forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable { onPayment(t.id) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Time.day(t.occurredAt) + " " + java.time.Instant.ofEpochMilli(t.occurredAt).atZone(java.time.ZoneId.of("Asia/Kolkata")).year, style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f))
                        Text(Money.format(t.amountPaise), style = Body.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
                Text("${sip.payments.size} payments, ${Money.format(sip.totalPaise)} in the last year", style = Small)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = C.green) } },
    )
}
