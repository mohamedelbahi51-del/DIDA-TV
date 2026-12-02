
package com.didatv.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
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

    private val moviesUrl = "https://a.qfilm.tv/"
    private val showsUrl = "https://laroza1.homes/home.24"
    private val liveUrl = "https://kurdsport.online/"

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

    private fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false

        val host = Uri.parse(url).host?.lowercase() ?: return false

        return host == "luugy.com" ||
                host.endsWith(".luugy.com")
    }

    private fun isKurdSportUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false

        val host = Uri.parse(url).host?.lowercase() ?: return false

        return host == "kurdsport.online" ||
                host.endsWith(".kurdsport.online")
    }

    private fun showBlockedMessage() {
        Toast.makeText(
            this,
            "تم حظر الرابط الإعلاني",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun openSection(url: String) {
        homeScreen.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.loadUrl(url)
    }

    private fun showHome() {
        webView.stopLoading()
        webView.visibility = View.GONE
        homeScreen.visibility = View.VISIBLE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(12, 15, 35)
        window.navigationBarColor = Color.rgb(12, 15, 35)

        val root = FrameLayout(this).apply {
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
        val liveButton = createTouchArea("Dida Live")

        homeScreen.addView(moviesButton)
        homeScreen.addView(showsButton)
        homeScreen.addView(liveButton)

        // زر VPN دائري صغير على اليسار وفي منتصف الشاشة
        vpnButton = TextView(this).apply {
            text = "VPN"
            textSize = 12f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isFocusable = true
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

        webView = WebView(this).apply {
            visibility = View.GONE

            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.javaScriptCanOpenWindowsAutomatically = true

            webChromeClient = WebChromeClient()

            webViewClient = object : WebViewClient() {

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)

                    // لا نغيّر أسماء أو نصوص موقع Kurd Sport
                    if (isKurdSportUrl(url)) {
                        return
                    }

                    val isMoviesPage =
                        url?.contains("qfilm", ignoreCase = true) == true

                    val replacement = if (isMoviesPage) {
                        "Dida Movies"
                    } else {
                        "Dida Shows"
                    }

                    val pattern = if (isMoviesPage) {
                        "Q\\s*فيلم|Q\\s*Film"
                    } else {
                        "موقع\\s*لاروزا|لاروزا|Laroza"
                    }

                    val safePattern = pattern.replace("\\", "\\\\")

                    val script = """
                        (function() {
                            const pattern = new RegExp('$safePattern', 'gi');
                            const replacement = '$replacement';

                            function replaceBranding() {
                                if (!document.body) return;

                                const walker = document.createTreeWalker(
                                    document.body,
                                    NodeFilter.SHOW_TEXT
                                );

                                let node;

                                while ((node = walker.nextNode())) {
                                    if (node.nodeValue) {
                                        pattern.lastIndex = 0;
                                        node.nodeValue =
                                            node.nodeValue.replace(pattern, replacement);
                                    }
                                }

                                pattern.lastIndex = 0;
                                document.title =
                                    document.title.replace(pattern, replacement);
                            }

                            replaceBranding();

                            if (!window.didaBrandingObserver) {
                                window.didaBrandingObserver =
                                    new MutationObserver(replaceBranding);

                                window.didaBrandingObserver.observe(
                                    document.documentElement,
                                    {
                                        childList: true,
                                        subtree: true,
                                        characterData: true
                                    }
                                );
                            }
                        })();
                    """.trimIndent()

                    view?.evaluateJavascript(script, null)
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

        root.addView(
            homeScreen,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)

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

                // زر Dida Live في المنتصف أسفل الزرين
                liveButton.layoutParams =
                    FrameLayout.LayoutParams(
                        buttonWidth,
                        buttonHeight
                    ).apply {
                        leftMargin = (imageWidth * 0.272f).toInt()
                        topMargin = (imageHeight * 0.292f).toInt()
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
            openSection(liveUrl)
        }

        moviesButton.nextFocusRightId = showsButton.id
        showsButton.nextFocusLeftId = moviesButton.id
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
        } else if (vpnConfigFile.exists() &&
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
        if (::webView.isInitialized) {
            webView.destroy()
        }

        super.onDestroy()
    }
}
