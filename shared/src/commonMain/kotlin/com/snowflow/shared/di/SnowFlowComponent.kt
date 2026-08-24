package com.snowflow.shared.di

import app.cash.sqldelight.db.SqlDriver
import com.snowflow.shared.data.local.KeyValueStore
import com.snowflow.shared.data.local.SnowFlowDatabase
import com.snowflow.shared.data.repository.PersistentSettingsRepository
import com.snowflow.shared.data.repository.SqlDelightPlaybackHistoryRepository
import com.snowflow.shared.domain.repository.PlaybackHistoryRepository
import com.snowflow.shared.domain.repository.SettingsRepository

class SnowFlowComponent(
    driver: SqlDriver,
    keyValueStore: KeyValueStore,
) {
    private val database = SnowFlowDatabase(driver)

    val historyRepository: PlaybackHistoryRepository =
        SqlDelightPlaybackHistoryRepository(database)
    val settingsRepository: SettingsRepository =
        PersistentSettingsRepository(keyValueStore)
}

