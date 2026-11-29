package com.arth.core

import kotlin.math.abs

/** All money is held as whole paise (Long) so totals never drift. */
object Money {
    private val currencyWords = Regex("(?i)(rs\\.?|inr|₹)")
    private val number = Regex("^(\\d+)(?:\\.(\\d{1,2}))?$")

    /** "1,25,000.50", "Rs.500", "INR 1500.00", "2400.0" -> paise. */
    fun parseToPaise(raw: String): Long? {
        val cleaned = raw.replace(currencyWords, "").replace(",", "").trim().trimEnd('.')
        val m = number.find(cleaned) ?: return null
        val rupees = m.groupValues[1].toLongOrNull() ?: return null
        val frac = m.groupValues[2]
        val paise = when (frac.length) {
            0 -> 0L
            1 -> frac.toLong() * 10
            else -> frac.toLong()
        }
        return rupees * 100 + paise
    }

    fun rupees(r: Long): Long = r * 100

    /** Indian grouping, rounded to the rupee: 11200000 -> "₹1,12,000". */
    fun format(paise: Long, sign: Boolean = false): String {
        val neg = paise < 0
        val rupees = (abs(paise) + 50) / 100
        val prefix = when {
            neg -> "−₹"
            sign && paise > 0 -> "+₹"
            else -> "₹"
        }
        return prefix + groupIndian(rupees.toString())
    }

    fun groupIndian(digits: String): String {
        if (digits.length <= 3) return digits
        val last3 = digits.takeLast(3)
        var rest = digits.dropLast(3)
        val parts = ArrayList<String>()
        while (rest.length > 2) {
            parts.add(0, rest.takeLast(2))
            rest = rest.dropLast(2)
        }
        if (rest.isNotEmpty()) parts.add(0, rest)
        return parts.joinToString(",") + "," + last3
    }

    /** Short form for charts: "₹1.2 L", "₹45.3 K", "₹2.1 Cr". */
    fun compact(paise: Long): String {
        val r = abs(paise) / 100.0
        val s = when {
            r >= 1_00_00_000 -> trim(r / 1_00_00_000) + " Cr"
            r >= 1_00_000 -> trim(r / 1_00_000) + " L"
            r >= 1_000 -> trim(r / 1_000) + " K"
            else -> trim(r)
        }
        return (if (paise < 0) "−₹" else "₹") + s
    }

    private fun trim(v: Double): String {
        val rounded = Math.round(v * 10) / 10.0
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }
}
