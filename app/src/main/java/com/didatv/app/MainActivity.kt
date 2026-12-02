
package com.didatv.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import java.io.ByteArrayInputStream

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var homeScreen: FrameLayout

    private val moviesUrl = "https://a.qfilm.tv/"
    private val showsUrl = "https://laroza1.homes/home.24"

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

        // مناطق الضغط الشفافة فوق الزرين الموجودين في الصورة
        val moviesButton = createTouchArea("Dida Movies")
        val showsButton = createTouchArea("Dida Shows")

        homeScreen.addView(moviesButton)
        homeScreen.addView(showsButton)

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

        // ضبط مناطق الضغط حسب أبعاد الصورة الفعلية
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
            }
        }

        moviesButton.setOnClickListener {
            openSection(moviesUrl)
        }

        showsButton.setOnClickListener {
            openSection(showsUrl)
        }

        // ترتيب التنقل بالريموت بين الزرين
        moviesButton.nextFocusRightId = showsButton.id
        showsButton.nextFocusLeftId = moviesButton.id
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
