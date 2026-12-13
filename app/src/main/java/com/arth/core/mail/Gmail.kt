package com.arth.core.mail

import com.arth.core.RawEvent
import com.arth.core.Source
import com.arth.core.io.Json
import java.util.Base64

/** One Gmail message, already decoded. */
data class MailMessage(
    val id: String,
    val receivedAt: Long,
    val from: String,
    val subject: String,
    val body: String,
    val authResults: String?,
    val labels: List<String> = emptyList(),
)

/**
 * The parts of the Gmail REST API that Arth uses, as pure functions over JSON text.
 * The Android layer only moves bytes; all decoding and filtering happens here so it can be tested.
 */
object Gmail {
    const val HOST = "gmail.googleapis.com"
    const val SCOPE_READONLY = "https://www.googleapis.com/auth/gmail.readonly"
    private const val BASE = "https://$HOST/gmail/v1/users/me"

    /** The search that runs in Gmail: bank senders only, within the time range, no spam or promotions. */
    fun query(afterMs: Long, beforeMs: Long?): String {
        val from = EmailGate.searchDomains.joinToString(" OR ")
        val sb = StringBuilder("from:($from) after:${afterMs / 1000}")
        if (beforeMs != null) sb.append(" before:${beforeMs / 1000}")
        sb.append(" -category:promotions -in:chats")
        return sb.toString()
    }

    fun profileUrl(): String = "$BASE/profile"

    /** Senders of consolidated account statements (CAS): the depositories and the mutual fund registrars. */
    val casSenders = listOf("cdslstatement.com", "cdslindia.com", "nsdl.co.in", "nsdl.com", "camsonline.com", "kfintech.com", "karvy.com")

    /** CAS emails with a PDF attached, newest first in Gmail's results. */
    fun casQuery(afterMs: Long): String =
        "from:(${casSenders.joinToString(" OR ")}) has:attachment filename:pdf after:${afterMs / 1000} " +
            "(subject:(\"consolidated account statement\") OR subject:CAS)"

    data class Attachment(val filename: String, val mimeType: String, val attachmentId: String?, val inlineData: String?)

    /** PDF attachments of a message (format=full JSON). */
    @Suppress("UNCHECKED_CAST")
    fun pdfAttachments(json: String): List<Attachment> {
        val root = Json.decode(json) as? Map<String, Any?> ?: return emptyList()
        val out = ArrayList<Attachment>()
        fun walk(part: Map<String, Any?>, depth: Int) {
            if (depth > 8) return
            val name = part["filename"] as? String ?: ""
            val mime = (part["mimeType"] as? String ?: "").lowercase()
            val body = part["body"] as? Map<String, Any?>
            if (name.isNotEmpty() && (name.lowercase().endsWith(".pdf") || mime == "application/pdf")) {
                out += Attachment(name, mime, body?.get("attachmentId") as? String, body?.get("data") as? String)
            }
            for (c in (part["parts"] as? List<Any?>) ?: emptyList()) (c as? Map<String, Any?>)?.let { walk(it, depth + 1) }
        }
        (root["payload"] as? Map<String, Any?>)?.let { walk(it, 0) }
        return out
    }

    fun attachmentUrl(messageId: String, attachmentId: String): String =
        "$BASE/messages/${encode(messageId)}/attachments/${encode(attachmentId)}"

    /** Bytes of an attachment from the attachments endpoint ({"size":..,"data":"base64url"}). */
    @Suppress("UNCHECKED_CAST")
    fun attachmentBytes(json: String): ByteArray? {
        val data = (Json.decode(json) as? Map<String, Any?>)?.get("data") as? String ?: return null
        return decodeBytes(data)
    }

    fun decodeBytes(data: String): ByteArray? = try {
        Base64.getUrlDecoder().decode(data.trim().replace("=", ""))
    } catch (e: IllegalArgumentException) {
        null
    }

    /** The only requests the app may make: HTTPS GETs to the Gmail API. Checked before every call. */
    fun isAllowedUrl(url: String): Boolean = try {
        val u = java.net.URI(url)
        u.scheme == "https" && u.host == HOST && u.port == -1 && u.userInfo == null && (u.rawPath ?: "").startsWith("/gmail/v1/users/me/")
    } catch (e: Exception) {
        false
    }

    fun listUrl(query: String, pageToken: String?, pageSize: Int = 100): String {
        val sb = StringBuilder("$BASE/messages?maxResults=$pageSize&q=").append(encode(query))
        if (pageToken != null) sb.append("&pageToken=").append(encode(pageToken))
        return sb.toString()
    }

