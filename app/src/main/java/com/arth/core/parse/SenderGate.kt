package com.arth.core.parse

/**
 * Decides which messages Arth keeps. Runs before any parsing; anything rejected here is dropped
 * in memory and never stored.
 */
object SenderGate {
    /** DLT header as shown on Indian phones: "VM-HDFCBK-S", "AD-ICICIT", "JD-SBIUPI-T", or bare "HDFCBK". */
    private val dltHeader = Regex("^(?:[A-Z]{2}-)?([A-Z0-9]{6})(?:-([PSTG]))?$")
    private val phoneNumber = Regex("^\\+?\\d[\\d\\s-]{8,14}$")

    /** Six-character header codes used by banks and card issuers (not exhaustive; packs extend it). */
    private val bankHeaders: Map<String, String> = mapOf(
        "HDFCBK" to "HDFC Bank", "HDFCBN" to "HDFC Bank", "HDFCCC" to "HDFC Bank",
        "ICICIB" to "ICICI Bank", "ICICIT" to "ICICI Bank", "ICICIO" to "ICICI Bank",
        "SBIINB" to "SBI", "SBIUPI" to "SBI", "SBIPSG" to "SBI", "CBSSBI" to "SBI", "ATMSBI" to "SBI", "SBICRD" to "SBI Card", "SBMSMS" to "SBI",
        "AXISBK" to "Axis Bank", "AXISMR" to "Axis Bank", "AXISCC" to "Axis Bank",
        "KOTAKB" to "Kotak Bank", "KOTAK" to "Kotak Bank",
        "YESBNK" to "Yes Bank", "YESBKS" to "Yes Bank",
        "IDFCFB" to "IDFC First Bank", "INDUSB" to "IndusInd Bank", "INDUSL" to "IndusInd Bank",
        "PNBSMS" to "PNB", "BOBTXN" to "Bank of Baroda", "BOBSMS" to "Bank of Baroda",
        "CANBNK" to "Canara Bank", "UNIONB" to "Union Bank", "IOBCHN" to "Indian Overseas Bank",
        "AUBANK" to "AU Bank", "FEDBNK" to "Federal Bank", "RBLBNK" to "RBL Bank", "SCBANK" to "Standard Chartered",
        "PAYTMB" to "Paytm Payments Bank", "AIRBNK" to "Airtel Payments Bank", "JIOPBS" to "Jio Payments Bank",
        "ONECRD" to "OneCard", "AMEXIN" to "American Express",
        "BOBCRD" to "BOBCARD", "BOBFIN" to "BOBCARD",
        // Employer meal cards (Pluxee, formerly Sodexo; app by Zeta).
        "PLUXEE" to "Pluxee", "PLUXIN" to "Pluxee", "SODEXO" to "Pluxee", "SODXOI" to "Pluxee", "ZETAPP" to "Pluxee",
    )

    private val otpWords = Regex("(?i)\\b(otp|one[- ]time password|verification code|login code|do not share)\\b")
    private val promoWords = Regex("(?i)(pre-?approved|apply now|offer|get up to|win |cashback offer|loan of up to|limit enhanced|congratulations|click to claim|t&c apply)")
    private val txnWords = Regex("(?i)(debited|credited|spent|paid|sent|received|withdrawn|purchase|transaction|txn|deposited|transferred|refund)")
    private val amountWords = Regex("(?i)(rs\\.?|inr|₹)\\s*[\\d,]+|(debited|credited|spent|paid|sent)\\s+(?:by|for|of|with)?\\s*[\\d,]+")
    private val strongTxnWords = Regex("(?i)\\b(debited|credited|spent|withdrawn|deposited)\\b")
    private val failedWords = Regex("(?i)(failed|declined|unsuccessful|could not be processed|not processed)")
    private val futureWords = Regex("(?i)(will be debited|is due|due on|due date|payment reminder|mandate|autopay set|scheduled|e-?statement|minimum amount due|total amount due)")

    data class SenderInfo(val header: String?, val suffix: Char?, val institution: String?, val isPhoneNumber: Boolean) {
        val isKnownBank: Boolean get() = institution != null
        val isPromotional: Boolean get() = suffix == 'P'
    }

    fun inspect(sender: String): SenderInfo {
        val s = sender.trim().uppercase()
        if (phoneNumber.matches(s)) return SenderInfo(null, null, null, true)
        val m = dltHeader.find(s)
        if (m != null) {
            val code = m.groupValues[1]
            val suffix = m.groupValues[2].firstOrNull()
            return SenderInfo(code, suffix, bankHeaders[code] ?: guessInstitution(code), false)
        }
        return SenderInfo(null, null, null, false)
    }

    private fun guessInstitution(code: String): String? = when {
        code.contains("PLUX") || code.contains("SODEX") -> "Pluxee"
        code.endsWith("BK") || code.endsWith("BNK") || code.contains("BANK") -> code
        else -> null
    }

    fun isOtp(text: String) = otpWords.containsMatchIn(text)
    fun isFailed(text: String) = failedWords.containsMatchIn(text)
    fun isFutureOrStatement(text: String) = futureWords.containsMatchIn(text)
    fun looksTransactional(text: String) = txnWords.containsMatchIn(text) && amountWords.containsMatchIn(text)
    fun looksPromotional(text: String) = promoWords.containsMatchIn(text)

    enum class Verdict { TRANSACTION, CHECK_FOR_SCAM, DROP }

    /**
     * TRANSACTION: try to read a payment from it.
     * CHECK_FOR_SCAM: not a payment, but the scam guard should look at it.
     * DROP: OTPs, failed or future payments, promotions.
     */
    fun verdict(sender: String, text: String): Verdict {
        val info = inspect(sender)
        return textVerdict(text, promotional = info.isPromotional, fromPhoneNumber = info.isPhoneNumber)
    }

    /** The same rules on the message text alone, for senders that are not SMS headers (bank emails). */
    fun textVerdict(text: String, promotional: Boolean = false, fromPhoneNumber: Boolean = false): Verdict {
        if (isOtp(text) && !strongTxnWords.containsMatchIn(text)) return Verdict.DROP
        if (promotional) return Verdict.CHECK_FOR_SCAM
        if (isFailed(text) || isFutureOrStatement(text)) return Verdict.DROP
        if (looksTransactional(text)) {
            // A "credit" from a mobile number is a classic fake; let the scam guard see it, never the ledger.
            return if (fromPhoneNumber) Verdict.CHECK_FOR_SCAM else Verdict.TRANSACTION
        }
        return Verdict.CHECK_FOR_SCAM
    }
}
