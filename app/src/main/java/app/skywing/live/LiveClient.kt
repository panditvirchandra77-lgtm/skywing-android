package app.skywing.live

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/**
 * Gemini Live API (BidiGenerateContent) WebSocket client.
 * Sends setup FIRST -> waits for setupComplete -> streams realtimeInput.audio.
 * Receives 24 kHz PCM audio and toolCall events.
 */
class LiveClient(
    private val apiKey: String,
    private val model: String = "models/gemini-2.0-flash-exp",
    private val onReady: () -> Unit,
    private val onAudio24k: (ByteArray) -> Unit,
    private val onToolCall: (id: String, name: String, args: JSONObject) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val client = OkHttpClient()
    private var ws: WebSocket? = null
    @Volatile private var ready = false

    fun connect() {
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent?key=$apiKey"
        val req = Request.Builder().url(url).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onStatus("Voice connected, sending setup...")
                sendSetup(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                ready = false
                onStatus("Voice error: ${t.message}")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                ready = false
                onStatus("Voice closed: $reason")
            }
        })
    }

    private fun sendSetup(webSocket: WebSocket) {
        val setup = JSONObject().put(
            "setup",
            JSONObject()
                .put("model", model)
                .put(
                    "generationConfig",
                    JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
                )
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "You are SkyWing, a concise Hinglish live browser assistant. Always call get_app_state once before clicking."
                            )
                        )
                    )
                )
        )
        webSocket.send(setup.toString())
    }

    fun sendPcm16k(pcm: ByteArray) {
        if (!ready) return
        val b64 = Base64.encodeToString(pcm, Base64.NO_WRAP)
        val msg = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "mediaChunks",
                JSONArray().put(
                    JSONObject()
                        .put("mimeType", "audio/pcm;rate=16000")
                        .put("data", b64)
                )
            )
        )
        ws?.send(msg.toString())
    }

    fun sendToolResponse(id: String, name: String, responseObj: JSONObject) {
        val msg = JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", id)
                        .put("name", name)
                        .put("response", responseObj)
                )
            )
        )
        ws?.send(msg.toString())
    }

    fun close() {
        ready = false
        ws?.close(1000, "User closed")
        ws = null
    }

    private fun handleMessage(text: String) {
        try {
            val root = JSONObject(text)
            if (root.has("setupComplete")) {
                ready = true
                onStatus("Voice ready")
                onReady()
                return
            }
            val serverContent = root.optJSONObject("serverContent")
            val modelTurn = serverContent?.optJSONObject("modelTurn")
            val parts = modelTurn?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val inline = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
                    val mime = inline.optString("mimeType", "")
                    if (mime.startsWith("audio/pcm")) {
                        val b64 = inline.optString("data", "")
                        if (b64.isNotEmpty()) {
                            onAudio24k(Base64.decode(b64, Base64.DEFAULT))
                        }
                    }
                }
            }
            val toolCall = root.optJSONObject("toolCall")
            val fnCalls = toolCall?.optJSONArray("functionCalls")
            if (fnCalls != null) {
                for (i in 0 until fnCalls.length()) {
                    val c = fnCalls.getJSONObject(i)
                    onToolCall(
                        c.optString("id", ""),
                        c.optString("name", ""),
                        c.optJSONObject("args") ?: JSONObject()
                    )
                }
            }
        } catch (_: Exception) {}
    }
}
