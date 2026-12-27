package com.sxm.livetranslate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 用 MockWebServer 在纯 JVM 上验证 [LiveTranslateClient] 的握手顺序、session.update 内容、
 * 事件解析、时间轴偏移与收尾等待。Base64 / 时钟 / URL 通过构造参数注入，不依赖 Android 框架。
 */
class LiveTranslateClientTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(20)

    private lateinit var server: MockWebServer
    private lateinit var wsUrl: String

    private val encode: (ByteArray) -> String = { Base64.getEncoder().encodeToString(it) }
    private val decode: (String) -> ByteArray = { Base64.getDecoder().decode(it) }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        wsUrl = server.url("/api-ws/v1/realtime?model=${LiveTranslateClient.MODEL}")
            .toString()
            .replaceFirst("http", "ws")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun buildUrlUsesRegionalHosts() {
        val suffix = "/api-ws/v1/realtime?model=${LiveTranslateClient.MODEL}"
        assertEquals("wss://dashscope.aliyuncs.com$suffix", LiveTranslateClient.buildUrl("", false))
        assertEquals("wss://dashscope-intl.aliyuncs.com$suffix", LiveTranslateClient.buildUrl("", true))
        assertEquals(
            "wss://ws-123.cn-beijing.maas.aliyuncs.com$suffix",
            LiveTranslateClient.buildUrl("ws-123", false),
        )
        assertEquals(
            "wss://ws-123.ap-southeast-1.maas.aliyuncs.com$suffix",
            LiveTranslateClient.buildUrl("ws-123", true),
        )
    }

    @Test
    fun connectSendsAuthAndExpectedSessionUpdate() = runBlocking {
        val peer = ServerPeer()
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val probe = Probe()
        val client = createClient(probe)

        client.connect("secret-key", "", false, "zh", mapOf("Mercury" to "默丘里"))

        assertEquals(LiveTranslateClient.State.ACTIVE, client.state)
        val recorded = server.takeRequest(5, TimeUnit.SECONDS)
        assertNotNull(recorded)
        assertEquals("Bearer secret-key", recorded!!.getHeader("Authorization"))
        assertEquals("/api-ws/v1/realtime?model=${LiveTranslateClient.MODEL}", recorded.path)

        val session = peer.awaitMessage("session.update").getJSONObject("session")
        assertEquals("Tina", session.getString("voice"))
        assertEquals("zh", session.getJSONObject("translation").getString("language"))
        assertEquals(
            "默丘里",
            session.getJSONObject("translation")
                .getJSONObject("corpus")
                .getJSONObject("phrases")
                .getString("Mercury"),
        )
        val outputs = session.getJSONArray("output_modalities")
        assertEquals(listOf("text", "audio"), (0 until outputs.length()).map { outputs.getString(it) })
        val turnDetection = session.getJSONObject("audio").getJSONObject("input")
            .getJSONObject("turn_detection")
        assertEquals("speaker_detection", turnDetection.getString("type"))
        assertEquals(0.5, turnDetection.getDouble("threshold"), 0.0)
        assertEquals("pcm", session.getString("input_audio_format"))
        assertEquals("pcm", session.getString("output_audio_format"))
        assertEquals(16000, session.getInt("sample_rate"))
        assertFalse(session.has("input_modalities"))

        client.close()
        assertTrue(peer.closed.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun imageInputDeclaresAudioAndVideoModalities() = runBlocking {
        val peer = ServerPeer()
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val client = createClient(Probe(), imageInput = true)

        client.connect("key", "", false, "en", emptyMap())

        val session = peer.awaitMessage("session.update").getJSONObject("session")
        val modalities = session.getJSONArray("input_modalities")
        assertEquals(listOf("audio", "video"), (0 until modalities.length()).map { modalities.getString(it) })
        assertFalse(session.getJSONObject("translation").has("corpus"))
        client.close()
        assertTrue(peer.closed.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun handshakeWaitsForCreatedAndUpdatedBeforeActivating() = runBlocking {
        val peer = ServerPeer(autoHandshake = false)
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val probe = Probe()
        val client = createClient(probe)

        val connectJob = async(Dispatchers.IO) {
            client.connect("key", "", false, "zh", emptyMap())
        }
        assertTrue(peer.opened.await(5, TimeUnit.SECONDS))
        Thread.sleep(200)
        assertEquals(0, peer.messages.size)
        assertEquals(LiveTranslateClient.State.CONNECTING, client.state)

        peer.send("""{"type":"session.created"}""")
        peer.awaitMessage("session.update")
        Thread.sleep(150)
        // session.updated 尚未到达时不能进入 ACTIVE，也不能开始灌音频
        assertEquals(LiveTranslateClient.State.CONNECTING, client.state)

        peer.send("""{"type":"session.updated"}""")
        connectJob.await()
        assertEquals(LiveTranslateClient.State.ACTIVE, client.state)
        client.close()
        assertTrue(peer.closed.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun parsesEventsAndComputesOffsetsFromAlreadyWrittenBytes() = runBlocking {
        var now = 1_000L
        val peer = ServerPeer()
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val probe = Probe()
        val client = createClient(
            probe,
            translatedBytesAlreadyWritten = 4_800L, // 100ms @48 bytes/ms
            sourceBytesAlreadyWritten = 3_200L,    // 100ms @32 bytes/ms
            now = { now },
        )
        client.connect("key", "", false, "zh", emptyMap())

        peer.send(
            """{"type":"input_audio_buffer.speech_started","item_id":"src1","speaker_id":"speaker_1","audio_start_ms":500}"""
        )
        awaitTrue { client.snapshot().size == 1 }
        var segment = client.snapshot().single()
        assertEquals("speaker_1", segment.speakerId)
        assertEquals(600L, segment.inputStartMs) // 100ms 已写偏移 + 500ms
        assertEquals(1_000L, segment.startedMono)

        peer.send("""{"type":"conversation.item.input_audio_transcription.delta","item_id":"src1","delta":"Hel"}""")
        awaitTrue { client.snapshot().single().sourceText == "Hel" }
        peer.send("""{"type":"conversation.item.input_audio_transcription.delta","item_id":"src1","delta":"lo"}""")
        awaitTrue { client.snapshot().single().sourceText == "Hello" }

        now = 2_000L
        peer.send("""{"type":"input_audio_buffer.speech_stopped","item_id":"src1","audio_end_ms":1500}""")
        awaitTrue { client.snapshot().single().endedMono == 2_000L }
        assertEquals(1_600L, client.snapshot().single().inputEndMs)

        peer.send(
            """{"type":"conversation.item.input_audio_transcription.completed","item_id":"src1","transcript":"Hello there"}"""
        )
        awaitTrue { client.snapshot().single().sourceText == "Hello there" }

        peer.send("""{"type":"conversation.item.created","previous_item_id":"src1","item":{"id":"tr1","role":"assistant"}}""")
        peer.send("""{"type":"response.text.delta","item_id":"tr1","delta":"你好"}""")
        awaitTrue { client.snapshot().single().translationText == "你好" }
        peer.send("""{"type":"response.audio_transcript.delta","item_id":"tr1","delta":"。"}""")
        awaitTrue { client.snapshot().single().translationText == "你好。" }

        val firstPcm = ByteArray(960) { 1 } // 20ms @24kHz
        peer.send("""{"type":"response.audio.delta","delta":"${encode(firstPcm)}"}""")
        awaitTrue { probe.audio.size == 1 }
        segment = client.snapshot().single()
        assertEquals(100L, segment.audioStartMs) // 4800 / 48
        assertEquals(120L, segment.audioEndMs)   // (4800 + 960) / 48
        assertTrue(firstPcm.contentEquals(probe.audio.single()))

        val secondPcm = ByteArray(480) { 2 } // 10ms
        peer.send("""{"type":"response.audio.delta","delta":"${encode(secondPcm)}"}""")
        awaitTrue { probe.audio.size == 2 }
        assertEquals(130L, client.snapshot().single().audioEndMs)

        peer.send("""{"type":"response.done","response":{"status":"completed"}}""")
        assertTrue(probe.errors.isEmpty())
        client.close()
        assertTrue(peer.closed.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun nonCompletedResponseTriggersErrorCallback() = runBlocking {
        val peer = ServerPeer()
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val probe = Probe()
        val client = createClient(probe)
        client.connect("key", "", false, "zh", emptyMap())

        peer.send("""{"type":"response.done","response":{"status":"failed"}}""")
        awaitTrue { probe.errors.contains("翻译响应异常: failed") }
        client.close()
        assertTrue(peer.closed.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun errorEventDuringHandshakeFailsFast() = runBlocking {
        val closedLatch = CountDownLatch(1)
        val peer = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"session.created"}""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (JSONObject(text).optString("type") == "session.update") {
                    webSocket.send("""{"type":"error","code":"InvalidApiKey","message":"bad key"}""")
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closedLatch.countDown()
            }
        }
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val probe = Probe()
        val client = createClient(probe)

        val startedAt = System.nanoTime()
        val error = runCatching {
            client.connect("bad-key", "", false, "zh", emptyMap())
        }.exceptionOrNull()
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)

        assertTrue(error is IllegalStateException)
        assertEquals("服务端错误: bad key", error!!.message)
        assertTrue("收到 error 事件应立即失败，实际等待 ${elapsedMs}ms", elapsedMs < 2_000)
        assertEquals(listOf("服务端错误: bad key"), probe.errors.toList())
        assertEquals(LiveTranslateClient.State.CLOSED, client.state)
        assertTrue(closedLatch.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun transportFailureInvokesCallbackAndFailsConnect() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val probe = Probe()
        val client = createClient(probe)

        val error = runCatching {
            client.connect("key", "", false, "zh", emptyMap())
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(error!!.message!!.startsWith("连接失败:"))
        assertEquals(1, probe.transportFailures.size)
        assertTrue(probe.transportFailures.single().startsWith("连接失败:"))
        assertEquals(LiveTranslateClient.State.CLOSED, client.state)
    }

    @Test
    fun audioAndImageAreSentOnlyWhileActive() = runBlocking {
        val peer = ServerPeer()
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val probe = Probe()
        val client = createClient(probe)

        // 未连接时静默丢弃
        client.sendAudio(byteArrayOf(9, 9, 9))
        client.sendImage(byteArrayOf(8, 8, 8))
        client.connect("key", "", false, "zh", emptyMap())
        assertEquals(1, peer.messages.size) // 只有 session.update

        client.sendAudio(byteArrayOf(1, 2, 3))
        client.sendImage(byteArrayOf(4, 5, 6))
        val audioMsg = peer.awaitMessage("input_audio_buffer.append")
        assertEquals(encode(byteArrayOf(1, 2, 3)), audioMsg.getString("audio"))
        val imageMsg = peer.awaitMessage("input_image_buffer.append")
        assertEquals(encode(byteArrayOf(4, 5, 6)), imageMsg.getString("image"))

        client.finish()
        assertEquals(LiveTranslateClient.State.CLOSED, client.state)
        assertEquals(1, peer.count("session.finish"))

        // 收尾后也不能再发送
        client.sendAudio(byteArrayOf(7, 7, 7))
        client.sendImage(byteArrayOf(6, 6, 6))
        Thread.sleep(150)
        assertEquals(1, peer.count("input_audio_buffer.append"))
        assertEquals(1, peer.count("input_image_buffer.append"))
        assertEquals(1, peer.count("session.finish"))
        assertTrue(probe.closed.get() >= 1)
        assertTrue(peer.closed.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun finishWaitsForSessionFinishedBeforeClosing() = runBlocking {
        val peer = ServerPeer(autoFinish = false)
        server.enqueue(MockResponse().withWebSocketUpgrade(peer))
        val probe = Probe()
        val client = createClient(probe)
        client.connect("key", "", false, "zh", emptyMap())

        val finishJob = async(Dispatchers.IO) { client.finish() }
        peer.awaitMessage("session.finish")
        assertEquals(LiveTranslateClient.State.FINISHING, client.state)
        Thread.sleep(150)
        assertTrue("session.finished 之前 finish() 不应返回", finishJob.isActive)
        assertEquals(0, probe.closed.get())

        peer.send("""{"type":"session.finished"}""")
        finishJob.await()
        assertEquals(LiveTranslateClient.State.CLOSED, client.state)
        assertEquals(1, probe.closed.get())
        assertTrue(peer.closed.await(5, TimeUnit.SECONDS))
    }

    private fun createClient(
        probe: Probe,
        imageInput: Boolean = false,
        translatedBytesAlreadyWritten: Long = 0L,
        sourceBytesAlreadyWritten: Long = 0L,
        now: () -> Long = { 0L },
    ): LiveTranslateClient = LiveTranslateClient(
        onSegmentsChanged = { probe.segmentsChanged.incrementAndGet() },
        onTranslationAudio = { probe.audio.add(it) },
        onError = { probe.errors.add(it) },
        onClosed = { probe.closed.incrementAndGet() },
        onTransportFailure = { probe.transportFailures.add(it) },
        translatedBytesAlreadyWritten = translatedBytesAlreadyWritten,
        sourceBytesAlreadyWritten = sourceBytesAlreadyWritten,
        imageInput = imageInput,
        base64Encode = encode,
        base64Decode = decode,
        elapsedRealtime = now,
        urlBuilder = { _, _ -> wsUrl },
    )

    private class Probe {
        val segmentsChanged = AtomicInteger()
        val audio = CopyOnWriteArrayList<ByteArray>()
        val errors = CopyOnWriteArrayList<String>()
        val closed = AtomicInteger()
        val transportFailures = CopyOnWriteArrayList<String>()
    }

    private class ServerPeer(
        private val autoHandshake: Boolean = true,
        private val autoFinish: Boolean = true,
    ) : WebSocketListener() {
        @Volatile
        private var socket: WebSocket? = null
        val opened = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val messages = CopyOnWriteArrayList<JSONObject>()

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
            opened.countDown()
            if (autoHandshake) webSocket.send("""{"type":"session.created"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = JSONObject(text)
            messages.add(event)
            if (autoHandshake) {
                when (event.optString("type")) {
                    "session.update" -> webSocket.send("""{"type":"session.updated"}""")
                    "session.finish" -> if (autoFinish) {
                        webSocket.send("""{"type":"session.finished"}""")
                    }
                }
            }
        }

        fun send(json: String) {
            val ws = socket ?: error("服务端 WebSocket 尚未打开")
            ws.send(json)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            closed.countDown()
        }

        fun count(type: String): Int = messages.count { it.optString("type") == type }

        fun awaitMessage(type: String, timeoutMs: Long = 5_000): JSONObject {
            awaitTrue(timeoutMs, message = { "未收到消息类型 $type，已收到: $messages" }) {
                messages.any { it.optString("type") == type }
            }
            return messages.first { it.optString("type") == type }
        }
    }

    private companion object {
        fun awaitTrue(
            timeoutMs: Long = 5_000,
            message: () -> String = { "等待条件超时" },
            condition: () -> Boolean,
        ) {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            while (!condition()) {
                if (System.nanoTime() > deadline) throw AssertionError(message())
                Thread.sleep(5)
            }
        }
    }
}
