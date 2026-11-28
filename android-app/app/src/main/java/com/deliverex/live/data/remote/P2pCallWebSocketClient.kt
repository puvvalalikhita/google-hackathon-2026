package com.deliverex.live.data.remote

import com.deliverex.live.data.model.ActiveP2pCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

sealed interface P2pCallWsEvent {
    data class CallState(val call: ActiveP2pCall) : P2pCallWsEvent
    data class CallAccepted(val call: ActiveP2pCall) : P2pCallWsEvent
    data class CallEnded(val reason: String) : P2pCallWsEvent
    data class AudioChunk(val base64Pcm16k: String, val from: String) : P2pCallWsEvent
    data class PeerMuted(val muted: Boolean) : P2pCallWsEvent
    data class Error(val message: String) : P2pCallWsEvent
    data object Closed : P2pCallWsEvent
}

class P2pCallWebSocketClient(
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private var ws: WebSocket? = null

    fun connect(
        baseUrl: String,
        callId: String,
        role: String,
        onEvent: (P2pCallWsEvent) -> Unit
    ) {
        disconnect()
        val wsUrl = baseUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/ws/p2p-call/$callId/${role.uppercase()}"
        val req = Request.Builder().url(wsUrl).build()
        ws = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val obj = json.parseToJsonElement(text).jsonObject
                    when (obj["type"]?.jsonPrimitive?.content) {
                        "audio_chunk" -> {
                            val data = obj["data"]?.jsonPrimitive?.content.orEmpty()
                            val from = obj["from"]?.jsonPrimitive?.content.orEmpty()
                            if (data.isNotBlank()) onEvent(P2pCallWsEvent.AudioChunk(data, from))
                        }
                        "call_accepted" -> {
                            obj["call"]?.let {
                                val call = json.decodeFromJsonElement(ActiveP2pCall.serializer(), it)
                                onEvent(P2pCallWsEvent.CallAccepted(call))
                            }
                        }
                        "call_state" -> {
                            obj["call"]?.let {
                                val call = json.decodeFromJsonElement(ActiveP2pCall.serializer(), it)
                                onEvent(P2pCallWsEvent.CallState(call))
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
                onEvent(P2pCallWsEvent.Error(t.message ?: "Call socket error"))
                onEvent(P2pCallWsEvent.Closed)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onEvent(P2pCallWsEvent.Closed)
            }
        })
    }

    fun sendAudioChunk(base64Pcm16k: String) {
        val payload = buildJsonObject {
            put("type", "audio_chunk")
            put("data", base64Pcm16k)
        }.toString()
        ws?.send(payload)
    }

    fun sendMuteState(muted: Boolean) {
        val payload = buildJsonObject {
            put("type", "mute_state")
            put("muted", muted)
        }.toString()
        ws?.send(payload)
    }

    fun disconnect() {
        runCatching { ws?.close(1000, "Call ended") }
        ws = null
    }
}
