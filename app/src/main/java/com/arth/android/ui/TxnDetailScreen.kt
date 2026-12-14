package com.arth.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.TaxTag
import com.arth.core.TxnStatus
import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time
import java.time.format.TextStyle
import java.util.Locale

/** One payment in full: when, what, from which account, how Arth knows, and what can be changed. */
@Composable
fun TxnDetailScreen(repo: Repository, state: LedgerState, nav: Nav, id: String) {
    val t = state.txn(id)
    if (t == null) {
        ScreenColumn {
            Header("Payment", onBack = { nav.back() })
            Text("This payment was deleted.", style = Body.copy(color = C.muted))
        }
        return
    }
    var pendingSub by remember { mutableStateOf<String?>(null) }
    var addSub by remember { mutableStateOf(false) }
    var pickAccount by remember { mutableStateOf(false) }
    var addAccount by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val credit = t.direction == Direction.CREDIT
    val account = state.account(t.accountId)
    val date = Time.date(t.occurredAt)
    val month = Time.month(t.occurredAt)
    val cat = Categories.get(t.categoryId)

    ScreenColumn {
        Header("Payment", subtitle = if (t.status == TxnStatus.NEEDS_REVIEW) "Needs a quick check" else null, onBack = { nav.back() })

        // What and how much.
        Panel {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (credit) Money.format(t.amountPaise, sign = true) else Money.format(-t.amountPaise), style = Big,
                    color = if (cat.group == CategoryGroup.TRANSFER) C.muted else if (credit) C.green else C.ink)
                Text((if (credit) "From " else "Paid to ") + t.payee, style = Label, textAlign = TextAlign.Center)
                CategoryTag(t.categoryId, onClick = { nav.go(Screen.Review(t.id)) })
            }
        }

        if (t.status == TxnStatus.NEEDS_REVIEW) Panel(color = C.amberTint, borderColor = C.amberTint) {
            Text("Arth filed this under ${cat.name}. Is that right?", style = Body)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Change", modifier = Modifier.weight(1f)) { nav.go(Screen.Review(t.id)) }
                PrimaryButton("Yes, correct", modifier = Modifier.weight(1f)) { repo.update { LedgerOps.confirm(it, t.id, t.categoryId, false) } }
            }
        }

        // When.
        DetailBlock("When") {
            DetailLine(
                date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + ", " + date.dayOfMonth + " " +
                    date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + date.year,
                Time.clock(t.occurredAt),
            )
            val days = java.time.temporal.ChronoUnit.DAYS.between(date, java.time.LocalDate.now())
            Text(when (days) { 0L -> "Today"; 1L -> "Yesterday"; else -> "$days days ago" }, style = Small)
            com.arth.core.engine.PayCycle.note(state, t)?.let { Text(it, style = Small.copy(color = C.green)) }
        }

        // Where the money came from / went.
        DetailBlock(if (credit) "Received in" else "Paid from") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(account?.let { accountLabel(it) } ?: "Not linked to an account", style = Body)
                    Text(account?.let { accountTypeName(it.type) } ?: "Cash, or the message had no account number", style = Small)
                }
                TextButton(onClick = { pickAccount = true }) { Text("Change", color = C.green) }
            }
            DetailLine("Method", t.channel.name.lowercase().replaceFirstChar { it.uppercase() })
            t.vpa?.let { DetailLine("UPI ID", it) }
            t.reference?.let { DetailLine("Reference", it) }
        }

        // What it was for, and how the category is doing this month.
        DetailBlock("Category") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    CategoryTag(t.categoryId)
                    Text(when (cat.group) {
                        CategoryGroup.NEED -> "A need"; CategoryGroup.WANT -> "A want"; CategoryGroup.SAVING -> "Saving or investing"
                        CategoryGroup.INCOME -> "Money in"; CategoryGroup.TRANSFER -> "Between your own accounts: not spending"
                    }, style = Small, modifier = Modifier.padding(top = 4.dp))
                }
                TextButton(onClick = { nav.go(Screen.Review(t.id)) }) { Text("Change", color = C.green) }
            }
            // Finer type inside the category: Electricity, Mobile recharge…
            val subs = com.arth.core.Subcategories.of(t.categoryId)
            if (subs.isNotEmpty() || Categories.isSpend(t.categoryId)) SubcategoryPicker(
                subs, com.arth.core.engine.TxnQuery.subOf(t),
                onPick = { id -> pendingSub = id },
                onAdd = { addSub = true },
            )
            // A SIP or fund purchase: which fund the money went to.
            com.arth.core.invest.SipLinker.links(state)[t.id]?.let { l ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(C.greenTint)
                    .clickable { nav.go(Screen.Investments) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SipGlyph(32)
                    Column(Modifier.weight(1f)) {
                        Text("Invested in ${l.fundName}", style = Body.copy(fontWeight = FontWeight.SemiBold))
                        Text(when (l.how) {
                            com.arth.core.invest.SipLinker.How.STATEMENT -> "Matched to the purchase in your statement"
                            com.arth.core.invest.SipLinker.How.SAME_SIP -> "Same SIP as an earlier matched payment"
                            com.arth.core.invest.SipLinker.How.FUND_HOUSE -> "From the fund house named in the message"
                        }, style = Small)
                    }
                    Text("›", style = Body.copy(color = C.muted, fontSize = 18.sp))
                }
            }
            if (!credit && Categories.isSpend(t.categoryId)) {
                val spent = BudgetEngine.summary(state, month).byCategory[t.categoryId] ?: 0L
                val budget = state.budgets.firstOrNull { it.categoryId == t.categoryId }?.plannedPaise
                if (budget != null && budget > 0) {
                    Bar(spent.toFloat() / budget, color = if (spent > budget) C.red else categoryColor(t.categoryId))
                    Text("${Money.format(spent)} of ${Money.format(budget)} ${cat.name.lowercase()} budget used in ${Time.monthLabel(month)}", style = Small)
                } else {
                    Text("${Money.format(spent)} on ${cat.name.lowercase()} in ${Time.monthLabel(month)}", style = Small)
                }
            }
            if (t.taxTag != TaxTag.NONE) DetailLine("Tax", t.taxTag.name.replace('_', ' '))
        }

        // Same payee this month.
        val same = BudgetEngine.monthTxns(state, month).filter { it.counterpartyKey == t.counterpartyKey }
        if (same.size > 1) DetailBlock("${t.payee} in ${Time.monthLabel(month)}") {
            Text("${same.size} payments, ${Money.format(same.sumOf { it.amountPaise })} in total", style = Body)
            TextButton(onClick = { nav.payments(month, PaymentFilter(text = t.vpa ?: t.payee)) }) { Text("See them", color = C.green) }
        }

        t.linkedTxnId?.let {
            Panel(color = C.greenTint, borderColor = C.greenTint) {
                Text(if (t.categoryId == "card_payment") "Card bill payment" else "Transfer between your accounts", style = Label)
                Text("Linked with the other side of the transfer, so it is not counted as spending or income.", style = Body.copy(fontSize = 13.sp))
                TextButton(onClick = { repo.update { s -> com.arth.core.engine.TransferMatcher.unlink(s, t.id) } }) { Text("Not a transfer", color = C.red) }
            }
        }

        // How Arth knows.
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.divider).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Where this came from", style = Body.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp))
            Text(t.sources.joinToString(", ") { sourceName(it) } + ", read on this phone", style = Small)
            if (t.sources.size > 1) Text("Matched across sources, so it is counted once", style = Small)
            t.rawText?.let { Text("\"$it\"", style = Small.copy(fontSize = 11.sp)) }
        }

        TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete this entry", color = C.muted) }
    }

    pendingSub?.let { id ->
        val subName = com.arth.core.Subcategories.name(id) ?: "no sub-category"
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingSub = null },
            title = { Text("File as $subName") },
            text = { Text("Do the same for every payment to ${t.payee} in ${cat.name.lowercase()}?") },
            confirmButton = { TextButton(onClick = { repo.update { LedgerOps.setSubcategory(it, t.id, id, always = true) }; pendingSub = null }) { Text("Always for ${t.payee.take(20)}", color = C.green) } },
            dismissButton = { TextButton(onClick = { repo.update { LedgerOps.setSubcategory(it, t.id, id, always = false) }; pendingSub = null }) { Text("Just this one", color = C.ink) } },
        )
    }
    if (addSub) SubcategoryAddDialog(cat.name, onDismiss = { addSub = false }) { name, icon ->
        repo.update { s ->
            val (s2, id) = LedgerOps.addSubcategory(s, t.categoryId, name, icon)
            if (id.isEmpty()) s2 else LedgerOps.setSubcategory(s2, t.id, id, always = false)
        }
        addSub = false
    }
    if (pickAccount) AccountPickerDialog(state, t.accountId, onDismiss = { pickAccount = false }, onAddNew = { pickAccount = false; addAccount = true }) { acc ->
        repo.update { LedgerOps.moveToAccount(it, t.id, acc) }
        pickAccount = false
    }
    if (addAccount) AccountEditDialog(null, onDismiss = { addAccount = false }) { inst, type, last4, bal, nick ->
        repo.update { s ->
            val (s2, accId) = LedgerOps.addAccount(s, inst, type, last4, bal, System.currentTimeMillis(), nick)
            LedgerOps.moveToAccount(s2, t.id, accId)
        }
        addAccount = false
    }
    if (confirmDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this payment?") },
        text = { Text("It is removed from Arth on this phone. Your bank is not affected.") },
        confirmButton = { TextButton(onClick = { repo.update { LedgerOps.delete(it, t.id) }; confirmDelete = false; nav.back() }) { Text("Delete", color = C.red) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = C.ink) } },
    )
}

@Composable
private fun DetailBlock(title: String, content: @Composable () -> Unit) {
    Panel {
        Text(title.uppercase(), style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp))
        content()
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = Body.copy(color = C.muted), modifier = Modifier.width(96.dp))
        Text(value, style = Body, modifier = Modifier.weight(1f))
    }
}
