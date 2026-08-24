package com.snowflow.shared.data.network

import com.snowflow.shared.domain.error.SnowFlowError
import com.snowflow.shared.util.UrlValidationResult
import com.snowflow.shared.util.UrlValidator
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.head
import io.ktor.http.isSuccess

sealed interface EndpointInspection {
    data class Reachable(val normalizedUrl: String, val contentType: String?) : EndpointInspection
    data class Failed(val error: SnowFlowError) : EndpointInspection
}

class MediaEndpointInspector(
    private val client: HttpClient = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 10_000
            connectTimeoutMillis = 10_000
        }
    },
) {
    suspend fun inspect(value: String): EndpointInspection {
        val validation = UrlValidator.validate(value)
        if (validation !is UrlValidationResult.Valid) {
            return EndpointInspection.Failed(SnowFlowError.InvalidUrl)
        }

        return runCatching {
            val response = client.head(validation.normalizedUrl)
            if (response.status.isSuccess()) {
                EndpointInspection.Reachable(
                    normalizedUrl = validation.normalizedUrl,
                    contentType = response.headers["Content-Type"],
                )
            } else {
                EndpointInspection.Failed(SnowFlowError.NetworkError)
            }
        }.getOrElse {
            EndpointInspection.Failed(SnowFlowError.NetworkError)
        }
    }

    fun close() = client.close()
}

