package com.github.damontecres.wholphin.services.directvod

import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import timber.log.Timber
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

class GooseFlixDirectVodClientTest {
    private val testDispatcher = StandardTestDispatcher()
    private val recordedLogs = mutableListOf<String>()
    private val recordedLogEntries = mutableListOf<Pair<Int, String>>()
    private val recordingTree =
        object : Timber.Tree() {
            override fun log(
                priority: Int,
                tag: String?,
                message: String,
                t: Throwable?,
            ) {
                val entry =
                    buildString {
                        append(message)
                        if (t != null) {
                            append(" | ")
                            append(t.stackTraceToString())
                        }
                    }
                recordedLogs += entry
                recordedLogEntries += priority to entry
            }
        }

    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)
        recordedLogs.clear()
        recordedLogEntries.clear()
        Timber.plant(recordingTree)
    }

    @After
    fun tearDown() {
        Timber.uproot(recordingTree)
        WholphinDispatchers.reset()
    }

    private fun fakeClient(
        handler: (okhttp3.Request, String) -> Response,
    ): Pair<GooseFlixDirectVodClient, AtomicInteger> {
        val calls = AtomicInteger(0)
        val okHttp =
            OkHttpClient
                .Builder()
                .addInterceptor(
                    Interceptor { chain ->
                        calls.incrementAndGet()
                        val req = chain.request()
                        val bodyStr =
                            Buffer().let { buf ->
                                req.body?.writeTo(buf)
                                buf.readUtf8()
                            }
                        handler(req, bodyStr)
                    },
                ).build()
        return GooseFlixDirectVodClient(okHttp) to calls
    }

    private fun jsonResponse(
        request: okhttp3.Request,
        code: Int,
        body: String,
    ): Response =
        Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun `happy path eligible true resolves signed stream url and verifies wire contract`() =
        runTest(testDispatcher) {
            var capturedPath: String? = null
            var capturedApiKey: String? = null
            var capturedBody: String? = null
            val secretToken = "jf_super_secret_token_987654"
            val signedUrl = "https://cdn.torbox.app/dl/secret_sig_xyz123/Movie.2024.mkv?token=signed_cdn_secret_abc"

            val (client, calls) =
                fakeClient { req, body ->
                    capturedPath = req.url.encodedPath
                    capturedApiKey = req.header("X-Api-Key")
                    capturedBody = body
                    jsonResponse(
                        req,
                        200,
                        """
                        {
                          "eligible": true,
                          "stream_url": "$signedUrl",
                          "expires_in": 10800,
                          "container": "mkv",
                          "filename": "Movie.2024.mkv",
                          "item_id": "item-123",
                          "fallback_jellyfin": true
                        }
                        """.trimIndent(),
                    )
                }

            val config =
                DirectVodConfig(
                    enabled = true,
                    baseUrl = "https://add.beefmc.com/",
                    accessToken = secretToken,
                    clientVersion = "1.1.2-150-gtest",
                )

            val result = client.resolve(config, itemId = "item-123", mediaSourceId = "src-456")

            Assert.assertEquals(1, calls.get())
            Assert.assertEquals("/api/gooseflix/direct-vod/resolve", capturedPath)
            Assert.assertEquals(secretToken, capturedApiKey)

            val parsedReq = Json.parseToJsonElement(capturedBody!!).jsonObject
            Assert.assertEquals("item-123", parsedReq["item_id"]?.jsonPrimitive?.content)
            Assert.assertEquals("src-456", parsedReq["media_source_id"]?.jsonPrimitive?.content)
            Assert.assertEquals("1.1.2-150-gtest", parsedReq["client_version"]?.jsonPrimitive?.content)

            Assert.assertTrue(result is DirectVodResolveResult.Eligible)
            val eligible = result as DirectVodResolveResult.Eligible
            Assert.assertEquals(signedUrl, eligible.streamUrl)
            Assert.assertEquals(10800L, eligible.expiresInSeconds)
            Assert.assertEquals("mkv", eligible.container)
            Assert.assertEquals("Movie.2024.mkv", eligible.filename)
            Assert.assertEquals("item-123", eligible.itemId)

            // Redaction check: neither Timber logs nor toString() may leak token or signed CDN URL
            assertNoSecretsLeaked(secretToken, signedUrl, "secret_sig_xyz123", "signed_cdn_secret_abc", "cdn.torbox.app")
            Assert.assertFalse(eligible.toString().contains("cdn.torbox.app"))
            Assert.assertFalse(eligible.toString().contains("signed_cdn_secret_abc"))
            Assert.assertFalse(config.toString().contains(secretToken))
        }

    @Test
    fun `eligible false returns fallback with server reason`() =
        runTest(testDispatcher) {
            val (client, calls) =
                fakeClient { req, _ ->
                    jsonResponse(
                        req,
                        200,
                        """{"eligible": false, "reason": "not_torbox", "fallback_jellyfin": true}""",
                    )
                }
            val config =
                DirectVodConfig(
                    enabled = true,
                    baseUrl = "https://add.beefmc.com",
                    accessToken = "token-abc",
                    clientVersion = "1.1.2",
                )

            val result = client.resolve(config, itemId = "item-local")

            Assert.assertEquals(1, calls.get())
            Assert.assertEquals(
                DirectVodResolveResult.Fallback(reason = "not_torbox", httpCode = 200),
                result,
            )
            // Must log at INFO (priority 4) so it remains visible under release Timber
            Assert.assertTrue(
                recordedLogEntries.any { (priority, msg) ->
                    priority >= 4 && msg.contains("DirectVod resolve ineligible:")
                },
            )
        }

    @Test
    fun `http 500 returns fallback without throwing`() =
        runTest(testDispatcher) {
            val (client, calls) =
                fakeClient { req, _ ->
                    jsonResponse(req, 500, """{"error": "internal"}""")
                }
            val config =
                DirectVodConfig(
                    enabled = true,
                    baseUrl = "https://add.beefmc.com",
                    accessToken = "token-abc",
                    clientVersion = "1.1.2",
                )

            val result = client.resolve(config, itemId = "item-500")

            Assert.assertEquals(1, calls.get())
            Assert.assertEquals(
                DirectVodResolveResult.Fallback(reason = "http_500", httpCode = 500),
                result,
            )
            Assert.assertTrue(
                recordedLogEntries.any { (priority, msg) ->
                    priority >= 4 && msg.contains("DirectVod resolve fallback:")
                },
            )
        }

    @Test
    fun `timeout returns timeout fallback without throwing`() =
        runTest(testDispatcher) {
            val (client, calls) =
                fakeClient { _, _ ->
                    throw SocketTimeoutException("read timed out")
                }
            val config =
                DirectVodConfig(
                    enabled = true,
                    baseUrl = "https://add.beefmc.com",
                    accessToken = "token-abc",
                    clientVersion = "1.1.2",
                )

            val result = client.resolve(config, itemId = "item-timeout")

            Assert.assertEquals(1, calls.get())
            Assert.assertEquals(
                DirectVodResolveResult.Fallback(reason = GooseFlixDirectVodClient.REASON_TIMEOUT),
                result,
            )
            Assert.assertTrue(
                recordedLogEntries.any { (priority, msg) ->
                    priority >= 4 && msg.contains("DirectVod resolve timeout:")
                },
            )
        }

    @Test
    fun `toggle off skips network call completely for resolve and telemetry`() =
        runTest(testDispatcher) {
            val (client, calls) =
                fakeClient { _, _ ->
                    throw AssertionError("Network must not be called when Direct VOD toggle is OFF")
                }
            val config =
                DirectVodConfig(
                    enabled = false,
                    baseUrl = "https://add.beefmc.com",
                    accessToken = "token-abc",
                    clientVersion = "1.1.2",
                )

            val resolveResult = client.resolve(config, itemId = "item-off")
            val telemetrySent =
                client.sendTelemetry(
                    config,
                    DirectVodTelemetryRequest(
                        itemId = "item-off",
                        event = DirectVodTelemetryEvent.START.wireValue,
                        directPlay = true,
                    ),
                )

            Assert.assertEquals(0, calls.get())
            Assert.assertEquals(
                DirectVodResolveResult.Fallback(reason = GooseFlixDirectVodClient.REASON_TOGGLE_OFF),
                resolveResult,
            )
            Assert.assertFalse(telemetrySent)
        }

    @Test
    fun `telemetry posts locked schema and redacts urls in reason and logs`() =
        runTest(testDispatcher) {
            var capturedPath: String? = null
            var capturedApiKey: String? = null
            var capturedBody: String? = null
            val secretToken = "jf_telemetry_secret_token_555"
            val leakedUrl = "https://cdn.torbox.app/dl/private_path?token=leaked_sig_999"

            val (client, calls) =
                fakeClient { req, body ->
                    capturedPath = req.url.encodedPath
                    capturedApiKey = req.header("X-Api-Key")
                    capturedBody = body
                    jsonResponse(req, 200, """{"ok": true}""")
                }
            val config =
                DirectVodConfig(
                    enabled = true,
                    baseUrl = "https://add.beefmc.com",
                    accessToken = secretToken,
                    clientVersion = "1.1.2-test",
                )

            val ok =
                client.sendTelemetry(
                    config,
                    DirectVodTelemetryRequest(
                        itemId = "item-77",
                        event = DirectVodTelemetryEvent.FALLBACK.wireValue,
                        positionTicks = 123_000_000L,
                        durationTicks = 999_000_000L,
                        reason = "failed loading $leakedUrl",
                        directPlay = false,
                        clientVersion = "1.1.2-test",
                    ),
                )

            Assert.assertTrue(ok)
            Assert.assertEquals(1, calls.get())
            Assert.assertEquals("/api/gooseflix/direct-vod/telemetry", capturedPath)
            Assert.assertEquals(secretToken, capturedApiKey)

            val parsed = Json.parseToJsonElement(capturedBody!!).jsonObject
            Assert.assertEquals("item-77", parsed["item_id"]?.jsonPrimitive?.content)
            Assert.assertEquals("fallback", parsed["event"]?.jsonPrimitive?.content)
            Assert.assertEquals(123_000_000L, parsed["position_ticks"]?.jsonPrimitive?.content?.toLong())
            Assert.assertEquals(999_000_000L, parsed["duration_ticks"]?.jsonPrimitive?.content?.toLong())
            Assert.assertEquals(false, parsed["direct_play"]?.jsonPrimitive?.content?.toBoolean())
            val wireReason = parsed["reason"]?.jsonPrimitive?.content.orEmpty()
            Assert.assertFalse(wireReason.contains("cdn.torbox.app"))
            Assert.assertFalse(wireReason.contains("leaked_sig_999"))
            Assert.assertTrue(wireReason.contains("<redacted-url>"))

            assertNoSecretsLeaked(secretToken, leakedUrl, "leaked_sig_999", "cdn.torbox.app")
        }

    @Test
    fun `network error during resolve or telemetry never leaks secrets or throws`() =
        runTest(testDispatcher) {
            val secretToken = "jf_secret_network_fail_token"
            val signedUrl = "https://cdn.torbox.app/stream?token=secret_cdn_999"
            val (client, _) =
                fakeClient { _, _ ->
                    throw IOException("Connection reset while contacting $signedUrl with $secretToken")
                }
            val config =
                DirectVodConfig(
                    enabled = true,
                    baseUrl = "https://add.beefmc.com",
                    accessToken = secretToken,
                    clientVersion = "1.1.2-test",
                )

            val resolveResult = client.resolve(config, itemId = "item-neterr")
            val telemetrySent =
                client.sendTelemetry(
                    config,
                    DirectVodTelemetryRequest(
                        itemId = "item-neterr",
                        event = DirectVodTelemetryEvent.START.wireValue,
                        directPlay = true,
                    ),
                )

            Assert.assertEquals(
                DirectVodResolveResult.Fallback(reason = GooseFlixDirectVodClient.REASON_NETWORK_ERROR),
                resolveResult,
            )
            Assert.assertFalse(telemetrySent)
            assertNoSecretsLeaked(secretToken, signedUrl, "secret_cdn_999", "cdn.torbox.app")
        }

    @Test
    fun `eligible true with blank stream url safely falls back`() =
        runTest(testDispatcher) {
            val (client, _) =
                fakeClient { req, _ ->
                    jsonResponse(req, 200, """{"eligible": true, "stream_url": ""}""")
                }
            val config =
                DirectVodConfig(
                    enabled = true,
                    baseUrl = "https://add.beefmc.com",
                    accessToken = "token-abc",
                    clientVersion = "1.1.2",
                )

            val result = client.resolve(config, itemId = "item-blank-url")
            Assert.assertEquals(
                DirectVodResolveResult.Fallback(
                    reason = GooseFlixDirectVodClient.REASON_EMPTY_STREAM_URL,
                    httpCode = 200,
                ),
                result,
            )
        }

    @Test
    fun `redactForLog strips urls and secrets`() {
        val cleaned =
            GooseFlixDirectVodClient.redactForLog(
                "Error token=mySecretToken99 url=https://cdn.torbox.app/path?sig=abc123 done",
                secrets = listOf("mySecretToken99"),
            )
        Assert.assertFalse(cleaned.contains("mySecretToken99"))
        Assert.assertFalse(cleaned.contains("cdn.torbox.app"))
        Assert.assertFalse(cleaned.contains("abc123"))
        Assert.assertTrue(cleaned.contains("<redacted>"))
        Assert.assertTrue(cleaned.contains("<redacted-url>"))
    }

    private fun assertNoSecretsLeaked(vararg forbidden: String) {
        for (line in recordedLogs) {
            for (secret in forbidden) {
                Assert.assertFalse(
                    "Log leaked forbidden token/url '$secret': $line",
                    line.contains(secret),
                )
            }
        }
    }
}
