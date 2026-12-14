package com.arth.core.io

import com.arth.core.Account
import com.arth.core.AccountType
import com.arth.core.AgeBand
import com.arth.core.Alert
import com.arth.core.AlertKind
import com.arth.core.AlertStatus
import com.arth.core.Budget
import com.arth.core.BudgetPeriod
import com.arth.core.CasTxn
import com.arth.core.CasTxnKind
import com.arth.core.CategoryRule
import com.arth.core.Categories
import com.arth.core.CategoryGroup
import com.arth.core.Category
import com.arth.core.Subcategories
import com.arth.core.Subcategory
import com.arth.core.Channel
import com.arth.core.Direction
import com.arth.core.Goal
import com.arth.core.LedgerState
import com.arth.core.PlanStyle
import com.arth.core.EmailAccount
import com.arth.core.SalaryRule
import com.arth.core.AssetType
import com.arth.core.Holding
import com.arth.core.Portfolio
import com.arth.core.PortfolioPoint
import com.arth.core.Settings
import com.arth.core.Severity
import com.arth.core.Source
import com.arth.core.TaxProfile
import com.arth.core.TaxTag
import com.arth.core.Txn
import com.arth.core.TxnStatus

/** LedgerState <-> JSON. Versioned so later app versions can migrate older files. */
object LedgerCodec {
    const val VERSION = 1L

    fun encode(s: LedgerState): String = Json.encode(
        mapOf(
            "v" to VERSION,
            "accounts" to s.accounts.map {
                mapOf("id" to it.id, "inst" to it.institution, "type" to it.type.name, "last4" to it.last4,
                    "ok" to it.confirmed, "bal" to it.lastBalancePaise, "balAt" to it.lastBalanceAt, "nick" to it.nickname)
            },
            "txns" to s.txns.map {
                mapOf("id" to it.id, "acc" to it.accountId, "amt" to it.amountPaise, "dir" to it.direction.name,
                    "ch" to it.channel.name, "at" to it.occurredAt, "payee" to it.payee, "vpa" to it.vpa, "ref" to it.reference,
                    "cat" to it.categoryId, "st" to it.status.name, "src" to it.sources.map { s -> s.name },
                    "conf" to it.confidence, "note" to it.note, "tax" to it.taxTag.name, "raw" to it.rawText,
                    "rawExp" to it.rawExpiresAt, "fx" to it.foreign, "keys" to it.msgKeys, "link" to it.linkedTxnId, "sub" to it.subcategoryId)
            },
            "budgets" to s.budgets.map { mapOf("cat" to it.categoryId, "amt" to it.plannedPaise, "per" to it.period.name) },
            "goals" to s.goals.map { mapOf("id" to it.id, "name" to it.name, "target" to it.targetPaise, "saved" to it.savedPaise, "monthly" to it.monthlyPaise, "keys" to it.linkedKeys, "start" to it.startedAt, "purpose" to it.purpose) },
            "rules" to s.rules.map { mapOf("key" to it.counterpartyKey, "cat" to it.categoryId, "sub" to it.subcategoryId) },
            "alerts" to s.alerts.map {
                mapOf("id" to it.id, "kind" to it.kind.name, "sev" to it.severity.name, "title" to it.title, "detail" to it.detail,
                    "reasons" to it.reasons, "txn" to it.txnId, "at" to it.createdAt, "st" to it.status.name)
            },
            "settings" to s.settings.let {
                mapOf("onboarded" to it.onboarded, "adult" to it.adultConfirmed, "salary" to it.salaryPaise, "payday" to it.payday.toLong(),
                    "plan" to it.planStyle.name, "rawDays" to it.rawRetentionDays.toLong(), "notif" to it.notificationsEnabled, "sms" to it.smsEnabled, "noShots" to it.blockScreenshots,
                    "daily" to it.dailySummary, "hour" to it.summaryHour.toLong(), "lastScan" to it.lastScanAt, "lastSummary" to it.lastSummaryAt,
                    "salaryRule" to it.salaryRule.name, "noGoal" to it.dismissedGoalKeys,
                    "casIds" to it.casReadIds, "seenVer" to it.seenVersion, "name" to it.userName, "notifSeen" to it.notifSeenAt, "ys" to it.yearStartMonth,
                    "email" to it.emailAccounts.map { a ->
                        mapOf("addr" to a.email, "added" to a.addedAt, "sync" to a.lastSyncAt, "reconnect" to a.needsReconnect,
                            "err" to a.lastError, "read" to a.emailsRead)
                    })
            },
            "tax" to s.taxProfile.let {
                mapOf("year" to it.taxYear, "age" to it.ageBand.name, "gross" to it.grossSalaryPaise, "basic" to it.basicSalaryPaise,
                    "hra" to it.hraReceivedPaise, "metro" to it.metroCity, "rent" to it.rentPaidOverridePaise, "epf" to it.epfPaise,
                    "c80" to it.other80CPaise, "d80" to it.sec80DPaise, "nps1b" to it.nps80ccd1bPaise, "nps2" to it.employerNps80ccd2Paise,
                    "hli" to it.homeLoanInterestPaise, "pt" to it.professionalTaxPaise, "other" to it.otherIncomePaise, "tds" to it.tdsPaise)
            },
            "suspicious" to s.suspiciousMessageTimes,
            "portfolio" to s.portfolio?.let { pf ->
                mapOf("asOf" to pf.asOf, "src" to pf.source, "read" to pf.readAt, "h" to pf.holdings.map {
                    mapOf("isin" to it.isin, "name" to it.name, "type" to it.type.name, "units" to it.units.toString(), "price" to it.price.toString(),
                        "value" to it.valuePaise, "cost" to it.investedPaise, "acct" to it.account, "amc" to it.amc, "folio" to it.folio)
                }, "tx" to pf.txns.map { mapOf("isin" to it.isin, "at" to it.date, "k" to it.kind.name, "amt" to it.amountPaise, "u" to it.units.toString()) })
            },
            "pfHist" to s.portfolioHistory.map { mapOf("at" to it.asOf, "v" to it.valuePaise, "c" to it.investedPaise) },
            "customCats" to s.customCategories.map {
                mapOf("id" to it.id, "name" to it.name, "group" to it.group.name, "fixed" to it.fixed, "color" to it.colorArgb, "icon" to it.icon)
            },
            "customSubs" to s.customSubcategories.map { mapOf("id" to it.id, "parent" to it.parentId, "name" to it.name, "icon" to it.icon) },
        )
    )

