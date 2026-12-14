package com.arth.core

import com.arth.core.tax.TaxRulesCatalog

enum class Direction { DEBIT, CREDIT }
enum class Channel { UPI, CARD, IMPS, NEFT, RTGS, ATM, NETBANKING, WALLET, CASH, OTHER }
enum class Source { SMS, NOTIFICATION, STATEMENT, MANUAL, SAMPLE, EMAIL }
enum class TxnStatus { CONFIRMED, NEEDS_REVIEW }
/** MEAL_CARD: Pluxee (Sodexo) or similar employer meal card; its balance is food-only money, kept apart from cash. */
enum class AccountType { SAVINGS, CREDIT_CARD, DEBIT_CARD, WALLET, MEAL_CARD, UNKNOWN }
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
    /** The person's own name for it, e.g. "Salary account" or "Millennia card". */
    val nickname: String = "",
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
    /** Finer type inside the category (Bills → Electricity). null: not looked at yet; "": none. */
    val subcategoryId: String? = null,
) {
    /** Stable key for a counterparty: the UPI ID when known, else the cleaned payee name. */
    val counterpartyKey: String get() = (vpa ?: payee).lowercase().trim()
}

/** How often a budget resets: most are monthly; insurance or school fees fit a quarter or a year. */
enum class BudgetPeriod { MONTH, QUARTER, YEAR }

data class Budget(val categoryId: String, val plannedPaise: Long, val period: BudgetPeriod = BudgetPeriod.MONTH)

data class Goal(
    val id: String,
    val name: String,
    val targetPaise: Long,
    /** Money already set aside before Arth (opening amount). */
    val savedPaise: Long,
    val monthlyPaise: Long,
    /** Regular payments that fund this goal (SIPs, an own or joint account): each payment counts as a contribution. */
    val linkedKeys: List<String> = emptyList(),
    /** Contributions from this time on are counted. */
    val startedAt: Long = 0,
    /** retirement, house, car, children, emergency, travel, wedding, education, other: see [GoalPurposes]. */
    val purpose: String = "other",
)

enum class AssetType { MUTUAL_FUND, EQUITY, ETF, BOND, OTHER }

/** One line of a CAS: a mutual fund scheme or a security in a demat account. */
data class Holding(
    val isin: String,
    val name: String,
    val type: AssetType,
    val units: Double,
    /** NAV or market price on the statement date, in rupees. */
    val price: Double,
    val valuePaise: Long,
    /** Cost (mutual funds: "cumulative amount invested"), when the statement gives it. */
    val investedPaise: Long? = null,
    /** Where it is held: the broker of the demat account (Zerodha, Groww…) as the statement names it. */
    val account: String? = null,
    /** Fund house for mutual funds and ETFs (Parag Parikh, HDFC…). */
    val amc: String? = null,
    val folio: String? = null,
)

enum class CasTxnKind { SIP, PURCHASE, REDEEM, SWITCH }

/** A mutual fund transaction listed in the statement: what money bought which fund, and when. */
data class CasTxn(val isin: String, val date: Long, val kind: CasTxnKind, val amountPaise: Long, val units: Double)

/** Holdings from the latest consolidated account statement (CDSL, NSDL, CAMS or KFintech). */
data class Portfolio(val asOf: Long, val source: String, val readAt: Long, val holdings: List<Holding>, val txns: List<CasTxn> = emptyList()) {
    val totalPaise: Long get() = holdings.sumOf { it.valuePaise }
    /** Cost of the holdings that report one; null when none do. */
    val investedPaise: Long? get() = holdings.mapNotNull { it.investedPaise }.takeIf { it.isNotEmpty() }?.sum()
    /** Value of the holdings that have a cost, to compare like with like. */
    val valueWithCostPaise: Long get() = holdings.filter { it.investedPaise != null }.sumOf { it.valuePaise }
}

data class PortfolioPoint(val asOf: Long, val valuePaise: Long, val investedPaise: Long?)

data class GoalPurpose(val id: String, val label: String, val defaultName: String)

/** What people save for. Used to name goals and to suggest which payments belong to which goal. */
object GoalPurposes {
    val all = listOf(
        GoalPurpose("retirement", "Retirement", "Retirement"),
        GoalPurpose("house", "Buy a house", "House"),
        GoalPurpose("car", "Buy a car", "Car"),
        GoalPurpose("children", "Children", "Children's future"),
        GoalPurpose("education", "Education", "Education"),
        GoalPurpose("emergency", "Emergency fund", "Emergency fund"),
        GoalPurpose("travel", "Travel", "Travel"),
        GoalPurpose("wedding", "Wedding", "Wedding"),
        GoalPurpose("other", "Something else", "Savings"),
    )
    fun get(id: String): GoalPurpose = all.firstOrNull { it.id == id } ?: all.last()

    private val hints = listOf(
        "retirement" to Regex("(?i)(\\bnps\\b|pension|retire|ppf|\\bepf\\b|vpf)"),
        "children" to Regex("(?i)(sukanya|ssy|child|kid|junior|school|tuition)"),
        "house" to Regex("(?i)(home|house|flat|apartment|down ?payment|property)"),
        "car" to Regex("(?i)(\\bcar\\b|vehicle|auto loan)"),
        "travel" to Regex("(?i)(travel|holiday|trip|vacation)"),
        "wedding" to Regex("(?i)(wedding|marriage)"),
        "emergency" to Regex("(?i)(emergency|liquid fund|rainy)"),
    )

    /** A likely purpose from a payee or message, or null when the person should choose. */
    fun guess(text: String): String? = hints.firstOrNull { it.second.containsMatchIn(text) }?.first
}

/** A user correction that becomes a standing rule: this counterparty always goes to this category. */
data class CategoryRule(val counterpartyKey: String, val categoryId: String, val subcategoryId: String? = null)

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
    /** Gmail message ids of CAS statements already read, so they are not downloaded again. */
    val casReadIds: List<String> = emptyList(),
    /** Last app version whose release notes the person has seen. */
    val seenVersion: String = "",
    /** Name shown on the profile page. */
    val userName: String = "",
    /** When the person last opened the notifications, so the bell shows only what is new. */
    val notifSeenAt: Long = 0,
    /** First month of the budget year: 4 = April (Indian financial year), 1 = January. */
    val yearStartMonth: Int = 4,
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
    val portfolio: Portfolio? = null,
    /** One point per statement, for the value-over-time chart. */
    val portfolioHistory: List<PortfolioPoint> = emptyList(),
    /** Sub-categories the person added. Registered with [Subcategories]. */
    val customSubcategories: List<Subcategory> = emptyList(),
) {
    fun txn(id: String): Txn? = txns.firstOrNull { it.id == id }
    fun account(id: String?): Account? = accounts.firstOrNull { it.id == id }
}
