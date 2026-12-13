package com.arth.core.parse

import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.Money
import com.arth.core.ParsedTxn

/**
 * Reads bank and card alerts in the formats Indian banks use. Generic patterns cover most banks;
 * the confidence score sends anything unsure to the review queue instead of guessing.
 */
object SmsParser {
    private const val AMT = "([\\d,]+(?:\\.\\d{1,2})?)"
    private const val CUR = "(?:rs\\.?|inr|₹)"

    private val amountWithCurrency = Regex("(?i)$CUR\\s*$AMT")
    private val amountAfterVerb = Regex("(?i)(?:debited|credited|spent|paid|sent|withdrawn|deposited|transferred)\\s+(?:by|for|of|with|amount)?\\s*$CUR?\\s*$AMT")
    private val balance = Regex("(?i)(?:avl\\.?\\s*bal(?:ance)?|available\\s+balance|a/c\\s+bal(?:ance)?|bal(?:ance)?\\s*(?:is|:))\\s*(?::|is)?\\s*$CUR?\\s*$AMT")
    private val limitPhrase = Regex("(?i)(?:avl\\.?\\s*(?:lmt|limit)|available\\s+(?:credit\\s+)?limit)\\s*:?\\s*$CUR?\\s*$AMT")

    private val debitWords = Regex("(?i)\\b(debited|spent|paid|sent|withdrawn|purchase|dr\\b|deducted|transferred (?:to|from)|used for (?:a )?(?:transaction|purchase|payment)|thank you for using your)")
    private val creditWords = Regex("(?i)\\b(credited|received|deposited|refund(?:ed)?|reversed|cr\\b)")
    private val balanceOnlyLine = Regex("(?i)(?:avl\\.?\\s*bal(?:ance)?|available\\s+balance|a/c\\s+bal(?:ance)?|balance)\\s*(?:for|in|of)?.{0,40}?(?:is|:|of)?\\s*(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d{1,2})?)")

    /** "Avl Bal for A/c XX3310 is Rs 52,310.20": a balance with no payment. Returns (last 4, balance). */
    fun balanceOnly(text: String): Pair<String, Long>? {
        val t = text.replace('\n', ' ')
        if (debitWords.containsMatchIn(t) || creditWords.containsMatchIn(t)) return null
        val m = balanceOnlyLine.find(t) ?: return null
        val acc = account.find(t)?.groupValues?.get(1)?.takeLast(4) ?: return null
        val bal = Money.parseToPaise(m.groupValues[1]) ?: return null
        return acc to bal
    }

    private val account = Regex("(?i)\\b(?:a/?c|acct|account|card|ac)\\b(?:\\s*no\\.?)?(?:\\s*ending(?:\\s*with)?)?[\\s:]*[x*#.]*\\s*(\\d{3,6})\\b")
    private val cardHint = Regex("(?i)\\b(credit card|debit card|card)\\b")
    /** "BOBCARD **3097", "A/c no. XX7698": masked digits with no keyword right before them. */
    private val maskedDigits = Regex("(?:\\*{2,}|\\b[xX]{2,})(\\d{3,6})\\b")
    private val mealCardHint = Regex("(?i)\\b(pluxee|sodexo|meal (?:card|wallet)|food card)\\b")
    private val creditCardHint = Regex("(?i)(credit card|\\bbobcard\\b|\\bsbi card\\b|\\bonecard\\b|\\bamex\\b|american express)")
    /** "by NEFT/HDFCH01441853956/RAMESH": transfer narration with a reference and the sender's name. */
    private val transferPath = Regex("(?i)\\b(?:NEFT|IMPS|RTGS)/([A-Z0-9]{8,22})/([A-Za-z][A-Za-z .&'-]{1,40})")
    private val vpa = Regex("([a-zA-Z0-9][a-zA-Z0-9.\\-_]{1,255}@[a-zA-Z][a-zA-Z0-9]{1,63})")
    private val upiPath = Regex("(?i)UPI/(?:P2[AM]|CR|DR)?/?(\\d{10,16})/([^/\\n]+)")
    private val reference = Regex("(?i)(?:upi\\s*ref(?:erence)?(?:\\s*no)?|ref(?:erence)?\\s*(?:no|number|id)?|refno|rrn|utr(?:\\s*no)?|txn\\s*id|upi)[\\s:.#-]*(?:is[\\s:]*)?(\\d{10,16})")

