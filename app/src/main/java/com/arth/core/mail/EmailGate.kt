package com.arth.core.mail

/**
 * Which emails Arth reads: only alerts from banks and card issuers, recognised by the sender's domain.
 * Everything else in the inbox is never fetched (the Gmail search is limited to these domains) and,
 * if something slips through, is dropped here.
 */
object EmailGate {
    /** Sender domain (or a parent domain) to the institution name used for SMS. */
    private val domains: Map<String, String> = linkedMapOf(
        "hdfcbank.net" to "HDFC Bank", "hdfcbank.com" to "HDFC Bank", "hdfc.bank.in" to "HDFC Bank", "hdfcbank.bank.in" to "HDFC Bank",
        "icicibank.com" to "ICICI Bank", "icici.bank.in" to "ICICI Bank",
        "sbi.co.in" to "SBI", "sbi.bank.in" to "SBI", "sbicard.com" to "SBI Card",
        "axisbank.com" to "Axis Bank", "axis.bank.in" to "Axis Bank",
        "kotak.com" to "Kotak Bank", "kotak.bank.in" to "Kotak Bank",
        "yesbank.in" to "Yes Bank", "yes.bank.in" to "Yes Bank",
        "idfcfirstbank.com" to "IDFC First Bank", "idfcfirst.bank.in" to "IDFC First Bank",
        "indusind.com" to "IndusInd Bank", "indusind.bank.in" to "IndusInd Bank",
        "federalbank.co.in" to "Federal Bank", "federal.bank.in" to "Federal Bank",
        "aubank.in" to "AU Bank", "au.bank.in" to "AU Bank",
        "rblbank.com" to "RBL Bank", "rbl.bank.in" to "RBL Bank",
        "bankofbaroda.com" to "Bank of Baroda", "bankofbaroda.co.in" to "Bank of Baroda", "bankofbaroda.bank.in" to "Bank of Baroda",
        // Bank of Baroda's credit cards are issued by BOBCARD Ltd, which mails from its own domains.
        "bobcard.in" to "BOBCARD", "bobcard.co.in" to "BOBCARD", "bobfinancial.com" to "BOBCARD",
        "pnb.co.in" to "PNB", "pnb.bank.in" to "PNB",
        "canarabank.com" to "Canara Bank", "canarabank.bank.in" to "Canara Bank",
        "unionbankofindia.co.in" to "Union Bank", "unionbankofindia.bank.in" to "Union Bank",
        "sc.com" to "Standard Chartered",
        "americanexpress.com" to "American Express", "aexp.com" to "American Express",
        "getonecard.app" to "OneCard",
        "pluxee.in" to "Pluxee", "pluxeegroup.com" to "Pluxee", "zeta.tech" to "Pluxee",
    )

    /** Domains for the Gmail search, e.g. `from:(hdfcbank.net OR icicibank.com ...)`. */
    val searchDomains: List<String> get() = domains.keys.toList()

    private val address = Regex("<([^>]+)>")

    /** "HDFC Bank InstaAlerts <alerts@hdfcbank.net>" -> "alerts@hdfcbank.net". */
    fun addressOf(from: String): String =
        (address.find(from)?.groupValues?.get(1) ?: from).trim().trim('"').lowercase()

    fun domainOf(from: String): String = addressOf(from).substringAfterLast('@', "")

    /** The bank behind a sender, or null when it is not a known bank domain (look-alikes included). */
    fun institution(from: String): String? {
        val d = domainOf(from)
        if (d.isEmpty()) return null
        domains.entries.firstOrNull { d == it.key || d.endsWith("." + it.key) }?.let { return it.value }
        return null
    }

    private val footerMarkers = Regex(
        "(?i)(if you (?:have )?not (?:done|authori[sz]ed|initiated|made)|if this (?:was|is) not|not you\\?|warm regards|regards,|" +
            "yours sincerely|disclaimer|this is a (?:system|computer)[- ]generated|please do not reply|do not reply to this|" +
            "for any (?:queries|query|assistance)|for (?:more|further) details|to check your available balance|never share your|" +
            "to unsubscribe|click here|call us at|customer care|stay safe)"
    )
    private val greeting = Regex("(?i)^\\s*(dear\\s+[^,\\n]{0,40}[,\\n]|hello\\s+[^,\\n]{0,40}[,\\n]|hi\\s+[^,\\n]{0,40}[,\\n])")

    /**
     * The part of an alert email that describes the payment. Bank footers mention OTPs, due dates and
     * offers, which would otherwise make the gate drop a real payment or read the wrong amount.
     */
    fun coreText(body: String, subject: String = ""): String {
        var t = body.replace("\r", "").replace(Regex("[ \\t\\u00A0]+"), " ")
        t = t.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        t = greeting.replace(t, "").trim()
        footerMarkers.find(t)?.let { m -> if (m.range.first > 20) t = t.substring(0, m.range.first) }
        t = t.trim().take(500)
        // Some banks put the amount only in the subject ("Rs.500 debited from a/c **4521").
        if (subject.isNotBlank() && !Regex("(?i)(rs\\.?|inr|₹)\\s*[\\d,]").containsMatchIn(t)) t = (subject.trim() + ". " + t).take(560)
        return t.trim()
    }

    /** Failed DMARC/SPF on a message claiming to be from a bank: never trust it as a payment. */
    fun failsAuthentication(authResults: String?): Boolean {
        val a = authResults?.lowercase() ?: return false
        return Regex("\\bdmarc=fail\\b").containsMatchIn(a) || (Regex("\\bspf=fail\\b").containsMatchIn(a) && Regex("\\bdkim=fail\\b").containsMatchIn(a))
    }
}
