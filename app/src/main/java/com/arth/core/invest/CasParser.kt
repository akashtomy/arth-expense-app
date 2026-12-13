package com.arth.core.invest

import com.arth.core.AssetType
import com.arth.core.Holding
import com.arth.core.Portfolio
import com.arth.core.PortfolioPoint
import com.arth.core.LedgerState
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Reads holdings from the text of a consolidated account statement (CAS). Works on any issuer's layout instead of
 * one fixed format: every holding carries an ISIN, so each ISIN is taken with the numbers that follow it, and the
 * units, price and value are the three numbers where units × price = value. CAMS/KFintech statements, which list
 * transactions under each scheme, are read from their "Closing Unit Balance" line instead.
 */
object CasParser {
    private val isin = Regex("\\b(IN[A-Z0-9]{9}[0-9])\\b")
    private val number = Regex("(?<![\\w/])\\(?-?(?:\\d{1,3}(?:,\\d{2,3})+|\\d+)(?:\\.\\d+)?\\)?(?![\\w/])")
    private val mfHeading = Regex("(?i)(mutual fund (?:units|folios)|units held with mf|statement of account|mf-rta|folio)")
    private val dematHeading = Regex("(?i)(holding statement|demat account|nsdl demat|cdsl demat|securities held in demat|equit(?:y|ies)\\b.*\\bdemat)")
    private val asOfPatterns = listOf(
        Regex("(?i)(?:as on|as of|valuation on|holdings? as on)\\s*:?\\s*(\\d{1,2}[-/ ](?:\\d{1,2}|[A-Za-z]{3,9})[-/ ]\\d{2,4})"),
        Regex("(?i)to\\s+(\\d{1,2}[-/ ](?:\\d{1,2}|[A-Za-z]{3,9})[-/ ]\\d{2,4})"),
    )
    private val camsClosing = Regex(
        "(?i)closing unit balance\\s*:?\\s*([\\d,]+\\.?\\d*).{0,80}?nav on [^:]{3,20}:\\s*(?:inr|rs\\.?|₹)?\\s*([\\d,]+\\.?\\d*)" +
            "(?:.{0,80}?(?:total )?cost value\\s*:?\\s*(?:inr|rs\\.?|₹)?\\s*([\\d,]+\\.?\\d*))?.{0,80}?market value on [^:]{3,20}:\\s*(?:inr|rs\\.?|₹)?\\s*([\\d,]+\\.?\\d*)"
    )
    private val etfWords = Regex("(?i)\\b(etf|bees|exchange traded)\\b")

    data class Parsed(val asOf: LocalDate?, val holdings: List<Holding>, val issuer: String)

    fun parse(text: String): Parsed {
        val t = text.replace(' ', ' ').replace(Regex("[ \\t]+"), " ")
        val issuer = when {
            Regex("(?i)central depository services|\\bcdsl\\b").containsMatchIn(t) -> "CDSL"
            Regex("(?i)national securities depository|\\bnsdl\\b").containsMatchIn(t) -> "NSDL"
            Regex("(?i)\\bcams\\b|computer age management").containsMatchIn(t) -> "CAMS"
            Regex("(?i)kfin|karvy").containsMatchIn(t) -> "KFintech"
            else -> "CAS"
        }
        val asOf = asOfPatterns.asSequence().mapNotNull { p -> p.findAll(t).mapNotNull { parseDate(it.groupValues[1]) }.maxOrNull() }.firstOrNull()

        val hits = isin.findAll(t).toList()
        val out = LinkedHashMap<String, Holding>()
        hits.forEachIndexed { i, m ->
            val code = m.groupValues[1]
            val windowEnd = if (i + 1 < hits.size) hits[i + 1].range.first else minOf(t.length, m.range.last + 1500)
            val after = t.substring(m.range.last + 1, windowEnd)
            val before = t.substring(if (i > 0) hits[i - 1].range.last + 1 else maxOf(0, m.range.first - 400), m.range.first)
            val section = sectionOf(t, m.range.first)
            val name = nameFrom(before, after)

            // CAMS / KFintech: closing balance line under the scheme.
            camsClosing.find(after)?.let { c ->
                val units = num(c.groupValues[1]) ?: return@let
                val nav = num(c.groupValues[2]) ?: return@let
                val value = num(c.groupValues[4]) ?: return@let
                val cost = c.groupValues[3].takeIf { it.isNotEmpty() }?.let { num(it) }
                if (units > 0) out[code] = Holding(code, name, typeOf(code, name, section), units, nav, paise(value), cost?.let { paise(it) })
                return@forEachIndexed
            }

            // Table rows: units × price = value among the numbers after the ISIN (folio numbers and dashes ignored).
            val line = after.substringBefore('\n').let { if (it.length < 20) after.take(400) else it + " " + after.drop(it.length).take(200) }
            val nums = number.findAll(line).map { it.value }.filter { it.contains('.') || it.contains(',') }.mapNotNull { num(it) }.toList()
            val triple = findTriple(nums) ?: return@forEachIndexed
            val (u, p, v, rest) = triple
            // Mutual fund rows put "amount invested" between NAV and value.
            val invested = if (section != Section.DEMAT && rest != null && rest > 0) paise(rest) else null
            if (v <= 0) return@forEachIndexed
            out[code] = Holding(code, name, typeOf(code, name, section), u, p, paise(v), invested)
        }
        return Parsed(asOf, out.values.toList(), issuer)
    }

