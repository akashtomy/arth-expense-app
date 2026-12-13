package com.arth.core

import com.arth.core.tax.TaxRulesCatalog

enum class Direction { DEBIT, CREDIT }
enum class Channel { UPI, CARD, IMPS, NEFT, RTGS, ATM, NETBANKING, WALLET, CASH, OTHER }
enum class Source { SMS, NOTIFICATION, STATEMENT, MANUAL, SAMPLE, EMAIL }
enum class TxnStatus { CONFIRMED, NEEDS_REVIEW }
/** MEAL_CARD: Pluxee (Sodexo) or similar employer meal card; its balance is food-only money, kept apart from cash. */
enum class AccountType { SAVINGS, CREDIT_CARD, WALLET, MEAL_CARD, UNKNOWN }
enum class CategoryGroup { NEED, WANT, SAVING, INCOME, TRANSFER }
enum class TaxTag { NONE, RENT, SEC80C, SEC80D, NPS_80CCD1B, HOME_LOAN_INTEREST }
enum class Severity { LOW, MEDIUM, HIGH }
enum class AlertKind { SUSPICIOUS_PAYMENT, SUSPICIOUS_MESSAGE, COLLECT_REQUEST, DUPLICATE_CHARGE, BUDGET }
enum class AlertStatus { OPEN, SAFE, REPORTED, DISMISSED }
enum class PlanStyle { FIFTY_THIRTY_TWENTY, ENVELOPES, PAY_YOURSELF_FIRST }
/** Which month a salary counts for. AUTO: worked out from when salaries usually arrive. */
enum class SalaryRule { AUTO, SAME_MONTH, NEXT_MONTH }

/** Anything captured on the phone, before parsing. Text is never sent anywhere. */
data class RawEvent(
    val source: Source,
    val sender: String,
    val text: String,
    val receivedAt: Long,
    val packageName: String? = null,
) {
    /** Same message read twice (e.g. scanning a month again) gives the same key. */
    val fingerprint: String get() = "${source.name}|${receivedAt / 1000}|${(sender.trim() + "|" + text.trim()).hashCode()}"
}

/** What a parser could read from one message. */
data class ParsedTxn(
    val amountPaise: Long,
    val direction: Direction,
    val channel: Channel,
    val accountLast4: String?,
    val institution: String?,
    val payee: String?,
    val vpa: String?,
    val reference: String?,
    val balancePaise: Long?,
    val confidence: Double,
    val foreign: Boolean = false,
    /** The account is a credit card (named as one, or the issuer only issues cards), even when paid by UPI. */
    val cardAccount: Boolean = false,
    /** Pluxee / Sodexo meal card. */
    val mealCard: Boolean = false,
)

data class Account(
    val id: String,
    val institution: String,
    val type: AccountType,
    val last4: String,
    val confirmed: Boolean = false,
    val lastBalancePaise: Long? = null,
    val lastBalanceAt: Long? = null,
)

data class Txn(
    val id: String,
    val accountId: String?,
    val amountPaise: Long,
    val direction: Direction,
    val channel: Channel,
    val occurredAt: Long,
    val payee: String,
    val vpa: String?,
    val reference: String?,
    val categoryId: String,
    val status: TxnStatus,
    val sources: Set<Source>,
    val confidence: Double,
    val note: String = "",
    val taxTag: TaxTag = TaxTag.NONE,
    val rawText: String? = null,
    val rawExpiresAt: Long? = null,
    val foreign: Boolean = false,
    /** Fingerprints of the messages already read for this payment, so a re-scan never adds it twice. */
    val msgKeys: List<String> = emptyList(),
    /** The other leg when this is a transfer between the person's own accounts (e.g. a card bill paid from savings). */
    val linkedTxnId: String? = null,
) {
    /** Stable key for a counterparty: the UPI ID when known, else the cleaned payee name. */
    val counterpartyKey: String get() = (vpa ?: payee).lowercase().trim()
}

data class Budget(val categoryId: String, val plannedPaise: Long)

