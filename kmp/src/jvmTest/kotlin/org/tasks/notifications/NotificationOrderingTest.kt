package org.tasks.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationOrderingTest {

    private fun entry(
        id: Long,
        root: Long = id,
        depth: Int = 0,
        rootTitle: String? = null,
        priority: Int = 3,
        dueDate: Long = 0L,
        snoozed: Boolean = false,
        alarmTime: Long = 1_000L,
    ) = OrderingEntry(id, root, depth, rootTitle, priority, dueDate, snoozed, alarmTime)

    private fun ids(order: List<OrderedEntry>) = order.map { it.taskId }

    @Test
    fun `flat mode sorts most overdue first`() {
        val ordering = NotificationOrdering(OrderingPreferences(grouping = NotificationGrouping.OFF))
        val out = ordering.order(
            listOf(
                entry(1, dueDate = 300),
                entry(2, dueDate = 100),
                entry(3, dueDate = 200),
            ),
        )
        assertEquals(listOf(2L, 3L, 1L), ids(out))
        assertEquals(listOf(null, null, null), out.map { it.header })
    }

    @Test
    fun `flat priority mode bands before overdue`() {
        val ordering = NotificationOrdering(
            OrderingPreferences(order = NotificationOrder.PRIORITY_FIRST, grouping = NotificationGrouping.OFF),
        )
        val out = ordering.order(
            listOf(
                entry(1, priority = 3, dueDate = 1),   // NONE, very overdue
                entry(2, priority = 0, dueDate = 900), // HIGH, barely overdue
                entry(3, priority = 0, dueDate = 100), // HIGH, more overdue
            ),
        )
        assertEquals(listOf(3L, 2L, 1L), ids(out))
    }

    @Test
    fun `snooze urgency pins snoozed entry to the front and off sorts normally`() {
        val entries = listOf(
            entry(1, dueDate = 50),
            entry(2, dueDate = 500, snoozed = true, alarmTime = 500),
        )
        val on = NotificationOrdering(OrderingPreferences(grouping = NotificationGrouping.OFF))
        assertEquals(listOf(2L, 1L), ids(on.order(entries)))
        val off = NotificationOrdering(
            OrderingPreferences(grouping = NotificationGrouping.OFF, snoozeUrgency = false),
        )
        assertEquals(listOf(1L, 2L), ids(off.order(entries)))
    }

    @Test
    fun `drill down keeps a project's tasks together behind its most urgent peer`() {
        // Kitchen (root=10,"Kitchen"): two children. Errand (root=20) sits between
        // them on the flat axis. Most-urgent-member ranking: kitchen's best member
        // (110) beats the errand (120), so the whole kitchen block moves up and
        // stays together — the errand never splits it.
        val ordering = NotificationOrdering(OrderingPreferences())
        val out = ordering.order(
            listOf(
                entry(1, root = 10, depth = 1, rootTitle = "Kitchen", dueDate = 150),
                entry(2, root = 20, dueDate = 120),
                entry(3, root = 10, depth = 2, rootTitle = "Kitchen", dueDate = 110),
            ),
        )
        assertEquals(listOf(1L, 3L, 2L), ids(out))
        // Kitchen block carries the synthesized header on its first entry only.
        assertEquals(listOf("Kitchen", null, null), out.map { it.header })
    }

    @Test
    fun `block whose root is due reads the root first with no header`() {
        val ordering = NotificationOrdering(OrderingPreferences())
        val out = ordering.order(
            listOf(
                entry(10, rootTitle = "Kitchen", dueDate = 400, priority = 3),
                entry(1, root = 10, depth = 1, rootTitle = "Kitchen", dueDate = 100),
                entry(20, dueDate = 150),
            ),
        )
        // Kitchen block wins on its member at 100 (most urgent member).
        assertEquals(listOf(10L, 1L, 20L), ids(out))
        assertEquals(listOf(null, null, null), out.map { it.header })
    }

    @Test
    fun `within a block depth beats the flat comparator (breadth-first drill)`() {
        val ordering = NotificationOrdering(OrderingPreferences())
        val out = ordering.order(
            listOf(
                entry(3, root = 10, depth = 2, rootTitle = "P", dueDate = 10),  // grandchild, most overdue
                entry(1, root = 10, depth = 1, rootTitle = "P", dueDate = 300), // child
            ),
        )
        assertEquals(listOf(1L, 3L), ids(out))
    }

    @Test
    fun `group order by root ranks blocks by the root task itself`() {
        val prefs = OrderingPreferences(groupOrder = NotificationGroupOrder.GROUP_ROOT)
        val ordering = NotificationOrdering(prefs)
        val out = ordering.order(
            listOf(
                entry(10, dueDate = 900),                                 // root A: barely overdue
                entry(1, root = 10, depth = 1, dueDate = 910),            // member of A
                entry(20, dueDate = 100),                                 // root B: very overdue
                entry(2, root = 20, depth = 1, dueDate = 120),            // member of B
            ),
        )
        // Block B (root 100) leads both blocks even though A also has members; and A
        // leads on its root's rank, not member 1's 910 vs B's members.
        assertEquals(listOf(20L, 2L, 10L, 1L), ids(out))
    }

    @Test
    fun `undated root falls back to most urgent member under group-root mode`() {
        val ordering = NotificationOrdering(
            OrderingPreferences(groupOrder = NotificationGroupOrder.GROUP_ROOT),
        )
        val out = ordering.order(
            listOf(
                entry(1, root = 10, depth = 1, rootTitle = "P", dueDate = 50), // root 10 not due
                entry(20, dueDate = 100),
            ),
        )
        assertEquals(listOf(1L, 20L), ids(out))
        assertEquals("P", out.first().header)
    }

    @Test
    fun `blank root title produces no header`() {
        val ordering = NotificationOrdering(OrderingPreferences())
        val out = ordering.order(
            listOf(entry(1, root = 10, depth = 1, rootTitle = "  ", dueDate = 1)),
        )
        assertEquals(listOf(null), out.map { it.header })
    }

    @Test
    fun `lone task with no ancestors gets no header and sorts flat`() {
        val ordering = NotificationOrdering(OrderingPreferences())
        val out = ordering.order(listOf(entry(1, dueDate = 1), entry(2, dueDate = 2)))
        assertEquals(listOf(1L, 2L), ids(out))
        assertEquals(listOf(null, null), out.map { it.header })
    }

    @Test
    fun `separator prefixes every item when grouping is off`() {
        val ordering = NotificationOrdering(
            OrderingPreferences(grouping = NotificationGrouping.OFF, separator = "and then..."),
        )
        val out = ordering.order(listOf(entry(1, dueDate = 1), entry(2, dueDate = 2)))
        assertEquals(listOf(null, "and then..."), out.map { it.separator })
    }

    @Test
    fun `separator prefixes each block after the first but never its first block`() {
        val ordering = NotificationOrdering(OrderingPreferences(separator = "next up"))
        val out = ordering.order(
            listOf(
                entry(1, root = 10, depth = 1, rootTitle = "Kitchen", dueDate = 1),
                entry(2, root = 20, depth = 1, rootTitle = "Garden", dueDate = 2),
                entry(3, root = 20, depth = 1, rootTitle = "Garden", dueDate = 3),
            ),
        )
        // Block 1 (Kitchen): no separator on its lead. Block 2 (Garden): separator
        // on its lead only, never on the intra-block second member.
        assertEquals(listOf(1L, 2L, 3L), ids(out))
        assertEquals(listOf(null, "next up", null), out.map { it.separator })
    }

    @Test
    fun `empty separator disables all voice gaps`() {
        val ordering = NotificationOrdering(
            OrderingPreferences(grouping = NotificationGrouping.OFF, separator = ""),
        )
        val out = ordering.order(listOf(entry(1, dueDate = 1), entry(2, dueDate = 2)))
        assertEquals(listOf(null, null), out.map { it.separator })
    }
}
