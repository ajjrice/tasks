package org.tasks.compose.edit

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import org.tasks.compose.PlatformBackHandler
import org.tasks.compose.pickers.TagPicker
import org.tasks.data.entity.TagData
import org.tasks.tags.TagPickerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagPickerDialog(
    viewModel: TagPickerViewModel,
    initialTags: List<TagData>,
    getTagIcon: (TagData) -> String,
    getTagColor: (TagData) -> Color,
    onDismiss: (List<TagData>) -> Unit,
) {
    LaunchedEffect(viewModel) {
        viewModel.setSelected(initialTags, null)
        viewModel.search("")
    }
    val commit = { onDismiss(viewModel.getSelected()) }
    val back = {
        if (viewModel.searchText.value.isEmpty()) {
            commit()
        } else {
            viewModel.search("")
        }
    }
    PlatformBackHandler(enabled = true, onBack = back)
    // Height wraps the tag list but never exceeds 90% of the window height.
    // Captured here, in the parent scope, before entering the dialog window.
    // Headless/test windows report size 0 — fall back to the legacy 500dp cap.
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val maxHeight = if (windowHeightPx > 0) {
        with(LocalDensity.current) { (windowHeightPx * 0.9f).toDp() }
    } else {
        500.dp
    }
    BasicAlertDialog(
        onDismissRequest = commit,
        modifier = Modifier
            .padding(vertical = 32.dp)
            .fillMaxWidth()
            .heightIn(max = maxHeight),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            TagPicker(
                viewModel = viewModel,
                onBackClicked = back,
                onPickSingle = commit,
                getTagIcon = getTagIcon,
                getTagColor = getTagColor,
            )
        }
    }
}
