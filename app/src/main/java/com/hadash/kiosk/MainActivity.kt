package com.hadash.kiosk

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.http.SslError
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.URI

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private data class Popup(val title: String, val message: String, val button: String)

/** ScrollView that never grows taller than maxH, so the Close button stays on screen. */
private class MaxHeightScrollView(ctx: Context, private val maxH: Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
    }
}

class MainActivity : Activity(), ControlHandler {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var overlay: FrameLayout
    private lateinit var titleView: TextView
    private lateinit var msgView: TextView
    private lateinit var countView: TextView
    private lateinit var closeBtn: Button

    private val ui = Handler(Looper.getMainLooper())
    private val popups = ArrayList<Popup>()
    private var server: ControlServer? = null
    private var serverKey = ""
    private var loadedUrl = ""
    private var hadError = false
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var lastSettingsOpen = 0L

    @Volatile private var currentUrl = ""
    @Volatile private var brightnessValue = -1

    private val retry = Runnable { if (hadError) web.loadUrl(prefs.url) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        buildUi()
        setContentView(root)
        if (prefs.url.isBlank()) startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        applyPrefs()
        web.onResume()
    }

    override fun onPause() {
        super.onPause()
        web.onPause()
    }

    override fun onDestroy() {
        server?.stop()
        ui.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- UI

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                useWideViewPort = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                allowFileAccess = false
                textZoom = 100
                setGeolocationEnabled(false)
                userAgentString = userAgentString + " HADashApp/1.0"
            }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView, url: String?, f: android.graphics.Bitmap?) {
                if (url != null && url.startsWith("http")) hadError = false
            }

            override fun onPageFinished(v: WebView, url: String?) {
                if (url != null && url.startsWith("http")) currentUrl = url
            }

            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (!r.isForMainFrame) return
                hadError = true
                v.loadDataWithBaseURL(
                    null,
                    "<html><body style='background:#111;color:#ccc;font-family:sans-serif;" +
                        "text-align:center;padding-top:25vh'><h2>Can't reach Home Assistant</h2>" +
                        "<p>Retrying every 10 seconds…</p></body></html>",
                    "text/html", "utf-8", null
                )
                ui.removeCallbacks(retry)
                ui.postDelayed(retry, 10_000)
            }

            override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) {
                if (prefs.allowSelfSigned) h.proceed() else h.cancel()
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                customView = view
                customCb = cb
                root.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
                web.visibility = View.GONE
                overlay.bringToFront()
            }

            override fun onHideCustomView() {
                customView?.let { root.removeView(it) }
                customView = null
                customCb?.onCustomViewHidden()
                customCb = null
                web.visibility = View.VISIBLE
            }
        }

        root.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))

        // ---- notification popup overlay
        overlay = FrameLayout(this).apply {
            setBackgroundColor(0xCC000000.toInt())
            visibility = View.GONE
            isClickable = true // swallow touches so the dashboard underneath can't be tapped
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(24), dp(28), dp(24))
            background = GradientDrawable().apply {
                setColor(0xFF1E2227.toInt()); cornerRadius = dp(20).toFloat()
            }
        }
        titleView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 26f; typeface = Typeface.DEFAULT_BOLD
        }
        msgView = TextView(this).apply {
            setTextColor(0xFFDDDDDD.toInt()); textSize = 20f; setPadding(0, dp(12), 0, dp(12))
        }
        val scroll = MaxHeightScrollView(this, (resources.displayMetrics.heightPixels * 0.5f).toInt())
        scroll.addView(msgView)
        countView = TextView(this).apply { setTextColor(0xFF9AA0A6.toInt()); textSize = 14f }
        closeBtn = Button(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(0xFF03A9F4.toInt()); cornerRadius = dp(12).toFloat()
            }
            setOnClickListener {
                if (popups.isNotEmpty()) popups.removeAt(0)
                refreshPopup()
            }
        }
        card.addView(titleView)
        card.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP))
        card.addView(countView)
        card.addView(closeBtn, LinearLayout.LayoutParams(MATCH, dp(56)).apply { topMargin = dp(12) })

        val w = minOf(dp(640), (resources.displayMetrics.widthPixels * 0.9f).toInt())
        overlay.addView(card, FrameLayout.LayoutParams(w, WRAP, Gravity.CENTER))
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun refreshPopup() {
        val p = popups.firstOrNull()
        if (p == null) {
            overlay.visibility = View.GONE
            return
        }
        titleView.text = p.title
        titleView.visibility = if (p.title.isBlank()) View.GONE else View.VISIBLE
        msgView.text = p.message
        closeBtn.text = p.button.ifBlank { "Close" }
        countView.text = if (popups.size > 1) "${popups.size - 1} more waiting" else ""
        overlay.visibility = View.VISIBLE
        overlay.bringToFront()
    }

    // ---------------------------------------------------------------- settings / lifecycle helpers

    private fun applyPrefs() {
        if (prefs.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersive()

        val url = prefs.url
        if (url.isNotBlank() && url != loadedUrl) {
            loadedUrl = url
            web.loadUrl(url)
        }

        val key = "${prefs.port}|${prefs.token}"
        if (server == null || key != serverKey) startServer(key)
    }

    private fun startServer(key: String) {
        server?.stop()
        server = null
        try {
            val s = ControlServer(prefs.port, prefs.token, this)
            s.start(5000, true)
            server = s
            serverKey = key
        } catch (e: Exception) {
            serverKey = ""
            Toast.makeText(this, "Control server failed on port ${prefs.port}: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun applyImmersive() {
        window.decorView.systemUiVisibility = if (prefs.immersive) {
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        } else View.SYSTEM_UI_FLAG_VISIBLE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    /** Three fingers on the screen opens settings. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN && ev.pointerCount >= 3) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastSettingsOpen > 2000) {
                lastSettingsOpen = now
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        when {
            customView != null -> web.webChromeClient?.onHideCustomView()
            popups.isNotEmpty() -> {}
            web.canGoBack() -> web.goBack()
        }
    }

    // ---------------------------------------------------------------- ControlHandler (HTTP thread)

    private fun origin(): String = try {
        val u = URI(prefs.url)
        "${u.scheme}://${u.authority}"
    } catch (e: Exception) {
        prefs.url.trimEnd('/')
    }

    override fun navigate(target: String) {
        runOnUiThread {
            if (target.startsWith("http://") || target.startsWith("https://")) {
                web.loadUrl(target)
                return@runOnUiThread
            }
            val path = if (target.startsWith("/")) target else "/$target"
            val base = origin()
            val cur = web.url ?: ""
            if (base.isNotEmpty() && cur.startsWith(base)) {
                // Same technique browser_mod uses: change the SPA route without a page reload.
                web.evaluateJavascript(
                    "history.pushState(null,'',${JSONObject.quote(path)});" +
                        "window.dispatchEvent(new CustomEvent('location-changed'));", null
                )
            } else {
                web.loadUrl(base + path)
            }
        }
    }

    override fun popup(title: String, message: String, button: String) {
        runOnUiThread {
            popups.add(Popup(title, message, button))
            refreshPopup()
        }
    }

    override fun dismiss() {
        runOnUiThread { popups.clear(); refreshPopup() }
    }

    override fun reload() {
        runOnUiThread {
            val cur = web.url ?: ""
            if (cur.startsWith("http")) web.reload() else web.loadUrl(prefs.url)
        }
    }

    override fun brightness(value: Int) {
        runOnUiThread {
            val lp = window.attributes
            lp.screenBrightness = if (value < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            else value.coerceIn(1, 255) / 255f
            window.attributes = lp
            brightnessValue = if (value < 0) -1 else value.coerceIn(1, 255)
        }
    }

    override fun status(): JSONObject {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        return JSONObject()
            .put("ok", true)
            .put("url", currentUrl)
            .put("battery", if (level >= 0 && scale > 0) level * 100 / scale else -1)
            .put("charging", charging)
            .put("brightness", brightnessValue)
            .put("popups", popups.size)
    }
}
