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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.Account
import com.arth.core.AccountType
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time

fun accountTypeName(t: AccountType) = when (t) {
    AccountType.SAVINGS -> "Bank account"
    AccountType.CREDIT_CARD -> "Credit card"
    AccountType.DEBIT_CARD -> "Debit card"
    AccountType.WALLET -> "Wallet"
    AccountType.MEAL_CARD -> "Meal card"
    AccountType.UNKNOWN -> "Account"
}

fun accountIcon(t: AccountType) = when (t) {
    AccountType.SAVINGS, AccountType.UNKNOWN -> "🏦"
    AccountType.CREDIT_CARD -> "💳"
    AccountType.DEBIT_CARD -> "🏧"
    AccountType.WALLET -> "👛"
    AccountType.MEAL_CARD -> "🍱"
}

/** "Millennia ••4521", "HDFC Bank ••4521" or "Pluxee meal card". */
fun accountLabel(a: Account): String {
    val name = a.nickname.ifBlank { a.institution }
    return if (a.last4.isBlank()) "$name ${accountTypeName(a.type).lowercase()}" else "$name ••${a.last4}"
}

/** How accounts are grouped on screen. */
enum class AccountGroup(val title: String, val icon: String, val types: List<AccountType>) {
    BANK("Bank accounts", "🏦", listOf(AccountType.SAVINGS, AccountType.UNKNOWN)),
    CARD("Cards", "💳", listOf(AccountType.CREDIT_CARD, AccountType.DEBIT_CARD)),
    MEAL("Meal cards and wallets", "🍱", listOf(AccountType.MEAL_CARD, AccountType.WALLET));

    companion object {
        fun of(t: AccountType) = values().first { t in it.types }
    }
}

/** Adds an account by hand, or edits one: type, name, own nickname, last digits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountEditDialog(
    existing: Account?,
    defaultType: AccountType = AccountType.MEAL_CARD,
    onDismiss: () -> Unit,
    onRemove: (() -> Unit)? = null,
    onSave: (institution: String, type: AccountType, last4: String, balancePaise: Long?, nickname: String) -> Unit,
) {
    var type by remember { mutableStateOf(existing?.type ?: defaultType) }
    var name by remember { mutableStateOf(existing?.institution ?: if (defaultType == AccountType.MEAL_CARD) "Pluxee" else "") }
    var nickname by remember { mutableStateOf(existing?.nickname ?: "") }
    var last4 by remember { mutableStateOf(existing?.last4?.takeIf { it != "0000" } ?: "") }
    var balance by remember { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }
    val digitsOptional = type == AccountType.MEAL_CARD || type == AccountType.WALLET
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add a card or account" else "Edit ${accountLabel(existing)}") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Type", style = Small.copy(fontWeight = FontWeight.SemiBold))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(AccountType.SAVINGS, AccountType.CREDIT_CARD, AccountType.DEBIT_CARD, AccountType.MEAL_CARD, AccountType.WALLET).forEach { t ->
                        val on = t == type
                        Text("${accountIcon(t)} ${accountTypeName(t)}", style = Body.copy(fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) C.greenTint else C.divider)
                                .border(1.dp, if (on) C.green else Color.Transparent, RoundedCornerShape(50))
                                .clickable {
                                    type = t
                                    if (t == AccountType.MEAL_CARD && name.isBlank()) name = "Pluxee"
                                }.padding(horizontal = 10.dp, vertical = 7.dp))
                    }
                }
                OutlinedTextField(name, { name = it.take(24) },
                    label = { Text(if (type == AccountType.MEAL_CARD) "Provider, e.g. Pluxee, Zeta" else "Bank or issuer, e.g. HDFC Bank") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(nickname, { nickname = it.take(24) }, label = { Text("Your name for it (optional)") },
                    placeholder = { Text(if (type == AccountType.CREDIT_CARD) "e.g. Millennia card" else "e.g. Salary account") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(last4, { last4 = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text(if (digitsOptional) "Last 4 digits (optional)" else "Last 4 digits") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                if (existing == null) OutlinedTextField(balance, { balance = it.filter { c -> c.isDigit() }.take(9) }, label = { Text("Balance now, ₹ (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Text(when (type) {
                    AccountType.MEAL_CARD -> "Meal card money is shown apart from your bank balance, and its top-ups as meal allowance. Pluxee cards often have no number in their SMS: leave it empty."
                    AccountType.CREDIT_CARD -> "Card spends are counted when you spend; paying the card bill is not counted again."
                    else -> "Arth matches bank messages to this account by the last 4 digits."
                }, style = Small)
                if (onRemove != null) {
                    HorizontalDivider(color = C.divider)
                    if (!confirmRemove) TextButton(onClick = { confirmRemove = true }) { Text("Remove this account", color = C.red) }
                    else {
                        Text("Its payments stay in Arth, without an account. A new bank message with the same digits adds it again.", style = Small)
                        TextButton(onClick = onRemove) { Text("Yes, remove it", color = C.red, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, type, last4, balance.toLongOrNull()?.times(100), nickname) },
                enabled = name.isNotBlank() && (digitsOptional || last4.length == 4)) {
                Text(if (existing == null) "Add" else "Save", color = C.green)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

/** Which account or card a payment was made from. Scrolls, grouped by type, meal cards included. */
@Composable
fun AccountPickerDialog(state: LedgerState, currentId: String?, onDismiss: () -> Unit, onAddNew: () -> Unit, onPick: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paid from") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AccountGroup.values().forEach { g ->
                    val list = state.accounts.filter { AccountGroup.of(it.type) == g }
                    if (list.isEmpty() && g != AccountGroup.MEAL) return@forEach
                    Text(g.title.uppercase(), style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp), modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    list.forEach { a -> PickRow(accountIcon(a.type), accountLabel(a), listOfNotNull(accountTypeName(a.type), a.lastBalancePaise?.let { "${Money.format(it)} left" }).joinToString(" · "), a.id == currentId) { onPick(a.id) } }
                    if (g == AccountGroup.MEAL && list.none { it.type == AccountType.MEAL_CARD })
                        Text("🍱 No meal card yet: add your Pluxee or Sodexo card below.", style = Small, modifier = Modifier.padding(vertical = 4.dp))
                }
                Text("OTHER", style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp), modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                PickRow("💵", "Cash / not sure", "Not linked to an account", currentId == null) { onPick(null) }
                HorizontalDivider(color = C.divider)
                TextButton(onClick = onAddNew) { Text("+ Add a card, meal card or account", color = C.green, fontWeight = FontWeight.SemiBold) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = C.muted) } },
    )
}

