package com.snowflow.app

import android.app.Application
import com.snowflow.app.playback.AndroidHybridPlayerEngine
import com.snowflow.shared.di.AndroidSnowFlowComponentFactory
import com.snowflow.shared.di.SnowFlowComponent

class SnowFlowApplication : Application() {
    val component: SnowFlowComponent by lazy {
        AndroidSnowFlowComponentFactory(applicationContext).create()
    }

    /**
     * One process-wide engine lets foreground-service playback survive an
     * Activity recreation while the user is listening in the background.
     */
    val playerEngine: AndroidHybridPlayerEngine by lazy {
        AndroidHybridPlayerEngine(applicationContext)
    }
}
