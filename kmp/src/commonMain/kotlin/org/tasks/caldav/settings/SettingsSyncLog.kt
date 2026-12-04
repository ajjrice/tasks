package org.tasks.caldav.settings

import org.tasks.time.DateTimeUtils2

/**
 * Debug-pane settings-sync log (M1d.3, DD7 rider + SPEC D4): a ring buffer of per-lane sync
 * events — one line per lane per pass plus warnings (hollow refs, G5 refusals, torn writes).
 *
 * Written from the sync dispatcher, read by the debug UI. Display-only data: concurrent appends
 * may lose a line, never corrupt state (single deque, no cross-line invariants).
 */
class SettingsSyncLog {

    enum class Level { INFO, WARN, ERROR }

    data class Line(val atMs: Long, val lane: String, val level: Level, val text: String)

    private val lines = ArrayDeque<Line>()

    fun info(lane: String, text: String) = add(lane, Level.INFO, text)

    fun warn(lane: String, text: String) = add(lane, Level.WARN, text)

    fun error(lane: String, text: String) = add(lane, Level.ERROR, text)

    /** Newest lines, oldest first. */
    fun snapshot(): List<Line> = lines.toList()

    private fun add(lane: String, level: Level, text: String) {
        lines.addLast(Line(DateTimeUtils2.currentTimeMillis(), lane, level, text))
        while (lines.size > MAX) lines.removeFirst()
    }

    companion object {
        const val MAX = 200
    }
}