    private val payeePatterns: List<Regex> = listOf(
        Regex("(?i)\\bat\\s+([A-Za-z0-9&'.@ _*-]{2,40}?)(?=\\s+(?:on|via|using|for|towards|txn|ref|avl|\\d)|[.;,]|$)"),
        Regex("(?i)\\bto\\s+(?:vpa\\s+)?([A-Za-z0-9&'.@ _-]{2,50}?)(?=\\s+(?:on|via|ref|upi|using|from|for|not|if|avl|\\d{2}[-/])|[.;,(]|$)"),
        Regex("(?i)\\btrf\\s+to\\s+([A-Za-z0-9&'. _-]{2,40}?)(?=\\s+(?:ref|refno|on|if)|[.;,]|$)"),
        Regex("(?i);\\s*([A-Za-z0-9&'. _-]{2,40}?)\\s+credited"),
        Regex("(?i)\\bfrom\\s+(?:vpa\\s+)?([A-Za-z0-9&'.@ _-]{2,50}?)(?=\\s+(?:on|via|ref|upi|into|to|for|\\(|avl|\\d{2}[-/])|[.;,]|$)"),
        Regex("(?i)\\bby\\s+(?:neft|imps|rtgs|upi)?[\\s-]*([A-Za-z][A-Za-z0-9&'. _-]{2,40}?)(?=\\s+(?:on|ref|avl|\\()|[.;,]|$)"),
        Regex("(?i)\\binfo:\\s*([A-Za-z0-9&'@ /_-]{3,60}?)(?=\\.|$)"),
        // Autopay / mandate debits: "towards ACH D- ICCL-ZERODHA COIN SIP".
        Regex("(?i)\\btowards\\s+([A-Za-z0-9&'@ /_-]{3,60}?)(?=\\s+(?:on|ref|avl|via)\\b|[.;,]|$)"),
    )

    /** An organisation name anywhere in the text: "ARCONE.AI PRIVATE LIMITED", "Acme Technologies Pvt Ltd". */
    private val orgName = Regex(
        "(?i)\\b([A-Z][A-Za-z0-9&.']*(?:[ ][A-Za-z0-9&.']+){0,5}?[ ](?:private limited|pvt\\.? ?ltd|limited|ltd|llp|inc|corporation|corp))\\b"
    )
    /** Where the balance or the bank's small print starts; payee names come before it. */
    private val tailStart = Regex("(?i)(\\bavl\\.? ?bal|\\bavailable bal|\\bbal(?:ance)?\\s*[:-]|\\bcheque deposits|\\bsubject to|\\bnot you\\b|\\bif not (?:done|you)|\\bcall \\d)")

    private val selfWords = Regex("(?i)^(your|ur|a/?c|account|hdfc bank|icici bank|sbi|axis bank|kotak|bank|card|self|the)\\b")
    private val foreignWords = Regex("(?i)\\b(usd|eur|gbp|aed|sgd|international|intl|foreign currency|forex)\\b")

