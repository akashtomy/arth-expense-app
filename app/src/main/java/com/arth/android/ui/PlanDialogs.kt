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

fun accountTypeName(t: AccountType) = when (t) {
    AccountType.SAVINGS -> "Bank account"
    AccountType.CREDIT_CARD -> "Credit card"
    AccountType.WALLET -> "Wallet"
    AccountType.MEAL_CARD -> "Meal card"
    AccountType.UNKNOWN -> "Account"
}

fun accountLabel(a: Account) = if (a.last4.isBlank()) "${a.institution} ${accountTypeName(a.type).lowercase()}" else "${a.institution} ••${a.last4}"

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

/** Adds an account by hand, mainly a Pluxee / Sodexo meal card that sends no SMS. */
@Composable
fun AddAccountDialog(onDismiss: () -> Unit, onSave: (institution: String, type: AccountType, last4: String, balancePaise: Long?) -> Unit) {
    var type by remember { mutableStateOf(AccountType.MEAL_CARD) }
    var name by remember { mutableStateOf("Pluxee") }
    var last4 by remember { mutableStateOf("") }
    var balance by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a card or account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AccountType.MEAL_CARD, AccountType.SAVINGS, AccountType.CREDIT_CARD, AccountType.WALLET).forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable {
                        type = t
                        if (t == AccountType.MEAL_CARD && name.isBlank()) name = "Pluxee"
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(type == t, { type = t }, colors = RadioButtonDefaults.colors(selectedColor = C.green))
                        Text(if (t == AccountType.MEAL_CARD) "Meal card (Pluxee, Sodexo, Zeta)" else accountTypeName(t), style = Body)
                    }
                }
                OutlinedTextField(name, { name = it.take(24) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(last4, { last4 = it.filter { c -> c.isDigit() }.take(4) }, label = { Text("Last 4 digits") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(balance, { balance = it.filter { c -> c.isDigit() }.take(9) }, label = { Text("Balance now, ₹ (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                if (type == AccountType.MEAL_CARD) Text("Meal card money is shown apart from your bank balance, and its top-ups as meal allowance.", style = Small)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, type, last4, balance.toLongOrNull()?.times(100)) }, enabled = name.isNotBlank() && last4.length == 4) {
                Text("Add", color = C.green)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

/** Which account a payment was made from; can also add a new one (e.g. the meal card). */
@Composable
fun AccountPickerDialog(state: LedgerState, currentId: String?, onDismiss: () -> Unit, onAddNew: () -> Unit, onPick: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paid from") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                state.accounts.forEach { a ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(a.id) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(a.id == currentId, { onPick(a.id) }, colors = RadioButtonDefaults.colors(selectedColor = C.green))
                        Column {
                            Text(accountLabel(a), style = Body)
                            Text(accountTypeName(a.type), style = Small)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(currentId == null, { onPick(null) }, colors = RadioButtonDefaults.colors(selectedColor = C.green))
                    Text("Cash / not sure", style = Body)
                }
                HorizontalDivider(color = C.divider)
                TextButton(onClick = onAddNew) { Text("+ Add a meal card or account", color = C.green) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = C.muted) } },
    )
}
