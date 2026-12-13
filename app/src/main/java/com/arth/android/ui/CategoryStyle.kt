package com.arth.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.core.Categories

/**
 * One colour per category, the same on every chart, tag and row. The eight base hues are a colour-blind-checked
 * categorical palette; the everyday spending categories get one each so they never share a colour on the donut.
 * Less common categories reuse a darker or lighter step of a base hue. The category name is always shown next to
 * the colour, so colour is never the only cue.
 */
object CategoryPalette {
    val blue = Color(0xFF257DE0)
    val orange = Color(0xFFF47230)
    val aqua = Color(0xFF00B894)
    val yellow = Color(0xFFF2A600)
    val magenta = Color(0xFFEE7FAC)
    val green = Color(0xFF008A17)
    val violet = Color(0xFF6A4CE2)
    val red = Color(0xFFEC4647)

    /** Offered when the person creates a category. */
    val choices: List<Color> = listOf(blue, orange, aqua, yellow, magenta, green, violet, red)

    private val byCategory = mapOf(
        // Everyday spending: one base hue each.
        "groceries" to green, "dining" to orange, "shopping" to magenta, "transport" to blue,
        "bills" to yellow, "rent" to violet, "health" to red, "subscriptions" to aqua,
        // Less common: other steps of the same ramps.
        "entertainment" to Color(0xFF9887EF), "travel" to Color(0xFF1B64BE), "fuel" to Color(0xFFD28E05),
        "household" to Color(0xFF00A888), "education" to Color(0xFF0E3D7E), "emi" to Color(0xFFE24D8B),
        "insurance" to Color(0xFF0AAC23), "family" to Color(0xFFE76624), "fees" to Color(0xFFB23B3C),
        "cash" to Color(0xFF7D8682), "other" to Color(0xFF9AA39E),
        // Money in, saving and transfers stay in the app's greens and greys.
        "salary" to Color(0xFF0F6B4B), "income_other" to Color(0xFF2E8564), "refund" to Color(0xFF5FA585),
        "meal_allowance" to Color(0xFF00A888), "investments" to Color(0xFF0F6B4B),
        "savings_transfer" to Color(0xFF8A938E), "card_payment" to Color(0xFF8A938E),
    )

    fun color(id: String?): Color {
        if (id == null) return Color(0xFFCBD2CC)
        byCategory[id]?.let { return it }
        Categories.get(id).colorArgb?.let { return Color(it.toInt()) }
        return choices[(id.hashCode() and 0x7fffffff) % choices.size]
    }

    /** Pale background for a tag: the hue at 14% over white. */
    fun tint(id: String?): Color = color(id).copy(alpha = 0.14f).compositeOver(Color.White)
}

fun categoryColor(id: String?): Color = CategoryPalette.color(id)
fun categoryTint(id: String?): Color = CategoryPalette.tint(id)

/** Category label: its icon and name in ink on a pale tint of the category colour (a border when selected). */
@Composable
fun CategoryTag(categoryId: String, modifier: Modifier = Modifier, selected: Boolean = false, small: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = categoryColor(categoryId)
    var m = modifier.clip(RoundedCornerShape(50)).background(if (selected) c.copy(alpha = 0.28f).compositeOver(Color.White) else categoryTint(categoryId))
    if (selected) m = m.border(1.5.dp, c, RoundedCornerShape(50))
    if (onClick != null) m = m.clickable(onClick = onClick)
    Row(
        m.padding(horizontal = if (small) 8.dp else 10.dp, vertical = if (small) 3.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(Categories.icon(categoryId), fontSize = if (small) 11.sp else 14.sp)
        Text(Categories.name(categoryId), fontSize = if (small) 11.sp else 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
