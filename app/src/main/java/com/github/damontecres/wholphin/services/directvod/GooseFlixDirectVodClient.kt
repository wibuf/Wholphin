package com.github.damontecres.wholphin.services.directvod

import com.github.damontecres.wholphin.services.hilt.StandardOkHttpClient
import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork-only (GooseFlix #1817 / #1813 Phase 1): standalone client for Scuffed's Direct TorBox VOD
 * resolver and playback telemetry endpoints.
 *
 * Intentionally decoupled from Jellyfin SDK types (no `org.jellyfin.sdk.*` imports) so Phase 4
 * Scuffed-native auth and catalog can reuse this exact boundary without refactoring playback.
 *
 * Security / privacy invariants:
 * - Never logs `X-Api-Key` / access tokens.
 * - Never logs signed CDN `stream_url` values (including in `toString()` or error messages).
 * - Enforces a strict 3000 ms total timeout on resolve so playback always falls back quickly.
 * - Fails closed / silently falls back on any toggle-off, network error, timeout, non-200 HTTP,
 *   malformed response, or `eligible == false`.
 */
@Singleton
class GooseFlixDirectVodClient
    @Inject
    constructor(
        @param:StandardOkHttpClient private val baseOkHttpClient: OkHttpClient,
    ) {
        private val resolveClient: OkHttpClient by lazy {
            baseOkHttpClient
                .newBuilder()
                .connectTimeout(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
        }

        private val telemetryClient: OkHttpClient by lazy {
            baseOkHttpClient
                .newBuilder()
                .connectTimeout(TELEMETRY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(TELEMETRY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(TELEMETRY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(TELEMETRY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
        }

        /**
         * Resolves a Direct TorBox VOD stream URL via `POST <scuffed_url>/api/gooseflix/direct-vod/resolve`.
         *
         * Never throws on network/HTTP/parse errors — always returns [DirectVodResolveResult.Fallback]
         * so the player can fall back silently to stock Jellyfin playback.
         */
        suspend fun resolve(
            config: DirectVodConfig,
            itemId: String,
            mediaSourceId: String? = null,
        ): DirectVodResolveResult {
            if (!config.enabled) {
                return DirectVodResolveResult.Fallback(reason = REASON_TOGGLE_OFF)
            }
            val token = config.accessToken.trim()
            if (token.isEmpty()) {
                return DirectVodResolveResult.Fallback(reason = REASON_MISSING_TOKEN)
            }
            val endpoint = buildEndpointUrl(config.baseUrl, RESOLVE_PATH)
                ?: return DirectVodResolveResult.Fallback(reason = REASON_INVALID_BASE_URL)

            val payload =
                DirectVodResolveRequest(
                    itemId = itemId,
                    mediaSourceId = mediaSourceId?.takeIf { it.isNotBlank() },
                    clientVersion = config.clientVersion.takeIf { it.isNotBlank() },
                )
            val bodyJson = json.encodeToString(payload)
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header(HEADER_API_KEY, token)
                    .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

            return withContext(WholphinDispatchers.IO) {
                val startedAt = System.nanoTime()
                try {
                    resolveClient.newCall(request).execute().use { response ->
                        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                        val code = response.code
                        if (code != 200) {
                            Timber.d(
                                "DirectVod resolve fallback: itemId=%s http=%d elapsedMs=%d",
                                itemId,
                                code,
                                elapsedMs,
                            )
                            return@withContext DirectVodResolveResult.Fallback(
                                reason = "http_$code",
                                httpCode = code,
                            )
                        }
                        val rawBody = response.body.string()
                        val parsed =
                            try {
                                json.decodeFromString<DirectVodResolveResponse>(rawBody)
                            } catch (ex: Exception) {
                                Timber.w(
                                    "DirectVod resolve parse error: itemId=%s error=%s",
                                    itemId,
                                    ex.javaClass.simpleName,
                                )
                                return@withContext DirectVodResolveResult.Fallback(
                                    reason = REASON_PARSE_ERROR,
                                    httpCode = code,
                                )
                            }

                        if (!parsed.eligible) {
                            val reason = parsed.reason?.takeIf { it.isNotBlank() }
                                ?: parsed.error?.takeIf { it.isNotBlank() }
                                ?: REASON_INELIGIBLE
                            Timber.d(
                                "DirectVod resolve ineligible: itemId=%s reason=%s elapsedMs=%d",
                                itemId,
                                sanitizeReason(reason),
                                elapsedMs,
                            )
                            return@withContext DirectVodResolveResult.Fallback(
                                reason = sanitizeReason(reason),
                                httpCode = code,
                            )
                        }

                        val streamUrl = parsed.streamUrl?.trim().orEmpty()
                        if (streamUrl.isEmpty() || streamUrl.toHttpUrlOrNull() == null) {
                            Timber.w("DirectVod resolve returned eligible=true with invalid stream URL: itemId=%s", itemId)
                            return@withContext DirectVodResolveResult.Fallback(
                                reason = REASON_EMPTY_STREAM_URL,
                                httpCode = code,
                            )
                        }

                        Timber.i(
                            "DirectVod resolve eligible: itemId=%s container=%s expiresIn=%s elapsedMs=%d",
                            itemId,
                            parsed.container,
                            parsed.expiresIn,
                            elapsedMs,
                        )
                        DirectVodResolveResult.Eligible(
                            streamUrl = streamUrl,
                            expiresInSeconds = parsed.expiresIn,
                            container = parsed.container?.takeIf { it.isNotBlank() },
                            filename = parsed.filename?.takeIf { it.isNotBlank() },
                            itemId = parsed.itemId?.takeIf { it.isNotBlank() } ?: itemId,
                        )
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: SocketTimeoutException) {
                    Timber.d("DirectVod resolve timeout: itemId=%s", itemId)
                    DirectVodResolveResult.Fallback(reason = REASON_TIMEOUT)
                } catch (ex: InterruptedIOException) {
                    Timber.d("DirectVod resolve call timeout: itemId=%s", itemId)
                    DirectVodResolveResult.Fallback(reason = REASON_TIMEOUT)
                } catch (ex: Exception) {
                    Timber.d(
                        "DirectVod resolve network error: itemId=%s error=%s",
                        itemId,
                        ex.javaClass.simpleName,
                    )
                    DirectVodResolveResult.Fallback(reason = REASON_NETWORK_ERROR)
                }
            }
        }

        /**
         * Posts fire-and-forget playback telemetry to `POST <scuffed_url>/api/gooseflix/direct-vod/telemetry`.
         *
         * Returns true if accepted (HTTP 2xx), false otherwise. Never throws on network failures
         * and never blocks playback.
         */
        suspend fun sendTelemetry(
            config: DirectVodConfig,
            payload: DirectVodTelemetryRequest,
        ): Boolean {
            if (!config.enabled) return false
            val token = config.accessToken.trim()
            if (token.isEmpty()) return false
            val endpoint = buildEndpointUrl(config.baseUrl, TELEMETRY_PATH) ?: return false

            val sanitizedPayload =
                payload.copy(
                    reason = payload.reason?.let(::sanitizeReason),
                )
            val bodyJson = json.encodeToString(sanitizedPayload)
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header(HEADER_API_KEY, token)
                    .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

            return withContext(WholphinDispatchers.IO) {
                try {
                    telemetryClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            Timber.d(
                                "DirectVod telemetry non-2xx: event=%s itemId=%s http=%d",
                                sanitizedPayload.event,
                                sanitizedPayload.itemId,
                                response.code,
                            )
                        }
                        response.isSuccessful
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.d(
                        "DirectVod telemetry failed: event=%s itemId=%s error=%s",
                        sanitizedPayload.event,
                        sanitizedPayload.itemId,
                        ex.javaClass.simpleName,
                    )
                    false
                }
            }
        }

        companion object {
            const val DEFAULT_SCUFFED_BASE_URL = "https://add.beefmc.com"
            const val RESOLVE_PATH = "api/gooseflix/direct-vod/resolve"
            const val TELEMETRY_PATH = "api/gooseflix/direct-vod/telemetry"
            const val HEADER_API_KEY = "X-Api-Key"
            const val RESOLVE_TIMEOUT_MS = 3_000L
            const val TELEMETRY_TIMEOUT_MS = 3_000L

            const val REASON_TOGGLE_OFF = "toggle_off"
            const val REASON_MISSING_TOKEN = "missing_token"
            const val REASON_INVALID_BASE_URL = "invalid_base_url"
            const val REASON_TIMEOUT = "timeout"
            const val REASON_NETWORK_ERROR = "network_error"
            const val REASON_PARSE_ERROR = "parse_error"
            const val REASON_INELIGIBLE = "ineligible"
            const val REASON_EMPTY_STREAM_URL = "empty_stream_url"

            private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
            private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

            internal val json =
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                    encodeDefaults = true
                }

            /**
             * Resolves the effective Scuffed base URL from user preference or build default,
             * trimming whitespace and trailing slashes.
             */
            fun normalizeBaseUrl(
                configuredUrl: String?,
                fallbackUrl: String = DEFAULT_SCUFFED_BASE_URL,
            ): String {
                val chosen = configuredUrl?.trim().takeIf { !it.isNullOrEmpty() } ?: fallbackUrl.trim()
                return chosen.trimEnd('/')
            }

            /**
             * Builds `<scheme>://<host>[:port]/<path>` from a base URL, supporting both plain
             * hosts (`https://add.beefmc.com`) and base URLs with a trailing slash.
             */
            fun buildEndpointUrl(
                baseUrl: String,
                relativePath: String,
            ): HttpUrl? {
                val trimmed = baseUrl.trim().trimEnd('/')
                if (trimmed.isEmpty()) return null
                val parsed = trimmed.toHttpUrlOrNull() ?: return null
                if (parsed.scheme != "http" && parsed.scheme != "https") return null
                return parsed
                    .newBuilder()
                    .addPathSegments(relativePath.trimStart('/'))
                    .build()
            }

            /**
             * Redacts any secret tokens or HTTP(S) URLs before logging or emitting telemetry reasons.
             */
            fun redactForLog(
                message: String,
                secrets: Collection<String> = emptyList(),
            ): String {
                var out = URL_REGEX.replace(message, "<redacted-url>")
                for (secret in secrets) {
                    val trimmed = secret.trim()
                    if (trimmed.length >= 4) {
                        out = out.replace(trimmed, "<redacted>")
                    }
                }
                return out
            }

            internal fun sanitizeReason(raw: String): String =
                redactForLog(raw)
                    .replace('\n', ' ')
                    .replace('\r', ' ')
                    .trim()
                    .take(120)
        }
    }

/**
 * Runtime configuration for [GooseFlixDirectVodClient]. Decoupled from Jellyfin SDK types.
 */
data class DirectVodConfig(
    val enabled: Boolean,
    val baseUrl: String,
    val accessToken: String,
    val clientVersion: String,
) {
    override fun toString(): String =
        "DirectVodConfig(enabled=$enabled, baseUrl=${baseUrl.take(64)}, accessToken=<redacted>, clientVersion=$clientVersion)"
}

@Serializable
data class DirectVodResolveRequest(
    @SerialName("item_id") val itemId: String,
    @SerialName("media_source_id") val mediaSourceId: String? = null,
    @SerialName("client_version") val clientVersion: String? = null,
)

@Serializable
data class DirectVodResolveResponse(
    @SerialName("eligible") val eligible: Boolean = false,
    @SerialName("stream_url") val streamUrl: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("container") val container: String? = null,
    @SerialName("filename") val filename: String? = null,
    @SerialName("item_id") val itemId: String? = null,
    @SerialName("reason") val reason: String? = null,
    @SerialName("error") val error: String? = null,
    @SerialName("fallback_jellyfin") val fallbackJellyfin: Boolean = true,
) {
    override fun toString(): String =
        "DirectVodResolveResponse(eligible=$eligible, streamUrl=<redacted>, expiresIn=$expiresIn, container=$container, itemId=$itemId, reason=$reason)"
}

sealed interface DirectVodResolveResult {
    data class Eligible(
        val streamUrl: String,
        val expiresInSeconds: Long?,
        val container: String?,
        val filename: String?,
        val itemId: String,
    ) : DirectVodResolveResult {
        /** Never expose the signed CDN URL if this object is interpolated into logs. */
        override fun toString(): String =
            "DirectVodResolveResult.Eligible(streamUrl=<redacted>, expiresInSeconds=$expiresInSeconds, container=$container, filename=$filename, itemId=$itemId)"
    }

    data class Fallback(
        val reason: String,
        val httpCode: Int? = null,
    ) : DirectVodResolveResult
}

enum class DirectVodTelemetryEvent(
    val wireValue: String,
) {
    START("start"),
    PROGRESS("progress"),
    STOP("stop"),
    FALLBACK("fallback"),
}

@Serializable
data class DirectVodTelemetryRequest(
    @SerialName("item_id") val itemId: String,
    @SerialName("event") val event: String,
    @SerialName("position_ticks") val positionTicks: Long = 0L,
    @SerialName("duration_ticks") val durationTicks: Long = 0L,
    @SerialName("reason") val reason: String? = null,
    @SerialName("direct_play") val directPlay: Boolean = false,
    @SerialName("client_version") val clientVersion: String? = null,
)
