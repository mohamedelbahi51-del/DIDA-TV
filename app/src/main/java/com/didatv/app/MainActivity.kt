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
import android.webkit.*
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

    private val prefs by lazy {
        getSharedPreferences("dida_iptv", MODE_PRIVATE)
    }

    private data class IptvItem(
        val name: String,
        val url: String,
        val group: String = "قنوات عامة",
        val logo: String = "",
        val type: String = "live",
        val id: String = ""
    )

    private data class IptvCategory(
        val id: String,
        val name: String
    )

    private data class M3uSubscription(
        val id: String,
        val name: String,
        val url: String
    )

    private var iptvItems = mutableListOf<IptvItem>()
    private var iptvCategories = mutableListOf<IptvCategory>()
    private var iptvFavorites = mutableSetOf<String>()
    private var iptvPlayer: ExoPlayer? = null
    private var iptvPlayerView: PlayerView? = null
    private var iptvOverlay: FrameLayout? = null
    private var iptvCurrentItem: IptvItem? = null
    private var iptvCurrentSection = "live"
    private var iptvLoading = false

    private val moviesUrl = "https://a.qfilm.tv/"
    private val showsUrl = "https://laroza1.homes/home.24"
    private val cartoonUrl = "https://www.arabic-toons.com/index.php"

    private val yallaShootUrl = "https://shootyalla.tv/"
    private val yallaLiveUrl = "https://yalla-live.gg/"
    private val yallaShootMatchUrl = "https://yallashootmatch.com/"
    private val sirTvUrl = "https://siirtv.rest/"
    private val cemaFreeUrl = "https://cemafree.info/"
    private val ahwakTvUrl = "https://yam.ahwaktv.net/topvideos.php"
    private val alwanSportsUrl = "https://alwanlive.stream/"

    // Dida My Seed - بطاقة مستقلة في الشاشة الرئيسية
    private val mySeedUrl = "https://myseed.sbs/main/"

    // اشتراك M3U افتراضي ثابت داخل Dida IPTV
    private val defaultM3uId = "dida_default_m3u"
    private val defaultM3uName = "DIDA IPTV - الاشتراك الأساسي"
    private val defaultM3uUrl =
        "https://arab207.gamerdz1517.com/gamerdz1517.m3u"

    private val vpnConfigFile: java.io.File
        get() = java.io.File(filesDir, "dida_wireguard.conf")

    private var wireGuardBackend: GoBackend? = null

    @Volatile private var vpnConnected = false
    @Volatile private var vpnBusy = false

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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    // ==========================================
    // M3U SUBSCRIPTIONS MANAGER
    // ==========================================

    private fun getM3uSubscriptions(): MutableList<M3uSubscription> {
        val result = mutableListOf<M3uSubscription>()
        val json = prefs.getString("m3u_subscriptions", "[]") ?: "[]"

        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val name = item.optString("name")
                val url = item.optString("url")

                if (url.isNotBlank()) {
                    result.add(
                        M3uSubscription(
                            id.ifBlank {
                                System.currentTimeMillis().toString() + i
                            },
                            name.ifBlank { "اشتراك ${i + 1}" },
                            url
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        // الحفاظ على الاشتراك القديم إن كان محفوظًا ولم تتم إضافته للقائمة
        val oldUrl = prefs.getString("m3u_url", "") ?: ""

        if (result.none { it.id == "legacy" } && oldUrl.isNotBlank()) {
            result.add(
                M3uSubscription(
                    "legacy",
                    "اشتراكي القديم",
                    oldUrl
                )
            )
        }

        // إضافة الاشتراك الافتراضي الثابت دون حذف أو استبدال اشتراكات المستخدم
        val defaultExists = result.any {
            it.id == defaultM3uId
        }

        if (!defaultExists) {
            result.add(
                0,
                M3uSubscription(
                    defaultM3uId,
                    defaultM3uName,
                    defaultM3uUrl
                )
            )
        }

        saveM3uSubscriptions(result)
        return result
    }

    private fun saveM3uSubscriptions(items: List<M3uSubscription>) {
        val array = JSONArray()

        items.forEach {
            array.put(JSONObject().apply {
                put("id", it.id)
                put("name", it.name)
                put("url", it.url)
            })
        }

        prefs.edit()
            .putString("m3u_subscriptions", array.toString())
            .apply()
    }

    private fun showM3uSubscriptions() {
        val subscriptions = getM3uSubscriptions()

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val heading = TextView(this).apply {
            text = "اشتراكات M3U المحفوظة"
            textSize = 20f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(14))
        }

        panel.addView(heading)

        subscriptions.forEach { subscription ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(5), dp(8), dp(5))
                background = roundedBg(
                    Color.rgb(15, 32, 52),
                    Color.rgb(35, 125, 155)
                )
            }

            val name = TextView(this).apply {
                text = if (subscription.id == defaultM3uId) {
                    "📺  ${subscription.name}  ⭐ ثابت"
                } else {
                    "📺  ${subscription.name}"
                }

                textSize = 15f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true

                setOnClickListener {
                    activateM3uSubscription(subscription)
                }
            }

            val edit = TextView(this).apply {
                text = "✏️"
                textSize = 19f
                gravity = Gravity.CENTER
                isFocusable = true
                setPadding(dp(8), dp(10), dp(8), dp(10))

                isEnabled = subscription.id != defaultM3uId
                alpha = if (isEnabled) 1f else 0.35f

                setOnClickListener {
                    if (subscription.id != defaultM3uId) {
                        showM3uEditor(subscription)
                    }
                }
            }

            val delete = TextView(this).apply {
                text = "🗑"
                textSize = 19f
                gravity = Gravity.CENTER
                isFocusable = true
                setPadding(dp(8), dp(10), dp(8), dp(10))

                isEnabled = subscription.id != defaultM3uId
                alpha = if (isEnabled) 1f else 0.35f

                setOnClickListener {
                    if (subscription.id == defaultM3uId) {
                        Toast.makeText(
                            this@MainActivity,
                            "الاشتراك الأساسي الثابت لا يمكن حذفه",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("حذف الاشتراك")
                        .setMessage("هل تريد حذف ${subscription.name}؟")
                        .setPositiveButton("حذف") { _, _ ->
                            val updated = getM3uSubscriptions()
                                .filter { it.id != subscription.id }

                            saveM3uSubscriptions(updated)

                            if (prefs.getString(
                                    "active_m3u_id", ""
                                ) == subscription.id
                            ) {
                                prefs.edit()
                                    .remove("active_m3u_id")
                                    .remove("m3u_url")
                                    .apply()
                                iptvItems.clear()
                            }

                            showM3uSubscriptions()
                        }
                        .setNegativeButton("إلغاء", null)
                        .show()
                }
            }

            row.addView(
                name,
                LinearLayout.LayoutParams(0, dp(55), 1f)
            )
            row.addView(edit)
            row.addView(delete)

            panel.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(62)
                ).apply {
                    bottomMargin = dp(7)
                }
            )
        }

        val addButton = Button(this).apply {
            text = "＋ إضافة اشتراك جديد"
            isFocusable = true
            setOnClickListener {
                showM3uEditor(null)
            }
        }

        panel.addView(addButton)

        val xtreamButton = Button(this).apply {
            text = "إعداد اشتراك Xtream Codes"
            isFocusable = true
            setOnClickListener {
                showIptvSettings()
            }
        }

        panel.addView(xtreamButton)

        val scroll = ScrollView(this).apply {
            addView(panel)
        }

        AlertDialog.Builder(this)
            .setTitle("DIDA IPTV")
            .setView(scroll)
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun activateM3uSubscription(subscription: M3uSubscription) {
        prefs.edit()
            .putString("type", "m3u")
            .putString("m3u_url", subscription.url)
            .putString("active_m3u_id", subscription.id)
            .apply()

        iptvItems.clear()
        loadSavedIptv()
    }

    private fun showM3uEditor(existing: M3uSubscription?) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }

        fun createInput(hintText: String, value: String): EditText {
            return EditText(this).apply {
                hint = hintText
                setText(value)
                textSize = 14f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.LTGRAY)
                setSingleLine(true)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setBackgroundColor(Color.rgb(35, 48, 65))
            }
        }

        val nameInput = createInput(
            "اسم الاشتراك، مثال: اشتراك البيت",
            existing?.name ?: ""
        )

        val urlInput = createInput(
            "ضع رابط M3U هنا",
            existing?.url ?: ""
        )

        panel.addView(nameInput)
        panel.addView(urlInput)

        val scroll = ScrollView(this).apply {
            addView(panel)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(
                if (existing == null) "إضافة اشتراك جديد"
                else "تعديل الاشتراك"
            )
            .setView(scroll)
            .setPositiveButton("حفظ", null)
            .setNegativeButton("إلغاء", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {

                    val name = nameInput.text.toString().trim()
                    val url = urlInput.text.toString().trim()

                    if (name.isBlank()) {
                        nameInput.error = "اكتب اسم الاشتراك"
                        return@setOnClickListener
                    }

                    if (!url.startsWith("http://") &&
                        !url.startsWith("https://")
                    ) {
                        urlInput.error = "رابط M3U غير صحيح"
                        return@setOnClickListener
                    }

                    val items = getM3uSubscriptions()

                    if (existing == null) {
                        val newItem = M3uSubscription(
                            System.currentTimeMillis().toString(),
                            name,
                            url
                        )
                        items.add(newItem)
                    } else {
                        val index = items.indexOfFirst {
                            it.id == existing.id
                        }

                        if (index >= 0) {
                            items[index] = existing.copy(
                                name = name,
                                url = url
                            )
                        }
                    }

                    saveM3uSubscriptions(items)
                    dialog.dismiss()
                    showM3uSubscriptions()
                }
        }

        dialog.show()
    }

    // ==========================================
    // TV REMOTE FIX
    // ==========================================

    private val tvRemoteScript = """
        (function () {
          if (window.__didaRemoteFixInstalled) return;
          window.__didaRemoteFixInstalled = true;

          document.addEventListener("keydown", function (event) {
            var code = event.keyCode || event.which;
            var ok = event.key === "Enter" || event.key === " " ||
              event.key === "Spacebar" || code === 13 ||
              code === 23 || code === 32 || code === 66;

            if (!ok || event.repeat) return;

            var el = document.activeElement;

            if (!el || el === document.body ||
                el === document.documentElement) return;

            if (el.closest && el.closest(
              'a,button,input,select,textarea,summary,video,audio,' +
              '[contenteditable="true"]')) return;

            var custom = el.matches &&
              el.matches('[role="button"],[onclick],[tabindex]');

            if (!custom) return;

            event.preventDefault();
            event.stopImmediatePropagation();
            el.click();
          }, true);
        })();
    """.trimIndent()

    // ==========================================
    // DIDA CARTOON SEARCH REMOTE FIX
    // ==========================================

    private val cartoonSearchScript = """
        (function () {
          if (window.__didaCartoonSearchFix) return;
          window.__didaCartoonSearchFix = true;

          function visible(el) {
            if (!el) return false;
            var r = el.getBoundingClientRect();
            var s = window.getComputedStyle(el);
            return r.width > 0 && r.height > 0 &&
              s.display !== "none" && s.visibility !== "hidden";
          }

          function findSearchInput() {
            var selectors = [
              'input[type="search"]',
              'input[name*="search" i]',
              'input[id*="search" i]',
              'input[placeholder*="بحث"]',
              'input[placeholder*="search" i]',
              'input[type="text"]'
            ];

            for (var i = 0; i < selectors.length; i++) {
              var list = document.querySelectorAll(selectors[i]);
              for (var j = 0; j < list.length; j++) {
                if (visible(list[j])) return list[j];
              }
            }
            return null;
          }

          function openSearch() {
            var input = findSearchInput();

            if (input) {
              input.style.display = "";
              input.style.visibility = "visible";
              input.style.opacity = "1";
              input.focus();

              try {
                input.click();
                input.dispatchEvent(new Event("focus", {
                  bubbles: true
                }));
              } catch (e) {}

              return true;
            }

            var candidates = document.querySelectorAll(
              'button,a,[role="button"],.search,.search-icon,' +
              '.search-toggle,.search-button,[aria-label]'
            );

            for (var i = 0; i < candidates.length; i++) {
              var el = candidates[i];
              var text = (
                (el.innerText || "") + " " +
                (el.getAttribute("aria-label") || "") + " " +
                (el.getAttribute("title") || "") + " " +
                (el.className || "")
              ).toLowerCase();

              if (!visible(el)) continue;

              if (text.indexOf("search") >= 0 ||
                  text.indexOf("بحث") >= 0 ||
                  text.indexOf("magnif") >= 0) {
                el.click();

                setTimeout(function () {
                  var field = findSearchInput();
                  if (field) field.focus();
                }, 300);

                return true;
              }
            }

            return false;
          }

          document.addEventListener("keydown", function (event) {
            var code = event.keyCode || event.which;

            if (code === 84 || event.key === "Search" ||
                event.key === "/" || event.key === "f") {
              if (openSearch()) {
                event.preventDefault();
                event.stopPropagation();
              }
            }
          }, true);

          window.didaOpenCartoonSearch = openSearch;
        })();
    """.trimIndent()

    // ==========================================
    // AD BLOCKING
    // ==========================================

    private fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = Uri.parse(url).host?.lowercase() ?: return false

        val requested = listOf(
            "luugy.com", "tmll7.com", "trustedroutepilot.com"
        )

        val ads = listOf(
            "doubleclick.net", "googlesyndication.com",
            "googleadservices.com", "adservice.google.com",
            "adnxs.com", "popads.net", "popcash.net",
            "propellerads.com", "exoclick.com", "exosrv.com",
            "adsterra.com", "juicyads.com", "hilltopads.net",
            "monetag.com", "taboola.com", "outbrain.com",
            "trafficjunky.net", "ad-maven.com", "onclickads.net",
            "adcash.com", "mgid.com", "revcontent.com", "media.net"
        )

        fun matches(domain: String) =
            host == domain || host.endsWith(".$domain")

        return requested.any { matches(it) } || ads.any { matches(it) }
    }

    private fun showBlockedMessage() {
        Toast.makeText(
            this,
            "تم حظر الرابط الإعلاني",
            Toast.LENGTH_SHORT
        ).show()
    }

    // ==========================================
    // WEBVIEW
    // ==========================================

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
    }    private fun openSection(url: String) {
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

    // ==========================================
    // DIDA LIVE
    // ==========================================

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

    private fun createWebViewClient(): WebViewClient {
        return object : WebViewClient() {

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)

                view?.evaluateJavascript(tvRemoteScript, null)

                if (url?.contains("arabic-toons.com", true) == true) {
                    view?.evaluateJavascript(cartoonSearchScript, null)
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
                if (isBlockedUrl(request?.url?.toString())) {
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

    // ==========================================
    // FULLSCREEN WEB VIDEO
    // ==========================================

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

        (window.decorView as ViewGroup).addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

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
        } else if (::webView.isInitialized && webView.parent != null) {
            webView.requestFocus()
        }
    }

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
                if (view == null || resultMsg == null) return false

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

                if (::webView.isInitialized && webView.parent != null) {
                    webView.requestFocus()
                }
            }
        }
    }

    private fun createPopupWebView(): WebView {
        val popup = WebView(this)

        configureWebView(popup)

        CookieManager.getInstance().setAcceptThirdPartyCookies(
            popup,
            true
        )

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
        } catch (_: Exception) {}
    }

    // ==========================================
    // IPTV HOME + SETTINGS
    // ==========================================

    private fun showIptvHome() {
        if (savedIptvType() == "xtream") {
            loadSavedIptv()
        } else {
            // قائمة الاشتراكات تظهر والاشتراك الثابت موجود أول القائمة
            showM3uSubscriptions()
        }
    }

    private fun savedIptvType(): String =
        prefs.getString("type", "") ?: ""

    private fun showIptvSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(8))
        }

        val typeLabel = TextView(this).apply {
            text = "نوع الاشتراك"
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }

        panel.addView(typeLabel)

        val typeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }

        val m3uRadio = RadioButton(this).apply {
            text = "M3U URL"
            id = View.generateViewId()
            setTextColor(Color.WHITE)
        }

        val xtreamRadio = RadioButton(this).apply {
            text = "Xtream Codes"
            id = View.generateViewId()
            setTextColor(Color.WHITE)
        }

        typeGroup.addView(m3uRadio)
        typeGroup.addView(xtreamRadio)

        val oldType = savedIptvType()

        if (oldType == "xtream") {
            xtreamRadio.isChecked = true
        } else {
            m3uRadio.isChecked = true
        }

        panel.addView(typeGroup)

        fun makeInput(
            hint: String,
            value: String = "",
            password: Boolean = false
        ): EditText {
            return EditText(this).apply {
                this.hint = hint
                setSingleLine(true)
                textSize = 14f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.LTGRAY)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setBackgroundColor(Color.rgb(35, 48, 65))
                setText(value)

                if (password) {
                    inputType =
                        android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
            }
        }

        val m3uNameInput = makeInput(
            "اسم الاشتراك",
            ""
        )

        val m3uInput = makeInput(
            "ضع رابط ملف M3U هنا",
            prefs.getString("m3u_url", "") ?: ""
        )

        val serverInput = makeInput(
            "Server URL مثال: http://example.com:8080",
            prefs.getString("server", "") ?: ""
        )

        val userInput = makeInput(
            "Username",
            prefs.getString("username", "") ?: ""
        )

        val passInput = makeInput(
            "Password",
            prefs.getString("password", "") ?: "",
            true
        )

        val m3uBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(m3uNameInput)
            addView(m3uInput)
        }

        val xtreamBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(serverInput)
            addView(userInput)
            addView(passInput)
        }

        fun updateFields() {
            m3uBox.visibility =
                if (m3uRadio.isChecked) View.VISIBLE else View.GONE

            xtreamBox.visibility =
                if (xtreamRadio.isChecked) View.VISIBLE else View.GONE
        }

        typeGroup.setOnCheckedChangeListener { _, _ ->
            updateFields()
        }

        panel.addView(m3uBox)
        panel.addView(xtreamBox)

        updateFields()

        val scroll = ScrollView(this).apply {
            addView(panel)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("إعداد Dida IPTV")
            .setView(scroll)
            .setPositiveButton("حفظ وتشغيل", null)
            .setNeutralButton("مسح بيانات الاشتراك", null)
            .setNegativeButton("إلغاء", null)
            .create()

        dialog.setOnShowListener {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {

                    val editor = prefs.edit()

                    if (m3uRadio.isChecked) {
                        val link = m3uInput.text.toString().trim()
                        val subscriptionName =
                            m3uNameInput.text.toString().trim()

                        if (subscriptionName.isBlank()) {
                            m3uNameInput.error = "أدخل اسم الاشتراك"
                            return@setOnClickListener
                        }

                        if (link.isBlank()) {
                            m3uInput.error = "أدخل رابط M3U"
                            return@setOnClickListener
                        }

                        if (!link.startsWith("http://") &&
                            !link.startsWith("https://")
                        ) {
                            m3uInput.error =
                                "الرابط يجب أن يبدأ بـ http أو https"
                            return@setOnClickListener
                        }

                        val items = getM3uSubscriptions()
                        val activeId =
                            prefs.getString("active_m3u_id", "") ?: ""

                        val index = items.indexOfFirst {
                            it.id == activeId
                        }

                        val subscription = if (index >= 0) {
                            items[index].copy(
                                name = subscriptionName,
                                url = link
                            ).also {
                                items[index] = it
                            }
                        } else {
                            M3uSubscription(
                                System.currentTimeMillis().toString(),
                                subscriptionName,
                                link
                            ).also {
                                items.add(it)
                            }
                        }

                        saveM3uSubscriptions(items)

                        editor.putString("type", "m3u")
                            .putString("m3u_url", link)
                            .putString("active_m3u_id", subscription.id)
                            .apply()

                    } else {
                        val server =
                            serverInput.text.toString().trim().trimEnd('/')

                        val username =
                            userInput.text.toString().trim()

                        val password =
                            passInput.text.toString().trim()

                        if (server.isBlank() ||
                            username.isBlank() ||
                            password.isBlank()
                        ) {
                            Toast.makeText(
                                this,
                                "أكمل بيانات Xtream Codes",
                                Toast.LENGTH_SHORT
                            ).show()

                            return@setOnClickListener
                        }

                        if (!server.startsWith("http://") &&
                            !server.startsWith("https://")
                        ) {
                            serverInput.error =
                                "أدخل رابط السيرفر كاملاً"

                            return@setOnClickListener
                        }

                        editor.putString("type", "xtream")
                            .putString("server", server)
                            .putString("username", username)
                            .putString("password", password)
                            .apply()
                    }

                    dialog.dismiss()
                    iptvItems.clear()
                    loadSavedIptv()
                }

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener {

                    AlertDialog.Builder(this)
                        .setTitle("مسح بيانات IPTV")
                        .setMessage(
                            "هل تريد مسح بيانات الاشتراك النشط فقط؟"
                        )
                        .setPositiveButton("مسح") { _, _ ->

                            if (savedIptvType() == "m3u") {
                                val activeId =
                                    prefs.getString("active_m3u_id", "") ?: ""

                                // لا نحذف الاشتراك الافتراضي الثابت
                                val updated = getM3uSubscriptions()
                                    .filter {
                                        it.id != activeId ||
                                            it.id == defaultM3uId
                                    }

                                saveM3uSubscriptions(updated)

                                prefs.edit()
                                    .remove("active_m3u_id")
                                    .remove("m3u_url")
                                    .remove("type")
                                    .apply()

                            } else {
                                prefs.edit()
                                    .remove("type")
                                    .remove("server")
                                    .remove("username")
                                    .remove("password")
                                    .apply()
                            }

                            iptvItems.clear()

                            Toast.makeText(
                                this,
                                "تم مسح الاشتراك النشط",
                                Toast.LENGTH_SHORT
                            ).show()

                            dialog.dismiss()
                        }
                        .setNegativeButton("إلغاء", null)
                        .show()
                }
        }

        dialog.show()
    }

    private fun loadSavedIptv() {
        if (iptvLoading) return

        val type = savedIptvType()

        if (type.isBlank()) {
            showM3uSubscriptions()
            return
        }

        iptvLoading = true
        showIptvLoading()

        Thread {
            try {
                if (type == "m3u") {
                    val link = prefs.getString("m3u_url", "") ?: ""
                    val parsed = parseM3u(downloadText(link))

                    runOnUiThread {
                        iptvItems.clear()
                        iptvItems.addAll(parsed)
                        iptvLoading = false

                        if (iptvItems.isEmpty()) {
                            showIptvMessage(
                                "لم يتم العثور على قنوات في ملف M3U. تأكد من الرابط."
                            )
                        } else {
                            showIptvBrowser("live")
                        }
                    }

                } else {
                    loadXtreamData()
                }

            } catch (e: Exception) {
                runOnUiThread {
                    iptvLoading = false

                    showIptvMessage(
                        "تعذر تحميل الاشتراك:\n" +
                            "${e.message ?: "خطأ في الاتصال"}"
                    )
                }
            }
        }.start()
    }

    private fun downloadText(link: String): String {
        val connection =
            URL(link).openConnection() as HttpURLConnection

        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "DIDA-TV/1.0")

        return try {
            if (connection.responseCode !in 200..299) {
                throw Exception("HTTP ${connection.responseCode}")
            }

            connection.inputStream.bufferedReader(Charsets.UTF_8)
                .use { it.readText() }

        } finally {
            connection.disconnect()
        }
    }

    private fun parseM3u(text: String): MutableList<IptvItem> {
        val result = mutableListOf<IptvItem>()

        var name = ""
        var group = "قنوات عامة"
        var logo = ""

        text.lineSequence().forEach { raw ->
            val line = raw.trim()

            if (line.startsWith("#EXTINF", true)) {
                val comma = line.lastIndexOf(',')

                name = if (comma >= 0) {
                    line.substring(comma + 1).trim()
                } else {
                    "قناة"
                }

                group = Regex("""group-title=["']([^"']*)["']""")
                    .find(line)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.ifBlank { "قنوات عامة" }
                    ?: "قنوات عامة"

                logo = Regex("""tvg-logo=["']([^"']*)["']""")
                    .find(line)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?: ""

            } else if (line.isNotBlank() && !line.startsWith("#")) {

                if (line.startsWith("http://") ||
                    line.startsWith("https://")
                ) {
                    result.add(
                        IptvItem(
                            name = name.ifBlank {
                                "قناة ${result.size + 1}"
                            },
                            url = line,
                            group = group,
                            logo = logo
                        )
                    )
                }

                name = ""
                group = "قنوات عامة"
                logo = ""
            }
        }

        return result
    }

    // ==========================================
    // XTREAM CODES
    // ==========================================

    private fun encoded(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun xtreamBase(): String {
        val server = prefs.getString("server", "") ?: ""
        val user = prefs.getString("username", "") ?: ""
        val pass = prefs.getString("password", "") ?: ""

        return "$server/player_api.php?username=${encoded(user)}&password=${encoded(pass)}"
    }

    private fun xtreamJson(action: String = ""): String {
        val suffix = if (action.isBlank()) "" else "&action=$action"
        return downloadText(xtreamBase() + suffix)
    }

    private fun loadXtreamData() {
        try {
            val auth = JSONObject(xtreamJson())
            val userInfo = auth.optJSONObject("user_info")

            if (userInfo == null ||
                userInfo.optString("auth") == "0" ||
                userInfo.optString("status").equals("Disabled", true)
            ) {
                throw Exception(
                    "بيانات Xtream غير صحيحة أو الاشتراك غير نشط"
                )
            }

            val liveCategories =
                JSONArray(xtreamJson("get_live_categories"))

            val liveStreams =
                JSONArray(xtreamJson("get_live_streams"))

            val categories = mutableListOf<IptvCategory>()

            for (i in 0 until liveCategories.length()) {
                val c = liveCategories.optJSONObject(i) ?: continue

                categories.add(
                    IptvCategory(
                        c.optString("category_id"),
                        c.optString("category_name", "قنوات")
                    )
                )
            }

            val items = mutableListOf<IptvItem>()

            val server = prefs.getString("server", "") ?: ""
            val user = prefs.getString("username", "") ?: ""
            val pass = prefs.getString("password", "") ?: ""

            for (i in 0 until liveStreams.length()) {
                val c = liveStreams.optJSONObject(i) ?: continue

                val id = c.optString("stream_id")
                val categoryId = c.optString("category_id")

                val categoryName =
                    categories.find { it.id == categoryId }?.name
                        ?: "قنوات عامة"

                val extension =
                    c.optString("container_extension").ifBlank { "ts" }

                val streamUrl =
                    "$server/live/${encoded(user)}/${encoded(pass)}/$id.$extension"

                items.add(
                    IptvItem(
                        name = c.optString("name", "قناة"),
                        url = streamUrl,
                        group = categoryName,
                        logo = c.optString("stream_icon"),
                        type = "live",
                        id = id
                    )
                )
            }

            runOnUiThread {
                iptvItems.clear()
                iptvItems.addAll(items)

                iptvCategories.clear()
                iptvCategories.addAll(categories)

                iptvLoading = false

                if (iptvItems.isEmpty()) {
                    showIptvMessage(
                        "لم يتم العثور على قنوات مباشرة في الاشتراك."
                    )
                } else {
                    showIptvBrowser("live")
                }
            }

        } catch (e: Exception) {
            runOnUiThread {
                iptvLoading = false

                showIptvMessage(
                    "خطأ في بيانات Xtream:\n" +
                        "${e.message ?: "تعذر تحميل القنوات"}"
                )
            }
        }
    }

    private fun loadXtreamVod() {
        iptvLoading = true
        showIptvLoading()

        Thread {
            try {
                val categories = JSONArray(xtreamJson("get_vod_categories"))
                val streams = JSONArray(xtreamJson("get_vod_streams"))
                val cats = mutableMapOf<String, String>()

                for (i in 0 until categories.length()) {
                    val c = categories.optJSONObject(i) ?: continue
                    cats[c.optString("category_id")] =
                        c.optString("category_name")
                }

                val server = prefs.getString("server", "") ?: ""
                val user = prefs.getString("username", "") ?: ""
                val pass = prefs.getString("password", "") ?: ""
                val result = mutableListOf<IptvItem>()

                for (i in 0 until streams.length()) {
                    val c = streams.optJSONObject(i) ?: continue
                    val id = c.optString("stream_id")
                    val ext = c.optString("container_extension").ifBlank { "mp4" }

                    result.add(
                        IptvItem(
                            c.optString("name", "فيلم"),
                            "$server/movie/${encoded(user)}/${encoded(pass)}/$id.$ext",
                            cats[c.optString("category_id")] ?: "أفلام",
                            c.optString("stream_icon"),
                            "vod",
                            id
                        )
                    )
                }

                runOnUiThread {
                    iptvItems.clear()
                    iptvItems.addAll(result)
                    iptvLoading = false
                    showIptvBrowser("vod")
                }

            } catch (e: Exception) {
                runOnUiThread {
                    iptvLoading = false
                    showIptvMessage("تعذر تحميل الأفلام:\n${e.message}")
                }
            }
        }.start()
    }

    private fun loadXtreamSeries() {
        iptvLoading = true
        showIptvLoading()

        Thread {
            try {
                val categories = JSONArray(xtreamJson("get_series_categories"))
                val streams = JSONArray(xtreamJson("get_series"))
                val cats = mutableMapOf<String, String>()

                for (i in 0 until categories.length()) {
                    val c = categories.optJSONObject(i) ?: continue
                    cats[c.optString("category_id")] =
                        c.optString("category_name")
                }

                val result = mutableListOf<IptvItem>()

                for (i in 0 until streams.length()) {
                    val c = streams.optJSONObject(i) ?: continue

                    result.add(
                        IptvItem(
                            c.optString("name", "مسلسل"),
                            "",
                            cats[c.optString("category_id")] ?: "مسلسلات",
                            c.optString("cover"),
                            "series",
                            c.optString("series_id")
                        )
                    )
                }

                runOnUiThread {
                    iptvItems.clear()
                    iptvItems.addAll(result)
                    iptvLoading = false
                    showIptvBrowser("series")
                }

            } catch (e: Exception) {
                runOnUiThread {
                    iptvLoading = false
                    showIptvMessage("تعذر تحميل المسلسلات:\n${e.message}")
                }
            }
        }.start()
    }

    private fun loadSeriesEpisodes(series: IptvItem) {
        iptvLoading = true
        showIptvLoading()

        Thread {
            try {
                val json = JSONObject(
                    xtreamJson("get_series_info&series_id=${encoded(series.id)}")
                )

                val episodes = json.optJSONObject("episodes") ?: JSONObject()
                val result = mutableListOf<IptvItem>()
                val keys = episodes.keys()

                while (keys.hasNext()) {
                    val seasonKey = keys.next()
                    val season = episodes.optJSONArray(seasonKey) ?: continue

                    for (i in 0 until season.length()) {
                        val ep = season.optJSONObject(i) ?: continue
                        val id = ep.optString("id")
                        val ext = ep.optString("container_extension").ifBlank { "mp4" }

                        val server = prefs.getString("server", "") ?: ""
                        val user = prefs.getString("username", "") ?: ""
                        val pass = prefs.getString("password", "") ?: ""

                        result.add(
                            IptvItem(
                                ep.optString("title", "حلقة ${i + 1}"),
                                "$server/series/${encoded(user)}/${encoded(pass)}/$id.$ext",
                                "الموسم $seasonKey",
                                "",
                                "episode",
                                id
                            )
                        )
                    }
                }

                runOnUiThread {
                    iptvLoading = false

                    if (result.isEmpty()) {
                        showIptvMessage("لا توجد حلقات متاحة.")
                    } else {
                        showIptvItemList(series.name, result)
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    iptvLoading = false
                    showIptvMessage("تعذر تحميل الحلقات:\n${e.message}")
                }
            }
        }.start()
    }    // ==========================================
    // IPTV SCREENS
    // ==========================================

    private fun showIptvLoading() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(5, 10, 22))
        }

        val text = TextView(this).apply {
            text = "جاري تحميل Dida IPTV..."
            textSize = 21f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val progress = ProgressBar(this)
        box.addView(progress)
        box.addView(text)

        showIptvOverlay(box)
    }

    private fun showIptvMessage(message: String) {
        AlertDialog.Builder(this)
            .setTitle("Dida IPTV")
            .setMessage(message)
            .setPositiveButton("حسنًا", null)
            .setNeutralButton("الإعدادات") { _, _ ->
                if (savedIptvType() == "m3u") {
                    showM3uSubscriptions()
                } else {
                    showIptvSettings()
                }
            }
            .show()
    }

    private fun showIptvOverlay(view: View) {
        closePopupWebView()

        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.visibility = View.GONE
        }

        homeScreen.visibility = View.GONE

        iptvOverlay?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }

        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(5, 10, 22))

            addView(
                view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        iptvOverlay = overlay

        rootContainer.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        overlay.bringToFront()
        overlay.requestFocus()
    }

    private fun showIptvBrowser(section: String) {
        iptvCurrentSection = section

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(5, 10, 22))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setBackgroundColor(Color.rgb(12, 25, 43))
        }

        val title = TextView(this).apply {
            text = when (section) {
                "vod" -> "DIDA IPTV  |  الأفلام"
                "series" -> "DIDA IPTV  |  المسلسلات"
                "favorites" -> "DIDA IPTV  |  المفضلة"
                else -> "DIDA IPTV  |  القنوات المباشرة"
            }

            textSize = 19f
            setTextColor(Color.rgb(65, 220, 245))
            typeface = Typeface.DEFAULT_BOLD
        }

        val settings = TextView(this).apply {
            text = "⚙ الإعدادات"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isFocusable = true

            setOnClickListener {
                if (savedIptvType() == "m3u") {
                    showM3uSubscriptions()
                } else {
                    showIptvSettings()
                }
            }
        }

        header.addView(
            title,
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )

        header.addView(settings)
        outer.addView(header)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }

        fun addTab(label: String, target: String) {
            val button = TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                setPadding(dp(18), dp(10), dp(18), dp(10))

                background = roundedBg(
                    if (section == target) Color.rgb(0, 105, 145)
                    else Color.rgb(22, 37, 57),
                    Color.rgb(0, 190, 225)
                )

                setOnClickListener {
                    when (target) {
                        "live" -> {
                            if (savedIptvType() == "xtream") {
                                loadSavedIptv()
                            } else {
                                showIptvBrowser("live")
                            }
                        }

                        "vod" -> {
                            if (savedIptvType() == "xtream") {
                                loadXtreamVod()
                            } else {
                                showIptvMessage(
                                    "قسم الأفلام متاح في اشتراكات Xtream Codes."
                                )
                            }
                        }

                        "series" -> {
                            if (savedIptvType() == "xtream") {
                                loadXtreamSeries()
                            } else {
                                showIptvMessage(
                                    "قسم المسلسلات متاح في اشتراكات Xtream Codes."
                                )
                            }
                        }

                        "favorites" -> showIptvBrowser("favorites")
                    }
                }
            }

            tabs.addView(
                button,
                LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    setMargins(dp(4), 0, dp(4), 0)
                }
            )
        }

        addTab("📡 مباشر", "live")
        addTab("🎬 أفلام", "vod")
        addTab("📺 مسلسلات", "series")
        addTab("⭐ المفضلة", "favorites")

        outer.addView(tabs)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val categoryScroll = ScrollView(this)

        val categoryBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val categories = when (section) {
            "favorites" -> listOf("المفضلة")
            else -> iptvItems.map { it.group }.distinct().ifEmpty {
                listOf("كل القنوات")
            }
        }

        categories.forEach { category ->
            val b = TextView(this).apply {
                text = category
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                setPadding(dp(8), dp(12), dp(8), dp(12))

                background = roundedBg(
                    Color.rgb(17, 34, 54),
                    Color.rgb(35, 90, 120)
                )

                setOnClickListener {
                    showIptvItemsIn(body, section, category)
                }
            }

            categoryBox.addView(
                b,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(48)
                ).apply {
                    bottomMargin = dp(5)
                }
            )
        }

        categoryScroll.addView(categoryBox)

        body.addView(
            categoryScroll,
            LinearLayout.LayoutParams(
                dp(210),
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        )

        val itemArea = FrameLayout(this)

        body.addView(
            itemArea,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.MATCH_PARENT,
                1f
            )
        )

        outer.addView(body)

        val footer = TextView(this).apply {
            text = "BACK للعودة إلى الشاشة الرئيسية"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
        }

        outer.addView(footer)

        showIptvOverlay(outer)

        showIptvItemsIn(
            body,
            section,
            categories.firstOrNull() ?: ""
        )
    }

    private fun showIptvItemsIn(
        body: ViewGroup,
        section: String,
        category: String
    ) {
        val area = (body.getChildAt(1) as? FrameLayout) ?: return

        area.removeAllViews()

        val list = when (section) {
            "favorites" -> iptvItems.filter {
                iptvFavorites.contains(it.url.ifBlank { it.id })
            }

            else -> iptvItems.filter {
                category == "كل القنوات" || it.group == category
            }
        }

        val scroll = ScrollView(this)

        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        list.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(5), dp(10), dp(5))

                background = roundedBg(
                    Color.rgb(13, 28, 46),
                    Color.rgb(35, 75, 105)
                )

                isFocusable = true
                isClickable = true

                setOnClickListener {
                    when (item.type) {
                        "series" -> loadSeriesEpisodes(item)
                        else -> playIptvItem(item)
                    }
                }
            }

            val name = TextView(this).apply {
                text = item.name
                textSize = 15f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER_VERTICAL
            }

            val favKey = item.url.ifBlank { item.id }

            val fav = TextView(this).apply {
                text = if (iptvFavorites.contains(favKey)) "★" else "☆"
                textSize = 24f
                setTextColor(Color.YELLOW)
                gravity = Gravity.CENTER
                isFocusable = true

                setOnClickListener {
                    if (!iptvFavorites.add(favKey)) {
                        iptvFavorites.remove(favKey)
                    }

                    prefs.edit()
                        .putStringSet("favorites", iptvFavorites)
                        .apply()

                    text = if (iptvFavorites.contains(favKey)) "★" else "☆"
                }
            }

            row.addView(
                name,
                LinearLayout.LayoutParams(0, dp(52), 1f)
            )

            row.addView(
                fav,
                LinearLayout.LayoutParams(dp(48), dp(52))
            )

            rows.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(62)
                ).apply {
                    bottomMargin = dp(7)
                }
            )
        }

        if (list.isEmpty()) {
            val empty = TextView(this).apply {
                text = "لا توجد عناصر في هذا القسم"
                textSize = 18f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }

            rows.addView(
                empty,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(160)
                )
            )
        }

        scroll.addView(rows)

        area.addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun showIptvItemList(
        title: String,
        items: List<IptvItem>
    ) {
        val labels = items.map { it.name }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels) { _, which ->
                playIptvItem(items[which])
            }
            .setNegativeButton("رجوع", null)
            .show()
    }

    private fun roundedBg(fill: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    // ==========================================
    // IPTV PLAYER
    // ==========================================

    private fun playIptvItem(item: IptvItem) {
        if (item.url.isBlank()) return

        iptvCurrentItem = item

        val player = iptvPlayer ?: ExoPlayer.Builder(this).build().also {
            iptvPlayer = it
        }

        val screen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val playerView = PlayerView(this).apply {
            useController = true
            controllerAutoShow = true
            this.player = player
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }

        iptvPlayerView = playerView

        val titleBar = TextView(this).apply {
            text = "▶  ${item.name}     |     BACK للرجوع"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(15, 25, 40))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        screen.addView(
            playerView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        screen.addView(
            titleBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(48),
                Gravity.TOP
            )
        )

        showIptvOverlay(screen)

        try {
            player.setMediaItem(MediaItem.fromUri(Uri.parse(item.url)))
            player.prepare()
            player.playWhenReady = true

            player.addListener(object : Player.Listener {
                override fun onPlayerError(
                    error: androidx.media3.common.PlaybackException
                ) {
                    runOnUiThread {
                        Toast.makeText(
                            this@MainActivity,
                            "تعذر تشغيل البث: ${error.errorCodeName}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            })

            playerView.requestFocus()

        } catch (e: Exception) {
            Toast.makeText(
                this,
                "خطأ في تشغيل القناة: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun closeIptvPlayer() {
        iptvPlayer?.pause()
        iptvPlayer?.stop()
        iptvPlayerView?.player = null
        iptvPlayerView = null
        iptvCurrentItem = null
    }

    private fun closeIptvOverlay() {
        closeIptvPlayer()

        iptvOverlay?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }

        iptvOverlay = null
        homeScreen.visibility = View.VISIBLE
    }

    // ==========================================
    // ACTIVITY + HOME SCREEN
    // ==========================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        iptvFavorites = prefs.getStringSet("favorites", emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        getM3uSubscriptions()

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
        header.addView(subtitle)

        content.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(76)
            )
        )

        val moviesButton =
            createMenuCard("🎬", "Dida Movies", "MOVIES & CINEMA")

        val showsButton =
            createMenuCard("📺", "Dida Shows", "SERIES & SHOWS")

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        topRow.addView(
            moviesButton,
            LinearLayout.LayoutParams(0, dp(112), 1f).apply {
                marginEnd = dp(9)
            }
        )

        topRow.addView(
            showsButton,
            LinearLayout.LayoutParams(0, dp(112), 1f).apply {
                marginStart = dp(9)
            }
        )

        content.addView(
            topRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(112)
            ).apply {
                topMargin = dp(10)
            }
        )

        // DIDA CARTOON
        val cartoonButton = createMenuCard(
            "🎨",
            "Dida Cartoon",
            "CARTOONS & ANIME"
        )

        content.addView(
            cartoonButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(68)
            ).apply {
                topMargin = dp(10)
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
                dp(68)
            ).apply {
                topMargin = dp(10)
            }
        )

        val iptvButton = createMenuCard(
            "📺",
            "Dida IPTV",
            "M3U PLAYLIST & XTREAM CODES"
        )

        content.addView(
            iptvButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(68)
            ).apply {
                topMargin = dp(9)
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
                dp(68)
            ).apply {
                topMargin = dp(9)
            }
        )

        // DIDA MY SEED - كارت مستقل في الشاشة الرئيسية
        val mySeedButton = createMenuCard(
            "🌐",
            "Dida My Seed",
            "MOVIES & SERIES"
        )

        content.addView(
            mySeedButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(68)
            ).apply {
                topMargin = dp(9)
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

        cartoonButton.setOnClickListener {
            openSection(cartoonUrl)
        }

        liveButton.setOnClickListener {
            showLiveChoices()
        }

        iptvButton.setOnClickListener {
            showIptvHome()
        }

        alwanButton.setOnClickListener {
            openSection(alwanSportsUrl)
        }

        // فتح My Seed من الكارت المستقل
        mySeedButton.setOnClickListener {
            openSection(mySeedUrl)
        }

        moviesButton.nextFocusRightId = showsButton.id
        showsButton.nextFocusLeftId = moviesButton.id

        moviesButton.nextFocusDownId = cartoonButton.id
        showsButton.nextFocusDownId = cartoonButton.id

        cartoonButton.nextFocusUpId = moviesButton.id
        cartoonButton.nextFocusDownId = liveButton.id

        liveButton.nextFocusUpId = cartoonButton.id
        liveButton.nextFocusDownId = iptvButton.id

        iptvButton.nextFocusUpId = liveButton.id
        iptvButton.nextFocusDownId = alwanButton.id

        alwanButton.nextFocusUpId = iptvButton.id
        alwanButton.nextFocusDownId = mySeedButton.id

        mySeedButton.nextFocusUpId = alwanButton.id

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
    }

    // ==========================================
    // HOME CARD DESIGN
    // ==========================================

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
        labels.addView(subtitle)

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

        card.setOnFocusChangeListener { view, focused ->
            view.background = createMenuCardBackground(focused)
            view.scaleX = if (focused) 1.035f else 1f
            view.scaleY = if (focused) 1.035f else 1f
        }

        return card
    }

    private fun createMenuCardBackground(
        focused: Boolean
    ): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()

            setColor(
                if (focused) Color.rgb(19, 48, 70)
                else Color.rgb(12, 25, 43)
            )

            setStroke(
                if (focused) dp(3) else dp(1),
                if (focused) Color.rgb(80, 235, 255)
                else Color.rgb(35, 125, 155)
            )
        }

    // ==========================================
    // VPN
    // ==========================================

    private fun updateVpnButton() {
        if (!::vpnButton.isInitialized) return

        vpnButton.text = when {
            vpnBusy -> "..."
            vpnConnected -> "ON"
            else -> "VPN"
        }

        vpnButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL

            setColor(
                if (vpnConnected) Color.rgb(0, 125, 90)
                else Color.rgb(25, 35, 65)
            )

            setStroke(
                dp(2),
                if (vpnConnected) Color.rgb(0, 255, 170)
                else Color.rgb(0, 212, 160)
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
        val intent = VpnService.prepare(this)

        if (intent != null) {
            startActivityForResult(intent, vpnPermissionRequest)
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
                val config = vpnConfigFile.inputStream().use {
                    Config.parse(it)
                }

                val backend = wireGuardBackend ?: GoBackend(applicationContext).also {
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
                val backend = wireGuardBackend ?: GoBackend(applicationContext).also {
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
                        "تعذر فصل VPN: ${e.message}",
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

            val uri = data?.data ?: return

            try {
                val bytes = contentResolver.openInputStream(uri)?.use {
                    it.readBytes()
                } ?: throw IllegalStateException("تعذر قراءة الملف")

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
                    "ملف WireGuard غير صالح: ${e.message}",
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

    // ==========================================
    // BACK + DESTROY
    // ==========================================

    @Suppress("DEPRECATION")
    override fun onBackPressed() {

        if (fullscreenView != null) {
            exitFullscreen()
            return
        }

        if (iptvOverlay != null) {
            if (iptvPlayer != null && iptvCurrentItem != null) {
                closeIptvPlayer()
                showIptvBrowser(iptvCurrentSection)
            } else {
                closeIptvOverlay()
            }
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

        if (::webView.isInitialized &&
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
        if (fullscreenView != null) {
            exitFullscreen()
        }

        closePopupWebView()
        closeIptvPlayer()

        iptvPlayer?.release()
        iptvPlayer = null

        iptvOverlay?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }

        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }

        super.onDestroy()
    }
}
