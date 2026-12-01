package org.tasks.compose.drawer

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.tasks.filters.NavigationDrawerSubheader
import org.tasks.kmp.formatNumber
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.create_a_list
import tasks.kmp.generated.resources.not_signed_in
import tasks.kmp.generated.resources.sign_in

/**
 * Width the drawer content would like: icon + title + trailing (count, share
 * badge, or header buttons) for the widest visible row. Callers clamp this to
 * the slot's fixed/percentage width so long lists stay bounded.
 *
 * Mirrors the row metrics in TaskListDrawer.kt: surface insets on both sides,
 * 16dp row start padding, a 16dp icon gap, the filter title's 8dp trailing
 * padding, and the MenuRow default 16dp end padding (filter rows only - the
 * header/SignIn rows pass start-only padding).
 */
@Composable
fun rememberDrawerContentWidth(
    items: List<DrawerItem>,
    style: DrawerRowStyle,
): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val typography = MaterialTheme.typography
    val createAList = stringResource(Res.string.create_a_list)
    val signInLabel = stringResource(Res.string.sign_in)
    val notSignedIn = stringResource(Res.string.not_signed_in)
    // Header subtitles are per-item string resources; resolve the distinct
    // ones before the remember block (stringResource is composable).
    val subtitleStrings = items.filterIsInstance<DrawerItem.Header>()
        .mapNotNull { it.header.subtitle }
        .distinct()
        .associateWith { stringResource(it) }
    return remember(items, style, measurer, typography, density, createAList, signInLabel, subtitleStrings) {
        fun textWidth(text: String, textStyle: TextStyle): Dp =
            if (text.isEmpty()) {
                0.dp
            } else {
                with(density) { measurer.measure(text, textStyle).size.width.toDp() }
            }

        val titleStyle = typography.bodyLarge.copy(fontSize = style.fontSize)
        val headerTitleStyle = typography.titleMedium.copy(
            fontSize = style.sectionFontSize,
            lineHeight = style.sectionFontSize,
        )
        val subtitleStyle = typography.labelSmall.copy(
            fontSize = style.subtitleFontSize,
            lineHeight = style.subtitleFontSize,
        )
        val countStyle = typography.bodyMedium.copy(fontSize = style.fontSize)
        val buttonLabelStyle = typography.labelLarge
        // TextButton metrics: contentPadding horizontal 24dp + implicit 80dp
        // minimum width (the drawer rows don't relax the interactive minimum).
        fun buttonWidth(label: String): Dp =
            maxOf(80.dp, textWidth(label, buttonLabelStyle) + 24.dp * 2)
        val icon = style.iconSize
        val button = style.iconButtonSize
        // Surface insets on both sides + the row's 16dp start padding.
        val rowBase = DrawerItemInset * 2 + 16.dp

        var max = 0.dp
        items.forEach { item ->
            val width = when (item) {
                is DrawerItem.Filter -> rowBase + icon + 16.dp +
                    textWidth(item.title, titleStyle) +
                    8.dp + // title's trailing padding
                    (if (item.shareCount > 0) 24.dp else 0.dp) +
                    (if (item.count > 0) {
                        textWidth(formatNumber(item.count), countStyle)
                    } else {
                        0.dp
                    }) +
                    16.dp // MenuRow default end padding

                is DrawerItem.Header -> {
                    val collapsible = item.header.collapsible && item.hasChildren
                    val isEmptyListAccount = !item.hasChildren &&
                        item.canAdd &&
                        item.header.subheaderType != NavigationDrawerSubheader.SubheaderType.PREFERENCE
                    var trailing = 0.dp
                    if (collapsible) trailing += button
                    if (item.canAdd) {
                        trailing += if (isEmptyListAccount) {
                        buttonWidth(createAList)
                        } else {
                            button
                        }
                    }
                    if (item.hasError) trailing += button
                    val subtitle = item.header.subtitle?.let { subtitleStrings[it] }.orEmpty()
                    rowBase + icon + 16.dp +
                        maxOf(
                            textWidth(item.title, headerTitleStyle),
                            textWidth(subtitle, subtitleStyle),
                        ) + trailing
                }

                is DrawerItem.SignIn -> rowBase + icon + 16.dp +
                    maxOf(
                        textWidth(signInLabel, headerTitleStyle),
                        textWidth(notSignedIn, subtitleStyle),
                    ) +
                    buttonWidth(signInLabel)
            }
            if (width > max) max = width
        }
        max
    }
}