    fun messageUrl(id: String): String = "$BASE/messages/${encode(id)}?format=full"

    data class Page(val ids: List<String>, val nextPageToken: String?)

    @Suppress("UNCHECKED_CAST")
    fun parseList(json: String): Page {
        val root = Json.decode(json) as? Map<String, Any?> ?: return Page(emptyList(), null)
        val ids = ((root["messages"] as? List<Any?>) ?: emptyList()).mapNotNull { (it as? Map<String, Any?>)?.get("id") as? String }
        return Page(ids, root["nextPageToken"] as? String)
    }

    @Suppress("UNCHECKED_CAST")
    fun parseProfileEmail(json: String): String? =
        ((Json.decode(json) as? Map<String, Any?>)?.get("emailAddress") as? String)?.lowercase()

    /** Google's error message in an error response, for showing to the person. */
    @Suppress("UNCHECKED_CAST")
    fun errorMessage(json: String): String? = try {
        (((Json.decode(json) as? Map<String, Any?>)?.get("error") as? Map<String, Any?>)?.get("message") as? String)
    } catch (e: Exception) {
        null
    }

    @Suppress("UNCHECKED_CAST")
    fun parseMessage(json: String): MailMessage? {
        val root = Json.decode(json) as? Map<String, Any?> ?: return null
        val id = root["id"] as? String ?: return null
        val payload = root["payload"] as? Map<String, Any?> ?: return null
        val headers = headerMap(payload)
        val received = (root["internalDate"] as? String)?.toLongOrNull() ?: (root["internalDate"] as? Number)?.toLong() ?: return null
        val plain = StringBuilder()
        val html = StringBuilder()
        collect(payload, plain, html, 0)
        val body = when {
            plain.isNotBlank() -> plain.toString()
            html.isNotBlank() -> HtmlText.toText(html.toString())
            else -> (root["snippet"] as? String)?.let { HtmlText.decodeEntities(it) } ?: ""
        }
        return MailMessage(
            id = id,
            receivedAt = received,
            from = headers["from"] ?: "",
            subject = headers["subject"]?.let { HtmlText.decodeEntities(it) } ?: "",
            body = body,
            authResults = headers["authentication-results"],
            labels = ((root["labelIds"] as? List<Any?>) ?: emptyList()).mapNotNull { it as? String },
        )
    }

    /** A bank alert email as an event for the pipeline, or null when it is not one Arth should read. */
    fun toRawEvent(m: MailMessage): RawEvent? {
        if ("SPAM" in m.labels || "TRASH" in m.labels) return null
        EmailGate.institution(m.from) ?: return null
        if (EmailGate.failsAuthentication(m.authResults)) return null
        val text = EmailGate.coreText(m.body, m.subject)
        if (text.isBlank()) return null
        return RawEvent(Source.EMAIL, EmailGate.addressOf(m.from), text, m.receivedAt)
    }

    @Suppress("UNCHECKED_CAST")
    private fun headerMap(payload: Map<String, Any?>): Map<String, String> {
        val out = HashMap<String, String>()
        for (h in (payload["headers"] as? List<Any?>) ?: emptyList()) {
            val m = h as? Map<String, Any?> ?: continue
            val name = (m["name"] as? String)?.lowercase() ?: continue
            val value = m["value"] as? String ?: continue
            // Keep the first Authentication-Results: it is the one Google added.
            if (name !in out) out[name] = value
        }
        return out
    }

    @Suppress("UNCHECKED_CAST")
    private fun collect(part: Map<String, Any?>, plain: StringBuilder, html: StringBuilder, depth: Int) {
        if (depth > 8) return
        val mime = (part["mimeType"] as? String)?.lowercase() ?: ""
        val filename = part["filename"] as? String
        val data = ((part["body"] as? Map<String, Any?>)?.get("data") as? String)
        if (filename.isNullOrEmpty() && data != null) {
            val text = decodeBody(data)
            when {
                mime == "text/plain" -> plain.append(text).append('\n')
                mime == "text/html" -> html.append(text).append('\n')
            }
        }
        for (child in (part["parts"] as? List<Any?>) ?: emptyList()) {
            (child as? Map<String, Any?>)?.let { collect(it, plain, html, depth + 1) }
        }
    }

    fun decodeBody(data: String): String = try {
        String(Base64.getUrlDecoder().decode(data.trim().replace("=", "")), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        ""
    }

    private fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
