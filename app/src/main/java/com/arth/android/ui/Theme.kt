package com.arth.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.Money
import com.arth.core.Txn
import com.arth.core.TxnStatus
import com.arth.core.engine.Time

object C {
    val green = Color(0xFF0F6B4B)
    val greenDark = Color(0xFF0A4F37)
    val greenTint = Color(0xFFE3F1EA)
    val ground = Color(0xFFF5F6F2)
    val card = Color(0xFFFFFFFF)
    val ink = Color(0xFF15221C)
    val muted = Color(0xFF4A5751)
    val border = Color(0xFFE1E4DD)
    val divider = Color(0xFFECEEE9)
    val red = Color(0xFF8C1D18)
    val redTint = Color(0xFFFCEDEA)
    val amber = Color(0xFFD98A1F)
    val amberTint = Color(0xFFFFF6E5)
    val amberInk = Color(0xFF7A4B00)
    val slate = Color(0xFF5B6B64)
}

@Composable
fun ArthTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = C.green, onPrimary = Color.White, background = C.ground, surface = C.card,
            onBackground = C.ink, onSurface = C.ink, error = C.red, secondary = C.slate,
        ),
        content = content,
    )
}

val Title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
val Big = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
val Body = TextStyle(fontSize = 14.sp, color = C.ink, lineHeight = 20.sp)
val Small = TextStyle(fontSize = 12.sp, color = C.muted, lineHeight = 16.sp)
val Label = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.ink)

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = C.card,
    borderColor: Color = C.border,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(color)
        .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(16.dp))
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
fun Pill(text: String, fg: Color = C.green, bg: Color = C.greenTint) {
    Text(
        text, style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = fg),
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
fun Bar(fraction: Float, color: Color = C.green, track: Color = C.divider, height: Int = 6) {
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)).background(track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height.dp).clip(RoundedCornerShape(50)).background(color))
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = C.green, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, fg: Color = C.ink, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, C.border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = C.card, contentColor = fg),
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun Header(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = C.ink) }
            Spacer(Modifier.width(4.dp))
        }
        Column(Modifier.weight(1f)) {
            if (subtitle != null) Text(subtitle, style = Small.copy(fontSize = 13.sp))
            Text(title, style = Title)
        }
        trailing()
    }
}

@Composable
fun SectionTitle(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, style = Label, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = Small)
    }
}

@Composable
fun CategoryDot(categoryId: String) {
    val c = categoryColor(categoryId)
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(categoryTint(categoryId)), contentAlignment = Alignment.Center) {
        Text(Categories.icon(categoryId), fontSize = 18.sp)
        Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(7.dp).clip(CircleShape).background(c))
    }
}

@Composable
fun TxnRow(t: Txn, showDate: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryDot(t.categoryId)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(t.payee, style = Body.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CategoryTag(t.categoryId, small = true)
                Text(
                    (com.arth.core.Subcategories.get(com.arth.core.engine.TxnQuery.subOf(t))?.let { "${it.name} · " } ?: "") +
                    (if (showDate) "${Time.day(t.occurredAt)}, " else "") + Time.clock(t.occurredAt) +
                        if (t.status == TxnStatus.NEEDS_REVIEW) " · review" else "",
                    style = Small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val credit = t.direction == Direction.CREDIT
        val transfer = Categories.get(t.categoryId).group == com.arth.core.CategoryGroup.TRANSFER
        Text(
            if (credit) Money.format(t.amountPaise, sign = true) else Money.format(-t.amountPaise),
            style = Body.copy(fontWeight = FontWeight.SemiBold, color = if (transfer) C.muted else if (credit) C.green else C.ink),
        )
    }
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(10.dp).clip(CircleShape).background(color))
