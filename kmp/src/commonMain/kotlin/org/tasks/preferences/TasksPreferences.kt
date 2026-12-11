package org.tasks.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import org.tasks.sync.SyncSource

class PreferencesSnapshot(private val preferences: Preferences) {
    fun <T> get(key: Preferences.Key<T>, defaultValue: T): T = preferences[key] ?: defaultValue

    /** Stored value or null — lane enumeration distinguishes absent (inherit) from present. */
    fun <T> raw(key: Preferences.Key<T>): T? = preferences[key]

    fun keyNames(): Set<String> = preferences.asMap().keys.map { it.name }.toSet()
}

class TasksPreferences(private val dataStore: DataStore<Preferences>) {

    suspend fun <T> get(key: Preferences.Key<T>, defaultValue: T): T =
        dataStore.data.map { it[key] }.firstOrNull() ?: defaultValue

    suspend fun snapshot(): PreferencesSnapshot = PreferencesSnapshot(dataStore.data.first())

    fun <T> flow(key: Preferences.Key<T>, defaultValue: T): Flow<T> =
        dataStore.data.map { it[key] ?: defaultValue }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    /**
     * Atomic multi-key write. Per-list view settings stamp value+timestamp together, and the
     * view-settings lane applier writes a whole entry in one edit so readers never observe a
     * half-applied entry.
     */
    suspend fun edit(block: (MutablePreferences) -> Unit) {
        dataStore.edit { block(it) }
    }

    suspend fun setCollectStatistics(enabled: Boolean) {
        dataStore.edit {
            it[collectStatistics] = enabled
            if (!enabled) {
                it.remove(posthogAnonymousId)
            }
        }
    }

    suspend fun removeByPrefix(prefix: String) = removeByPrefixes(listOf(prefix))

