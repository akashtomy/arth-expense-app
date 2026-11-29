package com.arth.core.io

import com.arth.core.Categories
import com.arth.core.Direction
import com.arth.core.LedgerState
import com.arth.core.Money
import com.arth.core.RawEvent
import com.arth.core.Source
import com.arth.core.engine.Time
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Imports bank statement CSVs (most Indian banks export: date, narration, debit/withdrawal, credit/deposit,
 * or a single amount with Dr/Cr). Rows become events for the normal pipeline, so dedupe and categories apply.
 */
object StatementCsv {
    data class Row(val date: LocalDate, val narration: String, val amountPaise: Long, val direction: Direction, val reference: String?)

    data class ImportResult(val rows: List<Row>, val skipped: Int, val error: String?)

    fun parseLine(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out.add(sb.toString().trim()); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString().trim())
        return out
    }

    private val dateFormats = listOf("dd/MM/yyyy", "dd/MM/yy", "dd-MM-yyyy", "dd-MM-yy", "yyyy-MM-dd", "dd-MMM-yyyy", "dd MMM yyyy", "dd-MMM-yy", "dd MMM yy", "d/M/yyyy", "dd.MM.yyyy")
        .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    fun parseDate(s: String): LocalDate? {
        val t = s.trim().take(11).trim()
        for (f in dateFormats) {
            try {
                return LocalDate.parse(t, f)
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun parse(csv: String): ImportResult {
        val lines = csv.lines().filter { it.isNotBlank() }
        val headerIdx = lines.indexOfFirst { l ->
            val h = l.lowercase()
            h.contains("date") && (h.contains("narration") || h.contains("description") || h.contains("particulars") || h.contains("details") || h.contains("remarks"))
        }
        if (headerIdx < 0) return ImportResult(emptyList(), 0, "Could not find a header row with Date and Narration/Description columns.")
        val header = parseLine(lines[headerIdx]).map { it.lowercase() }
        fun col(vararg names: String) = header.indexOfFirst { h -> names.any { h.contains(it) } }
        val cDate = col("txn date", "transaction date", "value date", "date")
        val cNarr = col("narration", "description", "particulars", "details", "remarks")
        val cDebit = col("withdrawal", "debit", "dr amount", "paid out")
        val cCredit = col("deposit", "credit", "cr amount", "paid in")
        val cAmount = if (cDebit < 0 && cCredit < 0) col("amount") else -1
        val cType = col("dr/cr", "cr/dr", "type")
        val cRef = col("ref", "chq", "cheque", "utr")

        val rows = ArrayList<Row>()
        var skipped = 0
        for (line in lines.drop(headerIdx + 1)) {
            val f = parseLine(line)
            val date = f.getOrNull(cDate)?.let { parseDate(it) }
            if (date == null) { skipped++; continue }
            val narr = f.getOrNull(cNarr).orEmpty()
            val debit = f.getOrNull(cDebit)?.let { Money.parseToPaise(it) } ?: 0
            val credit = f.getOrNull(cCredit)?.let { Money.parseToPaise(it) } ?: 0
            val (amt, dir) = when {
                debit > 0 -> debit to Direction.DEBIT
                credit > 0 -> credit to Direction.CREDIT
                cAmount >= 0 -> {
                    val raw = f.getOrNull(cAmount).orEmpty()
                    val v = Money.parseToPaise(raw.replace("-", "")) ?: 0
                    val type = f.getOrNull(cType).orEmpty().lowercase()
                    v to if (type.startsWith("cr") || (type.isEmpty() && !raw.startsWith("-"))) Direction.CREDIT else Direction.DEBIT
                }
                else -> 0L to Direction.DEBIT
            }
            if (amt <= 0) { skipped++; continue }
            rows += Row(date, narr, amt, dir, f.getOrNull(cRef)?.takeIf { it.isNotBlank() && it.any(Char::isDigit) })
        }
        return ImportResult(rows, skipped, null)
    }

    /**
     * Turns a statement row into the same kind of text a bank SMS has, so one parser and one dedupe path handle
     * every source. Narration keeps the payee (e.g. "UPI/P2M/433812345678/RAMESH KIRANA").
     */
    fun toEvent(row: Row, institution: String, last4: String): RawEvent {
        val verb = if (row.direction == Direction.DEBIT) "debited" else "credited"
        val amount = Money.format(row.amountPaise).removePrefix("₹").replace(",", "")
        val ref = row.reference?.let { " Ref $it" } ?: ""
        val text = "INR $amount $verb A/c XX$last4 $institution. Info: ${row.narration}.$ref"
        return RawEvent(Source.STATEMENT, institution, text, Time.at(row.date, 12, 0))
    }
}

object Exports {
    /** Plain CSV of every payment, for the person's own records or a CA. */
    fun ledgerCsv(state: LedgerState): String {
        val sb = StringBuilder("date,time,direction,amount_inr,payee,upi_id,category,account,channel,reference,tax_tag,status\n")
        for (t in state.txns.sortedBy { it.occurredAt }) {
            val acc = state.account(t.accountId)?.let { "${it.institution} ${it.last4}" } ?: ""
            val cells = listOf(
                Time.date(t.occurredAt).toString(), Time.clock(t.occurredAt), t.direction.name,
                "%.2f".format(Locale.ENGLISH, t.amountPaise / 100.0), t.payee, t.vpa ?: "", Categories.name(t.categoryId),
                acc, t.channel.name, t.reference ?: "", t.taxTag.name, t.status.name,
            )
            sb.append(cells.joinToString(",") { c -> if (c.contains(',') || c.contains('"')) "\"" + c.replace("\"", "\"\"") + "\"" else c }).append('\n')
        }
        return sb.toString()
    }
}

/** A plain summary of the return for the person to check, keep, or share with a CA. Not the official ITR schema. */
object TaxSummary {
    fun json(c: com.arth.core.tax.TaxComparison, p: com.arth.core.TaxProfile): String {
        fun r(paise: Long) = paise / 100
        fun regime(x: com.arth.core.tax.RegimeResult) = linkedMapOf<String, Any?>(
            "regime" to x.regime,
            "gross_income_inr" to r(x.grossIncomePaise),
            "deductions" to x.deductions.map { mapOf("item" to it.label, "inr" to r(it.paise)) },
            "taxable_income_inr" to r(x.taxablePaise),
            "slab_tax_inr" to r(x.slabTaxPaise),
            "rebate_87a_inr" to r(x.rebatePaise),
            "surcharge_inr" to r(x.surchargePaise),
            "cess_inr" to r(x.cessPaise),
            "total_tax_inr" to r(x.totalTaxPaise),
            "tds_inr" to r(x.tdsPaise),
            "payable_or_refund_inr" to r(x.balancePaise),
        )
        return Json.encode(linkedMapOf(
            "document" to "Arth return summary (for review; not an official ITR file)",
            "tax_year" to c.rules.label,
            "law" to c.rules.law,
            "recommended_regime" to c.recommended.regime,
            "saving_inr" to r(c.savingPaise),
            "inputs" to linkedMapOf(
                "gross_salary_inr" to r(p.grossSalaryPaise), "basic_inr" to r(p.basicSalaryPaise), "hra_received_inr" to r(p.hraReceivedPaise),
                "metro" to p.metroCity, "rent_paid_inr" to r(c.rentUsedPaise), "other_income_inr" to r(p.otherIncomePaise),
            ),
            "new_regime" to regime(c.newRegime),
            "old_regime" to regime(c.oldRegime),
        ))
    }
}
