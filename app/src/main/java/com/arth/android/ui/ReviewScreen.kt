package com.arth.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.arth.core.Alert
import com.arth.core.AlertKind
import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.Severity
import com.arth.core.Source
import com.arth.core.TaxTag
import com.arth.core.TxnStatus
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Time
import java.util.UUID

private val taxTagNames = mapOf(
    TaxTag.NONE to "None", TaxTag.RENT to "Rent (HRA)", TaxTag.SEC80C to "80C (ELSS, PPF, LIC)",
    TaxTag.SEC80D to "80D health insurance", TaxTag.NPS_80CCD1B to "NPS 80CCD(1B)", TaxTag.HOME_LOAN_INTEREST to "Home loan interest",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(repo: Repository, state: LedgerState, nav: Nav, txnId: String?) {
    val queue = state.txns.filter { it.status == TxnStatus.NEEDS_REVIEW }.sortedByDescending { it.occurredAt }
    var currentId by remember(txnId) { mutableStateOf(txnId ?: queue.firstOrNull()?.id) }
    val t = currentId?.let { state.txn(it) }
    if (t == null) {
        ScreenColumn {
            Header("All caught up", onBack = { nav.back() })
            Text("No payments need review right now.", style = Body.copy(color = C.muted))
            PrimaryButton("Back") { nav.back() }
        }
        return
    }
    var category by remember(t.id) { mutableStateOf(t.categoryId) }
    var always by remember(t.id) { mutableStateOf(t.vpa != null) }
    var tag by remember(t.id) { mutableStateOf(t.taxTag) }
    var tagMenu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val position = queue.indexOfFirst { it.id == t.id }
    val account = state.account(t.accountId)

    ScreenColumn {
        Header(if (t.status == TxnStatus.NEEDS_REVIEW) "Review" else "Change category",
            subtitle = if (position >= 0) "${position + 1} of ${queue.size}" else null, onBack = { nav.back() })
        Panel(color = C.greenTint, borderColor = C.green) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (t.status == TxnStatus.NEEDS_REVIEW) "NOW REVIEWING" else "CHANGING", color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 0.6.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(C.green).padding(horizontal = 10.dp, vertical = 4.dp))
                Text(if (t.direction == Direction.CREDIT) Money.format(t.amountPaise, sign = true) else Money.format(-t.amountPaise),
                    style = Big, color = if (t.direction == Direction.CREDIT) C.green else C.ink)
                Text((if (t.direction == Direction.CREDIT) "From " else "Paid to ") + t.payee, style = Label, textAlign = TextAlign.Center)
                Text(listOfNotNull(account?.let { accountLabel(it) }, t.channel.name, "${Time.day(t.occurredAt)}, ${Time.clock(t.occurredAt)}").joinToString(" · "), style = Small)
                t.reference?.let { Text("Ref $it", style = Small) }
            }
        }
        t.linkedTxnId?.let { otherId ->
            val other = state.txn(otherId)
            val from = state.account((if (t.direction == Direction.DEBIT) t else other)?.accountId)
            val to = state.account((if (t.direction == Direction.CREDIT) t else other)?.accountId)
            Panel(color = C.greenTint, borderColor = C.greenTint) {
                Text(if (t.categoryId == "card_payment") "Card bill payment" else "Transfer between your accounts", style = Label)
                Text(
                    "${from?.let { accountLabel(it) } ?: "Your account"} → ${to?.let { accountLabel(it) } ?: "your account"}. " +
                        "Both legs are linked, so this is not counted as spending or income.",
                    style = Body.copy(fontSize = 13.sp),
                )
                TextButton(onClick = { repo.update { com.arth.core.engine.TransferMatcher.unlink(it, t.id) } }) {
                    Text("Not a transfer", color = C.red)
                }
            }
        }
        t.rawText?.let { raw -> Text("“" + raw.take(160) + (if (raw.length > 160) "…" else "") + "”", style = Small, maxLines = 3) }
        Text(if (t.direction == Direction.CREDIT) "What was this ${Money.format(t.amountPaise)} from ${t.payee.take(24)}?" else "What was this ${Money.format(t.amountPaise)} to ${t.payee.take(24)} for?", style = Label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (if (t.direction == Direction.CREDIT) Categories.creditChoices else Categories.debitChoices).forEach { c ->
                CategoryTag(c.id, selected = category == c.id, onClick = { category = c.id })
            }
            Box(Modifier.clip(RoundedCornerShape(50)).background(C.divider)) {
                TextButton(onClick = { creating = true }) { Text("+ New category", color = C.green, fontSize = 13.sp) }
            }
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Always sort ${t.vpa ?: t.payee} this way", style = Body, modifier = Modifier.weight(1f))
                Switch(always, { always = it }, colors = SwitchDefaults.colors(checkedTrackColor = C.green))
            }
        }
        if (t.direction == Direction.DEBIT) Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tax tag", style = Body)
                    Text("Counts towards HRA, 80C or 80D in the old regime", style = Small)
                }
                Box {
                    TextButton(onClick = { tagMenu = true }) { Text((taxTagNames[tag] ?: "None") + " ▾", color = C.ink) }
                    DropdownMenu(expanded = tagMenu, onDismissRequest = { tagMenu = false }) {
                        taxTagNames.forEach { (k, v) -> DropdownMenuItem(text = { Text(v) }, onClick = { tag = k; tagMenu = false }) }
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.divider).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Where this came from", style = Body.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp))
            Text(t.sources.joinToString(", ") { sourceName(it) } + ", read on this phone", style = Small)
            if (t.sources.size > 1) Text("Matched across sources, so it is counted once", style = Small)
            Text("Parser confidence ${(t.confidence * 100).toInt()}%", style = Small)
            t.rawText?.let { Text("\"$it\"", style = Small.copy(fontSize = 11.sp)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Not my payment", modifier = Modifier.weight(1f), fg = C.red) {
                val existing = state.alerts.firstOrNull { it.txnId == t.id }
                val id = existing?.id ?: UUID.randomUUID().toString()
                if (existing == null) repo.update {
                    it.copy(alerts = it.alerts + Alert(
                        id, AlertKind.SUSPICIOUS_PAYMENT, Severity.HIGH, "Did you send ${Money.format(t.amountPaise)}?",
                        "To ${t.payee} at ${Time.clock(t.occurredAt)}, ${Time.day(t.occurredAt)}",
                        listOf("You marked this payment as not yours."), t.id, System.currentTimeMillis(),
                    ))
                }
                nav.go(Screen.AlertDetail(id))
            }
            PrimaryButton("Confirm", modifier = Modifier.weight(1f)) {
                repo.update { s0 ->
                    // Choosing a non-transfer category on a linked leg separates the pair first.
                    val s = if (t.linkedTxnId != null && category !in setOf("card_payment", "savings_transfer")) com.arth.core.engine.TransferMatcher.unlink(s0, t.id) else s0
                    LedgerOps.confirm(s, t.id, category, always, tag)
                }
                val next = queue.firstOrNull { it.id != t.id && !(always && it.counterpartyKey == t.counterpartyKey) }
                if (txnId == null && next != null) currentId = next.id else nav.back()
            }
        }
        TextButton(onClick = { repo.update { LedgerOps.delete(it, t.id) }; nav.back() }, modifier = Modifier.fillMaxWidth()) {
            Text("Delete this entry", color = C.muted)
        }
    }
    if (creating) NewCategoryDialog(onDismiss = { creating = false }) { name, group, color, icon ->
        var newId = ""
        repo.update { s -> val (s2, id) = LedgerOps.addCategory(s, name, group, color, icon); newId = id; s2 }
        if (newId.isNotEmpty()) category = newId
        creating = false
    }
}

fun sourceName(s: Source) = when (s) {
    Source.SMS -> "Bank SMS"
    Source.NOTIFICATION -> "App notification"
    Source.STATEMENT -> "Statement"
    Source.MANUAL -> "Added by you"
    Source.SAMPLE -> "Sample data"
    Source.EMAIL -> "Bank email"
}
