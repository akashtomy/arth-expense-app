package com.arth.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.arth.android.data.Repository
import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Pipeline
import com.arth.core.io.StatementCsv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AmountDialog(title: String, initialPaise: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var text by remember { mutableStateOf(if (initialPaise > 0) (initialPaise / 100).toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { RupeeField("Amount", text) { text = it } },
        confirmButton = { TextButton(onClick = { onSave((text.toLongOrNull() ?: 0L) * 100) }) { Text("Save", color = C.green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

@Composable
fun CategoryAmountDialog(onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var cat by remember { mutableStateOf("groceries") }
    var menu by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    TextButton(onClick = { menu = true }) { Text(Categories.name(cat) + " ▾", color = C.ink) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        Categories.all.filter { Categories.isSpend(it.id) }.forEach { c ->
                            DropdownMenuItem(text = { Text(c.name) }, onClick = { cat = c.id; menu = false })
                        }
                    }
                }
                RupeeField("Monthly amount", text) { text = it }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(cat, (text.toLongOrNull() ?: 0L) * 100) }) { Text("Add", color = C.green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

/** The + button: add a cash payment, or paste a bank SMS. */
@Composable
fun AddChoiceDialog(onDismiss: () -> Unit, onManual: () -> Unit, repo: Repository) {
    var amount by remember { mutableStateOf("") }
    var payee by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("other") }
    var menu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a cash payment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RupeeField("Amount", amount) { amount = it }
                OutlinedTextField(payee, { payee = it }, label = { Text("Paid to") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Box {
                    TextButton(onClick = { menu = true }) { Text("Category: " + Categories.name(cat) + " ▾", color = C.ink) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        Categories.debitChoices.forEach { c -> DropdownMenuItem(text = { Text(c.name) }, onClick = { cat = c.id; menu = false }) }
                    }
                }
                TextButton(onClick = onManual) { Text("Or paste a bank SMS instead", color = C.green) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = (amount.toLongOrNull() ?: 0L) * 100
                if (v > 0) repo.update { LedgerOps.addManual(it, v, Direction.DEBIT, payee, cat, System.currentTimeMillis()) }
                onDismiss()
            }) { Text("Add", color = C.green) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

@Composable
fun PasswordDialog(title: String, note: String, confirm: Boolean, onDismiss: () -> Unit, onOk: (CharArray) -> Unit) {
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    val ok = p1.length >= 8 && (!confirm || p1 == p2)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(note, style = Small)
                OutlinedTextField(p1, { p1 = it }, label = { Text("Passphrase (8+ characters)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth())
                if (confirm) OutlinedTextField(p2, { p2 = it }, label = { Text("Repeat passphrase") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onOk(p1.toCharArray()) }) { Text("OK", color = if (ok) C.green else C.muted) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}

@Composable
fun StatementImportDialog(repo: Repository, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bank by remember { mutableStateOf("") }
    var last4 by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            result = withContext(Dispatchers.IO) {
                try {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                    val parsed = StatementCsv.parse(text)
                    if (parsed.error != null) parsed.error
                    else {
                        val events = parsed.rows.map { StatementCsv.toEvent(it, bank.ifBlank { "Bank" }, last4.ifBlank { "0000" }) }
                        val outcomes = repo.ingestAll(events)
                        val added = outcomes.count { it is Pipeline.Outcome.Added }
                        val merged = outcomes.count { it is Pipeline.Outcome.Merged }
                        "Read ${parsed.rows.size} rows: $added new payments, $merged already known, ${parsed.skipped} skipped."
                    }
                } catch (e: Exception) {
                    "Could not read the file: ${e.message}"
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import a bank statement") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Download a CSV statement from your bank's net banking, then pick it here. It is read on this phone.", style = Small)
                OutlinedTextField(bank, { bank = it }, label = { Text("Bank, e.g. HDFC Bank") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(last4, { v -> last4 = v.filter { it.isDigit() }.take(4) }, label = { Text("Account last 4 digits") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                result?.let { Text(it, style = Body.copy(color = C.green)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { picker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel", "*/*")) }) {
                Text("Choose CSV file", color = C.green)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (result != null) "Done" else "Cancel", color = C.muted) } },
    )
}
