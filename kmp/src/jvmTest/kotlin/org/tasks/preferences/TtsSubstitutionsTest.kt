package org.tasks.preferences

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsSubstitutionsTest {

    @Test
    fun expandsNothingByDefaultWhenCleared() {
        assertEquals("[]", encodeTtsSubstitutions(emptyList()))
        assertEquals(emptyList<TtsSubstitution>(), decodeTtsSubstitutions("[]"))
    }

    @Test
    fun unsetFallsBackToDefaults() {
        assertEquals(DEFAULT_TTS_SUBSTITUTIONS, decodeTtsSubstitutions(null))
        // Unset surfaces as "" through the PreferencesSnapshot two-arg get.
        assertEquals(DEFAULT_TTS_SUBSTITUTIONS, decodeTtsSubstitutions(""))
    }

    @Test
    fun malformedFallsBackToDefaults() {
        assertEquals(DEFAULT_TTS_SUBSTITUTIONS, decodeTtsSubstitutions("{not json"))
    }

    @Test
    fun roundTripsCustomList() {
        val subs = listOf(
            TtsSubstitution("A/", "A "),
            TtsSubstitution("R&D", "R and D"),
            TtsSubstitution("=>", "arrow"),
        )
        assertEquals(subs, decodeTtsSubstitutions(encodeTtsSubstitutions(subs)))
    }

    @Test
    fun appliesAllSubstitutionsInOrder() {
        val subs = listOf(
            TtsSubstitution("A/", "A "),
            TtsSubstitution("P/", "P "),
        )
        assertEquals("A Focus P buy milk", applyTtsSubstitutions("A/Focus P/buy milk", subs))
    }

    @Test
    fun emptyFindIsIgnored() {
        assertEquals("keep", applyTtsSubstitutions("keep", listOf(TtsSubstitution("", "X"))))
    }

    @Test
    fun defaultsNeutraliseGtdPrefixExpansion() {
        assertEquals(
            "A Focus P Project",
            applyTtsSubstitutions("A/Focus P/Project", DEFAULT_TTS_SUBSTITUTIONS),
        )
    }
}
