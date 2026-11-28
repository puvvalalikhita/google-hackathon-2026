package com.deliverex.live.data.remote

import com.deliverex.live.data.model.ActiveP2pCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

sealed interface P2pCallWsEvent {
    data object SocketOpened : P2pCallWsEvent
    data class CallState(val call: ActiveP2pCall, val peers: Int = 1) : P2pCallWsEvent
    data class PeerJoined(val peers: Int) : P2pCallWsEvent
    data class CallAccepted(val call: ActiveP2pCall) : P2pCallWsEvent
    data class CallEnded(val reason: String) : P2pCallWsEvent
    data class AudioChunk(val base64Pcm16k: String, val from: String) : P2pCallWsEvent
    data class BinaryAudioChunk(val frame: ByteArray) : P2pCallWsEvent
    data class PeerMuted(val muted: Boolean) : P2pCallWsEvent
    data class Error(val message: String) : P2pCallWsEvent
    data object Closed : P2pCallWsEvent
}

class P2pCallWebSocketClient(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    @Volatile
    private var ws: WebSocket? = null
    @Volatile
    private var connectedCallId: String? = null
    @Volatile
    private var socketOpen: Boolean = false

    fun isOpenFor(callId: String): Boolean = ws != null && socketOpen && connectedCallId == callId

    fun connect(
        baseUrl: String,
        callId: String,
        role: String,
        onEvent: (P2pCallWsEvent) -> Unit
    ) {
        if (isOpenFor(callId)) return
        disconnect()
        connectedCallId = callId
        val wsUrl = baseUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/ws/p2p-call/$callId/${role.uppercase()}"
        val req = Request.Builder().url(wsUrl).build()
        ws = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socketOpen = true
                onEvent(P2pCallWsEvent.SocketOpened)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (bytes.size >= 2) {
                    onEvent(P2pCallWsEvent.BinaryAudioChunk(bytes.toByteArray()))
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val obj = json.parseToJsonElement(text).jsonObject
                    when (obj["type"]?.jsonPrimitive?.content) {
                        "audio_chunk", "audio" -> {
                            val data = obj["data"]?.jsonPrimitive?.content.orEmpty()
                            val from = obj["from"]?.jsonPrimitive?.content.orEmpty()
                            if (data.isNotBlank()) onEvent(P2pCallWsEvent.AudioChunk(data, from))
                        }
                        "peer_joined" -> {
                            val peers = obj["peers"]?.jsonPrimitive?.intOrNull ?: 2
                            onEvent(P2pCallWsEvent.PeerJoined(peers))
                        }
                        "call_accepted" -> {
                            obj["call"]?.let {
                                val call = json.decodeFromJsonElement(ActiveP2pCall.serializer(), it)
                                onEvent(P2pCallWsEvent.CallAccepted(call))
                            }
                        }
                        "call_state" -> {
                            val peers = obj["peers"]?.jsonPrimitive?.intOrNull ?: 1
                            obj["call"]?.let {
                                val call = json.decodeFromJsonElement(ActiveP2pCall.serializer(), it)
                                onEvent(P2pCallWsEvent.CallState(call, peers))
                            }
                        }
                        "call_ended" -> {
                            val reason = obj["reason"]?.jsonPrimitive?.content ?: "ended"
                            onEvent(P2pCallWsEvent.CallEnded(reason))
                        }
                        "peer_muted" -> {
                            val muted = obj["muted"]?.jsonPrimitive?.booleanOrNull ?: false
                            onEvent(P2pCallWsEvent.PeerMuted(muted))
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socketOpen = false
                if (ws === webSocket) ws = null
                onEvent(P2pCallWsEvent.Error(t.message ?: "Call socket error"))
                onEvent(P2pCallWsEvent.Closed)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socketOpen = false
                if (ws === webSocket) ws = null
                onEvent(P2pCallWsEvent.Closed)
            }
        })
    }

    /** Zero-copy binary audio send with TCP backpressure guard (caps uplink backlog to ~100ms). */
    fun sendBinaryAudioFrame(frame: ByteArray) {
        val active = ws ?: return
        if (!socketOpen) return
        if (active.queueSize() > 16_384L) return
        active.send(frame.toByteString(0, frame.size))
    }

    fun sendAudioChunk(base64Pcm16k: String) {
        val active = ws ?: return
        if (!socketOpen) return
        if (active.queueSize() > 24_576L) return
        val payload = buildJsonObject {
            put("type", "audio_chunk")
            put("data", base64Pcm16k)
        }.toString()
        active.send(payload)
    }

    fun sendMuteState(muted: Boolean) {
        val active = ws ?: return
        if (!socketOpen) return
        val payload = buildJsonObject {
            put("type", "mute_state")
            put("muted", muted)
        }.toString()
        active.send(payload)
    }

    fun disconnect() {
        socketOpen = false
        connectedCallId = null
        runCatching { ws?.close(1000, "Call ended") }
        ws = null
    }
}