    fun parse(text: String, institution: String?): ParsedTxn? {
        val t = text.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        val amount = findAmount(t) ?: return null
        val direction = findDirection(t) ?: return null

        val upi = upiPath.find(t)
        val vpaMatch = vpa.findAll(t).map { it.groupValues[1] }.firstOrNull { !it.contains("..") && looksLikeVpa(it) }
        val xfer = transferPath.find(t)
        val ref = upi?.groupValues?.get(1) ?: reference.find(t)?.groupValues?.get(1) ?: xfer?.groupValues?.get(1)
        val last4 = (account.find(t) ?: maskedDigits.find(t))?.groupValues?.get(1)?.takeLast(4)
        val bal = balance.find(t)?.let { m -> if (limitPhrase.find(t)?.range?.first == m.range.first) null else Money.parseToPaise(m.groupValues[1]) }

        val meal = mealCardHint.containsMatchIn(t) || institution == "Pluxee"
        val channel = when {
            meal && t.contains("wallet", ignoreCase = true) -> Channel.WALLET
            upi != null || vpaMatch != null || t.contains("upi", ignoreCase = true) -> Channel.UPI
            ref?.length == 12 && !cardHint.containsMatchIn(t) && Regex("(?i)\\b(sent|trf|transferred)\\b").containsMatchIn(t) -> Channel.UPI
            t.contains("atm", ignoreCase = true) || t.contains("withdrawn", ignoreCase = true) -> Channel.ATM
            cardHint.containsMatchIn(t) -> Channel.CARD
            t.contains("imps", ignoreCase = true) -> Channel.IMPS
            t.contains("neft", ignoreCase = true) -> Channel.NEFT
            t.contains("rtgs", ignoreCase = true) -> Channel.RTGS
            t.contains("net banking", ignoreCase = true) || t.contains("netbanking", ignoreCase = true) -> Channel.NETBANKING
            else -> Channel.OTHER
        }

        var payee = cleanPayee(upi?.groupValues?.get(2)) ?: cleanPayee(xfer?.groupValues?.get(2)) ?: findPayee(t, direction) ?: vpaMatch
        // "To rent.sharma@oksbi" can be cut at the first dot; the full UPI ID is the better name.
        if (vpaMatch != null && payee != null && vpaMatch.lowercase().startsWith(payee.lowercase())) payee = vpaMatch.lowercase()
        val inst = institution ?: if (meal) "Pluxee" else guessInstitution(t)

        var confidence = 0.45
        if (last4 != null) confidence += 0.15
        if (payee != null) confidence += 0.15
        if (ref != null) confidence += 0.1
        if (inst != null) confidence += 0.1
        if (bal != null) confidence += 0.05
        if (channel == Channel.ATM && payee == null) confidence += 0.15

        return ParsedTxn(
            amountPaise = amount,
            direction = direction,
            channel = channel,
            accountLast4 = last4,
            institution = inst,
            payee = if (channel == Channel.ATM && payee == null) "ATM withdrawal" else payee,
            vpa = vpaMatch?.lowercase(),
            reference = ref,
            balancePaise = bal,
            confidence = confidence.coerceAtMost(1.0),
            foreign = foreignWords.containsMatchIn(t),
            cardAccount = !meal && (creditCardHint.containsMatchIn(t) || inst == "BOBCARD" || inst == "SBI Card"),
            mealCard = meal,
        )
    }

    private fun findAmount(t: String): Long? {
        // Prefer the amount right after a debit/credit verb, then the first currency amount that is not a balance or limit.
        amountAfterVerb.find(t)?.let { m -> Money.parseToPaise(m.groupValues[1])?.let { if (it > 0) return it } }
        val excluded = (balance.findAll(t) + limitPhrase.findAll(t)).map { it.range }.toList()
        for (m in amountWithCurrency.findAll(t)) {
            if (excluded.any { r -> m.range.first in r }) continue
            val v = Money.parseToPaise(m.groupValues[1]) ?: continue
            if (v > 0) return v
        }
        return null
    }

    private fun findDirection(t: String): Direction? {
        val d = debitWords.find(t)
        val c = creditWords.find(t)
        return when {
            d == null && c == null -> null
            d == null -> Direction.CREDIT
            c == null -> Direction.DEBIT
            // "debited ... ; RAMESH credited" is a debit: the first verb is about the user's account.
            else -> if (d.range.first < c.range.first) Direction.DEBIT else Direction.CREDIT
        }
    }

