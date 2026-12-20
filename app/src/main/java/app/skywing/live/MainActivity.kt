package app.skywing.live

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var urlInput: EditText
    private lateinit var statusText: TextView
    private lateinit var inkOverlay: InkOverlayView

    private val diffEngine = DomDiffEngine()
    private val actionGuard = ActionGuard()
    private lateinit var browserTools: BrowserTools

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        urlInput = findViewById(R.id.urlInput)
        statusText = findViewById(R.id.statusText)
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
                statusText.text = "Loaded • rev reset (tap Diff to snapshot)"
            }
        }

        // User touch immediately pauses AI (Glasswing safety rule)
        webView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                actionGuard.pauseByUser()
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
                statusText.text = "rev=${diff.revision} (${if (diff.isFullSnapshot) "FULL" else "DIFF"}) • $count nodes • ${diff.frameWidth}x${diff.frameHeight}"
            }
        }

        loadFromInput()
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
