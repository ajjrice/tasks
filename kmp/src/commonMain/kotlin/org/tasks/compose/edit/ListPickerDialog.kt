package org.tasks.compose.edit

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import org.tasks.compose.PlatformBackHandler
import org.tasks.compose.pickers.SearchableFilterPicker
import org.tasks.filters.Filter
import org.tasks.filters.FilterListItem
import org.tasks.filters.NavigationDrawerSubheader

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListPickerDialog(
    filters: List<FilterListItem>,
    query: String,
    onQueryChange: (String) -> Unit,
    selected: Filter?,
    onClick: (FilterListItem) -> Unit,
    getIcon: @Composable (Filter) -> String?,
    getColor: (Filter) -> Int,
    onAddClick: (NavigationDrawerSubheader) -> Unit = {},
    onSignIn: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    PlatformBackHandler(enabled = true, onBack = onDismiss)
    // Height wraps the filter list but never exceeds 90% of the window height.
    // Captured in the parent scope, before entering the dialog window.
    // Headless/test windows report size 0 — fall back to the legacy 500dp cap.
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val maxHeight = if (windowHeightPx > 0) {
        with(LocalDensity.current) { (windowHeightPx * 0.9f).toDp() }
    } else {
        500.dp
    }
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier
            .padding(vertical = 32.dp)
            .heightIn(max = maxHeight),
    ) {
        SearchableFilterPicker(
            filters = filters,
            query = query,
            onQueryChange = onQueryChange,
            selected = selected,
            onClick = onClick,
            getIcon = getIcon,
            getColor = getColor,
            onAddClick = onAddClick,
            onSignIn = onSignIn,
        )
    }
}
