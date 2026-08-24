package com.snowflow.shared.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class MediaDetails(
    val resolution: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val frameRate: Double? = null,
    val fileSizeBytes: Long? = null,
)