    private data class Triple4(val units: Double, val price: Double, val value: Double, val between: Double?)

    private fun findTriple(n: List<Double>): Triple4? {
        for (i in n.indices) for (j in i + 1 until n.size) {
            if (n[i] <= 0 || n[j] <= 0) continue
            val product = n[i] * n[j]
            for (k in j + 1 until n.size) {
                val v = n[k]
                if (v > 0 && abs(product - v) <= maxOf(1.0, v * 0.01)) {
                    val between = if (k - j == 2) n[j + 1] else null
                    return Triple4(n[i], n[j], v, between)
                }
            }
        }
        return null
    }

    private enum class Section { MF, DEMAT, UNKNOWN }

    private fun sectionOf(t: String, at: Int): Section {
        val head = t.substring(maxOf(0, at - 6000), at)
        val mf = mfHeading.findAll(head).lastOrNull()?.range?.first ?: -1
        val dm = dematHeading.findAll(head).lastOrNull()?.range?.first ?: -1
        return when {
            mf < 0 && dm < 0 -> Section.UNKNOWN
            mf > dm -> Section.MF
            else -> Section.DEMAT
        }
    }

    private fun typeOf(code: String, name: String, s: Section): AssetType = when {
        code.startsWith("INF") && (s == Section.DEMAT || etfWords.containsMatchIn(name)) -> AssetType.ETF
        code.startsWith("INF") -> AssetType.MUTUAL_FUND
        code.startsWith("INE") && Regex("(?i)(bond|debenture|ncd|\\bsgb\\b|gold bond)").containsMatchIn(name) -> AssetType.BOND
        code.startsWith("INE") -> AssetType.EQUITY
        code.matches(Regex("IN\\d.*")) -> AssetType.BOND // government securities, SGBs
        else -> AssetType.OTHER
    }

    private val headerWords = Regex("(?i)\\b(isin|folio|scheme name|security|closing bal|nav|valuation|statement|holding|portfolio value|grand total|pan\\b)")
    private val decimalNumber = Regex("\\d[\\d,]*\\.\\d+")

    /**
     * Scheme or company name. Demat rows put it after the ISIN ("INE… ATHER ENERGY LIMITED 25.000 …"); fund rows put it
     * before, sometimes over two lines. Column headers, folio numbers and figures are left out.
     */
    private fun nameFrom(before: String, after: String): String {
        fun clean(x: String) = x.replace(Regex("(?i)\\b(isin|registrar|advisor)\\b\\s*:?"), " ").replace(Regex("\\([^)]*\\)?"), " ")
            .replace(Regex("\\s+"), " ").trim(' ', '-', ':', '|')
        val lead = Regex("^\\s*([A-Za-z][A-Za-z0-9&.,'/ -]{5,}?)(?=\\s+[\\d(-]|\\s*$)").find(after.substringBefore('\n'))
        if (lead != null && lead.groupValues[1].count { it.isLetter() } >= 6) return clean(lead.groupValues[1]).take(90)
        val lines = before.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val picked = ArrayList<String>()
        for (l in lines.asReversed()) {
            if (picked.size >= 3 || headerWords.containsMatchIn(l) && picked.isNotEmpty() || decimalNumber.containsMatchIn(l)) break
            if (headerWords.containsMatchIn(l)) {
                // "… Growth - ISIN:" ends the name line itself: keep the part before the label.
                val head = l.substringBefore("ISIN").substringBefore("isin")
                if (head.count { it.isLetter() } >= 6) picked += head
                break
            }
            picked += l
        }
        return clean(picked.asReversed().joinToString(" ")).take(90).ifBlank { "Holding" }
    }

    private fun num(s: String): Double? {
        val neg = s.startsWith("(") || s.startsWith("-")
        val v = s.replace(Regex("[(),\\s-]"), "").toDoubleOrNull() ?: return null
        return if (neg) -v else v
    }

    private fun paise(rupees: Double): Long = (rupees * 100).roundToLong()

    private val dateFormats = listOf("d-M-yyyy", "d/M/yyyy", "d-MMM-yyyy", "d MMM yyyy", "d-MMMM-yyyy", "d MMMM yyyy", "d-M-yy", "d-MMM-yy")
        .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    private fun parseDate(s: String): LocalDate? {
        val v = Regex("[A-Za-z]+").replace(s.trim().replace(Regex("\\s+"), " ")) { m -> m.value.lowercase().replaceFirstChar { it.uppercase() } }
        for (f in dateFormats) try { return LocalDate.parse(v, f) } catch (_: Exception) {}
        return null
    }

    /** Applies a statement to the ledger: newer statements replace the holdings; every one adds a history point. */
    fun apply(state: LedgerState, p: Parsed, source: String, readAt: Long, fallbackAsOf: Long): LedgerState {
        if (p.holdings.isEmpty()) return state
        val asOf = p.asOf?.atStartOfDay(ZoneId.of("Asia/Kolkata"))?.toInstant()?.toEpochMilli() ?: fallbackAsOf
        val portfolio = Portfolio(asOf, source, readAt, p.holdings)
        val point = PortfolioPoint(asOf, portfolio.totalPaise, portfolio.investedPaise)
        val history = (state.portfolioHistory.filterNot { it.asOf == asOf } + point).sortedBy { it.asOf }.takeLast(36)
        val newer = state.portfolio == null || asOf >= state.portfolio.asOf
        return state.copy(portfolio = if (newer) portfolio else state.portfolio, portfolioHistory = history)
    }
}
