
package com.didatv.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast

import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config

import java.io.ByteArrayInputStream

class MainActivity : Activity() {

    // Android WebView: Movies, Shows and Dida Live
    private lateinit var webView: WebView

    // GeckoView: Alwan Sports only
    private var geckoView: GeckoView? = null
    private var geckoSession: GeckoSession? = null
    private var geckoCanGoBack = false

    private lateinit var homeScreen: FrameLayout
    private lateinit var vpnButton: TextView
    private lateinit var rootContainer: FrameLayout

    // WebView popup support
    private var popupWebView: WebView? = null

    // Fullscreen support
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenContainer: FrameLayout? = null
    private var previousSystemUiVisibility: Int = 0
    private var isFullscreen = false
    private var isGeckoFullscreen = false

    // Android TV remote support
    private val tvRemoteScript = """
        (function () {
          if (window.__didaRemoteFixInstalled) return;
          window.__didaRemoteFixInstalled = true;

          document.addEventListener("keydown", function (event) {
            var code = event.keyCode || event.which;
            var isOk = event.key === "Enter" || event.key === " " ||
                       event.key === "Spacebar" || code === 13 ||
                       code === 23 || code === 32 || code === 66;

            if (!isOk || event.repeat) return;

            var el = document.activeElement;
            if (!el || el === document.body ||
                el === document.documentElement) return;

            if (el.closest && el.closest(
                'a,button,input,select,textarea,summary,video,audio,' +
                '[contenteditable="true"]'
            )) return;

            var customFocusable = el.matches &&
              el.matches('[role="button"],[onclick],[tabindex]');

            if (!customFocusable) return;

            event.preventDefault();
            event.stopImmediatePropagation();
            el.click();
          }, true);
        })();
    """.trimIndent()

    private val moviesUrl = "https://a.qfilm.tv/"
    private val showsUrl = "https://laroza1.homes/home.24"

    // Dida Live
    private val liveOneUrl = "https://xcinematv.com/"

    private val liveTwoOriginalUrl =
        "https://www.xendan.org/Sport/babetakan?babet=26&title=%DB%8C%D8%A7%D8%B1%DB%8C%20%DA%95%D8%A7%D8%B3%D8%AA%DB%95%D9%88%D8%AE%DB%86"

    private val liveTwoArabicUrl =
        "https://translate.google.com/translate?sl=auto&tl=ar&u=" +
                Uri.encode(liveTwoOriginalUrl)

    // Alwan Sports - GeckoView ONLY
    private val alwanSportsUrl = "https://alwanlive.stream/"

    // WireGuard VPN
    private val vpnConfigFile: java.io.File
        get() = java.io.File(filesDir, "dida_wireguard.conf")

    private var wireGuardBackend: GoBackend? = null

    @Volatile
    private var vpnConnected = false

    @Volatile
    private var vpnBusy = false

    private val configPickerRequest = 7101
    private val vpnPermissionRequest = 7102

