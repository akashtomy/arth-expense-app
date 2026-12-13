package com.arth.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChangelogTest {
    private val sample = """
        # Notes

        ## 0.2.0 · 6 Dec 2026
        ### New
        - Monthly report
        - Second line
          continues here
        ### Fixed
        - A fix

        ## 0.1.0 · 29 Nov 2026
        ### New
        - First build
    """.trimIndent()

    @Test fun parsesVersionsGroupsAndItems() {
        val r = Changelog.parse(sample)
        assertEquals(listOf("0.2.0", "0.1.0"), r.map { it.version })
        assertEquals("6 Dec 2026", r[0].date)
        assertEquals(listOf("New", "Fixed"), r[0].groups.map { it.title })
        assertEquals("Second line continues here", r[0].groups[0].items[1])
    }

    @Test fun sectionAndSince() {
        val s = Changelog.section(sample, "0.2.0")!!
        assertTrue(s.startsWith("### New") && s.endsWith("- A fix"))
        val r = Changelog.parse(sample)
        assertEquals(listOf("0.2.0"), Changelog.since(r, "0.1.0", "0.2.0").map { it.version })
        assertEquals(0, Changelog.since(r, "0.2.0", "0.2.0").size)
        assertEquals(2, Changelog.since(r, "", "0.2.0").size)
    }

    @Test fun shippedChangelogHasTheAppVersion() {
        // Gradle runs tests from app/; the local runner from the repository root.
        val base = if (File("src/main/assets/CHANGELOG.md").exists()) File(".") else File("app")
        val text = File(base, "src/main/assets/CHANGELOG.md").readText()
        val gradle = File(base, "build.gradle.kts").readText()
        val version = Regex("versionName = \"([^\"]+)\"").find(gradle)!!.groupValues[1]
        val r = Changelog.parse(text)
        assertEquals(version, r.first().version)
        assertTrue(r.all { it.groups.isNotEmpty() && it.groups.all { g -> g.items.isNotEmpty() } })
    }
}
