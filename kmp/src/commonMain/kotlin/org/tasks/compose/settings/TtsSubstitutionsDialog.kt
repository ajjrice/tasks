package org.tasks.compose.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.tasks.preferences.TtsSubstitution
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.cancel
import tasks.kmp.generated.resources.save
import tasks.kmp.generated.resources.tts_add_substitution
import tasks.kmp.generated.resources.tts_substitution_spoken
import tasks.kmp.generated.resources.tts_substitution_written
import tasks.kmp.generated.resources.tts_substitutions

/**
 * Editor for the voice-reminder substitution list: literal find/replace pairs
 * applied to a task title before TextToSpeech reads it (speech engines expand
 * "A/" to "area", mangling GTD-style prefixes). Saves on confirm only; cancel
 * discards the draft.
 */
@Composable
fun TtsSubstitutionsDialog(
    initial: List<TtsSubstitution>,
    onSave: (List<TtsSubstitution>) -> Unit,
    onDismiss: () -> Unit,
) {
    val draft = remember { mutableStateListOf<TtsSubstitution>().apply { addAll(initial) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.tts_substitutions)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                draft.forEachIndexed { index, substitution ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = substitution.find,
                            onValueChange = { draft[index] = substitution.copy(find = it) },
                            label = { Text(stringResource(Res.string.tts_substitution_written)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = substitution.replace,
                            onValueChange = { draft[index] = substitution.copy(replace = it) },
                            label = { Text(stringResource(Res.string.tts_substitution_spoken)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { draft.removeAt(index) }) {
                            Text("✕", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                TextButton(
                    onClick = { draft.add(TtsSubstitution(find = "", replace = "")) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(Res.string.tts_add_substitution))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft.filter { it.find.isNotEmpty() }.toList()) }) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}
