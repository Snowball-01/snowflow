package com.snowflow.shared.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SourceType {
    LOCAL,
    NETWORK,
}

