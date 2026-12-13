package com.arth.core.parse

import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.Money
import com.arth.core.ParsedTxn

/**
 * Reads payment alerts posted by UPI and bank apps, and bank SMS shown by the phone's messaging app.
 * Only packages on the allow-list are looked at; everything else is ignored before it is read.
 */
object NotificationParser {
    enum class Kind { UPI_APP, BANK_APP, SMS_APP }

    val allowList: Map<String, Pair<String, Kind>> = mapOf(
        "com.google.android.apps.nbu.paisa.user" to ("Google Pay" to Kind.UPI_APP),
        "com.phonepe.app" to ("PhonePe" to Kind.UPI_APP),
        "net.one97.paytm" to ("Paytm" to Kind.UPI_APP),
        "in.org.npci.upiapp" to ("BHIM" to Kind.UPI_APP),
        "com.dreamplug.androidapp" to ("CRED" to Kind.UPI_APP),
        "in.amazon.mShop.android.shopping" to ("Amazon Pay" to Kind.UPI_APP),
        "com.snapwork.hdfc" to ("HDFC Bank" to Kind.BANK_APP),
        "com.csam.icici.bank.imobile" to ("ICICI Bank" to Kind.BANK_APP),
        "com.sbi.lotusintouch" to ("SBI" to Kind.BANK_APP),
        "com.axis.mobile" to ("Axis Bank" to Kind.BANK_APP),
        "com.msf.kbank.mobile" to ("Kotak Bank" to Kind.BANK_APP),
        "in.zeta.android" to ("Pluxee" to Kind.BANK_APP),
        "com.google.android.apps.messaging" to ("Messages" to Kind.SMS_APP),
        "com.samsung.android.messaging" to ("Samsung Messages" to Kind.SMS_APP),
        "com.android.mms" to ("Messages" to Kind.SMS_APP),
        "com.oneplus.mms" to ("Messages" to Kind.SMS_APP),
        "com.miui.smsextra" to ("Messages" to Kind.SMS_APP),
    )

    fun isAllowed(packageName: String) = allowList.containsKey(packageName)
    fun kind(packageName: String) = allowList[packageName]?.second
    fun appName(packageName: String) = allowList[packageName]?.first ?: packageName

    private const val AMT = "(?:₹|rs\\.?|inr)\\s*([\\d,]+(?:\\.\\d{1,2})?)"
    private const val NAME = "([A-Za-z0-9&'.@ _-]{2,50}?)"
    private const val END = "(?=\\s*(?:$|[.!,|]|\\s+(?:on|via|using|from your|successfully|is|has)\\b))"

    private data class P(val regex: Regex, val direction: Direction, val amountGroup: Int, val nameGroup: Int)

    private val patterns = listOf(
        P(Regex("(?i)(?:you\\s+)?(?:paid|sent|transferred)\\s+$AMT\\s+to\\s+$NAME$END"), Direction.DEBIT, 1, 2),
        P(Regex("(?i)$AMT\\s+(?:paid|sent|transferred)\\s+to\\s+$NAME$END"), Direction.DEBIT, 1, 2),
        P(Regex("(?i)payment\\s+of\\s+$AMT\\s+to\\s+$NAME$END"), Direction.DEBIT, 1, 2),
        P(Regex("(?i)$NAME\\s+(?:sent|paid)\\s+you\\s+$AMT"), Direction.CREDIT, 2, 1),
        P(Regex("(?i)(?:you\\s+)?received\\s+$AMT\\s+from\\s+$NAME$END"), Direction.CREDIT, 1, 2),
        P(Regex("(?i)$AMT\\s+received\\s+from\\s+$NAME$END"), Direction.CREDIT, 1, 2),
    )

    private val promo = Regex("(?i)(cashback|reward|offer|win |scratch card|coupon|voucher|claim|get up to)")
    private val vpa = Regex("([a-zA-Z0-9][a-zA-Z0-9.\\-_]{1,255}@[a-zA-Z][a-zA-Z0-9]{1,63})")

    /** For UPI and bank apps. SMS-app notifications are routed to [SmsParser] by the pipeline. */
    fun parse(title: String, text: String, packageName: String): ParsedTxn? {
        val combined = listOf(title, text).filter { it.isNotBlank() }.joinToString(". ")
            .replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (combined.isEmpty()) return null
        val app = allowList[packageName]
        if (app?.second == Kind.BANK_APP) {
            return SmsParser.parse(combined, app.first)?.let { it.copy(confidence = (it.confidence - 0.05).coerceAtLeast(0.4)) }
        }
        if (promo.containsMatchIn(combined) && !combined.contains("paid to", true) && !combined.contains("received from", true)) return null
        for (p in patterns) {
            val m = p.regex.find(combined) ?: continue
            val amount = Money.parseToPaise(m.groupValues[p.amountGroup]) ?: continue
            if (amount <= 0) continue
            val name = SmsParser.cleanPayee(m.groupValues[p.nameGroup]) ?: continue
            val v = vpa.find(combined)?.groupValues?.get(1)?.takeIf { !it.substringAfter('@').contains('.') }
            return ParsedTxn(
                amountPaise = amount,
                direction = p.direction,
                channel = Channel.UPI,
                accountLast4 = null,
                institution = null,
                payee = name,
                vpa = v?.lowercase(),
                reference = null,
                balancePaise = null,
                confidence = 0.65,
            )
        }
        return null
    }
}
