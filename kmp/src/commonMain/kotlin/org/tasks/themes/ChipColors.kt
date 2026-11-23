package org.tasks.themes

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.contrast.Contrast
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import kotlin.concurrent.Volatile
import org.tasks.compose.LocalReduceAnimations

object ColorTone {
    const val LIGHT_CHIP = -1
    const val DARK_CHIP = 30
    const val LIGHT_CONTENT = 10
    const val DARK_CONTENT = 90
    const val LIGHT_DRAWER = -1
    const val DARK_DRAWER = 80
    const val LIGHT_CHECKBOX = -1
    const val DARK_CHECKBOX = 70
    const val LIGHT_TITLE = -1
    const val DARK_TITLE = 80
    const val LIGHT_APPBAR = 40
    const val DARK_APPBAR = 80
}

// Copy-on-write caches: solving a tone runs HCT/CAM16 conversions, which are expensive relative
// to how often they're asked for - every chip on every task list row resolves one during
// composition. Pure over a small set of inputs, so results live for the lifetime of the process.
// COW keeps reads lock-free and common-safe (no java.util.concurrent in this source set); a
// concurrent miss may recompute once, which is benign, and published maps are never mutated.
@Volatile
private var tonalColorCache: Map<Long, Int> = emptyMap()

@Volatile
private var contentColorCache: Map<Int, Int> = emptyMap()

private fun <K, V> cacheLookup(
    current: Map<K, V>,
    key: K,
    compute: (K) -> V,
    publish: (Map<K, V>) -> Unit,
): V {
    current[key]?.let { return it }
    val computed = compute(key)
    // Racing writers can drop an entry; the loser just recomputes next time - benign.
    publish(current + (key to computed))
    return computed
}

fun tonalColor(seedColor: Int, tone: Int): Int =
    when {
        tone < 0 -> seedColor
        else -> {
            val key = (seedColor.toLong() shl 32) or (tone.toLong() and 0xFFFFFFFFL)
            cacheLookup(tonalColorCache, key, { TonalPalette.fromInt(seedColor).tone(tone) }) {
                tonalColorCache = it
            }
        }
    }

data class ChipColors(val backgroundColor: Int, val contentColor: Int)

@Composable
fun chipColors(seedColor: Int): ChipColors {
    val isDark = isDarkTheme()
    return remember(seedColor, isDark) { chipColors(seedColor, isDark) }
}

const val AccentTintAlpha = 0.12f

@Composable
fun accentSurface(color: Color): Color {
    val raised = MaterialTheme.colorScheme.surfaceContainerLowest
    return remember(color, raised) {
        color.copy(alpha = AccentTintAlpha).compositeOver(raised)
    }
}

data class FloatingBarColors(val container: Color, val content: Color)

@Composable
fun floatingBarColors(filterTint: Int): FloatingBarColors {
    val target = accentSurface(Color(rememberThemeColor(filterTint).primaryColor))
    val reduce = LocalReduceAnimations.current
    val container by animateColorAsState(
        targetValue = target,
        animationSpec = if (reduce) snap() else ThemeColorSpring,
        label = "floatingBarContainer",
    )
    val content by animateColorAsState(
        targetValue = Color(contentColor(target.toArgb())),
        animationSpec = if (reduce) snap() else ThemeColorSpring,
        label = "floatingBarContent",
    )
    return FloatingBarColors(container, content)
}

fun chipColors(seedColor: Int, isDark: Boolean): ChipColors {
    val bgTone = if (isDark) ColorTone.DARK_CHIP else ColorTone.LIGHT_CHIP
    val bgColor = tonalColor(seedColor, bgTone)
    return ChipColors(bgColor, contentColor(bgColor))
}

private const val MIN_CONTRAST_RATIO = 4.5
private const val WHITE = -1         // 0xFFFFFFFF
private const val BLACK = -16777216  // 0xFF000000

fun contentColor(backgroundColor: Int): Int =
    cacheLookup(contentColorCache, backgroundColor, ::computeContentColor) {
        contentColorCache = it
    }

private fun computeContentColor(backgroundColor: Int): Int {
    val bgTone = Hct.fromInt(backgroundColor).tone
    val palette = TonalPalette.fromInt(backgroundColor)
    val lightRatio = Contrast.ratioOfTones(bgTone, ColorTone.LIGHT_CONTENT.toDouble())
    val darkRatio = Contrast.ratioOfTones(bgTone, ColorTone.DARK_CONTENT.toDouble())
    val bestRatio = maxOf(lightRatio, darkRatio)
    if (bestRatio >= MIN_CONTRAST_RATIO) {
        val contentTone = if (lightRatio >= darkRatio) ColorTone.LIGHT_CONTENT else ColorTone.DARK_CONTENT
        return palette.tone(contentTone)
    }
    val whiteRatio = Contrast.ratioOfTones(bgTone, 100.0)
    val blackRatio = Contrast.ratioOfTones(bgTone, 0.0)
    return if (whiteRatio >= blackRatio) WHITE else BLACK
}
