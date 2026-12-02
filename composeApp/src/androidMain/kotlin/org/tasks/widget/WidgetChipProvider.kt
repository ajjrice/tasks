package org.tasks.widget

import android.content.Context
import android.widget.RemoteViews
import androidx.annotation.ColorInt
import org.tasks.R
import org.tasks.compose.chips.ChipDataProvider
import org.tasks.data.TaskContainer
import org.tasks.data.entity.Task
import org.tasks.data.isHidden
import org.tasks.extensions.setColorFilter
import org.tasks.filters.CaldavFilter
import org.tasks.filters.Filter
import org.tasks.filters.PlaceFilter
import org.tasks.filters.TagFilter
import org.tasks.kmp.formatNumber
import org.tasks.kmp.org.tasks.time.DateFormatter
import org.tasks.themes.chipColors
import org.tasks.time.startOfDay

/**
 * Ported from the legacy widget chip provider. Difference from legacy: custom
 * list icons (WidgetIconProvider content-uri path) are not ported yet — chips
 * always render the default icon. W2 can add icon uris back.
 */
class WidgetChipProvider(
    private val context: Context,
    private val chipListCache: ChipDataProvider,
) {
    var isDark = false

    fun getSubtaskChip(task: TaskContainer): RemoteViews {
        return newChip().apply {
            setTextViewText(R.id.chip_text, formatNumber(task.chipCount))
            setImageViewResource(
                R.id.chip_icon,
                if (task.isCollapsed) {
                    R.drawable.ic_keyboard_arrow_down_black_24dp
                } else {
                    R.drawable.ic_keyboard_arrow_up_black_24dp
                },
            )
        }
    }

    fun getStartDateChip(
        task: TaskContainer,
        showFullDate: Boolean,
        sortByStartDate: Boolean,
        dateFormatter: DateFormatter,
    ): RemoteViews? {
        return if (task.task.isHidden) {
            val time = if (sortByStartDate && task.sortGroup?.startOfDay() == task.task.hideUntil.startOfDay()) {
                task.task.hideUntil
                    .takeIf { Task.hasDueTime(it) }
                    ?.let { dateFormatter.time(it) }
                    ?: return null
            } else {
                dateFormatter.relativeDateTime(
                    task.task.hideUntil,
                    alwaysDisplayFullDate = showFullDate,
                )
            }
            newChip().apply {
                setTextViewText(R.id.chip_text, time)
                setImageViewResource(R.id.chip_icon, R.drawable.ic_pending_actions_24px)
            }
        } else {
            null
        }
    }

    fun getListChip(filter: Filter, task: TaskContainer): RemoteViews? {
        return if (filter is CaldavFilter) {
            null
        } else {
            task.caldav
                ?.let { chipListCache.getCaldavList(it) }
                ?.let { newChip(it, R.drawable.ic_list_24px) }
        }
    }

    fun getPlaceChip(filter: Filter, task: TaskContainer): RemoteViews? {
        task.location
            ?.takeIf { filter !is PlaceFilter || it.place != filter.place }
            ?.let { return newChip(PlaceFilter(it.place), R.drawable.ic_outline_place_24px) }
        return null
    }

    fun getTagChips(filter: Filter, task: TaskContainer): List<RemoteViews> {
        val tags = task.tagsString?.split(",")?.toHashSet() ?: return emptyList()
        if (filter is TagFilter) {
            tags.remove(filter.uuid)
        }
        return tags
            .mapNotNull(chipListCache::getTag)
            .sortedBy(TagFilter::title)
            .map { newChip(it, R.drawable.ic_outline_label_24px) }
    }

    private fun newChip(filter: Filter, defaultIcon: Int) =
        newChip(filter.tint).apply {
            setTextViewText(R.id.chip_text, filter.title)
            setImageViewResource(R.id.chip_icon, defaultIcon)
        }

    private fun newChip(@ColorInt color: Int = 0) =
        RemoteViews(context.packageName, R.layout.widget_chip).apply {
            val seedColor = if (color == 0) {
                context.getColor(org.tasks.kmp.R.color.grey_300)
            } else {
                color
            }
            val colors = chipColors(seedColor, isDark)
            setColorFilter(R.id.chip_icon, colors.contentColor)
            setColorFilter(R.id.chip_background, colors.backgroundColor)
            setTextColor(R.id.chip_text, colors.contentColor)
        }
}
