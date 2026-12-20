package app.skywing.live

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var urlInput: EditText
    private lateinit var statusText: TextView
    private lateinit var btnMic: Button
    private lateinit var inkOverlay: InkOverlayView

    private val diffEngine = DomDiffEngine()
    private val actionGuard = ActionGuard()
    private lateinit var browserTools: BrowserTools
    private val httpClient = OkHttpClient()

    private var micRecorder: MicRecorder? = null
    private var speaker: Speaker? = null
    private var liveClient: LiveClient? = null
    private var voiceActive = false

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        urlInput = findViewById(R.id.urlInput)
        statusText = findViewById(R.id.statusText)
        btnMic = findViewById(R.id.btnMic)
        inkOverlay = findViewById(R.id.inkOverlay)

        browserTools = BrowserTools(webView, diffEngine, actionGuard, inkOverlay)

        WebView.setWebContentsDebuggingEnabled(true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                urlInput.setText(url ?: "")
                diffEngine.reset()
                statusText.text = "Loaded • Tap Diff or Mic"
            }
        }

        // User touch immediately pauses AI (Glasswing safety rule)
        webView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                actionGuard.pauseByUser()
                speaker?.interrupt()
                statusText.text = "AI paused by user touch"
            }
            false
        }

        findViewById<Button>(R.id.btnGo).setOnClickListener { loadFromInput() }
        urlInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                loadFromInput()
                true
            } else false
        }

        findViewById<Button>(R.id.btnState).setOnClickListener {
            actionGuard.resume()
            browserTools.getAppState { diff ->
                val count = diff.added.size + diff.changed.size
                statusText.text = "rev=${diff.revision} (${if (diff.isFullSnapshot) "FULL" else "DIFF"}) • $count nodes"
            }
        }

        findViewById<Button>(R.id.btnKey).setOnClickListener { showConfigDialog() }
        btnMic.setOnClickListener { toggleVoice() }

        loadFromInput()
    }

    private val defaultBrainUrl = BuildConfig.BRAIN_URL.ifBlank { "https://nebula-claw.tailed4b62.ts.net:8443/gw" }
    private val defaultBrainModel = "openclaw/main"
    private val defaultBrainSession = "agent:main:explicit:voice-bridge"

    private fun prefs() = getSharedPreferences("skywing_prefs", Context.MODE_PRIVATE)
    private fun getSavedApiKey(): String = prefs().getString("gemini_api_key", "")?.ifBlank { BuildConfig.GEMINI_API_KEY } ?: BuildConfig.GEMINI_API_KEY
    private fun getSavedBrainUrl(): String = prefs().getString("brain_url", defaultBrainUrl)?.ifBlank { defaultBrainUrl } ?: defaultBrainUrl
    private fun getSavedBrainToken(): String = prefs().getString("brain_token", "")?.ifBlank { BuildConfig.BRAIN_TOKEN } ?: BuildConfig.BRAIN_TOKEN

    private fun showConfigDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val keyInput = EditText(this).apply {
            hint = "Gemini API Key (AIza...)"
            setText(getSavedApiKey())
        }
        val brainUrlInput = EditText(this).apply {
            hint = "Brain URL (https://.../task)"
            setText(getSavedBrainUrl())
        }
        val brainTokenInput = EditText(this).apply {
            hint = "Brain Token (optional)"
            setText(getSavedBrainToken())
        }
        layout.addView(keyInput)
        layout.addView(brainUrlInput)
        layout.addView(brainTokenInput)

        AlertDialog.Builder(this)
            .setTitle("SkyWing Config (Voice + Brain)")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                prefs().edit()
                    .putString("gemini_api_key", keyInput.text.toString().trim())
                    .putString("brain_url", brainUrlInput.text.toString().trim())
                    .putString("brain_token", brainTokenInput.text.toString().trim())
                    .apply()
                Toast.makeText(this, "Config saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toggleVoice() {
        if (voiceActive) {
            stopVoice()
            return
        }
        val key = getSavedApiKey()
        if (key.isBlank()) {
            showConfigDialog()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }
        startVoice(key)
    }

    private fun startVoice(apiKey: String) {
        actionGuard.resume()
        voiceActive = true
        btnMic.text = "Mic OFF"
        statusText.text = "Connecting Gemini Live..."

        speaker = Speaker().also { it.start() }

        val mic = MicRecorder(
            onPcmChunk = { chunk -> liveClient?.sendPcm16k(chunk) },
            onBargeIn = {
                speaker?.interrupt()
                runOnUiThread { statusText.text = "Listening (barge-in)..." }
            }
        )
        micRecorder = mic

        liveClient = LiveClient(
            apiKey = apiKey,
            onReady = {
                mic.start()
                runOnUiThread { statusText.text = "Voice LIVE • Speak now" }
            },
            onAudio24k = { pcm ->
                mic.speakerPlaying = true
                speaker?.writePcm(pcm)
                mic.speakerPlaying = false
            },
            onToolCall = { id, name, args ->
                runOnUiThread { handleToolCall(id, name, args) }
            },
            onStatus = { msg ->
                runOnUiThread { statusText.text = msg }
            }
        ).also { it.connect() }
    }

    private fun stopVoice() {
        voiceActive = false
        btnMic.text = "Mic ON"
        micRecorder?.stop()
        micRecorder = null
        liveClient?.close()
        liveClient = null
        speaker?.release()
        speaker = null
        statusText.text = "Voice stopped"
    }

    private fun handleToolCall(id: String, name: String, args: JSONObject) {
        when (name) {
            "get_app_state" -> {
                browserTools.getAppState { diff ->
                    liveClient?.sendToolResponse(
                        id,
                        name,
                        JSONObject().put("result", diff.toCompactText())
                    )
                }
            }
            "open_url" -> {
                val u = args.optString("url", "").trim()
                val full = if (u.startsWith("http://") || u.startsWith("https://")) u else "https://$u"
                urlInput.setText(full)
                webView.loadUrl(full)
                liveClient?.sendToolResponse(id, name, JSONObject().put("ok", true).put("url", full))
            }
            "click" -> {
                val x = args.optInt("x", 0)
                val y = args.optInt("y", 0)
                val rev = args.optLong("revision", diffEngine.currentRevision())
                val err = browserTools.clickAtPicturePixel(x, y, rev, args.optString("label", "tap"))
                val res = if (err == null) JSONObject().put("ok", true) else JSONObject().put("error", err)
                liveClient?.sendToolResponse(id, name, res)
            }
            "type_text" -> {
                val err = browserTools.typeText(args.optString("text", ""), args.optBoolean("submit", false))
                val res = if (err == null) JSONObject().put("ok", true) else JSONObject().put("error", err)
                liveClient?.sendToolResponse(id, name, res)
            }
            "scroll" -> {
                browserTools.scrollBy(args.optInt("dy", 500))
                liveClient?.sendToolResponse(id, name, JSONObject().put("ok", true))
            }
            "clear_overlay" -> {
                browserTools.clearOverlay()
                liveClient?.sendToolResponse(id, name, JSONObject().put("ok", true))
            }
            "send_task" -> {
                sendTaskToBrain(id, name, args.optString("task", ""))
            }
            else -> {
                liveClient?.sendToolResponse(id, name, JSONObject().put("error", "Unknown tool: $name"))
            }
        }
    }

    private fun sendTaskToBrain(id: String, name: String, task: String) {
        val url = getSavedBrainUrl()
        val token = getSavedBrainToken()
        if (url.isBlank()) {
            liveClient?.sendToolResponse(id, name, JSONObject().put("error", "Brain URL not set. Tap Cfg to configure."))
            return
        }
        statusText.text = "Sending task to Brain..."
        thread {
            try {
                val endpoint = url.trimEnd('/') + "/v1/chat/completions"
                val messages = org.json.JSONArray().put(
                    JSONObject().put("role", "user").put("content", "[VOICE TASK from SkyWing] $task")
                )
                val body = JSONObject()
                    .put("model", defaultBrainModel)
                    .put("messages", messages)
                    .toString()
                    .toRequestBody("application/json; charset=utf-8".toMediaType())
                val reqBuilder = Request.Builder()
                    .url(endpoint)
                    .addHeader("x-openclaw-session-key", defaultBrainSession)
                    .post(body)
                if (token.isNotBlank()) {
                    reqBuilder.addHeader("Authorization", "Bearer $token")
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val txt = resp.body?.string() ?: ""
                    val reply = try {
                        JSONObject(txt).optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("message")
                            ?.optString("content", txt)
                            ?: txt
                    } catch (_: Exception) { txt }
                    liveClient?.sendToolResponse(id, name, JSONObject().put("status", resp.code).put("result", reply.take(4000)))
                    runOnUiThread { statusText.text = "Brain replied (${resp.code})" }
                }
            } catch (e: Exception) {
                liveClient?.sendToolResponse(id, name, JSONObject().put("error", e.message ?: "Brain request failed"))
                runOnUiThread { statusText.text = "Brain error: ${e.message}" }
            }
        }
    }

    override fun onDestroy() {
        stopVoice()
        super.onDestroy()
    }

    private fun loadFromInput() {
        var url = urlInput.text.toString().trim()
        if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        if (url.isNotEmpty()) {
            webView.loadUrl(url)
        }
    }
}
