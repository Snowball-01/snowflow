package com.snowflow.shared.domain.error

sealed interface SnowFlowError {
    val userTitle: String
    val userMessage: String

    data object InvalidUrl : SnowFlowError {
        override val userTitle = "Invalid URL"
        override val userMessage = "Enter a valid network media URL."
    }

    data object MediaNotFound : SnowFlowError {
        override val userTitle = "Media not found"
        override val userMessage = "SnowFlow could not find this media."
    }

    data object UnsupportedMedia : SnowFlowError {
        override val userTitle = "Unsupported media"
        override val userMessage = "This media is not supported by the native player."
    }

    data object NetworkError : SnowFlowError {
        override val userTitle = "Network error"
        override val userMessage = "Check your connection and try again."
    }

    data object PlaybackError : SnowFlowError {
        override val userTitle = "Unable to play this media"
        override val userMessage = "SnowFlow couldn't open this file or stream."
    }

    data object PermissionError : SnowFlowError {
        override val userTitle = "Permission needed"
        override val userMessage = "SnowFlow does not have permission to open this media."
    }

    data object FileAccessError : SnowFlowError {
        override val userTitle = "File unavailable"
        override val userMessage = "SnowFlow could not access this file."
    }

    data object UnknownError : SnowFlowError {
        override val userTitle = "Something went wrong"
        override val userMessage = "Try again in a moment."
    }
}
