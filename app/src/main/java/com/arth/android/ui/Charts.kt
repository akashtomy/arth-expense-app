package com.arth.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.core.Money
import com.arth.core.engine.Overview
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Fixed colour per category, so a category looks the same on every chart. */
private val categoryPalette = mapOf(
    "rent" to Color(0xFF5B6B64), "groceries" to Color(0xFF0F6B4B), "dining" to Color(0xFFD98A1F),
    "transport" to Color(0xFF2B6CB0), "shopping" to Color(0xFF8B5CF6), "subscriptions" to Color(0xFF0E7490),
    "bills" to Color(0xFF64748B), "household" to Color(0xFF14B8A6), "health" to Color(0xFFDC5A4B),
    "entertainment" to Color(0xFFDB2777), "travel" to Color(0xFF0284C7), "fuel" to Color(0xFFB45309),
    "emi" to Color(0xFF475569), "insurance" to Color(0xFF7C8B84), "education" to Color(0xFF4F46E5),
    "family" to Color(0xFFE11D74), "cash" to Color(0xFF78716C), "other" to Color(0xFF9CA3AF),
)
private val fallback = listOf(Color(0xFF0F6B4B), Color(0xFFD98A1F), Color(0xFF2B6CB0), Color(0xFF8B5CF6), Color(0xFF14B8A6))

fun categoryColor(id: String?): Color = if (id == null) Color(0xFFCBD2CC) else categoryPalette[id] ?: fallback[(id.hashCode() and 0x7fffffff) % fallback.size]

fun shortMonth(m: YearMonth): String = m.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

/**
 * Running total of spending this month (solid, filled) against last month (dashed), so the person sees at a
 * glance whether they are ahead of or behind last month's pace.
 */
@Composable
fun PaceChart(current: List<Long>, previous: List<Long>, daysInMonth: Int, month: YearMonth) {
    val maxV = maxOf(current.maxOrNull() ?: 0L, previous.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val days = maxOf(daysInMonth, previous.size).coerceAtLeast(2)
        fun x(i: Int) = size.width * i / (days - 1).toFloat()
        fun y(v: Long) = size.height - (v.toFloat() / maxV) * (size.height - 8.dp.toPx())
        // Gridlines at quarters.
        for (q in 1..3) {
            val gy = size.height * q / 4f
            drawLine(C.divider, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.dp.toPx())
        }
        if (previous.isNotEmpty()) {
            val p = Path()
            previous.forEachIndexed { i, v -> if (i == 0) p.moveTo(x(i), y(v)) else p.lineTo(x(i), y(v)) }
            drawPath(p, C.muted.copy(alpha = 0.7f), style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)), cap = StrokeCap.Round))
        }
        if (current.isNotEmpty()) {
            val line = Path()
            val area = Path()
            current.forEachIndexed { i, v ->
                if (i == 0) { line.moveTo(x(i), y(v)); area.moveTo(x(i), size.height); area.lineTo(x(i), y(v)) } else { line.lineTo(x(i), y(v)); area.lineTo(x(i), y(v)) }
            }
            area.lineTo(x(current.lastIndex), size.height)
            area.close()
            drawPath(area, C.green.copy(alpha = 0.12f))
            drawPath(line, C.green, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(C.green, radius = 5.dp.toPx(), center = Offset(x(current.lastIndex), y(current.last())))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text("1 ${shortMonth(month)}", style = Small, modifier = Modifier.weight(1f))
        Text("${(daysInMonth + 1) / 2}", style = Small, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text("$daysInMonth", style = Small, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendSwatch(C.green, "${shortMonth(month)} so far", dashed = false)
        if (previous.isNotEmpty()) LegendSwatch(C.muted, shortMonth(month.minusMonths(1)), dashed = true)
    }
}

@Composable
private fun LegendSwatch(color: Color, label: String, dashed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(width = 18.dp, height = 8.dp)) {
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 3.dp.toPx(),
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6f, 4f)) else null)
        }
        Text(label, style = Small)
    }
}

/** Category shares as a ring with the total in the middle and a legend beside it. */
@Composable
fun DonutWithLegend(shares: List<Overview.Share>, totalPaise: Long, name: (String?) -> String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(132.dp)) {
                val stroke = 20.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val total = shares.sumOf { it.paise }.coerceAtLeast(1L).toFloat()
                var start = -90f
                val gap = if (shares.size > 1) 1.5f else 0f
                shares.forEach { s ->
                    val sweep = 360f * s.paise / total
                    drawArc(categoryColor(s.categoryId), start + gap / 2, (sweep - gap).coerceAtLeast(0.5f), useCenter = false,
                        topLeft = Offset(inset, inset), size = arcSize, style = Stroke(width = stroke))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(Money.compact(totalPaise), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
                Text("spent", style = Small)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            shares.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(categoryColor(s.categoryId)))
                    Text(name(s.categoryId), style = Body.copy(fontSize = 13.sp), modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${s.pct}%", style = Body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

/**
 * Income and spending side by side for up to six months; the selected month is full colour, the rest faded.
 * Spending above income is shown in amber.
 */
@Composable
fun TrendBars(points: List<Overview.MonthPoint>, selected: YearMonth, onSelect: (YearMonth) -> Unit) {
    val maxV = points.maxOfOrNull { maxOf(it.incomePaise, it.spendPaise) }?.coerceAtLeast(1L) ?: 1L
    Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        points.forEach { p ->
            val sel = p.month == selected
            Column(
                Modifier.weight(1f).clickable { onSelect(p.month) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(Money.compact(p.spendPaise).removePrefix("₹"), style = Small.copy(fontSize = 10.sp, color = if (sel) C.ink else C.muted), maxLines = 1)
                Canvas(Modifier.fillMaxWidth().height(110.dp).padding(top = 4.dp)) {
                    val barW = size.width * 0.32f
                    val gap = size.width * 0.06f
                    val left = (size.width - barW * 2 - gap) / 2
                    fun h(v: Long) = (v.toFloat() / maxV) * size.height
                    val alpha = if (sel) 1f else 0.45f
                    val r = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    drawRoundRect(C.green.copy(alpha = 0.30f * alpha + 0.1f), Offset(left, size.height - h(p.incomePaise)), Size(barW, h(p.incomePaise)), r)
                    val spendColor = if (p.spendPaise > p.incomePaise && p.incomePaise > 0) C.amber else C.green
                    drawRoundRect(spendColor.copy(alpha = alpha), Offset(left + barW + gap, size.height - h(p.spendPaise)), Size(barW, h(p.spendPaise)), r)
                }
                Text(shortMonth(p.month), style = Small.copy(fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, color = if (sel) C.ink else C.muted))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(C.green.copy(alpha = 0.4f))); Text("Income", style = Small)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(C.green)); Text("Spent", style = Small)
        }
        Text("Tap a month to open it", style = Small)
    }
}

/** "▲ 12%" in amber when spending rose, "▼ 8%" in green when it fell. */
@Composable
fun DeltaChip(nowPaise: Long, beforePaise: Long) {
    if (beforePaise <= 0) {
        Text(if (nowPaise > 0) "new" else "", style = Small.copy(fontSize = 11.sp, color = C.muted))
        return
    }
    val pct = Math.round((nowPaise - beforePaise) * 100.0 / beforePaise).toInt()
    val up = pct > 0
    val color = if (up) C.amberInk else C.green
    Text(
        (if (up) "▲ " else if (pct < 0) "▼ " else "") + "${kotlin.math.abs(pct)}%",
        style = Small.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color),
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.10f)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
