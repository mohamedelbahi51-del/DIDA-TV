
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
import java.util.Locale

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

    // IPTV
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
    // MOVIES REDESIGN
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

    private val moviesRedesignScript = """
    (function () {
      if (window.__didaCinemaInstalled) return;

      var categories = [
        "أفلام 2026","أفلام عربي","أفلام أجنبية","أفلام هندية",
        "أفلام آسيوية","أفلام تركية","أفلام أنيميشن","أفلام مدبلجة",
        "رومانسي","دراما","أكشن","كوميدي","رعب","تشويق وإثارة",
        "مغامرات","جريمة","غموض","خيال علمي","فانتازيا","حروب",
        "وثائقي","عائلي","تاريخي"
      ];

      function clean(v) {
        return (v || "").replace(/\s+/g," ").trim();
      }

      function imageOf(img) {
        return img.currentSrc || img.getAttribute("data-src") ||
          img.getAttribute("data-lazy-src") ||
          img.getAttribute("data-original") || img.src || "";
      }

      var movies = [];
      var seen = {};

      document.querySelectorAll("a[href]").forEach(function(a) {
        var img = a.querySelector("img");
        if (!img) return;
        var href = a.href;
        var poster = imageOf(img);
        var title = clean(a.getAttribute("title") ||
          a.getAttribute("aria-label") || img.alt || a.innerText);
        if (!href || !poster || !title || seen[href]) return;
        seen[href] = true;
        movies.push({title:title,href:href,poster:poster});
      });

      if (!movies.length) return;
      window.__didaCinemaInstalled = true;

      var categoryLinks = [];
      var used = {};
      document.querySelectorAll("a[href]").forEach(function(a) {
        if (a.querySelector("img")) return;
        var name = clean(a.innerText);
        var match = categories.find(function(c) {
          return name === c || name.indexOf(c) !== -1;
        });
        if (match && !used[match]) {
          used[match] = true;
          categoryLinks.push({name:match,href:a.href});
        }
      });

      var sections = [];
      var parents = [];
      document.querySelectorAll("h1,h2,h3,h4,.section-title,.category-title")
        .forEach(function(h) {
          var title = clean(h.innerText);
          if (!title || title.length > 65) return;
          var p = h.parentElement, found = null;
          for (var i=0;i<6 && p;i++,p=p.parentElement) {
            var n = p.querySelectorAll("a[href] img").length;
            if (n >= 2 && n <= 100) { found=p; break; }
          }
          if (!found || parents.indexOf(found) !== -1) return;
          parents.push(found);
          var list=[], local={};
          found.querySelectorAll("a[href]").forEach(function(a) {
            var m=movies.find(function(x){return x.href===a.href;});
            if(m && !local[m.href]) {local[m.href]=true;list.push(m);}
          });
          if(list.length) sections.push({title:title,movies:list});
        });

      if(!sections.length) sections.push({
        title:"الأفلام المتاحة",movies:movies
      });

      Array.from(document.body.children).forEach(function(el) {
        el.style.display="none";
      });

      var css = `
        *{box-sizing:border-box}
        html,body{margin:0!important;padding:0!important;width:100%!important;
        height:100%!important;overflow:hidden!important;background:#050811!important;
        color:#fff!important;font-family:Arial,sans-serif!important}
        #didaCinema{position:fixed;inset:0;z-index:999999;display:flex;
        background:#050811;color:white;direction:ltr;overflow:hidden}
        #didaSidebar{width:225px;min-width:225px;height:100%;overflow-y:auto;
        background:linear-gradient(180deg,#101d32,#080e19);
        border-right:1px solid #20334e;padding:20px 12px;direction:rtl}
        .didaLogo{color:#45dfff;font-size:26px;font-weight:900;text-align:center;
        letter-spacing:2px;padding:12px 0 4px}
        .didaSubLogo{color:#829ab5;font-size:9px;text-align:center;
        letter-spacing:2px;margin-bottom:22px}
        .didaNavTitle{color:#66829f;font-size:12px;font-weight:bold;padding:12px 10px}
        .didaNav{display:flex;align-items:center;gap:12px;width:100%;min-height:43px;
        padding:10px 12px;margin:3px 0;border-radius:8px;color:#c4d2e3;
        font-size:14px;font-weight:bold;text-decoration:none;background:transparent;
        border:1px solid transparent;cursor:pointer}
        .didaNav:focus,.didaNav.active{outline:none;color:white;
        background:linear-gradient(90deg,#07527a,#123d5a);border-color:#00cfff}
        #didaMain{flex:1;min-width:0;height:100%;overflow-y:auto;overflow-x:hidden;
        direction:rtl;padding:0 25px 40px;scroll-behavior:smooth}
        .didaTop{height:65px;display:flex;align-items:center;justify-content:space-between;
        border-bottom:1px solid #19283d;color:#b8c9dc;font-size:13px;
        position:sticky;top:0;background:#050811;z-index:10}
        .didaSearch{width:220px;padding:10px 14px;border-radius:20px;
        border:1px solid #28405c;background:#111e31;color:white;outline:none}
        .didaHero{position:relative;height:310px;margin:18px 0 27px;border-radius:17px;
        overflow:hidden;background:#14243b;background-size:cover;background-position:center 30%;
        display:flex;align-items:flex-end;direction:rtl;border:1px solid #253d5b}
        .didaHero:before{content:"";position:absolute;inset:0;
        background:linear-gradient(0deg,#050811 0%,#050811e8 17%,transparent 85%)}
        .didaHeroInfo{position:relative;z-index:2;padding:25px 30px;max-width:650px}
        .didaHeroLabel{display:inline-block;background:#00a9d5;color:white;
        padding:6px 12px;border-radius:4px;font-size:11px;font-weight:bold;margin-bottom:10px}
        .didaHero h1{font-size:30px;margin:0 0 10px;font-weight:900}
        .didaHero p{color:#c0ccdc;font-size:13px;margin:0 0 17px}
        .didaHero button{border:0;border-radius:6px;padding:12px 25px;
        font-weight:bold;font-size:14px;cursor:pointer;margin-left:8px}
        .didaPlay{background:#00bce8;color:#001321}
        .didaDetails{background:#263951;color:white}
        .didaSection{margin:25px 0 32px}
        .didaSectionHead{display:flex;justify-content:space-between;align-items:center;
        margin-bottom:14px}
        .didaSectionHead h2{margin:0;font-size:20px;color:white;
        border-right:4px solid #00cfff;padding-right:12px}
        .didaSectionHead span{color:#829ab5;font-size:11px}
        .didaMovieRow{display:flex;gap:14px;overflow-x:auto;padding:9px 5px 17px}
        .didaMovieCard{flex:0 0 145px;width:145px;min-width:145px;display:block;
        border-radius:10px;padding:5px;border:1px solid #1c3049;background:#101b2c;
        color:white;text-decoration:none;cursor:pointer}
        .didaMovieCard img{width:100%;height:205px;object-fit:cover;display:block;
        border-radius:7px;background:#1c2b40}
        .didaMovieCard .movieName{font-size:12px;font-weight:bold;line-height:1.5;
        padding:9px 4px 5px;height:47px;overflow:hidden;text-align:center;direction:rtl}
        .didaMovieCard:focus{outline:none;border:3px solid #00d9ff;
        transform:scale(1.07);box-shadow:0 0 20px #00bfff88;z-index:5}
        #didaDetailsModal{position:fixed;inset:0;z-index:1000001;display:none;
        align-items:center;justify-content:center;background:#000d;padding:25px}
        .didaModalBox{width:min(760px,95%);min-height:300px;display:flex;gap:25px;
        padding:22px;border:1px solid #34516f;border-radius:16px;background:#101d30;
        direction:rtl;align-items:center}
        .didaModalBox img{width:190px;height:270px;object-fit:cover;border-radius:10px}
        .didaModalInfo{flex:1;min-width:0}
        .didaModalInfo p{color:#a9bed5;line-height:1.8;font-size:14px}
        .didaWatch{padding:12px 25px;background:#00bce8;color:#001321;
        border:0;border-radius:7px;font-weight:bold;cursor:pointer}
        button:focus,input:focus{outline:3px solid #00d9ff;outline-offset:3px}
        @media(max-width:850px){#didaSidebar{width:170px;min-width:170px}
        #didaMain{padding:0 12px 25px}.didaMovieCard{flex-basis:120px;min-width:120px}
        .didaMovieCard img{height:175px}.didaHero{height:240px}}
      `;

      var style=document.createElement("style");style.textContent=css;
      document.head.appendChild(style);

      var app=document.createElement("div");app.id="didaCinema";
      var sidebar=document.createElement("aside");sidebar.id="didaSidebar";
      var main=document.createElement("main");main.id="didaMain";
      app.appendChild(sidebar);app.appendChild(main);document.body.appendChild(app);

      function nav(label,icon,href,active) {
        var a=document.createElement("a");a.className="didaNav"+(active?" active":"");
        a.href=href||"#";
        var i=document.createElement("span");i.textContent=icon;
        var t=document.createElement("span");t.textContent=label;
        a.appendChild(i);a.appendChild(t);return a;
      }

      sidebar.innerHTML='<div class="didaLogo">DIDA CINEMA</div>'+
        '<div class="didaSubLogo">YOUR MOVIE WORLD</div>'+
        '<div class="didaNavTitle">القائمة الرئيسية</div>';
      sidebar.appendChild(nav("الرئيسية","⌂","#",true));

      var icons=["🎬","🇪🇬","🌍","🇮🇳","🌏","🇹🇷","🎨","🎞","❤️","🎭",
        "⚡","😂","👻","🔥","🧭","🔎","🚀","✨","⚔","📽","👨‍👩‍👧","🏛"];
      categoryLinks.forEach(function(c) {
        sidebar.appendChild(nav(c.name,icons[categories.indexOf(c.name)]||"🎬",c.href,false));
      });

      var library=document.createElement("div");library.className="didaNavTitle";
      library.textContent="مكتبة الأفلام";sidebar.appendChild(library);
      var allLink=nav("جميع الأفلام","🎥","#all-movies",false);
      sidebar.appendChild(allLink);

      var top=document.createElement("div");top.className="didaTop";
      var topTitle=document.createElement("strong");topTitle.textContent="اكتشف عالم السينما";
      var search=document.createElement("input");search.className="didaSearch";
      search.placeholder="ابحث عن فيلم...";
      top.appendChild(topTitle);top.appendChild(search);main.appendChild(top);

      var heroMovie=movies[0],hero=document.createElement("section");
      hero.className="didaHero";hero.style.backgroundImage='url("'+heroMovie.poster+'")';
      var info=document.createElement("div");info.className="didaHeroInfo";
      info.innerHTML='<span class="didaHeroLabel">اختيار DIDA CINEMA</span>';
      var h=document.createElement("h1");h.textContent=heroMovie.title;
      var p=document.createElement("p");p.textContent=
        "اكتشف أحدث الأفلام واستمتع بتجربة مشاهدة سينمائية.";
      var play=document.createElement("button");play.className="didaPlay";
      play.textContent="▶ مشاهدة الفيلم";
      var details=document.createElement("button");details.className="didaDetails";
      details.textContent="معلومات الفيلم";
      info.append(h,p,play,details);hero.appendChild(info);main.appendChild(hero);

      var modal=document.createElement("div");modal.id="didaDetailsModal";
      var box=document.createElement("div");box.className="didaModalBox";
      var mimg=document.createElement("img"),mi=document.createElement("div");
      mi.className="didaModalInfo";
      var mh=document.createElement("h2"),mp=document.createElement("p");
      var watch=document.createElement("button");watch.className="didaWatch";
      watch.textContent="▶ تشغيل الفيلم";mi.append(mh,mp,watch);box.append(mimg,mi);
      modal.appendChild(box);app.appendChild(modal);
      var selected=heroMovie;

      function showDetails(movie) {
        selected=movie;mimg.src=movie.poster;mh.textContent=movie.title;
        mp.textContent="اضغط على تشغيل الفيلم للانتقال إلى صفحة المشاهدة الأصلية.";
        modal.style.display="flex";watch.focus();
      }

      play.onclick=function(){window.location.href=heroMovie.href;};
      details.onclick=function(){showDetails(heroMovie);};
      watch.onclick=function(){window.location.href=selected.href;};
      modal.onclick=function(e){if(e.target===modal)modal.style.display="none";};

      function createSection(title,items,id) {
        if(!items||!items.length)return null;
        var section=document.createElement("section");section.className="didaSection";
        section.id=id||"";
        var head=document.createElement("div");head.className="didaSectionHead";
        var heading=document.createElement("h2");heading.textContent=title;
        var count=document.createElement("span");count.textContent=items.length+" فيلم";
        head.append(heading,count);
        var row=document.createElement("div");row.className="didaMovieRow";
        items.forEach(function(movie) {
          var card=document.createElement("a");card.className="didaMovieCard";
          card.href=movie.href;
          var img=document.createElement("img");img.src=movie.poster;
          img.alt=movie.title;img.loading="lazy";
          var name=document.createElement("div");name.className="movieName";
          name.textContent=movie.title;card.append(img,name);
          card.onclick=function(e){e.preventDefault();showDetails(movie);};
          row.appendChild(card);
        });
        section.append(head,row);return section;
      }

      sections.forEach(function(s,i) {
        var el=createSection(s.title,s.movies,"dida-section-"+i);
        if(el)main.appendChild(el);
      });
      var all=createSection("جميع الأفلام",movies,"all-movies");
      if(all)main.appendChild(all);

      search.oninput=function() {
        var q=clean(search.value).toLowerCase();
        document.querySelectorAll(".didaMovieCard").forEach(function(card) {
          card.style.display=!q||clean(card.innerText).toLowerCase().indexOf(q)!==-1?"":"none";
        });
        document.querySelectorAll(".didaSection").forEach(function(s) {
          var n=s.querySelectorAll('.didaMovieCard:not([style*="display: none"])').length;
          s.style.display=n?"":"none";
        });
      };

      allLink.onclick=function(e) {
        e.preventDefault();
        document.getElementById("all-movies").scrollIntoView({behavior:"smooth"});
      };

      document.addEventListener("keydown",function(e) {
        var c=e.keyCode||e.which;
        if(c===27||c===8||c===4) {
          if(modal.style.display==="flex"){e.preventDefault();modal.style.display="none";}
        }
      },true);

      setTimeout(function(){var f=main.querySelector(".didaMovieCard");if(f)f.focus();},500);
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
        Toast.makeText(this, "تم حظر الرابط الإعلاني", Toast.LENGTH_SHORT).show()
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
                if (view === webView && url != null &&
                    Uri.parse(url).host?.endsWith("a.qfilm.tv") == true) {
                    view.evaluateJavascript(moviesRedesignScript, null)
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?, request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString()
                if (isBlockedUrl(url)) {
                    showBlockedMessage()
                    return true
                }
                return false
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (isBlockedUrl(url)) {
                    showBlockedMessage()
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?, request: WebResourceRequest?
            ): WebResourceResponse? {
                if (isBlockedUrl(request?.url?.toString())) {
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 403, "Blocked",
                        emptyMap(), ByteArrayInputStream(ByteArray(0))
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
            addView(view, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            ))
        }
        fullscreenView = view
        fullscreenOwner = owner
        fullscreenCallback = callback
        fullscreenContainer = container
        (window.decorView as ViewGroup).addView(
            container, ViewGroup.LayoutParams(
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
        container?.let { (it.parent as? ViewGroup)?.removeView(it) }
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility = previousSystemUiVisibility
        isFullscreen = false
        callback?.onCustomViewHidden()
        if (owner != null && owner.parent != null) owner.requestFocus()
        else if (::webView.isInitialized && webView.parent != null) webView.requestFocus()
    }

    private fun createWebChromeClient(): WebChromeClient {
        return object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                showFullscreen(null, view, callback)
            }

            @Suppress("DEPRECATION")
            override fun onShowCustomView(
                view: View, requestedOrientation: Int,
                callback: CustomViewCallback
            ) {
                showFullscreen(null, view, callback)
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }

            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean,
                isUserGesture: Boolean, resultMsg: android.os.Message?
            ): Boolean {
                if (view == null || resultMsg == null) return false
                if (popupWebView != null) closePopupWebView()
                val popup = createPopupWebView()
                val transport = resultMsg.obj as? WebView.WebViewTransport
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
                if (window === popupWebView) closePopupWebView()
                if (::webView.isInitialized && webView.parent != null) webView.requestFocus()
            }
        }
    }

    private fun createPopupWebView(): WebView {
        val popup = WebView(this)
        configureWebView(popup)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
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
            rootContainer.addView(popup, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        popup.bringToFront()
        popup.isFocusable = true
        popup.isFocusableInTouchMode = true
        popup.requestFocus()
    }

    private fun closePopupWebView() {
        val popup = popupWebView ?: return
        if (fullscreenOwner === popup && fullscreenView != null) exitFullscreen()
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
        if (iptvItems.isNotEmpty()) {
            showIptvBrowser("live")
        } else if (savedIptvType().isNotBlank()) {
            loadSavedIptv()
        } else {
            showIptvSettings()
        }
    }

    private fun savedIptvType(): String = prefs.getString("type", "") ?: ""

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
        if (oldType == "xtream") xtreamRadio.isChecked = true
        else m3uRadio.isChecked = true
        panel.addView(typeGroup)

        fun makeInput(hint: String, value: String = "", password: Boolean = false): EditText {
            return EditText(this).apply {
                this.hint = hint
                setSingleLine(true)
                textSize = 14f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.LTGRAY)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setBackgroundColor(Color.rgb(35, 48, 65))
                setText(value)
                if (password) inputType =
                    android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }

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
            addView(m3uInput)
        }
        val xtreamBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(serverInput)
            addView(userInput)
            addView(passInput)
        }

        fun updateFields() {
            m3uBox.visibility = if (m3uRadio.isChecked) View.VISIBLE else View.GONE
            xtreamBox.visibility = if (xtreamRadio.isChecked) View.VISIBLE else View.GONE
        }

        typeGroup.setOnCheckedChangeListener { _, _ -> updateFields() }
        panel.addView(m3uBox)
        panel.addView(xtreamBox)
        updateFields()

        val scroll = ScrollView(this).apply { addView(panel) }

        val dialog = AlertDialog.Builder(this)
            .setTitle("إعداد Dida IPTV")
            .setView(scroll)
            .setPositiveButton("حفظ وتشغيل", null)
            .setNeutralButton("مسح بيانات الاشتراك", null)
            .setNegativeButton("إلغاء", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val editor = prefs.edit()
                if (m3uRadio.isChecked) {
                    val link = m3uInput.text.toString().trim()
                    if (link.isBlank()) {
                        m3uInput.error = "أدخل رابط M3U"
                        return@setOnClickListener
                    }
                    if (!link.startsWith("http://") && !link.startsWith("https://")) {
                        m3uInput.error = "الرابط يجب أن يبدأ بـ http أو https"
                        return@setOnClickListener
                    }
                    editor.putString("type", "m3u")
                    editor.putString("m3u_url", link)
                } else {
                    val server = serverInput.text.toString().trim().trimEnd('/')
                    val username = userInput.text.toString().trim()
                    val password = passInput.text.toString().trim()
                    if (server.isBlank() || username.isBlank() || password.isBlank()) {
                        Toast.makeText(this, "أكمل بيانات Xtream Codes", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    if (!server.startsWith("http://") && !server.startsWith("https://")) {
                        serverInput.error = "أدخل رابط السيرفر كاملاً"
                        return@setOnClickListener
                    }
                    editor.putString("type", "xtream")
                    editor.putString("server", server)
                    editor.putString("username", username)
                    editor.putString("password", password)
                }
                editor.apply()
                dialog.dismiss()
                iptvItems.clear()
                loadSavedIptv()
            }

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("مسح بيانات IPTV")
                    .setMessage("هل تريد مسح بيانات الاشتراك المحفوظة؟")
                    .setPositiveButton("مسح") { _, _ ->
                        prefs.edit().remove("type").remove("m3u_url")
                            .remove("server").remove("username").remove("password")
                            .apply()
                        iptvItems.clear()
                        Toast.makeText(this, "تم مسح بيانات الاشتراك", Toast.LENGTH_SHORT).show()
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
            showIptvSettings()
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
                            showIptvMessage("لم يتم العثور على قنوات في ملف M3U. تأكد من الرابط.")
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
                    showIptvMessage("تعذر تحميل الاشتراك:\n${e.message ?: "خطأ في الاتصال"}")
                }
            }
        }.start()
    }

    private fun downloadText(link: String): String {
        val connection = URL(link).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "DIDA-TV/1.0")
        return try {
            if (connection.responseCode !in 200..299) {
                throw Exception("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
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
                name = if (comma >= 0) line.substring(comma + 1).trim() else "قناة"
                group = Regex("""group-title=["']([^"']*)["']""")
                    .find(line)?.groupValues?.getOrNull(1)?.ifBlank { "قنوات عامة" }
                    ?: "قنوات عامة"
                logo = Regex("""tvg-logo=["']([^"']*)["']""")
                    .find(line)?.groupValues?.getOrNull(1) ?: ""
            } else if (line.isNotBlank() && !line.startsWith("#")) {
                if (line.startsWith("http://") || line.startsWith("https://")) {
                    result.add(IptvItem(
                        name = name.ifBlank { "قناة ${result.size + 1}" },
                        url = line,
                        group = group,
                        logo = logo
                    ))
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
                throw Exception("بيانات Xtream غير صحيحة أو الاشتراك غير نشط")
            }

            val liveCategories = JSONArray(xtreamJson("get_live_categories"))
            val liveStreams = JSONArray(xtreamJson("get_live_streams"))

            val categories = mutableListOf<IptvCategory>()
            for (i in 0 until liveCategories.length()) {
                val c = liveCategories.optJSONObject(i) ?: continue
                categories.add(IptvCategory(
                    c.optString("category_id"),
                    c.optString("category_name", "قنوات")
                ))
            }

            val items = mutableListOf<IptvItem>()
            val server = prefs.getString("server", "") ?: ""
            val user = prefs.getString("username", "") ?: ""
            val pass = prefs.getString("password", "") ?: ""

            for (i in 0 until liveStreams.length()) {
                val c = liveStreams.optJSONObject(i) ?: continue
                val id = c.optString("stream_id")
                val categoryId = c.optString("category_id")
                val categoryName = categories.find { it.id == categoryId }?.name ?: "قنوات عامة"
                val extension = c.optString("container_extension").ifBlank { "ts" }
                val streamUrl = "$server/live/${encoded(user)}/${encoded(pass)}/$id.$extension"
                items.add(IptvItem(
                    name = c.optString("name", "قناة"),
                    url = streamUrl,
                    group = categoryName,
                    logo = c.optString("stream_icon"),
                    type = "live",
                    id = id
                ))
            }

            runOnUiThread {
                iptvItems.clear()
                iptvItems.addAll(items)
                iptvCategories.clear()
                iptvCategories.addAll(categories)
                iptvLoading = false
                if (iptvItems.isEmpty()) {
                    showIptvMessage("لم يتم العثور على قنوات مباشرة في الاشتراك.")
                } else {
                    showIptvBrowser("live")
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                iptvLoading = false
                showIptvMessage("خطأ في بيانات Xtream:\n${e.message ?: "تعذر تحميل القنوات"}")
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
                    cats[c.optString("category_id")] = c.optString("category_name")
                }
                val server = prefs.getString("server", "") ?: ""
                val user = prefs.getString("username", "") ?: ""
                val pass = prefs.getString("password", "") ?: ""
                val result = mutableListOf<IptvItem>()
                for (i in 0 until streams.length()) {
                    val c = streams.optJSONObject(i) ?: continue
                    val id = c.optString("stream_id")
                    val ext = c.optString("container_extension").ifBlank { "mp4" }
                    result.add(IptvItem(
                        c.optString("name", "فيلم"),
                        "$server/movie/${encoded(user)}/${encoded(pass)}/$id.$ext",
                        cats[c.optString("category_id")] ?: "أفلام",
                        c.optString("stream_icon"),
                        "vod",
                        id
                    ))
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
                    cats[c.optString("category_id")] = c.optString("category_name")
                }
                val result = mutableListOf<IptvItem>()
                for (i in 0 until streams.length()) {
                    val c = streams.optJSONObject(i) ?: continue
                    result.add(IptvItem(
                        c.optString("name", "مسلسل"),
                        "",
                        cats[c.optString("category_id")] ?: "مسلسلات",
                        c.optString("cover"),
                        "series",
                        c.optString("series_id")
                    ))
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
                val json = JSONObject(xtreamJson("get_series_info&series_id=${encoded(series.id)}"))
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
                        result.add(IptvItem(
                            ep.optString("title", "حلقة ${i + 1}"),
                            "$server/series/${encoded(user)}/${encoded(pass)}/$id.$ext",
                            "الموسم $seasonKey",
                            ep.optString("info").let { "" },
                            "episode",
                            id
                        ))
                    }
                }
                runOnUiThread {
                    iptvLoading = false
                    if (result.isEmpty()) showIptvMessage("لا توجد حلقات متاحة.")
                    else showIptvItemList(series.name, result)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    iptvLoading = false
                    showIptvMessage("تعذر تحميل الحلقات:\n${e.message}")
                }
            }
        }.start()
    }

    // ==========================================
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
            .setNeutralButton("الإعدادات") { _, _ -> showIptvSettings() }
            .show()
    }

    private fun showIptvOverlay(view: View) {
        closePopupWebView()
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.visibility = View.GONE
        }
        homeScreen.visibility = View.GONE
        iptvOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(5, 10, 22))
            addView(view, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        iptvOverlay = overlay
        rootContainer.addView(overlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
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
            setOnClickListener { showIptvSettings() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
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
                            if (savedIptvType() == "xtream") loadSavedIptv()
                            else showIptvBrowser("live")
                        }
                        "vod" -> {
                            if (savedIptvType() == "xtream") loadXtreamVod()
                            else showIptvMessage("قسم الأفلام متاح في اشتراكات Xtream Codes.")
                        }
                        "series" -> {
                            if (savedIptvType() == "xtream") loadXtreamSeries()
                            else showIptvMessage("قسم المسلسلات متاح في اشتراكات Xtream Codes.")
                        }
                        "favorites" -> showIptvBrowser("favorites")
                    }
                }
            }
            tabs.addView(button, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        addTab("📡 مباشر", "live")
        addTab("🎬 أفلام", "vod")
        addTab("📺 مسلسلات", "series")
        addTab("⭐ المفضلة", "favorites")
        outer.addView(tabs)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val categoryScroll = ScrollView(this)
        val categoryBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val categories = when (section) {
            "favorites" -> listOf("المفضلة")
            else -> iptvItems.map { it.group }.distinct().ifEmpty { listOf("كل القنوات") }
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
                background = roundedBg(Color.rgb(17, 34, 54), Color.rgb(35, 90, 120))
                setOnClickListener {
                    showIptvItemsIn(body, section, category)
                }
            }
            categoryBox.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { bottomMargin = dp(5) })
        }
        categoryScroll.addView(categoryBox)
        body.addView(categoryScroll, LinearLayout.LayoutParams(dp(210),
            LinearLayout.LayoutParams.MATCH_PARENT))

        val itemArea = FrameLayout(this)
        body.addView(itemArea, LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.MATCH_PARENT, 1f))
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
        showIptvItemsIn(body, section, categories.firstOrNull() ?: "")
    }

    private fun showIptvItemsIn(
        body: ViewGroup,
        section: String,
        category: String
    ) {
        val area = (body.getChildAt(1) as? FrameLayout) ?: return
        area.removeAllViews()

        val list = when (section) {
            "favorites" -> iptvItems.filter { iptvFavorites.contains(it.url.ifBlank { it.id }) }
            else -> iptvItems.filter { category == "كل القنوات" || it.group == category }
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
                background = roundedBg(Color.rgb(13, 28, 46), Color.rgb(35, 75, 105))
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
                    if (!iptvFavorites.add(favKey)) iptvFavorites.remove(favKey)
                    prefs.edit().putStringSet("favorites", iptvFavorites).apply()
                    text = if (iptvFavorites.contains(favKey)) "★" else "☆"
                }
            }

            row.addView(name, LinearLayout.LayoutParams(0, dp(52), 1f))
            row.addView(fav, LinearLayout.LayoutParams(dp(48), dp(52)))
            rows.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(62)
            ).apply { bottomMargin = dp(7) })
        }

        if (list.isEmpty()) {
            val empty = TextView(this).apply {
                text = "لا توجد عناصر في هذا القسم"
                textSize = 18f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }
            rows.addView(empty, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(160)
            ))
        }

        scroll.addView(rows)
        area.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
    }

    private fun showIptvItemList(title: String, items: List<IptvItem>) {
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
            player = this@MainActivity.iptvPlayer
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

        screen.addView(playerView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        screen.addView(titleBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(48), Gravity.TOP
        ))

        showIptvOverlay(screen)

        try {
            player.setMediaItem(MediaItem.fromUri(Uri.parse(item.url)))
            player.prepare()
            player.playWhenReady = true
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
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
            Toast.makeText(this, "خطأ في تشغيل القناة: ${e.message}", Toast.LENGTH_LONG).show()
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
        content.addView(header, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(76)
        ))

        val moviesButton = createMenuCard("🎬", "Dida Movies", "MOVIES & CINEMA")
        val showsButton = createMenuCard("📺", "Dida Shows", "SERIES & SHOWS")

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        topRow.addView(moviesButton, LinearLayout.LayoutParams(0, dp(112), 1f).apply {
            marginEnd = dp(9)
        })
        topRow.addView(showsButton, LinearLayout.LayoutParams(0, dp(112), 1f).apply {
            marginStart = dp(9)
        })
        content.addView(topRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(112)
        ).apply { topMargin = dp(10) })

        val liveButton = createMenuCard("📡", "Dida Live", "LIVE TV & SPORTS CHANNELS")
        content.addView(liveButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(68)
        ).apply { topMargin = dp(10) })

        val iptvButton = createMenuCard("📺", "Dida IPTV", "M3U PLAYLIST & XTREAM CODES")
        content.addView(iptvButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(68)
        ).apply { topMargin = dp(9) })

        val alwanButton = createMenuCard("🏆", "Alwan Sports", "SPORTS STREAMING")
        content.addView(alwanButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(68)
        ).apply { topMargin = dp(9) })

        homeScreen.addView(content, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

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

        homeScreen.addView(vpnButton, FrameLayout.LayoutParams(dp(50), dp(50)).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = dp(12)
            topMargin = dp(12)
        })

        vpnButton.setOnClickListener { toggleVpn() }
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

        rootContainer.addView(homeScreen, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        rootContainer.addView(webView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(rootContainer)

        moviesButton.setOnClickListener { openSection(moviesUrl) }
        showsButton.setOnClickListener { openSection(showsUrl) }
        liveButton.setOnClickListener { showLiveChoices() }
        iptvButton.setOnClickListener { showIptvHome() }
        alwanButton.setOnClickListener { openSection(alwanSportsUrl) }

        moviesButton.nextFocusRightId = showsButton.id
        showsButton.nextFocusLeftId = moviesButton.id
        moviesButton.nextFocusDownId = liveButton.id
        showsButton.nextFocusDownId = liveButton.id
        liveButton.nextFocusUpId = moviesButton.id
        liveButton.nextFocusDownId = iptvButton.id
        iptvButton.nextFocusUpId = liveButton.id
        iptvButton.nextFocusDownId = alwanButton.id
        alwanButton.nextFocusUpId = iptvButton.id
        vpnButton.nextFocusDownId = moviesButton.id

        moviesButton.requestFocus()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::rootContainer.isInitialized) rootContainer.requestLayout()
        if (::webView.isInitialized) webView.requestLayout()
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
        card.addView(icon, LinearLayout.LayoutParams(dp(52), dp(58)))
        card.addView(labels, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        card.setOnFocusChangeListener { view, focused ->
            view.background = createMenuCardBackground(focused)
            view.scaleX = if (focused) 1.035f else 1f
            view.scaleY = if (focused) 1.035f else 1f
        }
        return card
    }

    private fun createMenuCardBackground(focused: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(if (focused) Color.rgb(19, 48, 70) else Color.rgb(12, 25, 43))
            setStroke(
                if (focused) dp(3) else dp(1),
                if (focused) Color.rgb(80, 235, 255) else Color.rgb(35, 125, 155)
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
            setColor(if (vpnConnected) Color.rgb(0, 125, 90) else Color.rgb(25, 35, 65))
            setStroke(dp(2), if (vpnConnected) Color.rgb(0, 255, 170) else Color.rgb(0, 212, 160))
        }
    }

    private fun toggleVpn() {
        if (vpnBusy) return
        if (vpnConnected) disconnectVpn()
        else if (vpnConfigFile.exists() && vpnConfigFile.length() > 0L) {
            requestVpnPermissionAndConnect()
        } else chooseWireGuardConfig()
    }

    private fun chooseWireGuardConfig() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, configPickerRequest)
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر فتح اختيار الملفات", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestVpnPermissionAndConnect() {
        val intent = VpnService.prepare(this)
        if (intent != null) startActivityForResult(intent, vpnPermissionRequest)
        else connectVpn()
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
                val config = vpnConfigFile.inputStream().use { Config.parse(it) }
                val backend = wireGuardBackend ?: GoBackend(applicationContext).also {
                    wireGuardBackend = it
                }
                backend.setState(wireGuardTunnel, Tunnel.State.UP, config)
                runOnUiThread {
                    vpnConnected = true
                    vpnBusy = false
                    updateVpnButton()
                    Toast.makeText(this, "تم تشغيل VPN", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    vpnConnected = false
                    vpnBusy = false
                    updateVpnButton()
                    Toast.makeText(
                        this, "فشل تشغيل VPN: ${e.message ?: "تحقق من ملف الإعداد"}",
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
                backend.setState(wireGuardTunnel, Tunnel.State.DOWN, null)
                runOnUiThread {
                    vpnConnected = false
                    vpnBusy = false
                    updateVpnButton()
                    Toast.makeText(this, "تم فصل VPN", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    vpnBusy = false
                    updateVpnButton()
                    Toast.makeText(this, "تعذر فصل VPN: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == configPickerRequest) {
            if (resultCode != RESULT_OK) return
            val uri = data?.data ?: return
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("تعذر قراءة الملف")
                Config.parse(ByteArrayInputStream(bytes))
                vpnConfigFile.writeBytes(bytes)
                Toast.makeText(this, "تم حفظ ملف VPN داخل التطبيق", Toast.LENGTH_SHORT).show()
                requestVpnPermissionAndConnect()
            } catch (e: Exception) {
                Toast.makeText(
                    this, "ملف WireGuard غير صالح: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else if (requestCode == vpnPermissionRequest) {
            if (resultCode == RESULT_OK) connectVpn()
            else Toast.makeText(
                this, "لازم توافق على طلب اتصال VPN لتشغيله",
                Toast.LENGTH_LONG
            ).show()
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
            if (popup.canGoBack()) popup.goBack()
            else {
                closePopupWebView()
                webView.requestFocus()
            }
            return
        }

        if (::webView.isInitialized && webView.visibility == View.VISIBLE) {
            if (webView.canGoBack()) webView.goBack()
            else showHome()
        } else super.onBackPressed()
    }

    override fun onDestroy() {
        if (fullscreenView != null) exitFullscreen()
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
