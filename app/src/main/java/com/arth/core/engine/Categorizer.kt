package com.arth.core.engine

import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.MerchantDictionary
import com.arth.core.Money
import com.arth.core.TaxTag

object Categorizer {
    val GENERIC_PAYEES = setOf("payment", "money received", "atm withdrawal", "cash")
    data class Result(val categoryId: String, val sure: Boolean, val why: String, val taxTag: TaxTag = TaxTag.NONE)

    private val salaryWords = Regex("(?i)(salary|\\bsal\\b|payroll|wages)")
    private val companyWords = Regex("(?i)(pvt|ltd|limited|llp|technologies|solutions|services|consulting|infotech|systems)")
    private val refundWords = Regex("(?i)(refund|reversal|reversed|cashback)")
    private val cardBill = Regex("(?i)(credit card (bill|payment)|cc (bill|payment)|card (bill|payment)|bbps.*card|cred club|cred\\.club|@cred|creditcard|towards (your )?card)")
    private val cardPaymentReceived = Regex("(?i)(payment .{0,40}received .{0,40}(credit )?card|received towards your .{0,30}card|credited to your .{0,20}card|thank you for (the )?payment .{0,60}card|payment received on your card)")
    private val healthInsurance = Regex("(?i)(health|star health|niva bupa|care health|hdfc ergo|mediclaim)")

    /**
     * User rules first, then what this payee was filed as before, then the merchant dictionary,
     * then channel hints. Anything still unsure goes to review.
     */
    fun categorize(
        state: LedgerState,
        direction: Direction,
        channel: Channel,
        payee: String,
        vpa: String?,
        counterpartyKey: String,
        rawText: String,
        amountPaise: Long,
    ): Result {
        // Placeholder names ("Payment", "Money received") say nothing about who was paid: never learn from them.
        val generic = vpa == null && payee.lowercase() in GENERIC_PAYEES
        if (!generic) state.rules.firstOrNull { it.counterpartyKey == counterpartyKey }?.let {
            return Result(it.categoryId, true, "Your rule for this payee", tagFor(it.categoryId, payee))
        }
        if (!generic) state.txns.lastOrNull { it.counterpartyKey == counterpartyKey && it.status == com.arth.core.TxnStatus.CONFIRMED && it.direction == direction }?.let {
            return Result(it.categoryId, true, "Same as your last payment to ${it.payee}", it.taxTag)
        }

        val haystack = listOfNotNull(payee, vpa?.substringBefore('@'), rawText).joinToString(" ")
        if (direction == Direction.CREDIT) {
            return when {
                cardPaymentReceived.containsMatchIn(rawText) -> Result("card_payment", true, "Card bill payment received")
                refundWords.containsMatchIn(haystack) -> Result("refund", true, "Refund or reversal")
                salaryWords.containsMatchIn(haystack) -> Result("salary", true, "Narration says salary")
                companyWords.containsMatchIn(payee) && amountPaise >= Money.rupees(10_000) &&
                    channel in setOf(Channel.NEFT, Channel.IMPS, Channel.RTGS, Channel.OTHER) -> Result("salary", false, "Large transfer from a company")
                else -> Result("income_other", false, "Money received")
            }
        }

        if (cardBill.containsMatchIn(haystack)) return Result("card_payment", true, "Credit card bill payment")
        if (channel == Channel.ATM) return Result("cash", true, "ATM withdrawal")

        MerchantDictionary.lookup(haystack)?.let { cat ->
            return Result(cat, true, "Known merchant", tagFor(cat, haystack))
        }
        // A payment to a person's UPI ID with no merchant match: ask the user.
        return Result("other", false, "New payee, not a known merchant")
    }

    fun tagFor(categoryId: String, text: String): TaxTag = when (categoryId) {
        "rent" -> TaxTag.RENT
        "insurance" -> if (healthInsurance.containsMatchIn(text)) TaxTag.SEC80D else TaxTag.SEC80C
        else -> TaxTag.NONE
    }
}