data class Goal(
    val id: String,
    val name: String,
    val targetPaise: Long,
    /** Money already set aside before Arth (opening amount). */
    val savedPaise: Long,
    val monthlyPaise: Long,
    /** Payments to this counterparty (a SIP, an own or joint account) count as contributions to the goal. */
    val linkedKey: String? = null,
    /** Contributions from this time on are counted. */
    val startedAt: Long = 0,
)

/** A user correction that becomes a standing rule: this counterparty always goes to this category. */
data class CategoryRule(val counterpartyKey: String, val categoryId: String)

data class Alert(
    val id: String,
    val kind: AlertKind,
    val severity: Severity,
    val title: String,
    val detail: String,
    val reasons: List<String>,
    val txnId: String?,
    val createdAt: Long,
    val status: AlertStatus = AlertStatus.OPEN,
)

/** A Gmail account the person connected. Only bank alert emails are read, and only on this phone. */
data class EmailAccount(
    val email: String,
    val addedAt: Long,
    val lastSyncAt: Long = 0,
    /** Google asked for consent again (e.g. access expired or was removed): the person must reconnect. */
    val needsReconnect: Boolean = false,
    val lastError: String? = null,
    val emailsRead: Long = 0,
)

data class Settings(
    val onboarded: Boolean = false,
    val adultConfirmed: Boolean = false,
    val salaryPaise: Long = 0,
    val payday: Int = 1,
    val planStyle: PlanStyle = PlanStyle.FIFTY_THIRTY_TWENTY,
    val rawRetentionDays: Int = 7,
    val notificationsEnabled: Boolean = false,
    val smsEnabled: Boolean = false,
    val blockScreenshots: Boolean = true,
    /** Daily scan of new bank SMS plus a summary notification. */
    val dailySummary: Boolean = true,
    val summaryHour: Int = 21,
    val lastScanAt: Long = 0,
    val lastSummaryAt: Long = 0,
    val emailAccounts: List<EmailAccount> = emptyList(),
    val salaryRule: SalaryRule = SalaryRule.AUTO,
    /** Regular payments the person said are not a goal. */
    val dismissedGoalKeys: List<String> = emptyList(),
)

data class TaxProfile(
    val taxYear: String = TaxRulesCatalog.CURRENT.label,
    val ageBand: AgeBand = AgeBand.BELOW_60,
    val grossSalaryPaise: Long = 0,
    val basicSalaryPaise: Long = 0,
    val hraReceivedPaise: Long = 0,
    val metroCity: Boolean = false,
    /** null = use the rent found in the ledger. */
    val rentPaidOverridePaise: Long? = null,
    val epfPaise: Long = 0,
    val other80CPaise: Long = 0,
    val sec80DPaise: Long = 0,
    val nps80ccd1bPaise: Long = 0,
    val employerNps80ccd2Paise: Long = 0,
    val homeLoanInterestPaise: Long = 0,
    val professionalTaxPaise: Long = 0,
    val otherIncomePaise: Long = 0,
    val tdsPaise: Long = 0,
)

enum class AgeBand { BELOW_60, SENIOR_60_79, SUPER_SENIOR_80_PLUS }

data class LedgerState(
    val accounts: List<Account> = emptyList(),
    val txns: List<Txn> = emptyList(),
    val budgets: List<Budget> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val rules: List<CategoryRule> = emptyList(),
    val alerts: List<Alert> = emptyList(),
    val settings: Settings = Settings(),
    val taxProfile: TaxProfile = TaxProfile(),
    /** Times of recent suspicious messages, used to link a payment that follows one. */
    val suspiciousMessageTimes: List<Long> = emptyList(),
    /** Categories the person added. Registered with [Categories] whenever the state loads or changes. */
    val customCategories: List<Category> = emptyList(),
) {
    fun txn(id: String): Txn? = txns.firstOrNull { it.id == id }
    fun account(id: String?): Account? = accounts.firstOrNull { it.id == id }
}
