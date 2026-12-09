package com.arth.android.mail

import android.content.Context
import android.content.IntentSender
import com.arth.android.data.Repository
import com.arth.core.EmailAccount
import com.arth.core.RawEvent
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.mail.Gmail

/** What asking Google for a Gmail access token can lead to. */
sealed class TokenResult {
    data class Token(val value: String) : TokenResult()
    /** Google needs the person to pick or approve (first connect, or access expired). */
    data class NeedsConsent(val intentSender: IntentSender) : TokenResult()
    data class Unavailable(val reason: String) : TokenResult()
    data class Failed(val message: String) : TokenResult()
}

data class HttpResult(val code: Int, val body: String)

/**
 * Reads bank alert emails from each connected Gmail account into the ledger.
 * Only the Gmail search for bank senders runs on Google's side; every email is decoded and parsed on the phone,
 * and the email itself is never stored (only the payment read from it, plus a short text for 7 days if enabled).
 */
object MailSync {
    /** How far back the first sync of a new account reads. */
    const val FIRST_SYNC_DAYS = 90
    private const val MAX_EMAILS_PER_RUN = 1500

    data class AccountReport(
        val email: String,
        val emailsRead: Int = 0,
        val added: Int = 0,
        val merged: Int = 0,
        val needsReconnect: Boolean = false,
        val error: String? = null,
    )

    /** Incremental sync of every connected account (daily scan, "Sync now"). */
    suspend fun syncAll(context: Context, repo: Repository): List<AccountReport> {
        if (!GmailAccess.available) return emptyList()
        return repo.state.value.settings.emailAccounts.map { syncAccount(context, repo, it.email, null, null) }
    }

    /** One month (or any range) from every account: used by the month scan. Does not move the incremental cursor. */
    suspend fun syncRange(context: Context, repo: Repository, fromMs: Long, toMs: Long): List<AccountReport> {
        if (!GmailAccess.available) return emptyList()
        return repo.state.value.settings.emailAccounts.map { syncAccount(context, repo, it.email, fromMs, toMs) }
    }

    /**
     * Reads one account. With no range, continues from the last sync (first time: the last [FIRST_SYNC_DAYS] days).
     * [token] can be passed when the caller has just obtained one (right after connecting).
     */
    suspend fun syncAccount(
        context: Context, repo: Repository, email: String, fromMs: Long?, toMs: Long?, token: String? = null,
    ): AccountReport {
        val now = System.currentTimeMillis()
        val account = repo.state.value.settings.emailAccounts.firstOrNull { it.email == email }
            ?: return AccountReport(email, error = "Not connected")
        val access = token ?: when (val t = GmailAccess.token(context, email)) {
            is TokenResult.Token -> t.value
            is TokenResult.NeedsConsent -> return record(repo, email, AccountReport(email, needsReconnect = true, error = "Reconnect needed"), null)
            is TokenResult.Unavailable -> return record(repo, email, AccountReport(email, error = t.reason), null)
            is TokenResult.Failed -> return record(repo, email, AccountReport(email, error = t.message), null)
        }
        val incremental = fromMs == null
        val from = fromMs ?: if (account.lastSyncAt > 0) maxOf(account.lastSyncAt - Time.DAY, now - FIRST_SYNC_DAYS * Time.DAY)
        else now - FIRST_SYNC_DAYS * Time.DAY
        val query = Gmail.query(from, toMs)

        val events = ArrayList<RawEvent>()
        var read = 0
        var page: String? = null
        try {
            do {
                val list = GmailAccess.get(Gmail.listUrl(query, page), access)
                problem(list)?.let { return record(repo, email, it.copy(email = email), null) }
                val p = Gmail.parseList(list.body)
                for (id in p.ids) {
                    if (read >= MAX_EMAILS_PER_RUN) break
                    val msg = GmailAccess.get(Gmail.messageUrl(id), access)
                    if (msg.code == 404) continue
                    problem(msg)?.let { return record(repo, email, it.copy(email = email), null) }
                    read++
                    Gmail.parseMessage(msg.body)?.let(Gmail::toRawEvent)?.let(events::add)
                }
                page = p.nextPageToken
            } while (page != null && read < MAX_EMAILS_PER_RUN)
        } catch (e: java.io.IOException) {
            return record(repo, email, AccountReport(email, error = "No connection: ${e.javaClass.simpleName}"), null)
        }

        val outcomes = if (events.isEmpty()) emptyList() else repo.ingestAll(events)
        val report = AccountReport(
            email = email,
            emailsRead = read,
            added = outcomes.count { it is Pipeline.Outcome.Added },
            merged = outcomes.count { it is Pipeline.Outcome.Merged },
        )
        return record(repo, email, report, if (incremental) (toMs ?: now) else null)
    }

    private fun problem(r: HttpResult): AccountReport? = when {
        r.code in 200..299 -> null
        r.code == 401 -> AccountReport("", needsReconnect = true, error = "Google access expired. Reconnect this account.")
        r.code == 403 -> AccountReport("", error = Gmail.errorMessage(r.body) ?: "Gmail refused access (403)")
        r.code == 429 -> AccountReport("", error = "Gmail is busy; Arth will try again later")
        else -> AccountReport("", error = "Gmail error ${r.code}: ${Gmail.errorMessage(r.body) ?: "unknown"}")
    }

    private fun record(repo: Repository, email: String, r: AccountReport, syncedUpTo: Long?): AccountReport {
        repo.update { s ->
            s.copy(settings = s.settings.copy(emailAccounts = s.settings.emailAccounts.map { a ->
                if (a.email != email) a else a.copy(
                    lastSyncAt = syncedUpTo ?: a.lastSyncAt,
                    needsReconnect = r.needsReconnect,
                    lastError = r.error,
                    emailsRead = a.emailsRead + r.emailsRead,
                )
            }))
        }
        return r
    }

    /** Adds (or re-enables) an account after the person picked it and Google granted access. */
    fun addAccount(repo: Repository, email: String) {
        val e = email.trim().lowercase()
        repo.update { s ->
            val list = s.settings.emailAccounts
            val next = if (list.any { it.email == e }) list.map { if (it.email == e) it.copy(needsReconnect = false, lastError = null) else it }
            else list + EmailAccount(e, System.currentTimeMillis())
            s.copy(settings = s.settings.copy(emailAccounts = next))
        }
    }

    /** Forgets the account on this phone. Payments already read stay in the ledger. */
    fun removeAccount(repo: Repository, email: String) {
        repo.update { s -> s.copy(settings = s.settings.copy(emailAccounts = s.settings.emailAccounts.filter { it.email != email })) }
    }

    fun summary(reports: List<AccountReport>): String {
        if (reports.isEmpty()) return "No Gmail accounts connected."
        return reports.joinToString("\n") { r ->
            when {
                r.needsReconnect -> "${r.email}: reconnect needed"
                r.error != null -> "${r.email}: ${r.error}"
                else -> "${r.email}: ${r.emailsRead} bank emails read, ${r.added} new payments, ${r.merged} matched to SMS"
            }
        }
    }
}
