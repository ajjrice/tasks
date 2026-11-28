package org.tasks.compose.components

import org.tasks.themes.TasksIcons
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import org.tasks.compose.LocalReduceAnimations

@Composable
fun Chevron(collapsed: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (collapsed) 0f else 180f,
        animationSpec = if (LocalReduceAnimations.current) snap() else tween(250),
        label = "arrow rotation",
    )
    SymbolIcon(
        modifier = Modifier.rotate(rotation),
        name = TasksIcons.EXPAND_MORE,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurface,
    )
}