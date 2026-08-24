package com.snowflow.shared.di

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.snowflow.shared.data.local.AndroidKeyValueStore
import com.snowflow.shared.data.local.SnowFlowDatabase

class AndroidSnowFlowComponentFactory(
    private val context: Context,
) {
    fun create(): SnowFlowComponent = SnowFlowComponent(
        driver = AndroidSqliteDriver(
            schema = SnowFlowDatabase.Schema,
            context = context,
            name = "snowflow.db",
        ),
        keyValueStore = AndroidKeyValueStore(context),
    )
}