    private fun findPayee(full: String, direction: Direction): String? {
        // Ignore the balance and small print ("... subject to clearing") when looking for the other party.
        val cut = tailStart.find(full)?.range?.first?.takeIf { it > 20 }
        val t = if (cut != null) full.substring(0, cut) else full
        // Money in from a company: its name is the best payee, wherever the bank put it in the narration.
        if (direction == Direction.CREDIT) orgName.find(t)?.let { m ->
            // The match can start early ("by NEFT from Acme ..."): drop leading filler words and codes.
            val filler = setOf("by", "from", "for", "to", "neft", "imps", "rtgs", "upi", "ach", "nach", "credited", "deposited", "transfer", "trf", "salary", "the", "a/c", "ac", "-", "/")
            val name = m.groupValues[1].trim().split(' ').dropWhile { w -> w.lowercase().trim('-', '/', ':') in filler || w.any { it.isDigit() } || w.trim('-', '/').isEmpty() }
                .joinToString(" ").trim().trimStart('-', ' ')
            if (!selfWords.containsMatchIn(name) && !Regex("(?i)\\b(bank|hdfc|icici|sbi|axis|kotak)\\b").containsMatchIn(name)) cleanPayee(name)?.let { return it }
        }
        val order = if (direction == Direction.CREDIT) listOf(4, 5, 1, 0, 2, 3, 6) else listOf(0, 1, 7, 2, 3, 4, 5, 6)
        for (i in order) {
            val m = payeePatterns[i].find(t) ?: continue
            val p = cleanPayee(m.groupValues[1]) ?: continue
            return p
        }
        return null
    }

    fun cleanPayee(raw: String?): String? {
        if (raw == null) return null
        var p = raw.trim().trim('.', '-', '*', ',', ';', ':').trim()
        // Card-on-UPI merchants arrive as "upi-t shop" or "UPI/Sharma Tea".
        p = p.replace(Regex("(?i)^upi[-/ ]+"), "").trim()
        // Mandate prefixes: "ACH D- ICCL-ZERODHA", "NACH DR ...".
        p = p.replace(Regex("(?i)^(?:n?ach)(?:\\s*(?:d|dr|debit))?\\s*[-/:]?\\s*"), "").trim()
        p = p.replace(Regex("(?i)\\s+(on|via|ref|not you.*)$"), "").trim()
        if (p.length < 2) return null
        if (p.all { it.isDigit() || it == ' ' }) return null
        if (Regex("(?i)^(rs\\.?|inr|₹)\\s*[\\d,]").containsMatchIn(p)) return null
        if (selfWords.containsMatchIn(p) && !p.contains("@")) return null
        if (p.contains("@")) return p.lowercase()
        return titleCase(p)
    }

    private fun titleCase(s: String): String =
        s.lowercase().split(' ').filter { it.isNotBlank() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    private fun looksLikeVpa(s: String): Boolean {
        val handle = s.substringAfter('@').lowercase()
        // Exclude e-mail domains: VPA handles have no dot.
        return !handle.contains('.')
    }

    private val bankNames = listOf(
        "hdfc" to "HDFC Bank", "icici" to "ICICI Bank", "state bank" to "SBI", "sbi" to "SBI", "axis" to "Axis Bank",
        "kotak" to "Kotak Bank", "yes bank" to "Yes Bank", "idfc" to "IDFC First Bank", "indusind" to "IndusInd Bank",
        "canara" to "Canara Bank", "baroda" to "Bank of Baroda", "punjab national" to "PNB", "pnb" to "PNB",
        "union bank" to "Union Bank", "federal" to "Federal Bank",
    )

    /** The first bank named in the text is the user's bank; later ones are usually the payee's UPI handle. */
    private fun guessInstitution(t: String): String? {
        val l = t.lowercase()
        return bankNames.mapNotNull { (k, v) -> l.indexOf(k).takeIf { it >= 0 }?.let { it to v } }.minByOrNull { it.first }?.second
    }
}
