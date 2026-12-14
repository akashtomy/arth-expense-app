package com.arth.android.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Txn
import com.arth.core.TxnStatus
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time

/**
 * Payments waiting for a category check, as cards: swipe right to accept Arth's guess, swipe left to pick
 * another category. Buttons do the same for anyone who prefers tapping.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewQueueScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val queue = state.txns.filter { it.status == TxnStatus.NEEDS_REVIEW }.sortedByDescending { it.occurredAt }
    var choosing by remember { mutableStateOf<String?>(null) }
    var lastDone by remember { mutableStateOf<Pair<String, String>?>(null) } // txn id, previous category
    var confirmAll by remember { mutableStateOf(false) }

    fun accept(t: Txn) {
        lastDone = t.id to t.categoryId
        repo.update { LedgerOps.confirm(it, t.id, t.categoryId, false) }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Header("Review", subtitle = if (queue.isEmpty()) null else "${queue.size} waiting", onBack = { nav.back() }) {
                if (queue.size > 1) TextButton(onClick = { confirmAll = true }) { Text("Accept all", color = C.green) }
            }
        }
        if (queue.isEmpty()) item {
            Panel {
                Text("All caught up", style = Label)
                Text("Every payment has a category you have checked.", style = Body.copy(color = C.muted))
            }
        } else item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.divider).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("→ Swipe right: Arth's guess is right", style = Small.copy(color = C.ink), modifier = Modifier.weight(1f))
                Text("← Swipe left: pick another", style = Small.copy(color = C.ink), modifier = Modifier.weight(1f))
            }
        }
        lastDone?.let { (id, prev) ->
            state.txn(id)?.let { done ->
                item(key = "undo") {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.greenTint).padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${done.payee} filed under ${Categories.name(done.categoryId)}", style = Small.copy(color = C.ink), modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            repo.update { s -> s.copy(txns = s.txns.map { if (it.id == id) it.copy(status = TxnStatus.NEEDS_REVIEW, categoryId = prev) else it }) }
                            lastDone = null
                        }) { Text("Undo", color = C.green) }
                    }
                }
            }
        }
        itemsIndexed(queue, key = { _, t -> t.id }) { index, t ->
          Column {
            if (index == 1) Text("UP NEXT", style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp), modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            val swipe = rememberSwipeToDismissBoxState(
                confirmValueChange = { v ->
                    when (v) {
                        SwipeToDismissBoxValue.StartToEnd -> { accept(t); true }
                        SwipeToDismissBoxValue.EndToStart -> { choosing = t.id; false }
                        else -> false
                    }
                },
            )
            SwipeToDismissBox(
                state = swipe,
                backgroundContent = {
                    val right = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                    Row(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(if (right) C.green else C.amber).padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (right) Arrangement.Start else Arrangement.End,
                    ) {
                        Icon(if (right) Icons.Filled.Check else Icons.Filled.Edit, contentDescription = null, tint = Color.White)
                        Text(if (right) "  Accept ${Categories.name(t.categoryId)}" else "  Change category", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                },
            ) {
                ReviewCard(t, state, focus = index == 0, changing = choosing == t.id, position = "${index + 1} of ${queue.size}",
                    onAccept = { accept(t) }, onChange = { choosing = t.id }, onOpen = { nav.go(Screen.Txn(t.id)) })
            }
          }
        }
    }

    choosing?.let { id ->
        state.txn(id)?.let { t ->
            CategoryChooserDialog(t, repo, onDismiss = { choosing = null }) { cat, always ->
                lastDone = t.id to t.categoryId
                repo.update { s0 ->
                    val s = if (t.linkedTxnId != null && cat !in setOf("card_payment", "savings_transfer")) com.arth.core.engine.TransferMatcher.unlink(s0, t.id) else s0
                    LedgerOps.confirm(s, t.id, cat, always)
                }
                choosing = null
            }
        } ?: run { choosing = null }
    }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false },
        title = { Text("Accept all ${queue.size} guesses?") },
        text = { Text("Each payment keeps the category shown on its card. You can still change any of them later from Payments.") },
        confirmButton = {
            TextButton(onClick = {
                repo.update { s -> queue.fold(s) { acc, t -> LedgerOps.confirm(acc, t.id, t.categoryId, false) } }
                lastDone = null
                confirmAll = false
            }) { Text("Accept all", color = C.green) }
        },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel", color = C.ink) } },
    )
}

/**
 * One payment to check. The first in the queue is the one being reviewed: green outline, a "Now reviewing" label, the
 * amount large, and the message it came from. The one whose category is being changed is outlined in amber.
 */
