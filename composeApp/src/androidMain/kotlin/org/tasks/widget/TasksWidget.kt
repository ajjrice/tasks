package org.tasks.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.RemoteViews
import androidx.core.widget.RemoteViewsCompat
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext.get
import org.tasks.MainActivity
import org.tasks.R
import org.tasks.data.dao.TaskDao
import org.tasks.extensions.estimateParcelSize
import org.tasks.extensions.setBackgroundColor
import org.tasks.extensions.setColorFilter
import org.tasks.extensions.setRipple
import org.tasks.filters.Filter
import org.tasks.filters.FilterPreferenceCodec
import org.tasks.filters.MyTasksFilter
import org.tasks.filters.key
import org.tasks.kmp.org.tasks.themes.ColorProvider
import org.tasks.preferences.QueryPreferences
import org.tasks.preferences.TasksPreferences
import org.tasks.service.UpgradeState
import org.tasks.themes.BaseTheme

/**
 * Ported from the legacy Hilt-injected widget provider. Receivers cannot use
 * constructor injection, so dependencies come from the Koin GlobalContext —
 * same pattern as the notification receivers (SPEC-android-notifications.md),
 * with goAsync() + runBlocking on a worker thread and UpgradeState gating so a
 * widget placed before DB migrations still renders.
 */
class TasksWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        Logger.d(tag = TAG) { "onUpdate appWidgetIds=${appWidgetIds.joinToString()}" }
        update(context, appWidgetIds.toList(), goAsync()) { appWidgetManager.getAppWidgetOptions(it) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        Logger.d(tag = TAG) { "onDeleted appWidgetIds=${appWidgetIds.joinToString()}" }
        Thread {
            try {
                runBlocking {
                    val tasksPreferences: TasksPreferences = get().get()
                    appWidgetIds.forEach { WidgetPreferences(tasksPreferences, it).delete() }
                }
            } catch (e: Exception) {
                Logger.e(tag = TAG) { "onDeleted cleanup failed: ${e.message}" }
            }
        }.apply { isDaemon = true }.start()
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        Logger.d(tag = TAG) { "onAppWidgetOptionsChanged appWidgetId=$appWidgetId" }
        update(context, listOf(appWidgetId), goAsync()) { newOptions }
    }

    companion object {
        private const val TAG = "TasksWidget"

        /**
         * W2 completion guard: widget id -> task whose checkbox tap only *armed*
         * the confirmation. In-memory on purpose — an app restart dropping the
         * pending confirmation is exactly the safety we want. The armed row renders
         * a green "Complete" chip; a second tap completes; [CONFIRM_TIMEOUT_MS]
         * later it reverts by itself.
         */
        internal val armedConfirmations = java.util.concurrent.ConcurrentHashMap<Int, Long>()
        internal val widgetScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
        )
        internal const val CONFIRM_TIMEOUT_MS = 8_000L
        private const val COMPACT_MAX = 275
        private val FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP

        /**
         * Re-render widgets. Called from receiver bodies (with a [pending]
         * goAsync result) and directly from the click trampoline / refresh
         * coordinator (no pending result, fire-and-forget worker thread).
         */
        fun update(
            context: Context,
            appWidgetIds: List<Int>,
            pending: android.content.BroadcastReceiver.PendingResult? = null,
            options: (Int) -> Bundle = { Bundle() },
        ) {
            Thread {
                try {
                    runBlocking {
                        get().get<UpgradeState>().awaitReady("Widget update")
                        appWidgetIds.forEach { id ->
                            WidgetRefreshCoordinator.withRefreshLock {
                                renderAndUpdate(context, id, options(id))
                            }
                        }
                    }
                } catch (e: Exception) {
                    Logger.e(tag = TAG) { "widget update aborted: ${e.message}" }
                } finally {
                    pending?.finish()
                }
            }.apply { isDaemon = true }.start()
        }

        /** Re-query + re-push one widget. Safe from any coroutine context. */
        suspend fun renderAndUpdate(context: Context, id: Int, options: Bundle = Bundle()) {
            try {
                val remoteViews = createWidget(context, id, options)
                Logger.d(tag = TAG) {
                    "Widget $id layout: ${Formatter.formatShortFileSize(context, remoteViews.estimateParcelSize().toLong())}"
                }
                AppWidgetManager.getInstance(context)
                    .updateAppWidget(id, remoteViews)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(tag = TAG) { "Widget $id update failed: ${e.message}" }
            }
        }

        /** All currently-placed widget ids, or empty when none are placed. */
        fun boundWidgetIds(context: Context): IntArray {
            val manager = AppWidgetManager.getInstance(context) ?: return IntArray(0)
            val component = ComponentName(context, TasksWidget::class.java)
            return manager.getAppWidgetIds(component) ?: IntArray(0)
        }

        private suspend fun createWidget(context: Context, id: Int, options: Bundle): RemoteViews {
            val tasksPreferences: TasksPreferences = get().get()
            val widgetPreferences = WidgetPreferences(tasksPreferences, id)
            val isDark = widgetIsDark(context)
            val themeSeed = widgetPreferences.color.takeIf { it != 0 } ?: ColorProvider.BLUE_500
            val themeColor = ColorProvider.themeColor(themeSeed, isDark)
            val backgroundColor =
                context.getColor(if (isDark) R.color.widget_background_dark else R.color.widget_background_light)
            val settings = widgetPreferences.getWidgetHeaderSettings(
                headerSpacingPx = context.resources.getDimension(R.dimen.widget_padding).toInt(),
                compactSpacingPx = (context.resources.displayMetrics.density * 4).toInt(),
                isDark = isDark,
                backgroundColor = backgroundColor,
            )
            if (options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) < COMPACT_MAX) {
                widgetPreferences.setCompact(true)
            }
            val filter = resolveFilter(tasksPreferences, widgetPreferences.filterId)
            // "Follow app settings" wiring: the widget's QueryPreferences delegate to
            // the app's own sort/group/visibility prefs (per-filter when the app has
            // per-list sort enabled, else global) while the widget flag is on.
            widgetPreferences.attachAppSort(
                global = get().get<QueryPreferences>(),
                perListSortEnabled = tasksPreferences.get(TasksPreferences.taskListPerListSort, false),
            )
            widgetPreferences.attachFilter(filter.key())
            Logger.d(tag = TAG) { "createWidget id=$id filter=$filter" }

            val remoteViews = RemoteViews(context.packageName, R.layout.scrollable_widget).apply {
                if (settings.showHeader) {
                    setViewVisibility(R.id.widget_header, View.VISIBLE)
                    setupHeader(context, settings, filter, id, themeColor.primaryColor, themeColor.onPrimaryColor)
                } else {
                    setViewVisibility(R.id.widget_header, View.GONE)
                }
                setBackgroundColor(
                    viewId = R.id.list_view,
                    color = settings.backgroundColor,
                    opacity = widgetPreferences.rowOpacity,
                )
                setBackgroundColor(
                    viewId = R.id.empty_view,
                    color = settings.backgroundColor,
                    opacity = widgetPreferences.footerOpacity,
                )
                setOnClickPendingIntent(R.id.empty_view, getOpenAppIntent(context, "open_list", id))
                setPendingIntentTemplate(R.id.list_view, getPendingIntentTemplate(context))
            }

            val builder = TasksWidgetBuilder(
                widgetPreferences = widgetPreferences,
                filter = filter,
                context = context,
                widgetId = id,
                taskDao = get().get(),
                chipProvider = WidgetChipProvider(context, get().get()),
                headerFormatter = get().get(),
                armedTaskId = armedConfirmations[id],
            )
            val items = builder.buildItems()
            RemoteViewsCompat.setRemoteAdapter(
                context = context,
                remoteViews = remoteViews,
                appWidgetId = id,
                viewId = R.id.list_view,
                items = items,
            )
            return remoteViews
        }

        /** Stored widget filter, else the user's default list, else My Tasks. */
        private suspend fun resolveFilter(tasksPreferences: TasksPreferences, stored: String?): Filter {
            val codec: FilterPreferenceCodec = get().get()
            codec.decode(stored)?.let { return it }
            codec.decode(tasksPreferences.get(TasksPreferences.defaultList, ""))?.let { return it }
            return MyTasksFilter.create()
        }

        private fun RemoteViews.setupHeader(
            context: Context,
            settings: WidgetPreferences.WidgetHeaderSettings,
            filter: Filter,
            id: Int,
            primaryColor: Int,
            onPrimaryColor: Int,
        ) {
            setBackgroundColor(
                viewId = R.id.widget_header,
                color = primaryColor,
                opacity = settings.headerOpacity,
            )
            val hPad = context.resources.getDimension(R.dimen.widget_padding).toInt()
            val vPad = settings.headerSpacing
            setupButton(
                viewId = R.id.widget_change_list,
                enabled = settings.showMenu,
                color = onPrimaryColor,
                vPad = vPad,
                hPad = hPad,
                dark = settings.isDark,
                onClick = getOpenAppIntent(context, "change_list", id),
            )
            setupButton(
                viewId = R.id.widget_reconfigure,
                enabled = settings.showSettings,
                color = onPrimaryColor,
                vPad = vPad,
                hPad = hPad,
                dark = settings.isDark,
                onClick = getSettingsIntent(context, id),
            )
            setupButton(
                viewId = R.id.widget_button,
                enabled = filter.isWritable,
                color = onPrimaryColor,
                vPad = vPad,
                hPad = hPad,
                dark = settings.isDark,
                onClick = getNewTaskIntent(context, filter, id),
            )

            setViewPadding(R.id.widget_title, if (settings.showMenu) 0 else hPad, vPad, 0, vPad)
            setTextColor(R.id.widget_title, onPrimaryColor)
            setOnClickPendingIntent(R.id.widget_title, getOpenAppIntent(context, "open_list", id))
            setTextViewText(
                R.id.widget_title,
                if (settings.showTitle) filter.title else null,
            )
        }

        private fun RemoteViews.setupButton(
            viewId: Int,
            enabled: Boolean,
            color: Int,
            vPad: Int,
            hPad: Int,
            dark: Boolean,
            onClick: PendingIntent,
        ) {
            if (enabled) {
                setViewVisibility(viewId, View.VISIBLE)
                setColorFilter(viewId, color)
                setViewPadding(viewId, hPad, vPad, hPad, vPad)
                setRipple(viewId, dark)
                setOnClickPendingIntent(viewId, onClick)
            } else {
                setViewVisibility(viewId, View.GONE)
            }
        }

        private fun getPendingIntentTemplate(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, WidgetClickActivity::class.java),
                if (Build.VERSION.SDK_INT >= 31) {
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                },
            )

        private fun getOpenAppIntent(context: Context, action: String, widgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
            intent.flags = FLAGS
            intent.action = action
            return PendingIntent.getActivity(
                context,
                widgetId,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        /** Gear tap: opens the widget's own settings activity (legacy-style, no app trip). */
        private fun getSettingsIntent(context: Context, widgetId: Int): PendingIntent {
            val intent = Intent(context, WidgetSettingsActivity::class.java)
                .putExtra(WidgetSettingsActivity.EXTRA_WIDGET, widgetId)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            return PendingIntent.getActivity(
                context,
                widgetId,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        private fun getNewTaskIntent(context: Context, filter: Filter, widgetId: Int): PendingIntent {
            val encoded = runBlocking { get().get<FilterPreferenceCodec>().encode(filter) }
            // Quick-add: a focused text field floats over the launcher instead of
            // opening the app (WidgetQuickAddActivity). The encoded filter still
            // rides along so the new task lands in this widget's list.
            val intent = Intent(context, WidgetQuickAddActivity::class.java)
                .putExtra(WidgetQuickAddActivity.EXTRA_WIDGET, widgetId)
                .putExtra(MainActivity.EXTRA_WIDGET_NEW_TASK, encoded.orEmpty())
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            intent.action = "new_task"
            return PendingIntent.getActivity(
                context,
                widgetId,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}

/** LIGHT/DARK/BLACK pin the widget; SYSTEM_DEFAULT/WALLPAPER follow the system. */
internal fun widgetIsDark(context: Context): Boolean {
    val theme: Int = runBlocking {
        (get().get<TasksPreferences>()).get(TasksPreferences.theme, BaseTheme.DEFAULT)
    }
    val nightMode = context.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK
    return when (theme) {
        BaseTheme.LIGHT -> false
        BaseTheme.BLACK, BaseTheme.DARK -> true
        else -> nightMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
}
