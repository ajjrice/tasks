package org.tasks.notifications

/**
 * Ordering of the due-notification burst for both the shade stack and the voice
 * queue (SPEC-voice-ordering.md). Pure functions over plain data; the presenter
 * resolves the task tree (rootId/depth/rootTitle) because non-due ancestors are
 * invisible to the due set alone.
 */

/** Preference values for the primary sort axis (TasksPreferences.notification_order). */
object NotificationOrder {
    /** Most overdue first; priority breaks ties. */
    const val OVERDUE_FIRST = 0

    /** HIGH -> NONE; most overdue breaks ties within a priority band. */
    const val PRIORITY_FIRST = 1
}

/** Preference values for hierarchy grouping (TasksPreferences.notification_grouping). */
object NotificationGrouping {
    /** Flat list, primary axis only (previous behavior, made explicit). */
    const val OFF = 0

    /** Tasks sharing a top-level ancestor present as one drill-down block. */
    const val DRILL_DOWN = 1
}

/** Preference values for block-vs-block ranking (TasksPreferences.notification_group_order). */
object NotificationGroupOrder {
    /** The block containing the single most urgent task goes first. */
    const val MOST_URGENT_MEMBER = 0

    /** The block whose root task is most urgent goes first (undated root falls back). */
    const val GROUP_ROOT = 1
}

data class OrderingPreferences(
    val order: Int = NotificationOrder.OVERDUE_FIRST,
    val grouping: Int = NotificationGrouping.DRILL_DOWN,
    val groupOrder: Int = NotificationGroupOrder.MOST_URGENT_MEMBER,
    val snoozeUrgency: Boolean = true,
)

/**
 * One due notification, flattened from Task + alarm row + tree position.
 *
 * @param rootId top-level ancestor id (self when the task has no parent); resolved
 *   over the FULL tree by the presenter, so non-due project roots still group.
 * @param depth edges from the task up to [rootId] (root itself = 0).
 * @param rootTitle title of [rootId]; only needed when the root is not itself due —
 *   it becomes the voice-only block header. Null/blank = no header.
 */
data class OrderingEntry(
    val taskId: Long,
    val rootId: Long,
    val depth: Int,
    val rootTitle: String? = null,
    /** Task.Priority: HIGH=0 .. NONE=3 (lower sorts first under priority_first). */
    val priority: Int,
    val dueDate: Long,
    val snoozed: Boolean,
    /** Alarm row timestamp; fallback rank when the task carries no due date. */
    val alarmTime: Long,
)

/** A presentation slot: the task to present, plus a voice-only context header to
 *  read immediately before it (null = none). Headers are synthesized for a
 *  drill-down block whose context root is not itself due. */
data class OrderedEntry(
    val taskId: Long,
    val header: String?,
)

class NotificationOrdering(private val prefs: OrderingPreferences) {

    /**
     * Rank on the overdue axis: smaller = more overdue = earlier. A snoozed entry
     * with snooze-urgency on sorts before everything (deferred once — it is hot).
     * Effective due date is the task's own dueDate when it has one, else the alarm
     * timestamp.
     */
    private fun rank(entry: OrderingEntry): Long = when {
        entry.snoozed && prefs.snoozeUrgency -> 0L
        entry.dueDate > 0L -> entry.dueDate
        else -> entry.alarmTime
    }

    private val entryComparator: Comparator<OrderingEntry> = when (prefs.order) {
        NotificationOrder.PRIORITY_FIRST ->
            compareBy({ it.priority }, { rank(it) })
        else ->
            compareBy({ rank(it) }, { it.priority })
    }

    /**
     * Order the due burst. Grouped: partition by top-level ancestor, rank blocks by
     * the chosen group order (falling back to the best member), order within a
     * block breadth-first by tree depth (root first) then the flat comparator, and
     * interleave rootless singletons with blocks by their own best rank. Flat:
     * single comparator pass, no headers.
     */
    fun order(entries: List<OrderingEntry>): List<OrderedEntry> = when {
        entries.isEmpty() -> emptyList()
        prefs.grouping != NotificationGrouping.DRILL_DOWN ->
            entries.sortedWith(entryComparator).map { OrderedEntry(it.taskId, null) }
        else -> orderGrouped(entries)
    }

    private fun orderGrouped(entries: List<OrderingEntry>): List<OrderedEntry> {
        val blocks = entries
            .groupBy { it.rootId }
            .map { (root, members) ->
                val rootEntry = members.firstOrNull { it.taskId == root }
                // GROUP_ROOT ranks the block by its root task's own rank when the
                // root is itself due; otherwise (undated/absent root) fall back to
                // the most urgent member.
                val best = if (prefs.groupOrder == NotificationGroupOrder.GROUP_ROOT &&
                    rootEntry != null
                ) {
                    rootEntry
                } else {
                    members.minWith(entryComparator)
                }
                Block(
                    root = root,
                    members = members.sortedWith(byDepthThenComparator),
                    best = best,
                )
            }
        return blocks
            .sortedWith { a, b ->
                entryComparator.compare(a.best, b.best).takeIf { it != 0 }
                    ?: a.root.compareTo(b.root)
            }
            .flatMap { block -> present(block) }
    }

    private val byDepthThenComparator: Comparator<OrderingEntry> =
        compareBy({ it.depth }, { entryComparator.rankOf(it) })

    // Kotlin has no public Comparator.thenWith-by-value helper for computed keys in
    // this form; small extension keeps the comparator above readable.
    private fun Comparator<OrderingEntry>.rankOf(entry: OrderingEntry): Long = rank(entry)

    private data class Block(
        val root: Long,
        val members: List<OrderingEntry>,
        val best: OrderingEntry,
    )

    private fun present(block: Block): List<OrderedEntry> {
        // Voice-only header: the block root's title when the root is not itself one
        // of the due entries (a project with no alarm of its own). A block whose
        // root IS due reads the root normally — no duplicate. Blank titles skipped.
        val rootIsDue = block.members.any { it.taskId == block.root }
        val header = if (!rootIsDue) {
            block.members.firstNotNullOfOrNull { it.rootTitle }?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        return block.members.mapIndexed { index, entry ->
            OrderedEntry(entry.taskId, if (index == 0) header else null)
        }
    }
}