    private val wireGuardTunnel = object : Tunnel {
        override fun getName(): String = "dida-vpn"

        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread {
                vpnConnected = newState == Tunnel.State.UP
                vpnBusy = false
                updateVpnButton()
            }
        }
    }

    companion object {
        // GeckoRuntime must be shared within the application process.
        private var sharedGeckoRuntime: GeckoRuntime? = null
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false

        val host = Uri.parse(url).host?.lowercase() ?: return false

        return host == "luugy.com" ||
                host.endsWith(".luugy.com")
    }

    private fun showBlockedMessage() {
        Toast.makeText(
            this,
            "تم حظر الرابط الإعلاني",
            Toast.LENGTH_SHORT
        ).show()
    }

    // Normal sections continue using Android WebView.
    private fun openSection(url: String) {
        closePopupWebView()

        geckoView?.visibility = View.GONE

        homeScreen.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
        webView.loadUrl(url)
    }

    // Alwan Sports uses GeckoView only.
    private fun openAlwanSports() {
        try {
            closePopupWebView()

            homeScreen.visibility = View.GONE
            webView.visibility = View.GONE

            val runtime = sharedGeckoRuntime
                ?: GeckoRuntime.create(applicationContext).also {
                    sharedGeckoRuntime = it
                }

            if (geckoView == null || geckoSession == null) {

                val newSession = GeckoSession()

                // Track GeckoView navigation history.
                // GeckoSession does not provide canGoBack().
                newSession.navigationDelegate =
                    object : GeckoSession.NavigationDelegate {
                        override fun onCanGoBack(
                            session: GeckoSession,
                            canGoBack: Boolean
                        ) {
                            runOnUiThread {
                                geckoCanGoBack = canGoBack
                            }
                        }
                    }

                newSession.setContentDelegate(
                    object : GeckoSession.ContentDelegate {

                        override fun onFullScreen(
                            session: GeckoSession,
                            fullScreen: Boolean
                        ) {
                            runOnUiThread {
                                setGeckoFullscreen(fullScreen)
                            }
                        }

                        override fun onCloseRequest(session: GeckoSession) {
                            runOnUiThread {
                                showHome()
                            }
                        }

                        override fun onCrash(session: GeckoSession) {
                            runOnUiThread {
                                Toast.makeText(
                                    this@MainActivity,
                                    "حدث خطأ في محرك GeckoView. حاول فتح ألوان سبورتس مرة أخرى.",
                                    Toast.LENGTH_LONG
                                ).show()

                                showHome()
                            }
                        }
                    }
                )

                newSession.open(runtime)

                val newGeckoView = GeckoView(this)
                newGeckoView.setSession(newSession)

                geckoSession = newSession
                geckoView = newGeckoView
                geckoCanGoBack = false

                rootContainer.addView(
                    newGeckoView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }

            geckoView?.visibility = View.VISIBLE
            geckoView?.isFocusable = true
            geckoView?.isFocusableInTouchMode = true
            geckoView?.requestFocus()

            // Load Alwan Sports in GeckoView.
            geckoSession?.loadUri(alwanSportsUrl)

        } catch (e: Exception) {
            Toast.makeText(
                this,
                "تعذر تشغيل GeckoView: ${e.message ?: "خطأ غير معروف"}",
                Toast.LENGTH_LONG
            ).show()

            showHome()
        }
    }

    private fun setGeckoFullscreen(fullscreen: Boolean) {
        isGeckoFullscreen = fullscreen
        isFullscreen = fullscreen

        if (fullscreen) {
            previousSystemUiVisibility =
                window.decorView.systemUiVisibility

            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

            window.decorView.systemUiVisibility =
                (
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.decorView.systemUiVisibility =
                previousSystemUiVisibility
        }
    }

    private fun showHome() {
        closePopupWebView()

        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.visibility = View.GONE
        }

        geckoView?.visibility = View.GONE
        geckoCanGoBack = false

        if (isGeckoFullscreen) {
            setGeckoFullscreen(false)
        }

        homeScreen.visibility = View.VISIBLE
    }

    private fun showLiveChoices() {
        val choices = arrayOf(
            "Dida Live 1 — XCinema TV",
            "Dida Live 2 — Xendan Sport (بالعربي)"
        )

        AlertDialog.Builder(this)
            .setTitle("Dida Live")
            .setItems(choices) { _, selected ->
                when (selected) {
                    0 -> openSection(liveOneUrl)
                    1 -> openSection(liveTwoArabicUrl)
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun createAlwanButton(): TextView {
        return TextView(this).apply {
            id = View.generateViewId()
            text = "ALWAN SPORTS"
            textSize = 17f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = "Alwan Sports"

            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.rgb(20, 35, 75))
                setStroke(dp(2), Color.rgb(0, 212, 160))
            }
        }
    }

    // Android WebView settings
    private fun configureWebView(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true

            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)

            mediaPlaybackRequiresUserGesture = false
            mixedContentMode =
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

            allowFileAccess = true
            allowContentAccess = true
        }

        view.isFocusable = true
        view.isFocusableInTouchMode = true

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance()
            .setAcceptThirdPartyCookies(view, true)
    }

    private fun createWebViewClient(): WebViewClient {
        return object : WebViewClient() {

            override fun onPageFinished(
                view: WebView?,
                url: String?
            ) {
                super.onPageFinished(view, url)
                view?.evaluateJavascript(tvRemoteScript, null)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString()

                if (isBlockedUrl(url)) {
                    showBlockedMessage()
                    return true
                }

                return false
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                url: String?
            ): Boolean {
                if (isBlockedUrl(url)) {
                    showBlockedMessage()
                    return true
                }

                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString()

                if (isBlockedUrl(url)) {
                    return WebResourceResponse(
                        "text/plain",
                        "UTF-8",
                        403,
                        "Blocked",
                        emptyMap(),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }

                return super.shouldInterceptRequest(view, request)
            }
        }
    }

    private fun closePopupWebView() {
        popupWebView?.let { popup ->
            (popup.parent as? ViewGroup)?.removeView(popup)
            popup.stopLoading()
            popup.destroy()
        }

        popupWebView = null
    }

    private fun createPopupWebView(): WebView {
        val popup = WebView(this)

        configureWebView(popup)
        popup.webViewClient = createWebViewClient()
        popup.webChromeClient = webView.webChromeClient
        popup.setBackgroundColor(Color.BLACK)

        return popup
    }

    private fun showPopupWebView(popup: WebView) {
        closePopupWebView()

        popupWebView = popup

        rootContainer.addView(
            popup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        popup.bringToFront()
        popup.requestFocus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(12, 15, 35)
        window.navigationBarColor = Color.rgb(12, 15, 35)

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(12, 15, 35))
        }

        homeScreen = FrameLayout(this)

        val homeImage = ImageView(this).apply {
            setImageResource(R.drawable.dida_home)
            scaleType = ImageView.ScaleType.FIT_XY
        }

        homeScreen.addView(
            homeImage,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val moviesButton = createTouchArea("Dida Movies")
        val showsButton = createTouchArea("Dida Shows")

        val liveButton = TextView(this).apply {
            id = View.generateViewId()
            text = "Dida Live"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = "Dida Live"

            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.rgb(20, 35, 75))
                setStroke(dp(2), Color.rgb(0, 212, 160))
            }
        }

        val alwanButton = createAlwanButton()

        homeScreen.addView(moviesButton)
        homeScreen.addView(showsButton)
        homeScreen.addView(liveButton)
        homeScreen.addView(alwanButton)

        // VPN button
        vpnButton = TextView(this).apply {
            text = "VPN"
            textSize = 12f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = "VPN connection"

            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(25, 35, 65))
                setStroke(dp(2), Color.rgb(0, 212, 160))
            }
        }

        homeScreen.addView(
            vpnButton,
            FrameLayout.LayoutParams(dp(48), dp(48)).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                leftMargin = dp(8)
            }
        )

        vpnButton.setOnClickListener {
            toggleVpn()
        }

        vpnButton.setOnLongClickListener {
            chooseWireGuardConfig()
            true
        }

        updateVpnButton()

        // Main Android WebView - all sections except Alwan Sports
        webView = WebView(this).apply {
            visibility = View.GONE

            configureWebView(this)

            webChromeClient = object : WebChromeClient() {

                override fun onShowCustomView(
                    view: View,
                    callback: CustomViewCallback
                ) {
                    if (fullscreenView != null) {
                        callback.onCustomViewHidden()
                        return
                    }

                    fullscreenView = view
                    fullscreenCallback = callback

                    previousSystemUiVisibility =
                        window.decorView.systemUiVisibility

                    val container = FrameLayout(this@MainActivity).apply {
                        setBackgroundColor(Color.BLACK)

                        addView(
                            view,
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        )
                    }

                    fullscreenContainer = container

                    val decorView = window.decorView as ViewGroup

                    decorView.addView(
                        container,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )

                    window.addFlags(
                        WindowManager.LayoutParams.FLAG_FULLSCREEN
                    )

                    window.decorView.systemUiVisibility =
                        (
                            View.SYSTEM_UI_FLAG_FULLSCREEN
                                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        )

                    isFullscreen = true
                }

                @Suppress("DEPRECATION")
                override fun onShowCustomView(
                    view: View,
                    requestedOrientation: Int,
                    callback: CustomViewCallback
                ) {
                    onShowCustomView(view, callback)
                }

                override fun onHideCustomView() {
                    exitFullscreen()
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?
                ): Boolean {
                    if (view == null || resultMsg == null) {
                        return false
                    }

                    val popup = createPopupWebView()

                    val transport =
                        resultMsg.obj as? WebView.WebViewTransport

                    if (transport == null) {
                        popup.destroy()
                        return false
                    }

                    transport.webView = popup
                    resultMsg.sendToTarget()

                    showPopupWebView(popup)

                    return true
                }

                override fun onCloseWindow(window: WebView?) {
                    closePopupWebView()
                    webView.requestFocus()
                }
            }

            webViewClient = createWebViewClient()
        }

        rootContainer.addView(
            homeScreen,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        rootContainer.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(rootContainer)

        homeScreen.post {
            val imageWidth = homeScreen.width
            val imageHeight = homeScreen.height

            if (imageWidth > 0 && imageHeight > 0) {
                val buttonWidth = (imageWidth * 0.456f).toInt()
                val buttonHeight = (imageHeight * 0.092f).toInt()

                moviesButton.layoutParams =
                    FrameLayout.LayoutParams(
                        buttonWidth,
                        buttonHeight
                    ).apply {
                        leftMargin = (imageWidth * 0.030f).toInt()
                        topMargin = (imageHeight * 0.183f).toInt()
                    }

                showsButton.layoutParams =
                    FrameLayout.LayoutParams(
                        buttonWidth,
                        buttonHeight
                    ).apply {
                        leftMargin = (imageWidth * 0.513f).toInt()
                        topMargin = (imageHeight * 0.183f).toInt()
                    }

                liveButton.layoutParams =
                    FrameLayout.LayoutParams(
                        buttonWidth,
                        buttonHeight
                    ).apply {
                        leftMargin = (imageWidth * 0.272f).toInt()
                        topMargin = (imageHeight * 0.292f).toInt()
                    }

                alwanButton.layoutParams =
                    FrameLayout.LayoutParams(
                        buttonWidth,
                        buttonHeight
                    ).apply {
                        leftMargin = (imageWidth * 0.272f).toInt()
                        topMargin = (imageHeight * 0.401f).toInt()
                    }
            }
        }

        moviesButton.setOnClickListener {
            openSection(moviesUrl)
        }

        showsButton.setOnClickListener {
            openSection(showsUrl)
        }

        liveButton.setOnClickListener {
            showLiveChoices()
        }

        // Only this button opens GeckoView.
        alwanButton.setOnClickListener {
            openAlwanSports()
        }

        moviesButton.nextFocusRightId = showsButton.id
        showsButton.nextFocusLeftId = moviesButton.id

        liveButton.nextFocusDownId = alwanButton.id
        alwanButton.nextFocusUpId = liveButton.id
    }

    private fun exitFullscreen() {
        if (fullscreenView == null) return

        val decorView = window.decorView as ViewGroup

        fullscreenContainer?.let {
            decorView.removeView(it)
        }

        fullscreenContainer = null
        fullscreenView = null

        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null

        window.clearFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )

        window.decorView.systemUiVisibility =
            previousSystemUiVisibility

        isFullscreen = false
    }

    private fun updateVpnButton() {
        if (!::vpnButton.isInitialized) return

        vpnButton.text = when {
            vpnBusy -> "..."
            vpnConnected -> "ON"
            else -> "VPN"
        }

        val fillColor = if (vpnConnected) {
            Color.rgb(0, 125, 90)
        } else {
            Color.rgb(25, 35, 65)
        }

        vpnButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(
                dp(2),
                if (vpnConnected) {
                    Color.rgb(0, 255, 170)
                } else {
                    Color.rgb(0, 212, 160)
                }
            )
        }
    }

    private fun toggleVpn() {
        if (vpnBusy) return

        if (vpnConnected) {
            disconnectVpn()
        } else if (
            vpnConfigFile.exists() &&
            vpnConfigFile.length() > 0L
        ) {
            requestVpnPermissionAndConnect()
        } else {
            chooseWireGuardConfig()
        }
    }

    private fun chooseWireGuardConfig() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        try {
            startActivityForResult(intent, configPickerRequest)
        } catch (_: Exception) {
            Toast.makeText(
                this,
                "تعذر فتح اختيار الملفات",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun requestVpnPermissionAndConnect() {
        val prepareIntent = VpnService.prepare(this)

        if (prepareIntent != null) {
            startActivityForResult(
                prepareIntent,
                vpnPermissionRequest
            )
        } else {
            connectVpn()
        }
    }

    private fun connectVpn() {
        if (vpnBusy) return

        if (!vpnConfigFile.exists()) {
            chooseWireGuardConfig()
            return
        }

        vpnBusy = true
        updateVpnButton()

        Thread {
            try {
                val config = vpnConfigFile.inputStream().use { input ->
                    Config.parse(input)
                }

                val backend = wireGuardBackend
                    ?: GoBackend(applicationContext).also {
                        wireGuardBackend = it
                    }

                backend.setState(
                    wireGuardTunnel,
                    Tunnel.State.UP,
                    config
                )

                runOnUiThread {
                    vpnConnected = true
                    vpnBusy = false
                    updateVpnButton()

                    Toast.makeText(
                        this,
                        "تم تشغيل VPN",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    vpnConnected = false
                    vpnBusy = false
                    updateVpnButton()

                    Toast.makeText(
                        this,
                        "فشل تشغيل VPN: ${e.message ?: "تحقق من ملف الإعداد"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun disconnectVpn() {
        if (vpnBusy) return

        vpnBusy = true
        updateVpnButton()

        Thread {
            try {
                val backend = wireGuardBackend
                    ?: GoBackend(applicationContext).also {
                        wireGuardBackend = it
                    }

                backend.setState(
                    wireGuardTunnel,
                    Tunnel.State.DOWN,
                    null
                )

                runOnUiThread {
                    vpnConnected = false
                    vpnBusy = false
                    updateVpnButton()

                    Toast.makeText(
                        this,
                        "تم فصل VPN",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    vpnBusy = false
                    updateVpnButton()

                    Toast.makeText(
                        this,
                        "تعذر فصل VPN: ${e.message ?: "حاول مرة أخرى"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == configPickerRequest) {
            if (resultCode != RESULT_OK) return

            val selectedUri = data?.data ?: return

            try {
                val bytes = contentResolver
                    .openInputStream(selectedUri)
                    ?.use { it.readBytes() }
                    ?: throw IllegalStateException("تعذر قراءة الملف")

                Config.parse(ByteArrayInputStream(bytes))

                vpnConfigFile.writeBytes(bytes)

                Toast.makeText(
                    this,
                    "تم حفظ ملف VPN داخل التطبيق",
                    Toast.LENGTH_SHORT
                ).show()

                requestVpnPermissionAndConnect()

            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "ملف WireGuard غير صالح أو تعذرت قراءته: ${e.message ?: ""}",
                    Toast.LENGTH_LONG
                ).show()
            }

        } else if (requestCode == vpnPermissionRequest) {
            if (resultCode == RESULT_OK) {
                connectVpn()
            } else {
                Toast.makeText(
                    this,
                    "لازم توافق على طلب اتصال VPN لتشغيله",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun createTouchArea(description: String): View {
        return View(this).apply {
            id = View.generateViewId()
            contentDescription = description
            setBackgroundColor(Color.TRANSPARENT)
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {

        // GeckoView fullscreen
        if (isGeckoFullscreen) {
            geckoSession?.exitFullScreen()
            setGeckoFullscreen(false)
            return
        }

        // Android WebView fullscreen
        if (fullscreenView != null) {
            exitFullscreen()
            return
        }

        // WebView popup
        popupWebView?.let { popup ->
            if (popup.canGoBack()) {
                popup.goBack()
            } else {
                closePopupWebView()
                webView.requestFocus()
            }
            return
        }

        // Alwan Sports: GeckoView navigation
        if (
            geckoView?.visibility == View.VISIBLE &&
            geckoSession != null
        ) {
            if (geckoCanGoBack) {
                geckoSession?.goBack()
            } else {
                showHome()
            }
            return
        }

        // Other sections: Android WebView navigation
        if (
            ::webView.isInitialized &&
            webView.visibility == View.VISIBLE
        ) {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                showHome()
            }
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (isFullscreen && fullscreenView != null) {
            exitFullscreen()
        }

        if (isGeckoFullscreen) {
            setGeckoFullscreen(false)
        }

        closePopupWebView()

        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }

        geckoView?.let {
            it.releaseSession()
        }

        geckoSession?.let {
            if (it.isOpen) {
                it.close()
            }
        }

        geckoView = null
        geckoSession = null
        geckoCanGoBack = false

        super.onDestroy()
    }
}
