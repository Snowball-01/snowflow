package com.snowflow.shared.util

import com.snowflow.shared.domain.error.SnowFlowError
import io.ktor.http.Url

sealed interface UrlValidationResult {
    data class Valid(val normalizedUrl: String) : UrlValidationResult
    data class Invalid(val error: SnowFlowError.InvalidUrl = SnowFlowError.InvalidUrl) : UrlValidationResult
}

object UrlValidator {
    private val supportedNetworkSchemes = setOf(
        "http", "https", "rtsp", "rtsps", "rtmp", "rtmps", "rtp", "udp", "ftp", "sftp", "smb",
    )

    fun validate(value: String): UrlValidationResult {
        val candidate = value.trim()
        if (candidate.isBlank() || candidate.any(Char::isWhitespace)) {
            return UrlValidationResult.Invalid()
        }
        val authority = candidate.substringAfter("://", missingDelimiterValue = "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.isBlank()) return UrlValidationResult.Invalid()

        val url = runCatching { Url(candidate) }.getOrNull()
            ?: return UrlValidationResult.Invalid()
        if (url.protocol.name.lowercase() !in supportedNetworkSchemes || url.host.isBlank()) {
            return UrlValidationResult.Invalid()
        }

        return UrlValidationResult.Valid(url.toString())
    }
}
