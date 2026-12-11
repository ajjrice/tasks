package org.tasks.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeadlineTest {

    @Test
    fun watchedTextKeepsTheUnderlyingToString() {
        // Android's java.util.regex stringifies its CharSequence input, so a pattern
        // applied to a watched value matches `toString()` on that value. If Watched
        // kept the default identity toString ("org.tasks.api.Deadline$Watched@6f2e1c4")
        // every `matches` query on Android would search that identity string instead of
        // the task text - the regression this pins.
        val deadline = Deadline.after(60_000L)
        val watched = deadline.watch("P/ Phase change cooling neck loop")
        assertEquals("P/ Phase change cooling neck loop", watched.toString())
    }

    @Test
    fun watchedTextStillMatchesByContent() {
        val watched = Deadline.after(60_000L).watch("P/ Phase change cooling neck loop")
        assertTrue(Regex("cooling", setOf(RegexOption.IGNORE_CASE)).containsMatchIn(watched))
    }

    @Test
    fun noneDeadlinePassesTheTextThroughUnwatched() {
        val text = "some title"
        val passed = Deadline.none().watch(text)
        assertEquals(text, passed.toString())
    }
}