@Composable
private fun ReviewCard(t: Txn, state: LedgerState, focus: Boolean, changing: Boolean, position: String,
                       onAccept: () -> Unit, onChange: () -> Unit, onOpen: () -> Unit) {
    val account = state.account(t.accountId)
    if (focus || changing) {
        val edge = if (changing) C.amber else C.green
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (changing) C.amberTint else C.card)
                .border(2.dp, edge, RoundedCornerShape(18.dp)).clickable(onClick = onOpen).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (changing) "CHANGING THIS ONE" else "NOW REVIEWING", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(edge).padding(horizontal = 10.dp, vertical = 4.dp))
                Box(Modifier.weight(1f))
                Text(position, style = Small)
            }
            Text(if (t.direction == Direction.CREDIT) Money.format(t.amountPaise, sign = true) else Money.format(-t.amountPaise),
                style = Label.copy(fontSize = 26.sp, color = if (t.direction == Direction.CREDIT) C.green else C.ink))
            Text((if (t.direction == Direction.CREDIT) "From " else "Paid to ") + t.payee, style = Label, maxLines = 2)
            Text(listOfNotNull("${Time.day(t.occurredAt)}, ${Time.clock(t.occurredAt)}", account?.let { accountLabel(it) }, t.channel.name.lowercase().replaceFirstChar { it.uppercase() })
                .joinToString(" · "), style = Small)
            t.rawText?.let { raw ->
                Text("“" + raw.take(140) + (if (raw.length > 140) "…" else "") + "”", style = Small.copy(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.ground).padding(8.dp), maxLines = 3)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Arth's guess", style = Small)
                CategoryTag(t.categoryId, selected = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Pick another", modifier = Modifier.weight(1f), fg = C.amberInk, onClick = onChange)
                PrimaryButton("Yes, correct", modifier = Modifier.weight(1f), onClick = onAccept)
            }
        }
        return
    }
    Panel(onClick = onOpen, modifier = Modifier.alpha(0.85f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.payee, style = Label, maxLines = 1)
                Text(listOfNotNull("${Time.day(t.occurredAt)}, ${Time.clock(t.occurredAt)}", account?.let { accountLabel(it) }).joinToString(" · "), style = Small)
            }
            Text(if (t.direction == Direction.CREDIT) Money.format(t.amountPaise, sign = true) else Money.format(-t.amountPaise),
                style = Label.copy(fontSize = 17.sp, color = if (t.direction == Direction.CREDIT) C.green else C.ink))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Arth's guess", style = Small)
            CategoryTag(t.categoryId)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onChange, modifier = Modifier.weight(1f)) { Text("Pick another", color = C.amberInk) }
            TextButton(onClick = onAccept, modifier = Modifier.weight(1f)) { Text("Yes, correct", color = C.green, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** All categories as colour-coded tags, plus "New category" and "always for this payee". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryChooserDialog(t: Txn, repo: Repository, onDismiss: () -> Unit, onPick: (categoryId: String, always: Boolean) -> Unit) {
    var always by remember { mutableStateOf(t.vpa != null) }
    var creating by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (t.direction == Direction.CREDIT) "What was this money?" else "What was this for?") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The payment being changed, so there is no doubt which one this is.
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.amberTint).border(1.dp, C.amber, RoundedCornerShape(12.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.payee, style = Body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                        Text("${Time.day(t.occurredAt)}, ${Time.clock(t.occurredAt)}", style = Small)
                    }
                    Text(if (t.direction == Direction.CREDIT) Money.format(t.amountPaise, sign = true) else Money.format(-t.amountPaise), style = Label)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (if (t.direction == Direction.CREDIT) Categories.creditChoices else Categories.debitChoices).forEach { c ->
                        CategoryTag(c.id, selected = c.id == t.categoryId, onClick = { onPick(c.id, always) })
                    }
                    Box(Modifier.clip(RoundedCornerShape(50)).background(C.divider)) {
                        TextButton(onClick = { creating = true }) { Text("+ New category", color = C.green, fontSize = 13.sp) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Always file ${t.vpa ?: t.payee} this way", style = Body, modifier = Modifier.weight(1f))
                    Switch(always, { always = it }, colors = SwitchDefaults.colors(checkedTrackColor = C.green))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
    if (creating) NewCategoryDialog(onDismiss = { creating = false }) { name, group, color, icon ->
        var newId = ""
        repo.update { s -> val (s2, id) = LedgerOps.addCategory(s, name, group, color, icon); newId = id; s2 }
        creating = false
        if (newId.isNotEmpty()) onPick(newId, always)
    }
}
