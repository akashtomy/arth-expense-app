package com.arth.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.core.Account
import com.arth.core.AccountType
import com.arth.core.CategoryGroup
import com.arth.core.LedgerState

/** A new category of the person's own: name, need or want, and a colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewCategoryDialog(onDismiss: () -> Unit, onSave: (name: String, group: CategoryGroup, colorArgb: Long, icon: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(CategoryGroup.WANT) }
    var color by remember { mutableStateOf(CategoryPalette.choices[0]) }
    var icon by remember { mutableStateOf(com.arth.core.Categories.iconChoices[0]) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(30) }, label = { Text("Name, e.g. Gym or Pet care") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Type", style = Small.copy(fontWeight = FontWeight.SemiBold))
                listOf(CategoryGroup.NEED to "Need (essentials)", CategoryGroup.WANT to "Want (nice to have)", CategoryGroup.SAVING to "Saving or investing").forEach { (g, label) ->
                    Row(Modifier.fillMaxWidth().clickable { group = g }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(group == g, { group = g }, colors = RadioButtonDefaults.colors(selectedColor = C.green))
                        Text(label, style = Body)
                    }
                }
                Text("Icon", style = Small.copy(fontWeight = FontWeight.SemiBold))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.arth.core.Categories.iconChoices.forEach { e ->
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(if (e == icon) C.greenTint else C.divider)
                                .border(2.dp, if (e == icon) C.green else Color.Transparent, RoundedCornerShape(10.dp)).clickable { icon = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 18.sp) }
                    }
                }
                Text("Colour", style = Small.copy(fontWeight = FontWeight.SemiBold))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CategoryPalette.choices.forEach { c ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(c)
                                .border(3.dp, if (c == color) C.ink else Color.Transparent, CircleShape)
                                .clickable { color = c },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, group, color.toArgb().toLong() and 0xFFFFFFFFL, icon) }, enabled = name.isNotBlank()) { Text("Create", color = C.green) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}
