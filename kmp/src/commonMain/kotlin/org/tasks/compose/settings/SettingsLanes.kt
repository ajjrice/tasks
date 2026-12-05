package org.tasks.compose.settings

import org.jetbrains.compose.resources.StringResource
import org.tasks.caldav.settings.LaneWire
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.lane_filter_settings
import tasks.kmp.generated.resources.lane_list_ordering
import tasks.kmp.generated.resources.lane_list_view_settings
import tasks.kmp.generated.resources.lane_snooze_presets
import tasks.kmp.generated.resources.lane_task_defaults
import tasks.kmp.generated.resources.lane_trash_policy

data class SettingsLaneUi(
    val wireName: String,
    val titleResource: StringResource,
    val implemented: Boolean,
)

data class LaneRowState(
    val wireName: String,
    val titleResource: StringResource,
    val summary: LaneSummary,
    val checked: Boolean,
    val enabled: Boolean,
)

/** Row subtitle as data, not resolved text: keeps the VM free of Res loading (jvmTest-safe). */
sealed interface LaneSummary {
    data object None : LaneSummary
    data object ComingSoon : LaneSummary
    data class StoredOn(val accountName: String) : LaneSummary
}

data class LaneSwitchPrompt(
    val wireName: String,
    val titleResource: StringResource,
    val fromAccount: String,
)

/**
 * The designation UI's view of the D5 lane table, in declaration order.
 * TIMER_STATE is deliberately absent: reserved and unwired in v1 (D5), so there is no
 * switch to offer yet — a permanently greyed row would promise a lane the spec excludes.
 * Tag metadata keeps its own dedicated toggle (frozen TagMetadataSync, DD1).
 */
val SETTINGS_LANES: List<SettingsLaneUi> = listOf(
    SettingsLaneUi(LaneWire.FILTER_SETTINGS, Res.string.lane_filter_settings, implemented = true),
    SettingsLaneUi(LaneWire.LIST_ORDERING, Res.string.lane_list_ordering, implemented = false),
    SettingsLaneUi(LaneWire.TASK_DEFAULTS, Res.string.lane_task_defaults, implemented = false),
    SettingsLaneUi(LaneWire.LIST_VIEW_SETTINGS, Res.string.lane_list_view_settings, implemented = false),
    SettingsLaneUi(LaneWire.SNOOZE_PRESETS, Res.string.lane_snooze_presets, implemented = false),
    SettingsLaneUi(LaneWire.TRASH_POLICY, Res.string.lane_trash_policy, implemented = false),
)