    @Suppress("UNCHECKED_CAST")
    fun decode(text: String): LedgerState {
        val root = Json.decode(text) as Map<String, Any?>
        fun list(k: String) = (root[k] as? List<Map<String, Any?>>) ?: emptyList()
        val settings = (root["settings"] as? Map<String, Any?>) ?: emptyMap()
        val tax = (root["tax"] as? Map<String, Any?>) ?: emptyMap()
        val d = Settings()
        val t = TaxProfile()
        return LedgerState(
            accounts = list("accounts").map {
                Account(it.s("id"), it.s("inst"), enumOr(it["type"], AccountType.UNKNOWN), it.s("last4"),
                    it.b("ok"), it.ln("bal"), it.ln("balAt"), it.s("nick"))
            },
            txns = list("txns").map {
                Txn(
                    id = it.s("id"), accountId = it["acc"] as String?, amountPaise = it.l("amt"),
                    direction = enumOr(it["dir"], Direction.DEBIT), channel = enumOr(it["ch"], Channel.OTHER),
                    occurredAt = it.l("at"), payee = it.s("payee"), vpa = it["vpa"] as String?, reference = it["ref"] as String?,
                    categoryId = it.s("cat").ifEmpty { "other" }, status = enumOr(it["st"], TxnStatus.NEEDS_REVIEW),
                    sources = ((it["src"] as? List<Any?>) ?: emptyList()).map { s -> enumOr(s, Source.MANUAL) }.toSet(),
                    confidence = (it["conf"] as? Number)?.toDouble() ?: 0.5, note = it.s("note"),
                    taxTag = enumOr(it["tax"], TaxTag.NONE), rawText = it["raw"] as String?, rawExpiresAt = it.ln("rawExp"),
                    foreign = it.b("fx"),
                    msgKeys = ((it["keys"] as? List<Any?>) ?: emptyList()).map { k -> k.toString() },
                    linkedTxnId = it["link"] as String?,
                    subcategoryId = it["sub"] as String?,
                )
            },
            budgets = list("budgets").map { Budget(it.s("cat"), it.l("amt"), enumOr(it["per"], BudgetPeriod.MONTH)) },
            goals = list("goals").map {
                val keys = ((it["keys"] as? List<Any?>) ?: listOfNotNull(it["key"])).mapNotNull { k -> k as? String }
                Goal(it.s("id"), it.s("name"), it.l("target"), it.l("saved"), it.l("monthly"), keys, it.l("start"), (it["purpose"] as? String) ?: "other")
            },
            rules = list("rules").map { CategoryRule(it.s("key"), it.s("cat"), it["sub"] as String?) },
            alerts = list("alerts").map {
                Alert(it.s("id"), enumOr(it["kind"], AlertKind.SUSPICIOUS_MESSAGE), enumOr(it["sev"], Severity.LOW), it.s("title"),
                    it.s("detail"), ((it["reasons"] as? List<Any?>) ?: emptyList()).map { r -> r.toString() }, it["txn"] as String?,
                    it.l("at"), enumOr(it["st"], AlertStatus.OPEN))
            },
            settings = Settings(
                onboarded = settings.b("onboarded"), adultConfirmed = settings.b("adult"), salaryPaise = settings.l("salary"),
                payday = (settings.ln("payday") ?: d.payday.toLong()).toInt(), planStyle = enumOr(settings["plan"], d.planStyle),
                rawRetentionDays = (settings.ln("rawDays") ?: d.rawRetentionDays.toLong()).toInt(),
                notificationsEnabled = settings.b("notif"), smsEnabled = settings.b("sms"),
                blockScreenshots = (settings["noShots"] as? Boolean) ?: true,
                dailySummary = (settings["daily"] as? Boolean) ?: true,
                summaryHour = (settings.ln("hour") ?: 21L).toInt(),
                lastScanAt = settings.l("lastScan"), lastSummaryAt = settings.l("lastSummary"),
                salaryRule = enumOr(settings["salaryRule"], SalaryRule.AUTO),
                dismissedGoalKeys = ((settings["noGoal"] as? List<Any?>) ?: emptyList()).mapNotNull { it as? String },
                casReadIds = ((settings["casIds"] as? List<Any?>) ?: emptyList()).mapNotNull { it as? String },
                seenVersion = (settings["seenVer"] as? String) ?: "",
                userName = settings.s("name"),
                notifSeenAt = settings.l("notifSeen"),
                yearStartMonth = (settings["ys"] as? Number)?.toInt()?.takeIf { it in 1..12 } ?: 4,
                emailAccounts = ((settings["email"] as? List<Map<String, Any?>>) ?: emptyList()).map {
                    EmailAccount(it.s("addr"), it.l("added"), it.l("sync"), it.b("reconnect"), it["err"] as String?, it.l("read"))
                },
            ),
            taxProfile = TaxProfile(
                taxYear = (tax["year"] as? String) ?: t.taxYear, ageBand = enumOr(tax["age"], t.ageBand),
                grossSalaryPaise = tax.l("gross"), basicSalaryPaise = tax.l("basic"), hraReceivedPaise = tax.l("hra"),
                metroCity = tax.b("metro"), rentPaidOverridePaise = tax.ln("rent"), epfPaise = tax.l("epf"),
                other80CPaise = tax.l("c80"), sec80DPaise = tax.l("d80"), nps80ccd1bPaise = tax.l("nps1b"),
                employerNps80ccd2Paise = tax.l("nps2"), homeLoanInterestPaise = tax.l("hli"), professionalTaxPaise = tax.l("pt"),
                otherIncomePaise = tax.l("other"), tdsPaise = tax.l("tds"),
            ),
            suspiciousMessageTimes = ((root["suspicious"] as? List<Any?>) ?: emptyList()).mapNotNull { (it as? Number)?.toLong() },
            portfolio = (root["portfolio"] as? Map<String, Any?>)?.let { pf ->
                Portfolio(pf.l("asOf"), pf.s("src"), pf.l("read"), ((pf["h"] as? List<Map<String, Any?>>) ?: emptyList()).map {
                    Holding(it.s("isin"), it.s("name"), enumOr(it["type"], AssetType.OTHER), it.s("units").toDoubleOrNull() ?: 0.0,
                        it.s("price").toDoubleOrNull() ?: 0.0, it.l("value"), it.ln("cost"), it["acct"] as String?, it["amc"] as String?, it["folio"] as String?)
                }, ((pf["tx"] as? List<Map<String, Any?>>) ?: emptyList()).map {
                    CasTxn(it.s("isin"), it.l("at"), enumOr(it["k"], CasTxnKind.PURCHASE), it.l("amt"), it.s("u").toDoubleOrNull() ?: 0.0)
                })
            },
            portfolioHistory = list("pfHist").map { PortfolioPoint(it.l("at"), it.l("v"), it.ln("c")) },
            customCategories = list("customCats").map {
                Category(it.s("id"), it.s("name"), enumOr(it["group"], CategoryGroup.WANT), it.b("fixed"), (it["color"] as? Number)?.toLong(), custom = true, icon = it["icon"] as? String)
            }.also { Categories.register(it) },
            customSubcategories = list("customSubs").map {
                Subcategory(it.s("id"), it.s("parent"), it.s("name"), it.s("icon").ifEmpty { "•" }, custom = true)
            }.also { Subcategories.register(it) },
        )
    }

    private fun Map<String, Any?>.s(k: String) = (this[k] as? String) ?: ""
    private fun Map<String, Any?>.l(k: String) = (this[k] as? Number)?.toLong() ?: 0L
    private fun Map<String, Any?>.ln(k: String) = (this[k] as? Number)?.toLong()
    private fun Map<String, Any?>.b(k: String) = (this[k] as? Boolean) ?: false

    private inline fun <reified E : Enum<E>> enumOr(v: Any?, default: E): E =
        (v as? String)?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default
}