    /**
     * One-shot key migration: every stored key name is passed through [rename]; a non-null return
     * moves the value to a new key of the same type (existing destination values win — the move is
     * idempotent and never clobbers newer state). Used by the filter-uuid DataStore rekey (DD3).
     */
    suspend fun rekey(rename: (String) -> String?) {
        dataStore.edit { prefs ->
            val existing = prefs.asMap().keys.map { it.name }.toSet()
            val moves = prefs.asMap().keys.mapNotNull { old -> rename(old.name)?.let { old to it } }
            for ((old, newName) in moves) {
                // destination already populated (replay after edits): newer state wins, old key dropped
                if (newName in existing && prefs[old] != null) {
                    prefs.remove(old)
                    continue
                }
                when (val value = prefs[old]) {
                    is Int -> prefs[intPreferencesKey(newName)] = value
                    is Boolean -> prefs[booleanPreferencesKey(newName)] = value
                    is Long -> prefs[longPreferencesKey(newName)] = value
                    is Float -> prefs[floatPreferencesKey(newName)] = value
                    is String -> prefs[stringPreferencesKey(newName)] = value
                    is Set<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        prefs[stringSetPreferencesKey(newName)] = value as Set<String>
                    }
                }
                prefs.remove(old)
            }
        }
    }

    suspend fun removeByPrefixes(prefixes: Collection<String>) {
        if (prefixes.isEmpty()) return
        dataStore.edit { prefs ->
            prefs.asMap().keys
                .filter { key -> prefixes.any { key.name.startsWith(it) } }
                .forEach { prefs.remove(it) }
        }
    }

    suspend fun setLongIf(
        key: Preferences.Key<Long>,
        value: Long,
        shouldSet: (stored: Long?) -> Boolean,
    ): Boolean {
        var applied = false
        dataStore.edit {
            applied = shouldSet(it[key])
            if (applied) {
                it[key] = value
            }
        }
        return applied
    }

    suspend fun resetSyncState() {
        dataStore.edit {
            it[syncOngoing] = false
            it[syncOngoingAndroid] = false
            it[syncSource] = SyncSource.NONE.name
        }
    }

    suspend fun upgradeOngoingSyncSource(source: SyncSource): Boolean {
        var applied = false
        dataStore.edit {
            if (it[syncOngoing] == true) {
                it[syncSource] = SyncSource.fromString(it[syncSource]).upgrade(source).name
                applied = true
            }
        }
        return applied
    }

    /**
     * Atomically writes [value] for [key] only if no value is stored yet, so a
     * caller can seed a platform-specific default exactly once without a
     * read-then-write race and without clobbering a value the user (or a
     * later seed) already set. Returns true if it seeded.
     */
    suspend fun <T> ifUnset(key: Preferences.Key<T>, value: T): Boolean {
        var seeded = false
        dataStore.edit {
            if (it[key] == null) {
                it[key] = value
                seeded = true
            }
        }
        return seeded
    }

    /**
     * Returns the stored value for [key] if it is non-blank, otherwise stores and
     * returns [value]. Materialises a generated value (e.g. an install id) exactly once.
     */
    suspend fun getOrCreate(key: Preferences.Key<String>, value: String): String {
        var current: String? = null
        dataStore.edit { prefs ->
            current = prefs[key]?.takeIf { it.isNotBlank() } ?: value.also { prefs[key] = it }
        }
        return current ?: value
    }

    suspend fun <T> getAndSet(key: Preferences.Key<T>, value: T): T? {
        var previous: T? = null
        dataStore.edit {
            previous = it[key]
            it[key] = value
        }
        return previous
    }

    companion object {
        val collapseFilters = booleanPreferencesKey("drawer_collapse_filters")
        val collapseTags = booleanPreferencesKey("drawer_collapse_tags")
        val showDebugFilters = booleanPreferencesKey("show_debug_filters")
        val debugPro = booleanPreferencesKey("debug_pro")
        val collapseDebug = booleanPreferencesKey("drawer_collapse_debug")
        val collapsePlaces = booleanPreferencesKey("drawer_collapse_places")
        val acceptedTosVersion = intPreferencesKey("accepted_tos_version")
        val hasLoggedOnboardingComplete = booleanPreferencesKey("has_logged_onboarding_complete")
        val subscriptionDismissedAccounts = stringSetPreferencesKey("subscription_dismissed_accounts")
        val playPurchases = stringPreferencesKey("play_purchases")
        val syncSource = stringPreferencesKey("sync_source")
        val cachedAccountData = stringPreferencesKey("cached_account_data")
        val serverEnvironment = stringPreferencesKey("server_environment")
        val syncOngoing = booleanPreferencesKey("sync_ongoing")
        val syncOngoingAndroid = booleanPreferencesKey("sync_ongoing_android")
        val mcpServerEnabled = booleanPreferencesKey("mcp_server_enabled")
        val mcpServerPort = intPreferencesKey("mcp_server_port")
        val mcpServerReadWrite = booleanPreferencesKey("mcp_server_read_write")
        val mcpServerAccessMode = stringPreferencesKey("mcp_server_access_mode")
        val mcpServerEnabledTools = stringSetPreferencesKey("mcp_server_enabled_tools")
        val mcpServerToken = stringPreferencesKey("mcp_server_token")
        val mcpServerBatteryPrompted = booleanPreferencesKey("mcp_server_battery_prompted")
        val windowWidth = intPreferencesKey("window_width")
        val windowHeight = intPreferencesKey("window_height")
        val windowX = intPreferencesKey("window_x")
        val windowY = intPreferencesKey("window_y")
        val installVersion = intPreferencesKey("install_version")
        val installDate = longPreferencesKey("install_date")
        val deviceInstallVersion = intPreferencesKey("device_install_version")
        val currentVersion = intPreferencesKey("current_version")
        val blogLastChecked = longPreferencesKey("blog_last_checked")
        val blogFeedMode = intPreferencesKey("blog_feed_mode")
        val blogPendingPost = stringPreferencesKey("blog_pending_post")
        val blogDismissedPostId = stringPreferencesKey("blog_dismissed_post_id")
        val collectStatistics = booleanPreferencesKey("collect_statistics")
        val posthogAnonymousId = stringPreferencesKey("posthog_anonymous_id")
        val sidebarExpanded = booleanPreferencesKey("sidebar_expanded")

        // Task list options pane (desktop settings; Android uses its own SharedPreferences)
        val taskListFontSize = intPreferencesKey("task_list_font_size")
        val taskListRowSpacing = intPreferencesKey("task_list_row_spacing")
        val taskListShowFullTitle = booleanPreferencesKey("task_list_show_full_title")
        val taskListShowDescription = booleanPreferencesKey("task_list_show_description")
        val taskListShowFullDescription = booleanPreferencesKey("task_list_show_full_description")
        val taskListShowLinks = booleanPreferencesKey("task_list_show_links")
        val taskListPerListSort = booleanPreferencesKey("task_list_per_list_sort")
        val splitPaneFraction = floatPreferencesKey("split_pane_fraction")
        val taskListChipAppearance = intPreferencesKey("task_list_chip_appearance")
        val taskListSubtaskChips = booleanPreferencesKey("task_list_subtask_chips")
        val taskListStartDateChips = booleanPreferencesKey("task_list_start_date_chips")
        val taskListPlaceChips = booleanPreferencesKey("task_list_place_chips")
        val taskListListChips = booleanPreferencesKey("task_list_list_chips")
        val taskListTagChips = booleanPreferencesKey("task_list_tag_chips")

        // Edit screen options pane (desktop settings; Android uses its own SharedPreferences).
        // Every read path keeps the native default (false); the desktop seeds true on first
        // launch so its historical Escape-to-save back behaviour remains the default.
        val taskEditBackButtonSaves = booleanPreferencesKey("task_edit_back_button_saves")

        // Edit-screen row appearance, mirroring the task list sliders: the value
        // text size in sp and the row vertical padding in dp.
        val editFontSize = intPreferencesKey("edit_font_size")
        val editRowSpacing = intPreferencesKey("edit_row_spacing")
        val drawerFontSize = intPreferencesKey("drawer_font_size")
        val drawerRowSpacing = intPreferencesKey("drawer_row_spacing")

        // Customize edit screen: JSON array of {"id","enabled"} entries in the user's
        // display order (hidden rows stay in the list so re-enabling restores their spot).
        // A null/absent value means the canonical order with every section enabled.
        val editScreenSections = stringPreferencesKey("edit_screen_sections")

        val sidebarWidth = intPreferencesKey("sidebar_width")
        val taskListPaneWidth = intPreferencesKey("task_list_pane_width")
        val localListBannerDismissed = booleanPreferencesKey("local_list_banner_dismissed")
        val needsCloudOnboarding = booleanPreferencesKey("needs_cloud_onboarding")
        val deferCloudOnboarding = booleanPreferencesKey("defer_cloud_onboarding")
        val apnsToken = stringPreferencesKey("apns_token")
        val pushFallbackToken = stringPreferencesKey("push_fallback_token")
        val installId = stringPreferencesKey("install_id")
        val metadataPrimaryAccount = longPreferencesKey("metadata_primary_account")
        val metadataStoreAccount = longPreferencesKey("metadata_store_account")
        val metadataRev = stringPreferencesKey("metadata_rev")
        val metadataOrderDirty = booleanPreferencesKey("metadata_order_dirty")
        val datePickerInputMode = booleanPreferencesKey("date_picker_input_mode")
        val timePickerInputMode = booleanPreferencesKey("time_picker_input_mode")
        val alwaysDisplayFullDate = booleanPreferencesKey("always_display_full_date")
        val timeBlindLabels = booleanPreferencesKey("time_blind_labels")
        val persistentNotifications = booleanPreferencesKey("persistent_notifications")
        val wearableNotifications = booleanPreferencesKey("wearable_notifications")
        val bundleNotifications = booleanPreferencesKey("bundle_notifications")
        val voiceReminders = booleanPreferencesKey("voice_reminders")
        val ttsSubstitutions = stringPreferencesKey("tts_substitutions")
        val swipeToSnoozeEnabled = booleanPreferencesKey("swipe_to_snooze_enabled")
        val swipeToSnoozeMinutes = intPreferencesKey("swipe_to_snooze_minutes")
        val notificationsEnabled = booleanPreferencesKey("notifications_enabled")
        // Voice/shade ordering of the due burst (SPEC-voice-ordering.md)
        val notificationOrder = intPreferencesKey("notification_order")
        val notificationGrouping = intPreferencesKey("notification_grouping")
        val notificationGroupOrder = intPreferencesKey("notification_group_order")
        val notificationSnoozeUrgency = booleanPreferencesKey("notification_snooze_urgency")
        val notificationVoiceSeparator = stringPreferencesKey("notification_voice_separator")
        val voiceMaxDurationSeconds = intPreferencesKey("voice_max_duration_seconds")
        val voiceAnnounceTimeDate = booleanPreferencesKey("voice_announce_time_date")
        val screenClearedAtShutdown = booleanPreferencesKey("screen_cleared_at_shutdown")
        val notificationSession = stringPreferencesKey("notification_session")
        val defaultRemindersEnabled = booleanPreferencesKey("default_reminders_enabled")
        val defaultReminderTime = intPreferencesKey("default_reminder_time")
        val quietHoursEnabled = booleanPreferencesKey("quiet_hours_enabled")
        val quietHoursStart = intPreferencesKey("quiet_hours_start")
        val quietHoursEnd = intPreferencesKey("quiet_hours_end")
        val addTasksToTop = booleanPreferencesKey("add_tasks_to_top")
        val defaultList = stringPreferencesKey("default_list")
        val defaultTags = stringPreferencesKey("default_tags")
        val defaultPriority = intPreferencesKey("default_priority")
        val defaultHideUntil = intPreferencesKey("default_hide_until")
        val defaultDueDate = intPreferencesKey("default_due_date")
        val defaultCalendar = stringPreferencesKey("default_calendar")
        val defaultRecurrence = stringPreferencesKey("default_recurrence")
        val defaultRecurrenceFrom = intPreferencesKey("default_recurrence_from")
        val defaultAlarms = stringSetPreferencesKey("default_alarms")
        val defaultRingMode = intPreferencesKey("default_ring_mode")
        val defaultLocation = stringPreferencesKey("default_location")
        val defaultLocationReminder = intPreferencesKey("default_location_reminder")
        val locationUpdateInterval = intPreferencesKey("location_update_interval")
        val filtersEnabled = booleanPreferencesKey("drawer_filters_enabled")
        val showTodayFilter = booleanPreferencesKey("p_show_today_f")
        val showRecentlyModifiedFilter = booleanPreferencesKey("p_show_recently_modified_f")
        val tagsEnabled = booleanPreferencesKey("drawer_tags_enabled")
        val tagsHideUnused = booleanPreferencesKey("drawer_tags_hide_unused")
        val placesEnabled = booleanPreferencesKey("drawer_places_enabled")
        val placesHideUnused = booleanPreferencesKey("drawer_places_hide_unused")
        val theme = intPreferencesKey("theme")
        val themeColor = intPreferencesKey("theme_color")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val markdown = booleanPreferencesKey("markdown")
        val reduceAnimations = booleanPreferencesKey("reduce_animations")
        val openLastViewedList = booleanPreferencesKey("open_last_viewed_list")
        val defaultOpenFilter = stringPreferencesKey("default_open_filter")
        val lastViewedList = stringPreferencesKey("last_viewed_list")
        val languageTag = stringPreferencesKey("language_tag")
    }
}
