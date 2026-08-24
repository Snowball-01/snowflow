package com.snowflow.shared.di

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import com.snowflow.shared.data.local.AppleKeyValueStore
import com.snowflow.shared.data.local.SnowFlowDatabase
import com.snowflow.shared.presentation.SnowFlowFacade

class IosSnowFlowComponentFactory {
    fun create(): SnowFlowComponent = SnowFlowComponent(
        driver = NativeSqliteDriver(SnowFlowDatabase.Schema, "snowflow.db"),
        keyValueStore = AppleKeyValueStore(),
    )

    fun createFacade(): SnowFlowFacade = SnowFlowFacade(create())
}
