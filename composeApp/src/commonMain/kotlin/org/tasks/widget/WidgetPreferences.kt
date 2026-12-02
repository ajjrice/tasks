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
            showSettings = bool("show_settings", true),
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

    // W2: completion guard (Alex: home-screen mis-taps complete tasks too easily).
    // Default ON: the first checkbox tap only arms the confirmation chip; the second tap
    // completes. Per-widget, so a deliberate inbox sweep can opt out.
    var completionGuard: Boolean
        get() = bool("completion_guard", true)
        set(value) = runBlocking { tasksPreferences.set(boolKeys("completion_guard"), value) }

    // Settings-pane surface: typed access by bare key name (the "widget_<id>_" prefix is
    // applied by the key helpers), mirroring how the getters above read the same keys.
    suspend fun readBoolean(key: String, default: Boolean): Boolean =
        tasksPreferences.get(boolKeys(key), default)

    suspend fun readInt(key: String, default: Int): Int =
        tasksPreferences.get(intKeys(key), default)

    suspend fun readFloat(key: String, default: Float): Float =
        tasksPreferences.get(floatKeys(key), default)

    suspend fun readString(key: String, default: String): String =
        tasksPreferences.get(stringKeys(key), default)

    suspend fun writeBoolean(key: String, value: Boolean) =
        tasksPreferences.set(boolKeys(key), value)

    suspend fun writeInt(key: String, value: Int) =
        tasksPreferences.set(intKeys(key), value)

    suspend fun writeFloat(key: String, value: Float) =
        tasksPreferences.set(floatKeys(key), value)

    suspend fun setFilterEncoded(encoded: String) =
        tasksPreferences.set(stringKeys("filter"), encoded)

    /**
     * Snapshot of everything the W2 settings pane edits, loaded with the same
     * defaults the render path uses so the pane never shows a value the widget
     * is not honouring. Saving writes every field back under the bare keys.
     */
    data class WidgetSettingsState(
        val filterEncoded: String,
        val showTitle: Boolean,
        val showMenu: Boolean,
        val showSettings: Boolean,
        val showCheckboxes: Boolean,
        val showDescription: Boolean,
        val showDividers: Boolean,
        val showSubtasks: Boolean,
        val showStartDates: Boolean,
        val showPlaces: Boolean,
        val showLists: Boolean,
        val showTags: Boolean,
        val completionGuard: Boolean,
        val textSizeSp: Float,
        val spacingMode: Int,
        val headerOpacity: Int,
        val rowOpacity: Int,
        val footerOpacity: Int,
    )

    suspend fun loadSettingsState(defaultTextSizeSp: Float = 16f): WidgetSettingsState =
        WidgetSettingsState(
            filterEncoded = readString("filter", ""),
            showTitle = readBoolean("show_title", true),
            showMenu = readBoolean("show_menu", true),
            showSettings = readBoolean("show_settings", true),
            showCheckboxes = readBoolean("show_checkboxes", true),
            showDescription = readBoolean("show_description", true),
            showDividers = readBoolean("show_dividers", true),
            showSubtasks = readBoolean("show_subtasks", true),
            showStartDates = readBoolean("show_start_dates", true),
            showPlaces = readBoolean("show_places", true),
            showLists = readBoolean("show_lists", true),
            showTags = readBoolean("show_tags", true),
            completionGuard = readBoolean("completion_guard", true),
            textSizeSp = readFloat("font_size", defaultTextSizeSp),
            spacingMode = readInt("spacing", 0),
            headerOpacity = readInt("header_opacity", 100),
            rowOpacity = readInt("opacity", 100),
            footerOpacity = readInt("footer_opacity", 100),
        )

    suspend fun saveSettingsState(s: WidgetSettingsState) {
        writeBoolean("show_title", s.showTitle)
        writeBoolean("show_menu", s.showMenu)
        writeBoolean("show_settings", s.showSettings)
        writeBoolean("show_checkboxes", s.showCheckboxes)
        writeBoolean("show_description", s.showDescription)
        writeBoolean("show_dividers", s.showDividers)
        writeBoolean("show_subtasks", s.showSubtasks)
        writeBoolean("show_start_dates", s.showStartDates)
        writeBoolean("show_places", s.showPlaces)
        writeBoolean("show_lists", s.showLists)
        writeBoolean("show_tags", s.showTags)
        writeBoolean("completion_guard", s.completionGuard)
        writeFloat("font_size", s.textSizeSp)
        writeInt("spacing", s.spacingMode)
        writeInt("header_opacity", s.headerOpacity)
        writeInt("opacity", s.rowOpacity)
        writeInt("footer_opacity", s.footerOpacity)
    }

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
