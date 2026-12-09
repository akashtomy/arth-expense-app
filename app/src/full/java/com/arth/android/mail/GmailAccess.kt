package com.arth.android.mail

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.arth.core.mail.Gmail
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Full build: Gmail access through Google Play services (read-only scope), and the only network code in the app.
 * Every request is checked against [Gmail.isAllowedUrl], so the app can reach nothing but the Gmail API.
 */
object GmailAccess {
    const val available = true

    private fun request(email: String?): AuthorizationRequest {
        val b = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(Gmail.SCOPE_READONLY)))
        if (email != null) b.setAccount(Account(email, "com.google"))
        return b.build()
    }

    /** Silent when access was granted before; otherwise returns the consent screen to show. */
    suspend fun token(context: Context, email: String?): TokenResult = try {
        val result = Identity.getAuthorizationClient(context).authorize(request(email)).await()
        fromResult(result)
    } catch (e: ApiException) {
        TokenResult.Failed("Google sign-in error ${e.statusCode}")
    } catch (e: Exception) {
        TokenResult.Failed(e.message ?: e.javaClass.simpleName)
    }

    /** After the consent screen returns. */
    fun tokenFromConsent(context: Context, data: Intent?): TokenResult = try {
        if (data == null) TokenResult.Failed("Cancelled")
        else fromResult(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))
    } catch (e: ApiException) {
        TokenResult.Failed(if (e.statusCode == 16) "Cancelled" else "Google sign-in error ${e.statusCode}")
    }

    private fun fromResult(r: AuthorizationResult): TokenResult {
        val token = r.accessToken
        if (r.hasResolution()) {
            val pi = r.pendingIntent ?: return TokenResult.Failed("Google returned no consent screen")
            return TokenResult.NeedsConsent(pi.intentSender)
        }
        if (token.isNullOrEmpty()) return TokenResult.Failed("Google returned no access token")
        if (Gmail.SCOPE_READONLY !in r.grantedScopes) return TokenResult.Failed("Gmail read access was not granted")
        return TokenResult.Token(token)
    }

    /** HTTPS GET to the Gmail API only. Anything else is refused before a connection is opened. */
    suspend fun get(url: String, token: String): HttpResult = withContext(Dispatchers.IO) {
        require(Gmail.isAllowedUrl(url)) { "Blocked request: Arth only talks to ${Gmail.HOST}" }
        val c = java.net.URI(url).toURL().openConnection() as HttpsURLConnection
        try {
            c.requestMethod = "GET"
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            HttpResult(if (code == HttpURLConnection.HTTP_MOVED_TEMP || code == HttpURLConnection.HTTP_MOVED_PERM) 599 else code, body)
        } finally {
            c.disconnect()
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}
