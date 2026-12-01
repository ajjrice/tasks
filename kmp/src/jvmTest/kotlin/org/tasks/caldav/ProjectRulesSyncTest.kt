package org.tasks.caldav

import org.tasks.caldav.iCalendar.Companion.applyLocal
import org.tasks.caldav.iCalendar.Companion.fromVtodo
import org.tasks.caldav.iCalendar.Companion.projectRules
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.icalendar.VTodo
import org.tasks.icalendar.parseVTodos
import org.tasks.icalendar.serialize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProjectRulesSyncTest {
    @Test
    fun propertySurvivesAnIcsParseWriteParseCycle() {
        val ics =
            "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//E//EN\r\n" +
                "BEGIN:VTODO\r\nUID:uuid-1\r\nSUMMARY:Battery project\r\n" +
                "X-TASKS-PROJECT-RULES:sequential;children\r\n" +
                "END:VTODO\r\nEND:VCALENDAR\r\n"

        val once = fromVtodo(ics)!!
        assertEquals("sequential;children", once.projectRules)

        val twice = parseVTodos(once.serialize()).single()
        assertEquals("sequential;children", twice.projectRules)
    }

    @Test
    fun applyLocalWritesPropertyAndMergeReadsItBack() {
        val task = Task().apply { projectRules = "children;task:42" }
        val vtodo = VTodo()
        vtodo.applyLocal(CaldavTask(calendar = "cal"), task)
        assertEquals("children;task:42", vtodo.projectRules)

        // remote -> local with a clean local copy: the rule lands on the task
        val incoming = Task()
        incoming.applyRemote(vtodo, local = null)
        assertEquals("children;task:42", incoming.projectRules)

        // local -> remote re-serialization keeps the property verbatim
        val outgoing = VTodo()
        outgoing.applyLocal(CaldavTask(calendar = "cal"), incoming)
        assertEquals("children;task:42", outgoing.projectRules)
        parseVTodos(outgoing.serialize()).single()
    }

    @Test
    fun absentPropertyYieldsEmptyRules() {
        val ics =
            "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//E//EN\r\n" +
                "BEGIN:VTODO\r\nUID:uuid-2\r\nSUMMARY:Plain\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"

        val vtodo = fromVtodo(ics)!!
        assertNull(vtodo.projectRules)

        val incoming = Task()
        incoming.applyRemote(vtodo, local = null)
        assertEquals("", incoming.projectRules)
    }

    @Test
    fun localWinsWhenLocalRulesDifferFromPushedCopy() {
        // The pushed (local) copy no longer matches the task: the user edited the
        // rules after the last push, so a stale remote value must not clobber them.
        val localRules = "children"
        val incoming = Task().apply { projectRules = localRules }
        incoming.applyRemote(vtodoWithRules("sequential"), vtodoWithRules("sequential"))
        assertEquals(localRules, incoming.projectRules, "local edit must win over the stale remote copy")
    }

    @Test
    fun remoteLandsWhenLocalCopyMatchesLocalTask() {
        val remoteRules = "sequential;children"
        val localRules = "sequential"

        val incoming = Task().apply { projectRules = localRules }
        incoming.applyRemote(vtodoWithRules(remoteRules), vtodoWithRules(localRules))
        assertEquals(remoteRules, incoming.projectRules)
    }

    @Test
    fun firstPropagationLandsWhenCachedCopyLacksPropertyAndTaskIsUnset() {
        // Regression (2026-12-01): the cached local copy has NO property (null) and the
        // task row is unset ("") — both mean "no rules", but null != "" made the merge
        // treat this as a local edit and silently drop the remote rules forever. This is
        // the first-propagation case: a rule set on device A never reached device B.
        val cached = VTodo() // no X-TASKS-PROJECT-RULES -> projectRules == null
        val incoming = Task() // projectRules defaults to ""
        incoming.applyRemote(vtodoWithRules("sequential;children"), cached)
        assertEquals("sequential;children", incoming.projectRules)
    }

    private fun vtodoWithRules(rules: String): VTodo =
        VTodo().also { it.projectRules = rules }
}
