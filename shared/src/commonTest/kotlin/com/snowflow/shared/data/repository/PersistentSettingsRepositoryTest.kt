package com.snowflow.shared.data.repository

import com.snowflow.shared.data.local.KeyValueStore
import com.snowflow.shared.domain.model.AppTheme
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PersistentSettingsRepositoryTest {
    @Test
    fun settingsSurviveRepositoryRecreation() = runTest {
        val store = MemoryStore()
        val first = PersistentSettingsRepository(store)
        first.setDefaultPlaybackSpeed(1.5f)
        first.setResumePlayback(false)
        first.setSeekDuration(30)
        first.setBackgroundPlayback(false)
        first.setTheme(AppTheme.DARK)

        val restored = PersistentSettingsRepository(store).settings.value
        assertEquals(1.5f, restored.defaultPlaybackSpeed)
        assertFalse(restored.resumePlayback)
        assertEquals(30, restored.seekDurationSeconds)
        assertFalse(restored.backgroundPlayback)
        assertEquals(AppTheme.DARK, restored.theme)
    }

    private class MemoryStore : KeyValueStore {
        private val values = mutableMapOf<String, String>()
        override fun getString(key: String) = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
    }
}
