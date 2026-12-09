package com.arth.core.mail

/** Turns an HTML email body into plain text that the SMS parser can read. No HTML library needed. */
object HtmlText {
    private val dropBlocks = Regex("(?is)<(style|script|head|title)[^>]*>.*?</\\1\\s*>")
    private val comments = Regex("(?s)<!--.*?-->")
    private val lineBreaks = Regex("(?i)<\\s*(br|/p|/div|/tr|/li|/h[1-6]|/table)\\b[^>]*>")
    private val cellBreaks = Regex("(?i)<\\s*/t[dh]\\s*>")
    private val tags = Regex("(?s)<[^>]+>")
    private val numeric = Regex("&#(x[0-9a-fA-F]+|\\d+);")
    private val named = mapOf(
        "&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'",
        "&rsquo;" to "'", "&lsquo;" to "'", "&rdquo;" to "\"", "&ldquo;" to "\"", "&ndash;" to "-", "&mdash;" to "-",
        "&bull;" to "*", "&middot;" to "·", "&rupee;" to "₹", "&#8377;" to "₹",
    )

    fun toText(html: String): String {
        var s = comments.replace(html, " ")
        s = dropBlocks.replace(s, " ")
        s = lineBreaks.replace(s, "\n")
        s = cellBreaks.replace(s, " ")
        s = tags.replace(s, "")
        s = decodeEntities(s)
        return s.lines().map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    fun decodeEntities(text: String): String {
        var s = text
        for ((k, v) in named) s = s.replace(k, v, ignoreCase = true)
        s = numeric.replace(s) { m ->
            val g = m.groupValues[1]
            val code = if (g.startsWith("x") || g.startsWith("X")) g.substring(1).toIntOrNull(16) else g.toIntOrNull()
            if (code == null || code !in 1..0x10FFFF) m.value else String(Character.toChars(code))
        }
        return s
    }
}
