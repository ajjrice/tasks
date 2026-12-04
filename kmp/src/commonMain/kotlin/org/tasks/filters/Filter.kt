package org.tasks.filters

import androidx.compose.runtime.Stable
import co.touchlab.kermit.Logger
import org.tasks.CommonParcelable
import org.tasks.data.NO_COUNT
import org.tasks.data.NO_ORDER
import org.tasks.data.entity.CaldavCalendar


@Stable
abstract class Filter : FilterListItem, CommonParcelable {
    open val valuesForNewTasks: String?
        get() = null
    abstract val sql: String?
    open val icon: String?
        get() = null
    abstract val title: String
    open val tint: Int
        get() = 0
    @Deprecated("Remove this")
    open val count: Int
        get() = NO_COUNT
    open val order: Int
        get() = NO_ORDER
    override val itemType: FilterListItem.Type
        get() = FilterListItem.Type.ITEM
    open val isReadOnly: Boolean
        get() = false
    val isWritable: Boolean
        get() = !isReadOnly

    open fun supportsManualSort(): Boolean = false
    open fun supportsHiddenTasks(): Boolean = true
    open fun supportsSubtasks(): Boolean = true
    open fun supportsSorting(): Boolean = true
    open fun disableHeaders(): Boolean = !supportsSorting()

    /**
     * The filter whose sort identity the list query machinery treats this as.
     * [org.tasks.data.TaskListQuery] picks the pane's ordering strategy from
     * the filter's type and sort capabilities, so SQL-narrowing wrappers
     * (e.g. [PickSearchFilter]) must present the wrapped list's identity -
     * otherwise the pane re-sorts to the generic strategy the moment the
     * wrapper takes over the query. Plain filters are their own identity.
     */
    open val sortIdentity: Filter
        get() = this

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Filter) return false
        return areItemsTheSame(other)
    }

    override fun hashCode(): Int = key().hashCode()
}

fun Filter.key(): String = when (this) {
    // uuid once the row has one (settings-sync DD3); local-id form only for pre-migration
    // in-memory rows — Upgrade_15_15_1 rekeys their DataStore entries on app start
    is CustomFilter -> filter.uuid?.let { "custom_$it" } ?: "custom_${id}"
    is CaldavFilter -> calendar.filterPreferencesKey()
    is PlaceFilter -> "place_${place.uid}"
    is TagFilter -> "tag_${tagData.remoteId}"
    is MyTasksFilter -> "builtin_my_tasks"
    is PickAllFilter -> "builtin_pick_all"
    is TodayFilter -> "builtin_today"
    is RecentlyModifiedFilter -> "builtin_recently_modified"
    is TimerFilter -> "builtin_timer"
    is SnoozedFilter -> "builtin_snoozed"
    is NotificationsFilter -> "builtin_notifications"
    is SearchFilter -> "builtin_search"
    is PickSearchFilter -> "builtin_pick_search"
    is EmptyFilter -> "builtin_empty"
    is DebugFilter -> title
    else -> {
        Logger.w { "Unexpected filter type: ${this::class.simpleName}" }
        "unknown_${sql.hashCode()}"
    }
}

fun CaldavCalendar.filterPreferencesKey(): String = "list_${account}_${uuid}"
