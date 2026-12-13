package com.arth.android.invest

import android.content.Context
import android.net.Uri
import com.arth.android.data.Repository
import com.arth.android.data.SecureStore
import com.arth.android.mail.GmailAccess
import com.arth.android.mail.TokenResult
import com.arth.core.LedgerState
import com.arth.core.engine.Time
import com.arth.core.invest.CasParser
import com.arth.core.io.Json
import com.arth.core.mail.Gmail
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Passwords for CAS PDFs, kept apart from the ledger in their own encrypted file (key in the Android Keystore).
 * CDSL and NSDL lock the statement with the PAN in capitals; CAMS and KFintech with a password the person chose.
 */
object CasSecrets {
    data class Secrets(val pan: String, val otherPassword: String) {
        val passwords: List<String> get() = listOf(pan.uppercase(), pan.lowercase(), otherPassword).filter { it.isNotBlank() }.distinct()
        val hasAny: Boolean get() = passwords.isNotEmpty()
    }

    private fun store(context: Context) = SecureStore(context, "cas-secrets.bin")

    @Suppress("UNCHECKED_CAST")
    fun load(context: Context): Secrets = try {
        val m = store(context).read()?.let { Json.decode(it) as? Map<String, Any?> } ?: emptyMap()
        Secrets((m["pan"] as? String) ?: "", (m["other"] as? String) ?: "")
    } catch (e: Exception) {
        Secrets("", "")
    }

    fun save(context: Context, s: Secrets) = store(context).write(Json.encode(mapOf("pan" to s.pan.trim().uppercase(), "other" to s.otherPassword)))

    fun forget(context: Context) = store(context).wipe()

    /** PAN format: 5 letters, 4 digits, 1 letter. */
    fun looksLikePan(p: String) = Regex("^[A-Za-z]{5}[0-9]{4}[A-Za-z]$").matches(p.trim())
}

/** Opens a CAS PDF with the saved passwords and reads its holdings. Everything happens on the phone. */
object CasImport {
    sealed class Outcome {
        data class Read(val holdings: Int, val asOf: Long?, val source: String) : Outcome()
        data object NoPassword : Outcome()
        data object WrongPassword : Outcome()
        data class NotUsable(val why: String) : Outcome()
    }

    private var ready = false
    private fun init(context: Context) {
        if (!ready) { PDFBoxResourceLoader.init(context.applicationContext); ready = true }
    }

    /** Text of the PDF, trying each password; null text means no password fitted. */
    fun extract(context: Context, bytes: ByteArray, passwords: List<String>): Pair<String?, Boolean> {
        init(context)
        var wrong = false
        for (pw in passwords + "") {
            try {
                PDDocument.load(bytes, pw).use { doc ->
                    val stripper = PDFTextStripper()
                    stripper.sortByPosition = true
                    return stripper.getText(doc) to false
                }
            } catch (e: InvalidPasswordException) {
                wrong = true
            }
        }
        return null to wrong
    }

    fun read(context: Context, repo: Repository, bytes: ByteArray, sourceLabel: String, fallbackAsOf: Long): Outcome {
        val secrets = CasSecrets.load(context)
        val (text, wrong) = try {
            extract(context, bytes, secrets.passwords)
        } catch (e: Exception) {
            return Outcome.NotUsable("Could not open the PDF: ${e.javaClass.simpleName}")
        }
        if (text == null) return if (!secrets.hasAny) Outcome.NoPassword else if (wrong) Outcome.WrongPassword else Outcome.NotUsable("Unreadable PDF")
        val parsed = CasParser.parse(text)
        if (parsed.holdings.isEmpty()) return Outcome.NotUsable("No holdings found in this statement")
        val label = "${parsed.issuer} CAS" + if (sourceLabel.isNotBlank()) " · $sourceLabel" else ""
        repo.update { CasParser.apply(it, parsed, label, System.currentTimeMillis(), fallbackAsOf) }
        return Outcome.Read(parsed.holdings.size, repo.state.value.portfolio?.asOf, label)
    }

    suspend fun fromFile(context: Context, repo: Repository, uri: Uri): Outcome = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext Outcome.NotUsable("Could not read the file")
        read(context, repo, bytes, "file", System.currentTimeMillis())
    }

    /**
     * Newest CAS emails from every connected Gmail account (up to [max] per account, skipping ones already read).
     * Returns a one-line summary for the screen or the daily notification.
     */
    suspend fun fromGmail(context: Context, repo: Repository, max: Int = 6): String = withContext(Dispatchers.IO) {
        if (!GmailAccess.available) return@withContext "Gmail is not available in this build"
        val accounts = repo.state.value.settings.emailAccounts
        if (accounts.isEmpty()) return@withContext "Connect Gmail first, or open a CAS PDF from your phone"
        if (!CasSecrets.load(context).hasAny) return@withContext "Add your PAN first: CAS statements are locked with it"
        var read = 0
        var problem: String? = null
        for (a in accounts) {
            val token = when (val t = GmailAccess.token(context, a.email)) {
                is TokenResult.Token -> t.value
                else -> { problem = "${a.email}: reconnect Gmail"; continue }
            }
            val list = GmailAccess.get(Gmail.listUrl(Gmail.casQuery(System.currentTimeMillis() - 400 * Time.DAY), null, max), token)
            if (list.code !in 200..299) { problem = "${a.email}: Gmail error ${list.code}"; continue }
            for (id in Gmail.parseList(list.body).ids) {
                if (id in repo.state.value.settings.casReadIds) continue
                val msg = GmailAccess.get(Gmail.messageUrl(id), token)
                if (msg.code !in 200..299) continue
                val received = Gmail.parseMessage(msg.body)?.receivedAt ?: System.currentTimeMillis()
                for (att in Gmail.pdfAttachments(msg.body)) {
                    val bytes = att.inlineData?.let { Gmail.decodeBytes(it) } ?: att.attachmentId?.let { attId ->
                        val r = GmailAccess.get(Gmail.attachmentUrl(id, attId), token)
                        if (r.code in 200..299) Gmail.attachmentBytes(r.body) else null
                    } ?: continue
                    when (val o = read(context, repo, bytes, "Gmail", received)) {
                        is Outcome.Read -> read++
                        is Outcome.WrongPassword -> problem = "A statement did not open with the saved PAN or password"
                        is Outcome.NoPassword -> problem = "Add your PAN first"
                        is Outcome.NotUsable -> problem = o.why
                    }
                }
                repo.update { s -> s.copy(settings = s.settings.copy(casReadIds = (s.settings.casReadIds + id).takeLast(60))) }
            }
        }
        val p: LedgerState = repo.state.value
        when {
            read > 0 -> "Read $read statement${if (read == 1) "" else "s"}. Holdings as on ${p.portfolio?.let { Time.day(it.asOf) } ?: "-"}."
            problem != null -> problem!!
            else -> "No new statements in Gmail"
        }
    }
}
