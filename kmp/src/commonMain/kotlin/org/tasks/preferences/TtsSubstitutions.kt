package org.tasks.preferences

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Text substitutions applied to a task title before it is spoken by voice
 * reminders. Speech engines expand patterns like "A/" to "area", which mangles
 * GTD-style titles ("A/Focus" read as "areaFocus"); these pairs are applied
 * verbatim (literal String.replace) before the text reaches TextToSpeech.
 */
@Serializable
data class TtsSubstitution(val find: String, val replace: String)

val DEFAULT_TTS_SUBSTITUTIONS: List<TtsSubstitution> = listOf(
    TtsSubstitution("A/", "A "),
    TtsSubstitution("P/", "P "),
)

fun encodeTtsSubstitutions(substitutions: List<TtsSubstitution>): String =
    Json.encodeToString(substitutions)

fun decodeTtsSubstitutions(encoded: String?): List<TtsSubstitution> {
    if (encoded == null) {
        return DEFAULT_TTS_SUBSTITUTIONS
    }
    return try {
        Json.decodeFromString<List<TtsSubstitution>>(encoded)
    } catch (e: Exception) {
        DEFAULT_TTS_SUBSTITUTIONS
    }
}

fun applyTtsSubstitutions(text: String, substitutions: List<TtsSubstitution>): String =
    substitutions.fold(text) { acc, substitution ->
        if (substitution.find.isEmpty()) acc else acc.replace(substitution.find, substitution.replace)
    }
