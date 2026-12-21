package com.zma.customerdisplay.tv

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    companion object {
        const val PREFS_NAME = "zma_tv_prefs"
        const val KEY_URL = "display_url"
        const val KEY_ZOOM = "display_zoom"
        const val KEY_AUTO_START = "auto_start"
        const val KEY_LIVE_AUTO_RELOAD = "live_auto_reload"
        private const val RETRY_DELAY_MS = 5000L
        private const val LIVE_CHECK_INTERVAL_MS = 15000L
    }

    private lateinit var webView: WebView
    private lateinit var overlayStatus: LinearLayout
    private lateinit var txtStatusMessage: TextView
    private lateinit var txtStatusUrl: TextView
    private lateinit var txtRemoteHint: TextView
    private lateinit var btnRetryNow: Button
    private lateinit var btnOpenSettingsFromError: Button

    private val handler = Handler(Looper.getMainLooper())
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private var hasPageError = false
    private var settingsDialog: AlertDialog? = null
    private var lastContentSignature: String? = null

    private var okTapCount = 0
    private var lastOkTapTime = 0L

    private val retryRunnable = Runnable {
        if (!isFinishing && hasPageError) {
            loadConfiguredUrl(showOverlay = true)
        }
    }

    // Background watcher: detects when customer_display.php is edited on PC & auto-reloads TV!
    private val liveCheckRunnable = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val enabled = prefs.getBoolean(KEY_LIVE_AUTO_RELOAD, true)
            if (enabled && !hasPageError && settingsDialog?.isShowing != true) {
                checkServerCodeUpdated()
            }
            handler.postDelayed(this, LIVE_CHECK_INTERVAL_MS)
        }
    }

    inner class TvJsBridge {
        @JavascriptInterface
        fun reload() {
            handler.post { loadConfiguredUrl(showOverlay = false) }
        }

        @JavascriptInterface
        fun clearCacheAndReload() {
            handler.post {
                webView.clearCache(true)
                loadConfiguredUrl(showOverlay = false)
            }
        }

        @JavascriptInterface
        fun openSettings() {
            handler.post { showSettingsDialog() }
        }

        @JavascriptInterface
        fun getAppVersion(): String = "1.1.0"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        overlayStatus = findViewById(R.id.overlayStatus)
        txtStatusMessage = findViewById(R.id.txtStatusMessage)
        txtStatusUrl = findViewById(R.id.txtStatusUrl)
        txtRemoteHint = findViewById(R.id.txtRemoteHint)
        btnRetryNow = findViewById(R.id.btnRetryNow)
        btnOpenSettingsFromError = findViewById(R.id.btnOpenSettingsFromError)

        btnRetryNow.setOnClickListener { loadConfiguredUrl(showOverlay = true) }
        btnOpenSettingsFromError.setOnClickListener { showSettingsDialog() }

        setupWebView()
        enableImmersiveFullscreen()
        loadConfiguredUrl(showOverlay = true)
        showBriefBanner("Menu / Back နှိပ်၍ Settings ဖွင့်နိုင်သည်")
        handler.postDelayed(liveCheckRunnable, LIVE_CHECK_INTERVAL_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        bgExecutor.shutdownNow()
        settingsDialog?.dismiss()
        webView.destroy()
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val zoomPct = prefs.getInt(KEY_ZOOM, 100)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            // Always fetch latest PHP/CSS/JS from PC server without stale cache
            cacheMode = WebSettings.LOAD_NO_CACHE
            textZoom = zoomPct
            builtInZoomControls = false
            displayZoomControls = false
        }

        webView.addJavascriptInterface(TvJsBridge(), "ZmaTvApp")
        webView.setBackgroundColor(0xFF0B1120.toInt())
        webView.webChromeClient = WebChromeClient()

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                hasPageError = false
                handler.removeCallbacks(retryRunnable)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!hasPageError) {
                    overlayStatus.visibility = View.GONE
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        error?.description?.toString() ?: "Network Error"
                    } else {
                        "Network Error"
                    }
                    handleLoadError(desc)
                }
            }

            @Suppress("DEPRECATION")
            override fun onReceivedError(
                view: WebView?,
                errorCode: Int,
                description: String?,
                failingUrl: String?
            ) {
                handleLoadError(description ?: "Connection Error ($errorCode)")
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 200) >= 500) {
                    handleLoadError("Server HTTP ${errorResponse?.statusCode}")
                }
            }
        }
    }

    private fun getSavedUrl(): String {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_URL, null)?.trim()
        return if (saved.isNullOrEmpty()) getString(R.string.default_display_url) else saved
    }

    private fun appendCacheBuster(baseUrl: String): String {
        val sep = if (baseUrl.contains("?")) "&" else "?"
        return "${baseUrl}${sep}_tv_v=${System.currentTimeMillis()}"
    }

    private fun loadConfiguredUrl(showOverlay: Boolean) {
        val targetUrl = getSavedUrl()
        hasPageError = false
        handler.removeCallbacks(retryRunnable)
        txtStatusUrl.text = targetUrl
        txtStatusMessage.text = "ဆာဗာသို့ ချိတ်ဆက်နေပါသည်..."
        if (showOverlay) {
            overlayStatus.visibility = View.VISIBLE
        }
        webView.clearCache(true)
        val headers = mapOf(
            "Cache-Control" to "no-cache, no-store, must-revalidate",
            "Pragma" to "no-cache"
        )
        webView.loadUrl(appendCacheBuster(targetUrl), headers)
    }

    // Checks if customer_display.php HTML/headers changed on the PC server; if so, auto-reloads seamlessly!
    private fun checkServerCodeUpdated() {
        val targetUrl = getSavedUrl()
        bgExecutor.execute {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(appendCacheBuster(targetUrl))
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 3500
                    readTimeout = 4500
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                }
                if (conn.responseCode == 200) {
                    val bodyBytes = conn.inputStream.use { it.readBytes() }
                    val md = MessageDigest.getInstance("SHA-256")
                    val digest = md.digest(bodyBytes).joinToString("") { "%02x".format(it) }
                    val prev = lastContentSignature
                    lastContentSignature = digest
                    if (prev != null && prev != digest) {
                        handler.post {
                            if (!isFinishing) {
                                showBriefBanner("✓ PC Code အသစ်တွေ့ရှိ၍ အလိုအလျောက် Update လုပ်နေသည်...")
                                loadConfiguredUrl(showOverlay = false)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Ignore transient network blips during background check
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun handleLoadError(reason: String) {
        hasPageError = true
        val targetUrl = getSavedUrl()
        txtStatusUrl.text = targetUrl
        txtStatusMessage.text = "ဆာဗာသို့ ချိတ်ဆက်မရပါ ($reason)\n၅ စက္ကန့်အတွင်း အလိုအလျောက် ပြန်ချိတ်ပါမည်..."
        overlayStatus.visibility = View.VISIBLE
        btnRetryNow.requestFocus()
        handler.removeCallbacks(retryRunnable)
        handler.postDelayed(retryRunnable, RETRY_DELAY_MS)
    }

    private fun showBriefBanner(message: String) {
        txtRemoteHint.text = message
        txtRemoteHint.visibility = View.VISIBLE
        handler.removeCallbacks(hideBannerRunnable)
        handler.postDelayed(hideBannerRunnable, 5500L)
    }

    private val hideBannerRunnable = Runnable {
        txtRemoteHint.visibility = View.GONE
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_SETTINGS,
                KeyEvent.KEYCODE_INFO -> {
                    showSettingsDialog()
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (settingsDialog?.isShowing == true) {
                        settingsDialog?.dismiss()
                    } else {
                        showSettingsDialog()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (overlayStatus.visibility != View.VISIBLE && settingsDialog?.isShowing != true) {
                        val now = System.currentTimeMillis()
                        if (now - lastOkTapTime <= 1200L) {
                            okTapCount++
                        } else {
                            okTapCount = 1
                        }
                        lastOkTapTime = now
                        if (okTapCount >= 3) {
                            okTapCount = 0
                            showSettingsDialog()
                            return true
                        }
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showSettingsDialog() {
        if (settingsDialog?.isShowing == true) return

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)

        val edtUrl = view.findViewById<EditText>(R.id.edtServerUrl)
        val btnPresetPc1 = view.findViewById<Button>(R.id.btnPresetPc1)
        val btnPresetZma2 = view.findViewById<Button>(R.id.btnPresetZma2)
        val txtZoomLabel = view.findViewById<TextView>(R.id.txtZoomLabel)
        val btnZoom90 = view.findViewById<Button>(R.id.btnZoom90)
        val btnZoom100 = view.findViewById<Button>(R.id.btnZoom100)
        val btnZoom115 = view.findViewById<Button>(R.id.btnZoom115)
        val btnZoom130 = view.findViewById<Button>(R.id.btnZoom130)
        val chkAutoStart = view.findViewById<CheckBox>(R.id.chkAutoStart)
        val chkLiveAutoReload = view.findViewById<CheckBox>(R.id.chkLiveAutoReload)
        val btnSaveAndLoad = view.findViewById<Button>(R.id.btnSaveAndLoad)
        val btnReloadPage = view.findViewById<Button>(R.id.btnReloadPage)
        val btnClearCache = view.findViewById<Button>(R.id.btnClearCache)
        val btnExitApp = view.findViewById<Button>(R.id.btnExitApp)

        edtUrl.setText(getSavedUrl())
        var selectedZoom = prefs.getInt(KEY_ZOOM, 100)
        txtZoomLabel.text = "TV Screen Zoom: ${selectedZoom}%"
        chkAutoStart.isChecked = prefs.getBoolean(KEY_AUTO_START, true)
        chkLiveAutoReload.isChecked = prefs.getBoolean(KEY_LIVE_AUTO_RELOAD, true)

        btnPresetPc1.setOnClickListener {
            edtUrl.setText("http://192.168.0.153/erp2/customer_display.php")
        }
        btnPresetZma2.setOnClickListener {
            edtUrl.setText("http://192.168.0.191/erp2/customer_display.php")
        }

        val applyZoomPick = { z: Int ->
            selectedZoom = z
            txtZoomLabel.text = "TV Screen Zoom: ${z}%"
            webView.settings.textZoom = z
        }
        btnZoom90.setOnClickListener { applyZoomPick(90) }
        btnZoom100.setOnClickListener { applyZoomPick(100) }
        btnZoom115.setOnClickListener { applyZoomPick(115) }
        btnZoom130.setOnClickListener { applyZoomPick(130) }

        val dialog = AlertDialog.Builder(this)
            .setView(view)
            .setCancelable(true)
            .create()

        btnSaveAndLoad.setOnClickListener {
            var newUrl = edtUrl.text.toString().trim()
            if (newUrl.isNotEmpty() && !newUrl.startsWith("http://") && !newUrl.startsWith("https://")) {
                newUrl = "http://$newUrl"
            }
            if (newUrl.isEmpty()) {
                Toast.makeText(this, "Server URL ထည့်ပေးပါ", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            lastContentSignature = null
            prefs.edit()
                .putString(KEY_URL, newUrl)
                .putInt(KEY_ZOOM, selectedZoom)
                .putBoolean(KEY_AUTO_START, chkAutoStart.isChecked)
                .putBoolean(KEY_LIVE_AUTO_RELOAD, chkLiveAutoReload.isChecked)
                .apply()
            webView.settings.textZoom = selectedZoom
            dialog.dismiss()
            loadConfiguredUrl(showOverlay = true)
        }

        btnReloadPage.setOnClickListener {
            lastContentSignature = null
            dialog.dismiss()
            loadConfiguredUrl(showOverlay = true)
        }

        btnClearCache.setOnClickListener {
            lastContentSignature = null
            webView.clearCache(true)
            Toast.makeText(this, "Cache ရှင်းပြီးပါပြီ", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
            loadConfiguredUrl(showOverlay = true)
        }

        btnExitApp.setOnClickListener {
            dialog.dismiss()
            finish()
        }

        settingsDialog = dialog
        dialog.show()
        btnSaveAndLoad.requestFocus()
    }

    private fun enableImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    }
}
