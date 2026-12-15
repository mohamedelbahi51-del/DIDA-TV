package com.didatv.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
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
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config

import java.io.ByteArrayInputStream

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var homeScreen: FrameLayout
    private lateinit var vpnButton: TextView
    private lateinit var rootContainer: FrameLayout

    private var popupWebView: WebView? = null
    private var currentSectionUrl = ""

    private var fullscreenView: View? = null
    private var fullscreenOwner: WebView? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenContainer: FrameLayout? = null
    private var previousSystemUiVisibility = 0
    private var isFullscreen = false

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

    // DIDA MOVIES REDESIGN
    // يغير شكل صفحة الأفلام فقط ويحافظ على روابط الموقع الأصلية.
    private val moviesRedesignScript = """
        (function () {
          if (window.__didaMoviesRedesignRunning) return;
          window.__didaMoviesRedesignRunning = true;

          var styleId = 'dida-movies-tv-style';

          function installStyle() {
            if (document.getElementById(styleId)) return;

            var css = `
              html, body {
                background: #050914 !important;
                color: #f4f7ff !important;
                font-family: Arial, sans-serif !important;
                scroll-behavior: smooth !important;
              }

              body {
                overflow-x: hidden !important;
              }

              img {
                max-width: 100%;
              }

              a {
                transition: transform .16s ease,
                            border-color .16s ease,
                            box-shadow .16s ease !important;
              }

              a:focus, button:focus, input:focus,
              select:focus, [tabindex]:focus {
                outline: 3px solid #00cfff !important;
                outline-offset: 3px !important;
                box-shadow: 0 0 18px rgba(0,207,255,.75) !important;
                position: relative !important;
                z-index: 20 !important;
              }

              .dida-tv-movie-grid {
                display: grid !important;
                grid-template-columns: repeat(5, minmax(0, 1fr)) !important;
                gap: 18px !important;
                width: 100% !important;
                padding: 18px !important;
                box-sizing: border-box !important;
                background: transparent !important;
              }

              .dida-tv-movie-card {
                display: flex !important;
                flex-direction: column !important;
                align-items: stretch !important;
                justify-content: flex-start !important;
                min-width: 0 !important;
                min-height: 270px !important;
                height: auto !important;
                padding: 7px !important;
                margin: 0 !important;
                overflow: hidden !important;
                border-radius: 13px !important;
                border: 1px solid #1b2b43 !important;
                background: linear-gradient(160deg,#142139,#080e1b) !important;
                color: #fff !important;
                text-decoration: none !important;
                box-sizing: border-box !important;
              }

              .dida-tv-movie-card img {
                display: block !important;
                width: 100% !important;
                height: 225px !important;
                min-height: 225px !important;
                object-fit: cover !important;
                border-radius: 9px !important;
                margin: 0 auto 8px auto !important;
              }

              .dida-tv-movie-card:focus,
              .dida-tv-movie-card.dida-selected {
                transform: scale(1.045) !important;
                border: 3px solid #00cfff !important;
                box-shadow: 0 0 22px rgba(0,190,255,.7) !important;
                background: #102a45 !important;
              }

              .dida-tv-category {
                display: inline-flex !important;
                align-items: center !important;
                justify-content: center !important;
                min-height: 48px !important;
                padding: 9px 20px !important;
                margin: 5px !important;
                border-radius: 10px !important;
                border: 1px solid #263a57 !important;
                background: #111d30 !important;
                color: #fff !important;
                font-size: 19px !important;
                font-weight: bold !important;
                text-decoration: none !important;
              }

              .dida-tv-category:focus {
                background: #075a9c !important;
                border-color: #00cfff !important;
              }

              header, nav {
                color: #fff !important;
              }

              @media (max-width: 1100px) {
                .dida-tv-movie-grid {
                  grid-template-columns: repeat(4, minmax(0, 1fr)) !important;
                }
              }

              @media (max-width: 750px) {
                .dida-tv-movie-grid {
                  grid-template-columns: repeat(2, minmax(0, 1fr)) !important;
                  gap: 10px !important;
                  padding: 10px !important;
                }

                .dida-tv-movie-card {
                  min-height: 190px !important;
                }

                .dida-tv-movie-card img {
                  height: 155px !important;
                  min-height: 155px !important;
                }
              }
            `;

            var style = document.createElement('style');
            style.id = styleId;
            style.textContent = css;
            document.head.appendChild(style);
          }

          function prepareMovieCards() {
            installStyle();

            var anchors = Array.from(
              document.querySelectorAll('a[href]')
            ).filter(function (a) {
              return a.querySelector('img');
            });

            anchors.forEach(function (a) {
              a.classList.add('dida-tv-movie-card');
              a.setAttribute('tabindex', '0');

              var img = a.querySelector('img');
              if (img) {
                img.loading = 'eager';
                img.style.objectFit = 'cover';
              }
            });

            // اكتشاف الحاويات التي تحتوي على مجموعة بوسترات.
            var containers = new Set();

            anchors.forEach(function (a) {
              var parent = a.parentElement;
              var depth = 0;

              while (parent && parent !== document.body && depth < 5) {
                var count = parent.querySelectorAll(
                  'a.dida-tv-movie-card'
                ).length;

                if (count >= 4 && count <= 40) {
                  containers.add(parent);
                  break;
                }

                parent = parent.parentElement;
                depth++;
              }
            });

            containers.forEach(function (container) {
              var count = container.querySelectorAll(
                'a.dida-tv-movie-card'
              ).length;

              if (count >= 4 && count <= 40) {
                container.classList.add('dida-tv-movie-grid');
              }
            });

            // تنسيق روابط التصنيفات.
            document.querySelectorAll('a[href]').forEach(function (a) {
              if (a.querySelector('img')) return;

              var text = (a.innerText || '').trim();
              if (!text || text.length > 35) return;

              if (/أفلام|عربي|أجنبية|تركية|آسيوية|هندية|أنمي|2026|حصريات/i.test(text)) {
                a.classList.add('dida-tv-category');
                a.setAttribute('tabindex', '0');
              }
            });
          }

          prepareMovieCards();

          var observer = new MutationObserver(function () {
            prepareMovieCards();
          });

          observer.observe(document.documentElement, {
            childList: true,
            subtree: true
          });

          // إعادة ضبط التركيز عند تحميل المحتوى الديناميكي.
          document.addEventListener('keydown', function (event) {
            var code = event.keyCode || event.which;

            if (code === 13 || code === 23 || code === 66) {
              var active = document.activeElement;
              if (active && active.classList &&
                  active.classList.contains('dida-tv-movie-card')) {
                active.click();
              }
            }
          }, true);
        })();
    """.trimIndent()

    private val moviesUrl = "https://a.qfilm.tv/"
    private val showsUrl = "https://laroza1.homes/home.24"

    private val yallaShootUrl = "https://shootyalla.tv/"
    private val yallaLiveUrl = "https://yalla-live.gg/"
    private val yallaShootMatchUrl = "https://yallashootmatch.com/"

    private val alwanSportsUrl = "https://alwanlive.stream/"
    private val sirTvUrl = "https://siirtv.rest/"

    private val cemaFreeUrl = "https://cemafree.info/"
    private val ahwakTvUrl = "https://yam.ahwaktv.net/topvideos.php"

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

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    // =========================
    // AD BLOCKING
    // =========================

    private fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false

        val host = Uri.parse(url).host?.lowercase() ?: return false

        val requestedBlockedHosts = listOf(
            "luugy.com",
            "tmll7.com",
            "trustedroutepilot.com"
        )

        fun matchesDomain(domain: String): Boolean {
            return host == domain || host.endsWith(".$domain")
        }

        if (requestedBlockedHosts.any { matchesDomain(it) }) {
            return true
        }

        val blockedAdHosts = listOf(
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "adservice.google.com",
            "adnxs.com",
            "popads.net",
            "popcash.net",
            "propellerads.com",
            "exoclick.com",
            "exosrv.com",
            "adsterra.com",
            "juicyads.com",
            "hilltopads.net",
            "monetag.com",
            "taboola.com",
            "outbrain.com",
            "trafficjunky.net",
            "ad-maven.com",
            "onclickads.net",
            "adcash.com",
            "mgid.com",
            "revcontent.com",
            "media.net"
        )

        return blockedAdHosts.any { matchesDomain(it) }
    }

    private fun showBlockedMessage() {
        Toast.makeText(
            this,
            "تم حظر الرابط الإعلاني",
            Toast.LENGTH_SHORT
        ).show()
    }

    // =========================
    // WEBVIEW SETTINGS
    // =========================

    private fun configureWebView(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            allowFileAccess = false
            allowContentAccess = true
            builtInZoomControls = false
            displayZoomControls = false

            @Suppress("DEPRECATION")
            saveFormData = true
        }

        view.setBackgroundColor(Color.BLACK)
        view.isFocusable = true
        view.isFocusableInTouchMode = true

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
    }

    private fun openSection(url: String) {
        closePopupWebView()
        currentSectionUrl = url

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mediaPlaybackRequiresUserGesture = false
        }

        homeScreen.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
        webView.loadUrl(url)
    }

    private fun showHome() {
        closePopupWebView()

        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.visibility = View.GONE
        }

        currentSectionUrl = ""
        homeScreen.visibility = View.VISIBLE
    }

    // =========================
    // DIDA LIVE CHOICES
    // =========================

    private fun showLiveChoices() {
        val choices = arrayOf(
            "🏆  Yalla Shoot",
            "📡  Yalla Live",
            "📺  Yalla Shoot Match",
            "⚽  Sir TV",
            "🎬  Cema Free",
            "📺  Ahwak TV"
        )

        AlertDialog.Builder(this)
            .setTitle("Dida Live")
            .setItems(choices) { _, selected ->
                when (selected) {
                    0 -> openSection(yallaShootUrl)
                    1 -> openSection(yallaLiveUrl)
                    2 -> openSection(yallaShootMatchUrl)
                    3 -> openSection(sirTvUrl)
                    4 -> openSection(cemaFreeUrl)
                    5 -> openSection(ahwakTvUrl)
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    // =========================
    // WEBVIEW CLIENT
    // =========================

    private fun createWebViewClient(): WebViewClient {
        return object : WebViewClient() {

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)

                view?.evaluateJavascript(tvRemoteScript, null)

                // تطبيق التصميم على Dida Movies فقط.
                if (
                    view === webView &&
                    url != null &&
                    Uri.parse(url).host?.endsWith("a.qfilm.tv") == true
                ) {
                    view.evaluateJavascript(moviesRedesignScript, null)
                }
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
    }    // =========================
    // FULLSCREEN VIDEO
    // =========================

    private fun showFullscreen(
        owner: WebView?,
        view: View,
        callback: WebChromeClient.CustomViewCallback
    ) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }

        previousSystemUiVisibility = window.decorView.systemUiVisibility

        (view.parent as? ViewGroup)?.removeView(view)

        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)

            addView(
                view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            )
        }

        fullscreenView = view
        fullscreenOwner = owner
        fullscreenCallback = callback
        fullscreenContainer = container

        val decorView = window.decorView as ViewGroup

        decorView.addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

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

        isFullscreen = true
        container.requestFocus()
    }

    private fun exitFullscreen() {
        if (fullscreenView == null) return

        val container = fullscreenContainer
        val callback = fullscreenCallback
        val owner = fullscreenOwner

        fullscreenContainer = null
        fullscreenView = null
        fullscreenCallback = null
        fullscreenOwner = null

        container?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }

        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility = previousSystemUiVisibility

        isFullscreen = false

        callback?.onCustomViewHidden()

        if (owner != null && owner.parent != null) {
            owner.requestFocus()
        } else if (
            ::webView.isInitialized &&
            webView.parent != null
        ) {
            webView.requestFocus()
        }
    }

    // =========================
    // CHROME CLIENT
    // =========================

    private fun createWebChromeClient(): WebChromeClient {
        return object : WebChromeClient() {

            override fun onShowCustomView(
                view: View,
                callback: CustomViewCallback
            ) {
                showFullscreen(null, view, callback)
            }

            @Suppress("DEPRECATION")
            override fun onShowCustomView(
                view: View,
                requestedOrientation: Int,
                callback: CustomViewCallback
            ) {
                showFullscreen(null, view, callback)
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

                if (popupWebView != null) {
                    closePopupWebView()
                }

                val popup = createPopupWebView()

                val transport =
                    resultMsg.obj as? WebView.WebViewTransport

                if (transport == null) {
                    popup.destroy()
                    return false
                }

                showPopupWebView(popup)

                transport.webView = popup
                resultMsg.sendToTarget()

                return true
            }

            override fun onCloseWindow(window: WebView?) {
                if (window === popupWebView) {
                    closePopupWebView()
                }

                if (
                    ::webView.isInitialized &&
                    webView.parent != null
                ) {
                    webView.requestFocus()
                }
            }
        }
    }

    // =========================
    // POPUP WEBVIEW
    // =========================

    private fun createPopupWebView(): WebView {
        val popup = WebView(this)

        configureWebView(popup)

        CookieManager.getInstance()
            .setAcceptThirdPartyCookies(popup, true)

        popup.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadsImagesAutomatically = true
        }

        popup.webViewClient = createWebViewClient()
        popup.webChromeClient = createWebChromeClient()
        popup.setBackgroundColor(Color.BLACK)

        return popup
    }

    private fun showPopupWebView(popup: WebView) {
        popupWebView = popup

        if (popup.parent == null) {
            rootContainer.addView(
                popup,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        popup.bringToFront()
        popup.isFocusable = true
        popup.isFocusableInTouchMode = true
        popup.requestFocus()
    }

    private fun closePopupWebView() {
        val popup = popupWebView ?: return

        if (fullscreenOwner === popup && fullscreenView != null) {
            exitFullscreen()
        }

        popupWebView = null

        (popup.parent as? ViewGroup)?.removeView(popup)

        try {
            popup.stopLoading()
            popup.loadUrl("about:blank")
            popup.webChromeClient = null
            popup.webViewClient = WebViewClient()
            popup.destroy()
        } catch (_: Exception) {
            // Ignore cleanup errors during popup destruction.
        }
    }

    // =========================
    // ACTIVITY
    // =========================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(5, 10, 22)
        window.navigationBarColor = Color.rgb(5, 10, 22)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(5, 10, 22))
        }

        homeScreen = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.rgb(4, 8, 18),
                    Color.rgb(8, 18, 35),
                    Color.rgb(3, 12, 25)
                )
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(34), dp(18), dp(34), dp(18))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }

        val title = TextView(this).apply {
            text = "DIDA TV"
            textSize = 34f
            setTextColor(Color.rgb(65, 220, 245))
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            letterSpacing = 0.10f
        }

        val subtitle = TextView(this).apply {
            text = "YOUR ENTERTAINMENT HUB"
            textSize = 11f
            setTextColor(Color.rgb(175, 205, 220))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.18f
        }

        header.addView(title)

        header.addView(
            subtitle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
        )

        content.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(76)
            )
        )

        val moviesButton = createMenuCard(
            "🎬",
            "Dida Movies",
            "MOVIES & CINEMA"
        )

        val showsButton = createMenuCard(
            "📺",
            "Dida Shows",
            "SERIES & SHOWS"
        )

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        topRow.addView(
            moviesButton,
            LinearLayout.LayoutParams(0, dp(132), 1f).apply {
                marginEnd = dp(9)
            }
        )

        topRow.addView(
            showsButton,
            LinearLayout.LayoutParams(0, dp(132), 1f).apply {
                marginStart = dp(9)
            }
        )

        content.addView(
            topRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(132)
            ).apply {
                topMargin = dp(13)
            }
        )

        val liveButton = createMenuCard(
            "📡",
            "Dida Live",
            "LIVE TV & SPORTS CHANNELS"
        )

        content.addView(
            liveButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(78)
            ).apply {
                topMargin = dp(13)
            }
        )

        val alwanButton = createMenuCard(
            "🏆",
            "Alwan Sports",
            "SPORTS STREAMING"
        )

        content.addView(
            alwanButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(78)
            ).apply {
                topMargin = dp(11)
            }
        )

        homeScreen.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        vpnButton = TextView(this).apply {
            id = View.generateViewId()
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
                setColor(Color.rgb(18, 32, 55))
                setStroke(dp(2), Color.rgb(45, 210, 235))
            }
        }

        homeScreen.addView(
            vpnButton,
            FrameLayout.LayoutParams(dp(50), dp(50)).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = dp(12)
                topMargin = dp(12)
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

        webView = WebView(this).apply {
            visibility = View.GONE
            configureWebView(this)
            webChromeClient = createWebChromeClient()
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

        moviesButton.setOnClickListener {
            openSection(moviesUrl)
        }

        showsButton.setOnClickListener {
            openSection(showsUrl)
        }

        liveButton.setOnClickListener {
            showLiveChoices()
        }

        alwanButton.setOnClickListener {
            openSection(alwanSportsUrl)
        }

        moviesButton.nextFocusRightId = showsButton.id
        showsButton.nextFocusLeftId = moviesButton.id

        moviesButton.nextFocusDownId = liveButton.id
        showsButton.nextFocusDownId = liveButton.id

        liveButton.nextFocusUpId = moviesButton.id
        liveButton.nextFocusDownId = alwanButton.id

        alwanButton.nextFocusUpId = liveButton.id
        vpnButton.nextFocusDownId = moviesButton.id

        moviesButton.requestFocus()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        if (::rootContainer.isInitialized) {
            rootContainer.requestLayout()
        }

        if (::webView.isInitialized) {
            webView.requestLayout()
        }

        popupWebView?.requestLayout()
        fullscreenContainer?.requestLayout()
    }    // =========================
    // MENU DESIGN
    // =========================

    private fun createMenuCard(
        iconText: String,
        titleText: String,
        subtitleText: String
    ): LinearLayout {

        val card = LinearLayout(this).apply {
            id = View.generateViewId()
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER

            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true

            contentDescription = titleText

            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = createMenuCardBackground(false)
        }

        val icon = TextView(this).apply {
            text = iconText
            textSize = 32f
            gravity = Gravity.CENTER
            includeFontPadding = false
        }

        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = titleText
            textSize = 19f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = true
        }

        val subtitle = TextView(this).apply {
            text = subtitleText
            textSize = 9f
            setTextColor(Color.rgb(135, 190, 210))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            letterSpacing = 0.06f
        }

        labels.addView(title)

        labels.addView(
            subtitle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(3)
            }
        )

        card.addView(
            icon,
            LinearLayout.LayoutParams(dp(52), dp(58))
        )

        card.addView(
            labels,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8)
            }
        )

        card.setOnFocusChangeListener { view, hasFocus ->
            view.background = createMenuCardBackground(hasFocus)
            view.scaleX = if (hasFocus) 1.035f else 1f
            view.scaleY = if (hasFocus) 1.035f else 1f
        }

        return card
    }

    private fun createMenuCardBackground(
        focused: Boolean
    ): GradientDrawable {

        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()

            setColor(
                if (focused) {
                    Color.rgb(19, 48, 70)
                } else {
                    Color.rgb(12, 25, 43)
                }
            )

            setStroke(
                if (focused) dp(3) else dp(1),
                if (focused) {
                    Color.rgb(80, 235, 255)
                } else {
                    Color.rgb(35, 125, 155)
                }
            )
        }
    }

    // =========================
    // VPN
    // =========================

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
            startActivityForResult(prepareIntent, vpnPermissionRequest)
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

    // =========================
    // BACK BUTTON
    // =========================

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (fullscreenView != null) {
            exitFullscreen()
            return
        }

        popupWebView?.let { popup ->
            if (popup.canGoBack()) {
                popup.goBack()
            } else {
                closePopupWebView()
                webView.requestFocus()
            }
            return
        }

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

    // =========================
    // DESTROY
    // =========================

    override fun onDestroy() {
        if (fullscreenView != null) {
            exitFullscreen()
        }

        closePopupWebView()

        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }

        super.onDestroy()
    }
}
