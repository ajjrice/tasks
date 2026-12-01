package org.tasks.compose.drawer

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Appearance of the navigation drawer rows, driven by the font size and row
 * spacing sliders in the "Navigation drawer" settings pane
 * (TasksPreferences.drawerFontSize / drawerRowSpacing).
 *
 * Defaults reproduce the historic fixed metrics exactly: 16sp text, 16dp row
 * spacing -> 48dp rows, 24dp icons, 8dp gap between row groups.
 */
data class DrawerRowStyle(
    val fontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val rowSpacingDp: Int = DEFAULT_ROW_SPACING_DP,
) {
    val fontSize: TextUnit = fontSizeSp.sp

    val rowSpacing: Dp = rowSpacingDp.dp

    /** Leading/trailing icon size: 24dp at the default 16sp text. */
    val iconSize: Dp = (fontSizeSp * 3 / 2).dp

    /** Touch target for trailing icon buttons: 48dp at the defaults. */
    val iconButtonSize: Dp = (fontSizeSp * 3).dp

    /**
     * Row height: spacing + text line + icon/text slack. 16 + 16 + 16 = the
     * historic fixed 48dp; collapses toward the icon/text size at 0.
     */
    val rowHeight: Dp = rowSpacing + fontSizeSp.dp + 16.dp

    /** Vertical gap between adjacent row groups: 8dp at the default spacing. */
    val groupGap: Dp = (rowSpacingDp / 2).dp

    /**
     * Extra breathing room above a section header, on top of [groupGap]:
     * 8dp at the default spacing, and 0 when the spacing slider is at 0 (the
     * user explicitly asked for flush rows everywhere).
     */
    val sectionExtraGap: Dp = if (rowSpacingDp == 0) 0.dp else (rowSpacingDp / 2).dp

    /** Section-header (Filters/Tags/Inbox…) title: 18sp at the default 16sp. */
    val sectionFontSize: TextUnit = (fontSizeSp + 2).sp

    /** Secondary (subtitle) text: 11sp at the default 16sp title. */
    val subtitleFontSize: TextUnit = (maxOf(9, fontSizeSp - 5)).sp

    companion object {
        const val DEFAULT_FONT_SIZE_SP = 16
        const val DEFAULT_ROW_SPACING_DP = 16
    }
}

val DEFAULT_DRAWER_ROW_STYLE = DrawerRowStyle()

val LocalDrawerRowStyle = compositionLocalOf { DEFAULT_DRAWER_ROW_STYLE }
