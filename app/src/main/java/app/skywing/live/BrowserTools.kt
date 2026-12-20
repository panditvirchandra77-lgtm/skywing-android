package app.skywing.live

import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight WebView JS bridge (__sw) for extracting interactive elements
 * with stable IDs and picture-pixel coordinates, and dispatching physical-like clicks.
 */
class BrowserTools(
    private val webView: WebView,
    private val diffEngine: DomDiffEngine,
    private val guard: ActionGuard,
    private val overlay: InkOverlayView
) {
    fun getAppState(onResult: (StateDiff) -> Unit) {
        val js = """
            (function() {
              const sel = 'a,button,input,textarea,select,[role="button"],[role="link"]';
              const els = Array.from(document.querySelectorAll(sel));
              window.__swNodes = window.__swNodes || new WeakMap();
              window.__swNextId = window.__swNextId || 1;
              const nodes = [];
              for (const el of els) {
                const r = el.getBoundingClientRect();
                if (r.width < 2 || r.height < 2) continue;
                if (r.bottom < 0 || r.top > window.innerHeight) continue;
                let id = window.__swNodes.get(el);
                if (!id) { id = window.__swNextId++; window.__swNodes.set(el, id); }
                const txt = (el.innerText || el.value || el.getAttribute('aria-label') || el.placeholder || '').trim().slice(0, 48);
                nodes.push({
                  id,
                  role: (el.getAttribute('role') || el.tagName).toLowerCase(),
                  text: txt,
                  x: Math.round(r.left + r.width / 2),
                  y: Math.round(r.top + r.height / 2),
                  w: Math.round(r.width),
                  h: Math.round(r.height)
                });
              }
              return JSON.stringify({ w: window.innerWidth, h: window.innerHeight, nodes });
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            try {
                val cleaned = JSONTokenerUnwrap.unwrap(raw)
                val obj = JSONObject(cleaned)
                val fw = obj.optInt("w", webView.width.coerceAtLeast(1))
                val fh = obj.optInt("h", webView.height.coerceAtLeast(1))
                val arr: JSONArray = obj.optJSONArray("nodes") ?: JSONArray()
                val list = mutableListOf<UiNode>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        UiNode(
                            id = o.getInt("id"),
                            role = o.optString("role", "el"),
                            text = o.optString("text", ""),
                            x = o.optInt("x", 0),
                            y = o.optInt("y", 0),
                            w = o.optInt("w", 0),
                            h = o.optInt("h", 0)
                        )
                    )
                }
                val diff = diffEngine.computeDiff(list, fw, fh)
                guard.onStateCaptured()
                onResult(diff)
            } catch (_: Exception) {
                onResult(diffEngine.computeDiff(emptyList(), webView.width, webView.height))
            }
        }
    }

    fun clickAtPicturePixel(px: Int, py: Int, requestedRev: Long, label: String? = null): String? {
        val err = guard.checkClickAllowed(requestedRev, diffEngine.currentRevision())
        if (err != null) return err

        val sx = (px.toFloat() / diffEngine.lastFrameWidth) * webView.width
        val sy = (py.toFloat() / diffEngine.lastFrameHeight) * webView.height
        overlay.showTap(sx, sy, label ?: "tap ($px,$py)")

        val js = """
            (function() {
              const el = document.elementFromPoint($px, $py);
              if (el) { el.focus && el.focus(); el.click(); return 'ok'; }
              return 'miss';
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
        return null
    }

    fun typeText(text: String, submit: Boolean): String? {
        val err = guard.checkTypeAllowed()
        if (err != null) return err
        val escaped = JSONObject.quote(text)
        val submitJs = if (submit) "el.form && el.form.submit(); el.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true}));" else ""
        val js = """
            (function() {
              const el = document.activeElement;
              if (!el || !('value' in el)) return 'no-input';
              el.value = $escaped;
              el.dispatchEvent(new Event('input', {bubbles:true}));
              el.dispatchEvent(new Event('change', {bubbles:true}));
              $submitJs
              return 'ok';
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
        return null
    }

    fun scrollBy(dy: Int) {
        webView.evaluateJavascript("window.scrollBy(0, $dy);", null)
    }

    fun clearOverlay() {
        overlay.clear()
    }
}

private object JSONTokenerUnwrap {
    fun unwrap(raw: String?): String {
        if (raw == null || raw == "null") return "{}"
        return if (raw.startsWith("\"") && raw.endsWith("\"")) {
            JSONArray("[$raw]").getString(0)
        } else {
            raw
        }
    }
}
