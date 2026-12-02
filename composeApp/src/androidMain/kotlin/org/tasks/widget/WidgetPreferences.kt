package org.tasks.widget

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.todoroo.astrid.core.SortHelper
import kotlinx.coroutines.runBlocking
import org.tasks.preferences.QueryPreferences
import org.tasks.preferences.TasksPreferences

/**
 * Per-home-screen-widget settings, ported from the legacy widget Preferences
 * (which keyed legacy string-resource names + widget id in SharedPreferences).
 * Backed here by the shared TasksPreferences DataStore with a
 * "widget_<id>_" key prefix; deleting a widget drops its keys (see [delete]).
 *
 * Property access uses runBlocking, mirroring DataStoreQueryPreferences: widget
 * updates always run off the main thread (AppWidgetProvider goAsync / scope).
 */
class WidgetPreferences(
    private val tasksPreferences: TasksPreferences,
    val widgetId: Int,
) : QueryPreferences {

    data class WidgetHeaderSettings(
        val showHeader: Boolean,
        val showTitle: Boolean,
        val showSettings: Boolean,
        val showMenu: Boolean,
        val color: Int,
        val backgroundColor: Int,
        val headerOpacity: Int,
        val headerSpacing: Int,
        val isDark: Boolean,
    )

    data class WidgetRowSettings(
        val showFullTaskTitle: Boolean,
        val showCheckboxes: Boolean,
        val showDescription: Boolean,
        val showFullDescription: Boolean,
        val showDividers: Boolean,
        val showSubtaskChips: Boolean,
        val showStartChips: Boolean,
        val showPlaceChips: Boolean,
        val showListChips: Boolean,
        val showTagChips: Boolean,
        val vPad: Int,
        val textSize: Float,
        val showFullDate: Boolean,
        val compact: Boolean,
        val groupMode: Int,
        val dueDatePosition: Int,
        val isDark: Boolean,
    ) {
        val showDueDates get() = dueDatePosition != 2
        val endDueDate get() = dueDatePosition != 1
    }

    // ---- QueryPreferences (per-widget sort/group state) ------------------

    override var sortMode: Int by pref(intKeys("sort_mode"), SortHelper.SORT_DUE)
    override var groupMode: Int by pref(intKeys("group_mode"), SortHelper.SORT_DUE)
    override var completedMode: Int by pref(intKeys("completed_mode"), SortHelper.SORT_AUTO)
    override var subtaskMode: Int by pref(intKeys("subtask_mode"), SortHelper.SORT_MANUAL)
    override var isManualSort: Boolean by pref(boolKeys("sort_manual"), false)
    override var isAstridSort: Boolean by pref(boolKeys("sort_astrid"), false)
    override var sortAscending: Boolean by pref(boolKeys("sort_ascending"), true)
    override var groupAscending: Boolean by pref(boolKeys("group_ascending"), true)
    override var completedAscending: Boolean by pref(boolKeys("completed_ascending"), false)
    override var subtaskAscending: Boolean by pref(boolKeys("subtask_ascending"), false)
    override var showHidden: Boolean by pref(boolKeys("show_hidden"), false)
    override var showCompleted: Boolean by pref(boolKeys("show_completed"), false)
    override var showCompletedSubtasks: Boolean by pref(boolKeys("show_completed_subtasks"), true)
    // Widgets predate the blocked-visibility toggle; always show blocked rows.
    override var showBlocked: Boolean = true
    override val alwaysDisplayFullDate: Boolean = false
    override var completedTasksAtBottom: Boolean by pref(boolKeys("completed_at_bottom"), true)

    // ---- widget-specific state -------------------------------------------

    var filterId: String?
        get() = runBlocking { tasksPreferences.get(stringKeys("filter"), "") }.ifBlank { null }
        set(value) = runBlocking { tasksPreferences.set(stringKeys("filter"), value.orEmpty()) }

    var themeIndex: Int
        get() = runBlocking { tasksPreferences.get(intKeys("theme"), 3) }
        set(value) = runBlocking { tasksPreferences.set(intKeys("theme"), value) }

    var color: Int
        get() = runBlocking { tasksPreferences.get(intKeys("color_v2"), 0) }
        set(value) = runBlocking { tasksPreferences.set(intKeys("color_v2"), value) }

    fun setCompact(compact: Boolean) =
        runBlocking { tasksPreferences.set(boolKeys("compact"), compact) }

    val headerOpacity: Int get() = percentToAlpha(int("header_opacity", 100))
    val footerOpacity: Int get() = percentToAlpha(int("footer_opacity", 100))
    val rowOpacity: Int get() = percentToAlpha(int("opacity", 100))

    var collapsed: Set<Long>
        get() = runBlocking { tasksPreferences.get(stringKeys("collapsed"), "") }
            .split(',')
            .mapNotNull { it.trim().toLongOrNull() }
            .toSet()
        set(value) = runBlocking {
            tasksPreferences.set(stringKeys("collapsed"), value.joinToString(","))
        }

    fun getWidgetHeaderSettings(headerSpacingPx: Int, compactSpacingPx: Int, isDark: Boolean, backgroundColor: Int) =
        WidgetHeaderSettings(
            showHeader = bool("show_header", true),
            showTitle = bool("show_title", true),
            showSettings = bool("show_settings", false),
            showMenu = bool("show_menu", true),
            color = color,
            backgroundColor = backgroundColor,
            headerOpacity = headerOpacity,
            headerSpacing = spacing(int("header_spacing", 0), headerSpacingPx, compactSpacingPx),
            isDark = isDark,
        )

    fun getWidgetListSettings(
        rowSpacingPx: Int,
        compactSpacingPx: Int,
        isDark: Boolean,
        textSizeDefaultSp: Float = 16f,
    ) = WidgetRowSettings(
        showFullTaskTitle = bool("show_full_task_title", false),
        showCheckboxes = bool("show_checkboxes", true),
        showDescription = bool("show_description", true),
        showFullDescription = bool("show_full_description", false),
        showDividers = bool("show_dividers", true),
        showSubtaskChips = bool("show_subtasks", true),
        showStartChips = bool("show_start_dates", true),
        showPlaceChips = bool("show_places", true),
        showListChips = bool("show_lists", true),
        showTagChips = bool("show_tags", true),
        vPad = spacing(int("spacing", 0), rowSpacingPx, compactSpacingPx),
        textSize = runBlocking { tasksPreferences.get(floatKeys("font_size"), textSizeDefaultSp) },
        showFullDate = false,
        compact = bool("compact", false),
        groupMode = groupMode,
        dueDatePosition = int("due_date_position", 0),
        isDark = isDark,
    )

    fun delete() {
        runBlocking { tasksPreferences.removeByPrefix(prefix) }
    }

    // ---- plumbing ---------------------------------------------------------

    private val prefix get() = "widget_${widgetId}_"

    private fun bool(key: String, default: Boolean) =
        runBlocking { tasksPreferences.get(boolKeys(key), default) }

    private fun int(key: String, default: Int) =
        runBlocking { tasksPreferences.get(intKeys(key), default) }

    private fun boolKeys(key: String) = booleanPreferencesKey(prefix + key)
    private fun intKeys(key: String) = intPreferencesKey(prefix + key)
    private fun floatKeys(key: String) = floatPreferencesKey(prefix + key)
    private fun stringKeys(key: String) = stringPreferencesKey(prefix + key)

    private fun percentToAlpha(percent: Int) = (percent / 100.0 * 255.0).toInt()

    private fun spacing(mode: Int, normalPx: Int, compactPx: Int): Int = when (mode) {
        0 -> normalPx
        1 -> compactPx
        else -> 0
    }

    private inline fun <reified T> pref(
        key: androidx.datastore.preferences.core.Preferences.Key<T>,
        defaultValue: T,
    ) = object : kotlin.properties.ReadWriteProperty<Any?, T> {
        private var cached: T? = null

        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): T {
            if (cached == null) {
                cached = runBlocking { tasksPreferences.get(key, defaultValue) }
            }
            return cached!!
        }

        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: T) {
            cached = value
            runBlocking { tasksPreferences.set(key, value) }
        }
    }
}
