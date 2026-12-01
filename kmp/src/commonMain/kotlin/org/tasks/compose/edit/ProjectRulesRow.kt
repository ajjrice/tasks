package org.tasks.compose.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.tasks.compose.settings.CardPosition
import org.tasks.data.ProjectRules
import org.tasks.data.hasRule

import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.project_rule_children_summary
import tasks.kmp.generated.resources.project_rule_children_title
import tasks.kmp.generated.resources.project_rule_sequential_summary
import tasks.kmp.generated.resources.project_rule_sequential_title

/**
 * Project rules editor (spec O6): two independent switches beside the start-date
 * field. `sequential` locks the order of the direct subtasks (only the first open
 * one is live); `children` refuses this task's completion while any direct subtask
 * is open. Both act only on direct children.
 */
@Composable
fun ProjectRulesRow(
    projectRules: String,
    onProjectRulesChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    fun toggle(token: String, checked: Boolean) =
        ProjectRules.format(
            ProjectRules.parse(projectRules).toMutableSet().apply {
                if (checked) add(token) else remove(token)
            },
        )
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(TaskEditCardGap),
    ) {
        RuleSwitchCard(
            title = stringResource(Res.string.project_rule_sequential_title),
            summary = stringResource(Res.string.project_rule_sequential_summary),
            checked = projectRules.hasRule(ProjectRules.SEQUENTIAL),
            position = CardPosition.First,
            onCheckedChanged = { checked -> onProjectRulesChanged(toggle(ProjectRules.SEQUENTIAL, checked)) },
        )
        RuleSwitchCard(
            title = stringResource(Res.string.project_rule_children_title),
            summary = stringResource(Res.string.project_rule_children_summary),
            checked = projectRules.hasRule(ProjectRules.CHILDREN),
            position = CardPosition.Last,
            onCheckedChanged = { checked -> onProjectRulesChanged(toggle(ProjectRules.CHILDREN, checked)) },
        )
    }
}

@Composable
private fun RuleSwitchCard(
    title: String,
    summary: String,
    checked: Boolean,
    position: CardPosition,
    onCheckedChanged: (Boolean) -> Unit,
) {
    TaskEditCard(position = position) {
        // Appearance follows the edit-screen sliders like every other row
        // (LocalEditRowStyle): spacing = row padding, title = value font,
        // summary = the shrunk secondary font.
        val rowStyle = LocalEditRowStyle.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChanged(!checked) }
                .padding(
                    start = TaskEditCardHorizontalPadding,
                    end = TaskEditCardHorizontalPadding,
                    top = rowStyle.rowSpacing,
                    bottom = rowStyle.rowSpacing,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = rowStyle.fontSize),
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = rowStyle.summaryFontSize),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChanged)
        }
    }
}
