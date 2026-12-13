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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Subcategories
import com.arth.core.Subcategory
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time
import com.arth.core.engine.TxnQuery

/** Chips for the sub-categories of one category; the chosen one is highlighted. "" = none. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubcategoryPicker(subs: List<Subcategory>, selected: String, onPick: (String) -> Unit, onAdd: () -> Unit) {
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("TYPE", style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            subs.forEach { s -> SubChip("${s.icon} ${s.name}", s.id == selected) { onPick(if (s.id == selected) "" else s.id) } }
            SubChip("+ New", false, dashed = true, onClick = onAdd)
        }
        if (selected.isEmpty() && subs.isNotEmpty()) Text("Pick one to see, for example, electricity apart from phone bills.", style = Small)
    }
}

@Composable
private fun SubChip(text: String, selected: Boolean, dashed: Boolean = false, onClick: () -> Unit) {
    Text(
        text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) Color.White else if (dashed) C.green else C.ink,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) C.green else if (dashed) Color.Transparent else C.divider)
            .border(1.dp, if (dashed) C.green else Color.Transparent, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubcategoryAddDialog(parentName: String, onDismiss: () -> Unit, onSave: (name: String, icon: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf(Subcategories.iconChoices[0]) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New type in $parentName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(28) }, label = { Text("Name, e.g. Newspaper or Gas cylinder") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Icon", style = Small.copy(fontWeight = FontWeight.SemiBold))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Subcategories.iconChoices.forEach { e ->
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(if (e == icon) C.greenTint else C.divider)
                                .border(2.dp, if (e == icon) C.green else Color.Transparent, RoundedCornerShape(10.dp)).clickable { icon = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 17.sp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, icon) }, enabled = name.isNotBlank()) { Text("Add", color = C.green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

/** Every category with its types (sub-categories) and this month's spend; add your own of both. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoriesScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val month = Time.month(System.currentTimeMillis())
    val monthTxns = BudgetEngine.monthTxns(state, month)
    var open by remember { mutableStateOf<String?>(null) }
    var addingTo by remember { mutableStateOf<String?>(null) }
    var newCategory by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Subcategory?>(null) }
    val groups = listOf(
        "Needs" to CategoryGroup.NEED, "Wants" to CategoryGroup.WANT, "Saving and investing" to CategoryGroup.SAVING,
        "Money in" to CategoryGroup.INCOME, "Between your accounts" to CategoryGroup.TRANSFER,
    )
    ScreenColumn {
        Header("Categories", subtitle = "Tap a category to see and add its types", onBack = { nav.back() })
        groups.forEach { (title, g) ->
            val cats = Categories.all.filter { it.group == g }
            if (cats.isEmpty()) return@forEach
            SectionTitle(title)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
                cats.forEachIndexed { i, c ->
                    val subs = Subcategories.of(c.id)
                    val inCat = monthTxns.filter { it.categoryId == c.id }
                    val expanded = open == c.id
                    Row(Modifier.fillMaxWidth().clickable { open = if (expanded) null else c.id }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CategoryDot(c.id)
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = Body.copy(fontWeight = FontWeight.Medium))
                            Text(if (subs.isEmpty()) "No types yet" else subs.take(3).joinToString(", ") { it.name } + if (subs.size > 3) " +${subs.size - 3}" else "", style = Small, maxLines = 1)
                        }
                        if (inCat.isNotEmpty()) Text(Money.format(inCat.sumOf { it.amountPaise }), style = Small)
                        Text(if (expanded) "▴" else "▾", style = Body.copy(color = C.muted))
                    }
                    if (expanded) Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val bySub = inCat.groupBy { TxnQuery.subOf(it) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            subs.forEach { s ->
                                val spent = bySub[s.id]?.sumOf { it.amountPaise }
                                Text("${s.icon} ${s.name}" + (spent?.let { " · ${Money.format(it)}" } ?: "") + if (s.custom) "  ✕" else "",
                                    fontSize = 13.sp, color = C.ink,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(categoryTint(c.id))
                                        .clickable {
                                            if (s.custom) removing = s
                                            else nav.payments(month, PaymentFilter(categories = setOf(c.id), subcategory = s.id))
                                        }.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                            Text("+ Add a type", fontSize = 13.sp, color = C.green, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.green, RoundedCornerShape(50))
                                    .clickable { addingTo = c.id }.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                        if (inCat.isNotEmpty()) TextButton(onClick = { nav.payments(month, PaymentFilter(categories = setOf(c.id))) }) {
                            Text("See ${inCat.size} payment${if (inCat.size == 1) "" else "s"} this month", color = C.green)
                        }
                    }
                    if (i < cats.lastIndex) HorizontalDivider(color = C.divider)
                }
            }
        }
        SecondaryButton("+ New category", fg = C.green) { newCategory = true }
        Text("Arth fills in the type from the payee where it can (BESCOM → Electricity). Change it on any payment; choose \"Always\" to remember it for that payee.", style = Small)
    }
    addingTo?.let { parent ->
        SubcategoryAddDialog(Categories.name(parent), onDismiss = { addingTo = null }) { name, icon ->
            repo.update { LedgerOps.addSubcategory(it, parent, name, icon).first }
            addingTo = null
        }
    }
    removing?.let { s ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${s.name}?") },
            text = { Text("Payments filed under it stay in ${Categories.name(s.parentId)}, without a type.") },
            confirmButton = { TextButton(onClick = { repo.update { LedgerOps.removeSubcategory(it, s.id) }; removing = null }) { Text("Remove", color = C.red) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel", color = C.muted) } },
        )
    }
    if (newCategory) NewCategoryDialog(onDismiss = { newCategory = false }) { name, group, color, icon ->
        repo.update { LedgerOps.addCategory(it, name, group, color, icon).first }
        newCategory = false
    }
}
