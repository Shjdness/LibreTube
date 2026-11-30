package com.github.libretube

import com.github.libretube.obj.PreferenceItem
import com.github.libretube.util.PreferenceBackupPolicy
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class PreferenceBackupPolicyTest {
    @Test fun internalMigrationAndUnknownKeysAreNeverRestored() {
        val values = PreferenceBackupPolicy.validate(listOf(
            PreferenceItem("PREFERENCE_VERSION", JsonPrimitive("invalid")),
            PreferenceItem("unknown_key", JsonPrimitive(true)),
            PreferenceItem("skip_silence", JsonPrimitive(true))))
        assertEquals(mapOf("skip_silence" to true), values)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsBooleanStoredAsString() {
        PreferenceBackupPolicy.validate(listOf(PreferenceItem("skip_silence", JsonPrimitive("true"))))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidSpeedBeforeAnyWrite() {
        PreferenceBackupPolicy.validate(listOf(PreferenceItem("playback_speed", JsonPrimitive("NaN"))))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsOutOfRangeSort() {
        PreferenceBackupPolicy.validate(listOf(PreferenceItem("playlist_sort_order", JsonPrimitive(99))))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsDuplicateKnownSettings() {
        PreferenceBackupPolicy.validate(listOf(PreferenceItem("autoplay", JsonPrimitive(true)), PreferenceItem("autoplay", JsonPrimitive(false))))
    }
    @Test fun firstNavigationTabIsAValidZeroIndex() {
        assertEquals(0, PreferenceBackupPolicy.validate(listOf(PreferenceItem("start_fragment", JsonPrimitive(0))))["start_fragment"])
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnknownNavigationIndex() {
        PreferenceBackupPolicy.validate(listOf(PreferenceItem("start_fragment", JsonPrimitive(99))))
    }
    @Test fun legacyIntegerRepresentationAndSetsRemainCompatible() {
        val values = PreferenceBackupPolicy.validate(listOf(PreferenceItem("repeat_mode", JsonPrimitive(2L)),
            PreferenceItem("home_tab_content", JsonPrimitive("subscriptions,library"))))
        assertEquals(2, values["repeat_mode"])
        assertEquals(setOf("subscriptions", "library"), values["home_tab_content"])
    }
}
