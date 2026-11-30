package org.tasks.data

/**
 * Token grammar for `tasks.projectRules` / CalDAV `X-TASKS-PROJECT-RULES`
 * (see SPEC-sequential-projects, worktree root).
 *
 * Wire form: tokens joined by `;` — e.g. `sequential;children` or
 * `children;task:7f3c2a10-…`. Parsing is lenient: blanks and duplicates are
 * dropped. Unknown tokens are **kept verbatim** in the formatted string
 * (forward compat: older clients must pass newer rule sets through untouched),
 * but the predicates act on the known tokens only.
 */
object ProjectRules {
    const val SEQUENTIAL = "sequential"
    const val CHILDREN = "children"

    private const val TASK_PREFIX = "task:"
    private const val SEPARATOR = ";"

    /** Splits the wire form into a de-duplicated token set. */
    fun parse(raw: String): Set<String> =
        raw.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Joins tokens in canonical order (fixed, deterministic — equality-safe). */
    fun format(tokens: Set<String>): String =
        tokens.sortedWith(compareBy({ orderKey(it) }, { it })).joinToString(SEPARATOR)

    private fun orderKey(token: String): Int = when {
        token == SEQUENTIAL -> 0
        token == CHILDREN -> 1
        token.startsWith(TASK_PREFIX) -> 2
        else -> 3
    }
}

/** @see ProjectRules.parse */
fun String.hasRule(token: String): Boolean =
    ProjectRules.parse(this).contains(token)
