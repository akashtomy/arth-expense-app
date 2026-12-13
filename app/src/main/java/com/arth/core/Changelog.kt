package com.arth.core

/** Release notes kept in CHANGELOG.md: "## version · date", then "### heading" groups of "- item" lines. */
object Changelog {
    data class Group(val title: String, val items: List<String>)
    data class Release(val version: String, val date: String, val groups: List<Group>)

    fun parse(text: String): List<Release> {
        val out = mutableListOf<Release>()
        var version: String? = null
        var date = ""
        val groups = mutableListOf<Group>()
        var title = ""
        val items = mutableListOf<String>()

        fun closeGroup() {
            if (items.isNotEmpty()) groups += Group(title, items.toList())
            items.clear()
        }
        fun closeRelease() {
            closeGroup()
            version?.let { out += Release(it, date, groups.toList()) }
            groups.clear()
            title = ""
        }

        for (raw in text.lines()) {
            val line = raw.trimEnd()
            when {
                line.startsWith("## ") -> {
                    closeRelease()
                    val head = line.removePrefix("## ").split('·', limit = 2)
                    version = head[0].trim()
                    date = head.getOrNull(1)?.trim() ?: ""
                }
                line.startsWith("### ") -> { closeGroup(); title = line.removePrefix("### ").trim() }
                line.startsWith("- ") && version != null -> items += line.removePrefix("- ").trim()
                line.startsWith("  ") && items.isNotEmpty() && line.isNotBlank() -> items[items.lastIndex] = items.last() + " " + line.trim()
            }
        }
        closeRelease()
        return out
    }

    /** The section for one version as markdown, for the release page. */
    fun section(text: String, version: String): String? {
        val lines = text.lines()
        val start = lines.indexOfFirst { it.startsWith("## ") && it.removePrefix("## ").split('·')[0].trim() == version }
        if (start < 0) return null
        val end = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("## ") } ?: lines.size
        return lines.subList(start + 1, end).joinToString("\n").trim()
    }

    /** Releases newer than [seen] up to and including [current]; all of them if nothing was seen. */
    fun since(releases: List<Release>, seen: String, current: String): List<Release> {
        val cur = releases.indexOfFirst { it.version == current }.let { if (it < 0) 0 else it }
        val old = releases.indexOfFirst { it.version == seen }.let { if (it < 0) releases.size else it }
        return if (old <= cur) emptyList() else releases.subList(cur, old)
    }
}
