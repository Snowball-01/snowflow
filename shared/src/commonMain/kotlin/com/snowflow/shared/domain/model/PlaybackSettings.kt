package com.snowflow.shared.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AppTheme {
    SYSTEM,
    LIGHT,
    DARK,
}

@Serializable
data class PlaybackSettings(
    val defaultPlaybackSpeed: Float = 1.0f,
    val resumePlayback: Boolean = true,
    val seekDurationSeconds: Int = 10,
    val autoHidePlayerControls: Boolean = true,
    val backgroundPlayback: Boolean = true,
    val theme: AppTheme = AppTheme.SYSTEM,
) {
    init {
        require(defaultPlaybackSpeed in SUPPORTED_SPEEDS)
        require(seekDurationSeconds in SUPPORTED_SEEK_DURATIONS)
    }

    companion object {
        val SUPPORTED_SPEEDS = setOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val SUPPORTED_SEEK_DURATIONS = setOf(5, 10, 15, 30)
    }
}
