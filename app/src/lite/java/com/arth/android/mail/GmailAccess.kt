package com.arth.android.mail

import android.content.Context
import android.content.Intent

/** Lite build: no internet permission, so no Gmail. Same API as the Full build so shared code compiles. */
object GmailAccess {
    const val available = false
    private const val WHY = "Gmail needs the full Arth app"

    @Suppress("UNUSED_PARAMETER")
    suspend fun token(context: Context, email: String?): TokenResult = TokenResult.Unavailable(WHY)

    @Suppress("UNUSED_PARAMETER")
    fun tokenFromConsent(context: Context, data: Intent?): TokenResult = TokenResult.Unavailable(WHY)

    @Suppress("UNUSED_PARAMETER")
    suspend fun get(url: String, token: String): HttpResult = HttpResult(0, "")
}
