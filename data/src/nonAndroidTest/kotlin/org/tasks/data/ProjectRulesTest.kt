package org.tasks.data

import kotlin.test.Test
import kotlin.test.assertEquals

class ProjectRulesTest {
    @Test
    fun parseDedupesAndTrimsTokens() {
        assertEquals(
            setOf("sequential", "children"),
            ProjectRules.parse(" sequential ; children ;sequential "),
        )
    }

    @Test
    fun parseEmptyStringIsNoRules() {
        assertEquals(emptySet<String>(), ProjectRules.parse(""))
        assertEquals(emptySet<String>(), ProjectRules.parse(";;;"))
    }

    @Test
    fun formatUsesCanonicalOrder() {
        assertEquals("sequential;children", ProjectRules.format(setOf("children", "sequential")))
    }

    @Test
    fun taskTokensSortAfterBooleansInStableStringOrder() {
        // Secondary key is the token string itself: 'task:10' < 'task:9' lexicographically.
        assertEquals(
            "children;task:10;task:9",
            ProjectRules.format(setOf("task:9", "children", "task:10")),
        )
    }

    @Test
    fun unknownTokensSurviveTheRoundTrip() {
        val unknown = "future-rule"
        val formatted = ProjectRules.format(setOf("children", unknown))
        assertEquals(listOf("children", unknown), formatted.split(";"))
        assertEquals(setOf("children", unknown), ProjectRules.parse(formatted))
    }

    @Test
    fun parseFormatIsStable() {
        val raw = "task:1;children;sequential"
        assertEquals(ProjectRules.format(ProjectRules.parse(raw)), ProjectRules.format(ProjectRules.parse(raw)))
    }

    @Test
    fun hasRuleIsTokenExact() {
        assertEquals(true, "sequential;children".hasRule("children"))
        assertEquals(false, "task:1234".hasRule("task"))
        assertEquals(false, "".hasRule("sequential"))
    }
}
