package com.arth.android.ui

import android.accounts.AccountManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.android.mail.GmailAccess
import com.arth.android.mail.MailSync
import com.arth.android.mail.TokenResult
import com.arth.core.EmailAccount
import com.arth.core.LedgerState
import com.arth.core.engine.Time
import com.arth.core.mail.Gmail
import kotlinx.coroutines.launch

/** Connect Gmail accounts so bank alert emails are read along with SMS. */
@Composable
fun EmailScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingEmail by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf<String?>(null) }

    // Last step of connecting: check which mailbox the token opens, save it, then read the last 90 days.
    val finish: (String, String) -> Unit = { picked, token ->
        scope.launch {
            busy = "Checking $picked…"
            val profile = runCatching { GmailAccess.get(Gmail.profileUrl(), token) }.getOrNull()
            if (profile == null || profile.code !in 200..299) {
                busy = null
                message = "Could not open $picked: " + (profile?.let { Gmail.errorMessage(it.body) ?: "error ${it.code}" } ?: "no connection")
                return@launch
            }
            val email = Gmail.parseProfileEmail(profile.body) ?: picked
            MailSync.addAccount(repo, email)
            busy = "Reading bank emails from the last ${MailSync.FIRST_SYNC_DAYS} days…"
            val r = MailSync.syncAccount(context, repo, email, null, null, token)
            busy = null
            message = MailSync.summary(listOf(r))
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val email = pendingEmail ?: return@rememberLauncherForActivityResult
        when (val t = GmailAccess.tokenFromConsent(context, result.data)) {
            is TokenResult.Token -> finish(email, t.value)
            is TokenResult.Failed -> message = if (t.message == "Cancelled") "Not connected: you closed Google's screen." else t.message
            is TokenResult.Unavailable -> message = t.reason
            is TokenResult.NeedsConsent -> message = "Google still needs your approval. Try again."
        }
    }

    val authorize: (String) -> Unit = { email ->
        pendingEmail = email
        scope.launch {
            busy = "Asking Google for read-only access…"
            val t = GmailAccess.token(context, email)
            busy = null
            when (t) {
                is TokenResult.Token -> finish(email, t.value)
                is TokenResult.NeedsConsent -> consent.launch(IntentSenderRequest.Builder(t.intentSender).build())
                is TokenResult.Failed -> message = t.message
                is TokenResult.Unavailable -> message = t.reason
            }
        }
    }

    // Android's own account picker, so each Gmail account is chosen explicitly (several can be connected).
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val name = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (name.isNullOrBlank()) message = "No account chosen." else authorize(name)
    }

    ScreenColumn {
        Header("Bank emails", subtitle = "Gmail, read-only", onBack = { nav.back() })

        if (!GmailAccess.available) {
            Panel {
                Text("Not in Arth Lite", style = Label)
                Text("Arth Lite has no internet access at all, so it cannot read email. Install the full Arth app to connect Gmail.", style = Small)
            }
            return@ScreenColumn
        }

        Panel(color = C.greenTint, borderColor = C.greenTint) {
            Text("How this works", style = Label)
            Text("Arth searches your Gmail for alerts from banks and card companies only, reads them on this phone and adds the payments. " +
                "A payment that also came by SMS is counted once. Your other emails are never opened, and nothing is sent to anyone except " +
                "Google, to fetch the emails.", style = Body.copy(fontSize = 13.sp))
        }

        SectionTitle("Connected accounts", trailing = if (state.settings.emailAccounts.isEmpty()) null else state.settings.emailAccounts.size.toString())
        if (state.settings.emailAccounts.isEmpty()) {
            Panel { Text("No Gmail account connected yet.", style = Body) }
        }
        state.settings.emailAccounts.forEach { a -> AccountPanel(a,
            onSync = {
                scope.launch {
                    busy = "Reading new bank emails from ${a.email}…"
                    val r = MailSync.syncAccount(context, repo, a.email, null, null)
                    busy = null
                    message = MailSync.summary(listOf(r))
                }
            },
            onReconnect = { authorize(a.email) },
            onRemove = { confirmRemove = a.email },
        ) }

        busy?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = C.green, strokeWidth = 2.dp, modifier = Modifier.height(20.dp))
                Text(it, style = Body)
            }
        }
        message?.let { Text(it, style = Body.copy(color = C.green, fontSize = 13.sp)) }

        PrimaryButton(if (state.settings.emailAccounts.isEmpty()) "Connect a Gmail account" else "Connect another Gmail account", enabled = busy == null) {
            message = null
            chooser.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null))
        }
        Text("Google will show a screen asking to let Arth \"view your email messages and settings\". That is Gmail's read-only " +
            "permission; Arth cannot send, delete or change email.", style = Small)
    }

    confirmRemove?.let { email ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Disconnect $email?") },
            text = { Text("Arth stops reading this inbox. Payments already added stay. To withdraw Google's permission too, open myaccount.google.com/permissions and remove Arth.") },
            confirmButton = { TextButton(onClick = { MailSync.removeAccount(repo, email); confirmRemove = null }) { Text("Disconnect", color = C.red) } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel", color = C.ink) } },
        )
    }
}

@Composable
private fun AccountPanel(a: EmailAccount, onSync: () -> Unit, onReconnect: () -> Unit, onRemove: () -> Unit) {
    Panel(borderColor = if (a.needsReconnect) C.red else C.border) {
        Text(a.email, style = Label)
        val error = a.lastError
        val status = when {
            a.needsReconnect -> "Google needs you to approve access again"
            error != null -> error
            a.lastSyncAt > 0 -> "Last read ${Time.day(a.lastSyncAt)}, ${Time.clock(a.lastSyncAt)} · ${a.emailsRead} bank emails so far"
            else -> "Not read yet"
        }
        Text(status, style = Small.copy(color = if (a.needsReconnect || error != null) C.red else C.muted))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (a.needsReconnect) TextButton(onClick = onReconnect) { Text("Reconnect", color = C.green, fontWeight = FontWeight.SemiBold) }
            else TextButton(onClick = onSync) { Text("Sync now", color = C.green, fontWeight = FontWeight.SemiBold) }
            TextButton(onClick = onRemove) { Text("Disconnect", color = C.muted) }
        }
    }
}