@Composable
private fun PickRow(icon: String, title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) C.greenTint else Color.Transparent).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = C.green))
        Text(icon, fontSize = 18.sp, modifier = Modifier.padding(end = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Body)
            Text(sub, style = Small)
        }
    }
}

/** Bank accounts, cards or meal cards: balances, payments this month, add, rename, remove. */
@Composable
fun AccountListScreen(repo: Repository, state: LedgerState, nav: Nav, group: AccountGroup) {
    var editing by remember { mutableStateOf<Account?>(null) }
    var adding by remember { mutableStateOf(false) }
    val month = Time.month(System.currentTimeMillis())
    val list = state.accounts.filter { AccountGroup.of(it.type) == group }
    val monthTxns = com.arth.core.engine.BudgetEngine.monthTxns(state, month)
    ScreenColumn {
        Header(group.title, subtitle = "${list.size} on this phone", onBack = { nav.back() })
        if (list.isEmpty()) Panel {
            Text("${group.icon} Nothing here yet", style = Label)
            Text(when (group) {
                AccountGroup.BANK -> "Bank accounts appear when Arth reads a bank SMS or email. You can also add one."
                AccountGroup.CARD -> "Cards appear when Arth reads a card spend message. Add a card to pick it for payments."
                AccountGroup.MEAL -> "Add your Pluxee, Sodexo or Zeta meal card so lunches paid with it are kept apart from your bank money."
            }, style = Small)
        }
        list.forEach { a ->
            val spent = monthTxns.filter { it.accountId == a.id && it.direction == com.arth.core.Direction.DEBIT }
            Panel(onClick = { editing = a }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(C.greenTint), contentAlignment = Alignment.Center) { Text(accountIcon(a.type), fontSize = 20.sp) }
                    Column(Modifier.weight(1f)) {
                        Text(accountLabel(a), style = Label)
                        Text(listOfNotNull(accountTypeName(a.type), a.institution.takeIf { a.nickname.isNotBlank() }).joinToString(" · "), style = Small)
                        Text("${spent.size} payments, ${Money.format(spent.sumOf { it.amountPaise })} in ${Time.monthLabel(month)}", style = Small)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        a.lastBalancePaise?.let {
                            Text(Money.format(it), style = Body.copy(fontWeight = FontWeight.SemiBold))
                            a.lastBalanceAt?.let { at -> Text("on ${Time.day(at)}", style = Small) }
                        }
                        Text("Edit", style = Small.copy(color = C.green, fontWeight = FontWeight.SemiBold))
                    }
                }
                if (spent.isNotEmpty()) TextButton(onClick = { nav.payments(month, PaymentFilter(accountId = a.id)) }) { Text("See this month's payments", color = C.green) }
            }
        }
        PrimaryButton("+ Add ${when (group) { AccountGroup.BANK -> "a bank account"; AccountGroup.CARD -> "a card"; AccountGroup.MEAL -> "a meal card or wallet" }}") { adding = true }
    }
    editing?.let { a ->
        AccountEditDialog(a, onDismiss = { editing = null }, onRemove = { repo.update { LedgerOps.removeAccount(it, a.id) }; editing = null }) { inst, type, last4, _, nick ->
            repo.update { LedgerOps.updateAccount(it, a.id, inst, type, last4, nick) }
            editing = null
        }
    }
    if (adding) AccountEditDialog(null, defaultType = group.types.first(), onDismiss = { adding = false }) { inst, type, last4, bal, nick ->
        repo.update { LedgerOps.addAccount(it, inst, type, last4, bal, System.currentTimeMillis(), nick).first }
        adding = false
    }
}
