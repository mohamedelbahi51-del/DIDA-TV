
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
            var isOk = event.key === "Enter" ||
              event.key === " " ||
              event.key === "Spacebar" ||
              code === 13 || code === 23 ||
              code === 32 || code === 66;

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

    // ==========================================
    // DIDA CINEMA - CINEMATIC MOVIES INTERFACE
    // ==========================================

    private val moviesRedesignScript = """
    (function () {

      if (window.__didaCinemaInstalled) return;

      var categories = [
        "أفلام 2026",
        "أفلام عربي",
        "أفلام أجنبية",
        "أفلام هندية",
        "أفلام آسيوية",
        "أفلام تركية",
        "أفلام أنيميشن",
        "أفلام مدبلجة",
        "رومانسي",
        "دراما",
        "أكشن",
        "كوميدي",
        "رعب",
        "تشويق وإثارة",
        "مغامرات",
        "جريمة",
        "غموض",
        "خيال علمي",
        "فانتازيا",
        "حروب",
        "وثائقي",
        "عائلي",
        "تاريخي"
      ];

      function clean(value) {
        return (value || "").replace(/\s+/g," ").trim();
      }

      function getImage(img) {
        return img.currentSrc ||
          img.getAttribute("data-src") ||
          img.getAttribute("data-lazy-src") ||
          img.getAttribute("data-original") ||
          img.src || "";
      }

      function getTitle(a) {
        var img = a.querySelector("img");
        return clean(
          a.getAttribute("title") ||
          a.getAttribute("aria-label") ||
          (img && img.alt) ||
          a.innerText
        );
      }

      function collectMovies() {
        var result = [];
        var seen = {};

        document.querySelectorAll("a[href]").forEach(function(a) {
          var img = a.querySelector("img");
          if (!img) return;

          var href = a.href;
          var poster = getImage(img);
          var title = getTitle(a);

          if (!href || !poster || !title) return;
          if (href.indexOf("javascript:") === 0) return;
          if (seen[href]) return;

          seen[href] = true;

          result.push({
            title: title,
            href: href,
            poster: poster
          });
        });

        return result;
      }

      function collectCategoryLinks() {
        var result = [];
        var seen = {};

        document.querySelectorAll("a[href]").forEach(function(a) {
          if (a.querySelector("img")) return;

          var name = clean(a.innerText || a.textContent);
          if (!name || name.length > 40) return;

          var matched = categories.find(function(category) {
            return name === category ||
              name.indexOf(category) !== -1;
          });

          if (!matched || seen[matched]) return;

          seen[matched] = true;

          result.push({
            name: matched,
            href: a.href
          });
        });

        return result;
      }

      function collectSections(allMovies) {
        var result = [];
        var used = [];

        document.querySelectorAll(
          "h1,h2,h3,h4,.section-title,.category-title"
        ).forEach(function(heading) {

          var title = clean(heading.innerText);
          if (!title || title.length > 65) return;

          var parent = heading.parentElement;
          var candidate = null;

          for (var i = 0; i < 6 && parent; i++) {
            var count = parent.querySelectorAll(
              "a[href] img"
            ).length;

            if (count >= 2 && count <= 100) {
              candidate = parent;
              break;
            }

            parent = parent.parentElement;
          }

          if (!candidate || used.indexOf(candidate) !== -1) {
            return;
          }

          used.push(candidate);

          var sectionMovies = [];
          var localSeen = {};

          candidate.querySelectorAll("a[href]").forEach(function(a) {
            var movie = allMovies.find(function(m) {
              return m.href === a.href;
            });

            if (!movie || localSeen[movie.href]) return;

            localSeen[movie.href] = true;
            sectionMovies.push(movie);
          });

          if (sectionMovies.length) {
            result.push({
              title: title,
              movies: sectionMovies
            });
          }
        });

        if (!result.length && allMovies.length) {
          result.push({
            title: "الأفلام المتاحة",
            movies: allMovies
          });
        }

        return result;
      }

      var movies = collectMovies();
      var categoryLinks = collectCategoryLinks();

      if (!movies.length) return;

      var sections = collectSections(movies);

      window.__didaCinemaInstalled = true;

      // Hide original page content.
      Array.from(document.body.children).forEach(function(el) {
        el.style.display = "none";
      });

      var css = `
        * {
          box-sizing:border-box;
        }

        html,body {
          margin:0!important;
          padding:0!important;
          width:100%!important;
          height:100%!important;
          overflow:hidden!important;
          background:#050811!important;
          color:#fff!important;
          font-family:Arial,sans-serif!important;
        }

        #didaCinema {
          position:fixed;
          inset:0;
          z-index:999999;
          display:flex;
          background:#050811;
          color:white;
          direction:ltr;
          overflow:hidden;
        }

        #didaSidebar {
          width:225px;
          min-width:225px;
          height:100%;
          overflow-y:auto;
          background:linear-gradient(180deg,#101d32,#080e19);
          border-right:1px solid #20334e;
          padding:20px 12px;
          direction:rtl;
        }

        .didaLogo {
          color:#45dfff;
          font-size:26px;
          font-weight:900;
          text-align:center;
          letter-spacing:2px;
          padding:12px 0 4px;
        }

        .didaSubLogo {
          color:#829ab5;
          font-size:9px;
          text-align:center;
          letter-spacing:2px;
          margin-bottom:22px;
        }

        .didaNavTitle {
          color:#66829f;
          font-size:12px;
          font-weight:bold;
          padding:12px 10px;
        }

        .didaNav {
          display:flex;
          align-items:center;
          gap:12px;
          width:100%;
          min-height:43px;
          padding:10px 12px;
          margin:3px 0;
          border-radius:8px;
          color:#c4d2e3;
          font-size:14px;
          font-weight:bold;
          text-decoration:none;
          background:transparent;
          border:1px solid transparent;
          cursor:pointer;
        }

        .didaNav:focus,
        .didaNav.active {
          outline:none;
          color:white;
          background:linear-gradient(90deg,#07527a,#123d5a);
          border-color:#00cfff;
          box-shadow:0 0 13px #00bfff55;
        }

        #didaMain {
          flex:1;
          min-width:0;
          height:100%;
          overflow-y:auto;
          overflow-x:hidden;
          direction:rtl;
          padding:0 25px 40px;
          scroll-behavior:smooth;
        }

        .didaTop {
          height:65px;
          display:flex;
          align-items:center;
          justify-content:space-between;
          border-bottom:1px solid #19283d;
          color:#b8c9dc;
          font-size:13px;
          position:sticky;
          top:0;
          background:#050811;
          z-index:10;
        }

        .didaSearch {
          width:220px;
          padding:10px 14px;
          border-radius:20px;
          border:1px solid #28405c;
          background:#111e31;
          color:white;
          outline:none;
          font-size:13px;
        }

        .didaHero {
          position:relative;
          height:310px;
          margin:18px 0 27px;
          border-radius:17px;
          overflow:hidden;
          background:#14243b;
          background-size:cover;
          background-position:center 30%;
          display:flex;
          align-items:flex-end;
          direction:rtl;
          border:1px solid #253d5b;
        }

        .didaHero:before {
          content:"";
          position:absolute;
          inset:0;
          background:
            linear-gradient(0deg,#050811 0%,#050811e8 17%,transparent 85%),
            linear-gradient(90deg,transparent,#05081177);
        }

        .didaHeroInfo {
          position:relative;
          z-index:2;
          padding:25px 30px;
          max-width:650px;
        }

        .didaHeroLabel {
          display:inline-block;
          background:#00a9d5;
          color:white;
          padding:6px 12px;
          border-radius:4px;
          font-size:11px;
          font-weight:bold;
          margin-bottom:10px;
        }

        .didaHero h1 {
          font-size:30px;
          margin:0 0 10px;
          font-weight:900;
          text-shadow:0 2px 10px #000;
        }

        .didaHero p {
          color:#c0ccdc;
          font-size:13px;
          margin:0 0 17px;
        }

        .didaHero button {
          border:0;
          border-radius:6px;
          padding:12px 25px;
          font-weight:bold;
          font-size:14px;
          cursor:pointer;
          margin-left:8px;
        }

        .didaPlay {
          background:#00bce8;
          color:#001321;
        }

        .didaDetails {
          background:#263951;
          color:white;
        }

        .didaSection {
          margin:25px 0 32px;
        }

        .didaSectionHead {
          display:flex;
          justify-content:space-between;
          align-items:center;
          margin-bottom:14px;
        }

        .didaSectionHead h2 {
          margin:0;
          font-size:20px;
          color:white;
          border-right:4px solid #00cfff;
          padding-right:12px;
        }

        .didaSectionHead span {
          color:#829ab5;
          font-size:11px;
        }

        .didaMovieRow {
          display:flex;
          gap:14px;
          overflow-x:auto;
          padding:9px 5px 17px;
          scrollbar-width:thin;
          scrollbar-color:#17638a #101b2b;
        }

        .didaMovieCard {
          flex:0 0 145px;
          width:145px;
          min-width:145px;
          display:block;
          border-radius:10px;
          padding:5px;
          border:1px solid #1c3049;
          background:#101b2c;
          color:white;
          text-decoration:none;
          cursor:pointer;
          transition:transform .15s,border .15s;
        }

        .didaMovieCard img {
          width:100%;
          height:205px;
          object-fit:cover;
          display:block;
          border-radius:7px;
          background:#1c2b40;
        }

        .didaMovieCard .movieName {
          font-size:12px;
          font-weight:bold;
          line-height:1.5;
          padding:9px 4px 5px;
          height:47px;
          overflow:hidden;
          text-align:center;
          direction:rtl;
        }

        .didaMovieCard:focus {
          outline:none;
          border:3px solid #00d9ff;
          transform:scale(1.07);
          box-shadow:0 0 20px #00bfff88;
          z-index:5;
        }

        #didaDetailsModal {
          position:fixed;
          inset:0;
          z-index:1000001;
          display:none;
          align-items:center;
          justify-content:center;
          background:#000d;
          padding:25px;
        }

        .didaModalBox {
          width:min(760px,95%);
          min-height:300px;
          display:flex;
          gap:25px;
          padding:22px;
          border:1px solid #34516f;
          border-radius:16px;
          background:#101d30;
          direction:rtl;
          align-items:center;
        }

        .didaModalBox img {
          width:190px;
          height:270px;
          object-fit:cover;
          border-radius:10px;
        }

        .didaModalInfo {
          flex:1;
          min-width:0;
        }

        .didaModalInfo h2 {
          font-size:24px;
          color:white;
        }

        .didaModalInfo p {
          color:#a9bed5;
          line-height:1.8;
          font-size:14px;
        }

        .didaWatch {
          padding:12px 25px;
          background:#00bce8;
          color:#001321;
          border:0;
          border-radius:7px;
          font-weight:bold;
          cursor:pointer;
        }

        button:focus,input:focus {
          outline:3px solid #00d9ff;
          outline-offset:3px;
        }

        @media(max-width:850px) {
          #didaSidebar {
            width:170px;
            min-width:170px;
          }
          #didaMain {
            padding:0 12px 25px;
          }
          .didaMovieCard {
            flex-basis:120px;
            min-width:120px;
          }
          .didaMovieCard img {
            height:175px;
          }
          .didaHero {
            height:240px;
          }
        }
      `;

      var style = document.createElement("style");
      style.textContent = css;
      document.head.appendChild(style);

      var app = document.createElement("div");
      app.id = "didaCinema";

      var sidebar = document.createElement("aside");
      sidebar.id = "didaSidebar";

      var main = document.createElement("main");
      main.id = "didaMain";

      app.appendChild(sidebar);
      app.appendChild(main);
      document.body.appendChild(app);

      function makeNav(label,icon,href,active) {
        var a = document.createElement("a");
        a.className = "didaNav" + (active ? " active" : "");
        a.href = href || "#";

        var iconSpan = document.createElement("span");
        iconSpan.textContent = icon;

        var textSpan = document.createElement("span");
        textSpan.textContent = label;

        a.appendChild(iconSpan);
        a.appendChild(textSpan);

        return a;
      }

      var logo = document.createElement("div");
      logo.innerHTML =
        '<div class="didaLogo">DIDA CINEMA</div>' +
        '<div class="didaSubLogo">YOUR MOVIE WORLD</div>';

      sidebar.appendChild(logo);

      var navTitle = document.createElement("div");
      navTitle.className = "didaNavTitle";
      navTitle.textContent = "القائمة الرئيسية";
      sidebar.appendChild(navTitle);

      sidebar.appendChild(
        makeNav("الرئيسية","⌂","#",true)
      );

      var iconMap = [
        "🎬","🇪🇬","🌍","🇮🇳","🌏","🇹🇷",
        "🎨","🎞","❤️","🎭","⚡","😂",
        "👻","🔥","🧭","🔎","🚀","✨",
        "⚔","📽","👨‍👩‍👧","🏛"
      ];

      var usedCategories = {};

      categoryLinks.forEach(function(cat) {
        if (usedCategories[cat.name]) return;
        usedCategories[cat.name] = true;

        var index = categories.indexOf(cat.name);
        var nav = makeNav(
          cat.name,
          iconMap[index] || "🎬",
          cat.href,
          false
        );

        sidebar.appendChild(nav);
      });

      var libraryTitle = document.createElement("div");
      libraryTitle.className = "didaNavTitle";
      libraryTitle.textContent = "مكتبة الأفلام";
      sidebar.appendChild(libraryTitle);

      var allLink = makeNav(
        "جميع الأفلام",
        "🎥",
        "#all-movies",
        false
      );

      sidebar.appendChild(allLink);

      var top = document.createElement("div");
      top.className = "didaTop";

      var topTitle = document.createElement("strong");
      topTitle.textContent = "اكتشف عالم السينما";

      var search = document.createElement("input");
      search.className = "didaSearch";
      search.placeholder = "ابحث عن فيلم...";

      top.appendChild(topTitle);
      top.appendChild(search);
      main.appendChild(top);

      var heroMovie = movies[0];

      var hero = document.createElement("section");
      hero.className = "didaHero";
      hero.style.backgroundImage =
        'url("' + heroMovie.poster.replace(/"/g,"%22") + '")';

      var heroInfo = document.createElement("div");
      heroInfo.className = "didaHeroInfo";

      var label = document.createElement("span");
      label.className = "didaHeroLabel";
      label.textContent = "اختيار DIDA CINEMA";

      var heroTitle = document.createElement("h1");
      heroTitle.textContent = heroMovie.title;

      var heroDescription = document.createElement("p");
      heroDescription.textContent =
        "اكتشف أحدث الأفلام واستمتع بتجربة مشاهدة سينمائية.";

      var play = document.createElement("button");
      play.className = "didaPlay";
      play.textContent = "▶ مشاهدة الفيلم";

      var details = document.createElement("button");
      details.className = "didaDetails";
      details.textContent = "معلومات الفيلم";

      heroInfo.appendChild(label);
      heroInfo.appendChild(heroTitle);
      heroInfo.appendChild(heroDescription);
      heroInfo.appendChild(play);
      heroInfo.appendChild(details);
      hero.appendChild(heroInfo);

      main.appendChild(hero);

      var modal = document.createElement("div");
      modal.id = "didaDetailsModal";

      var modalBox = document.createElement("div");
      modalBox.className = "didaModalBox";

      var modalImage = document.createElement("img");

      var modalInfo = document.createElement("div");
      modalInfo.className = "didaModalInfo";

      var modalTitle = document.createElement("h2");
      var modalDescription = document.createElement("p");

      var watch = document.createElement("button");
      watch.className = "didaWatch";
      watch.textContent = "▶ تشغيل الفيلم";

      modalInfo.appendChild(modalTitle);
      modalInfo.appendChild(modalDescription);
      modalInfo.appendChild(watch);

      modalBox.appendChild(modalImage);
      modalBox.appendChild(modalInfo);
      modal.appendChild(modalBox);
      app.appendChild(modal);

      var selectedMovie = heroMovie;

      function showDetails(movie) {
        selectedMovie = movie;
        modalImage.src = movie.poster;
        modalTitle.textContent = movie.title;
        modalDescription.textContent =
          "اضغط على تشغيل الفيلم للانتقال إلى صفحة المشاهدة الأصلية.";

        modal.style.display = "flex";
        watch.focus();
      }

      function openMovie(movie) {
        window.location.href = movie.href;
      }

      play.onclick = function() {
        openMovie(heroMovie);
      };

      details.onclick = function() {
        showDetails(heroMovie);
      };

      watch.onclick = function() {
        openMovie(selectedMovie);
      };

      modal.addEventListener("click",function(e) {
        if (e.target === modal) {
          modal.style.display = "none";
        }
      });

      function createSection(title,items,id) {
        if (!items || !items.length) return null;

        var section = document.createElement("section");
        section.className = "didaSection";
        section.id = id || "";

        var head = document.createElement("div");
        head.className = "didaSectionHead";

        var heading = document.createElement("h2");
        heading.textContent = title;

        var count = document.createElement("span");
        count.textContent = items.length + " فيلم";

        head.appendChild(heading);
        head.appendChild(count);

        var row = document.createElement("div");
        row.className = "didaMovieRow";

        items.forEach(function(movie) {
          var card = document.createElement("a");
          card.className = "didaMovieCard";
          card.href = movie.href;

          var img = document.createElement("img");
          img.src = movie.poster;
          img.alt = movie.title;
          img.loading = "lazy";

          var name = document.createElement("div");
          name.className = "movieName";
          name.textContent = movie.title;

          card.appendChild(img);
          card.appendChild(name);

          card.addEventListener("click",function(e) {
            e.preventDefault();
            showDetails(movie);
          });

          row.appendChild(card);
        });

        section.appendChild(head);
        section.appendChild(row);

        return section;
      }

      sections.forEach(function(section,index) {
        var element = createSection(
          section.title,
          section.movies,
          "dida-section-" + index
        );

        if (element) main.appendChild(element);
      });

      var allSection = createSection(
        "جميع الأفلام",
        movies,
        "all-movies"
      );

      if (allSection) main.appendChild(allSection);

      search.addEventListener("input",function() {
        var query = clean(search.value).toLowerCase();

        document.querySelectorAll(".didaMovieCard").forEach(function(card) {
          var title = clean(card.innerText).toLowerCase();

          card.style.display =
            !query || title.indexOf(query) !== -1 ? "" : "none";
        });

        document.querySelectorAll(".didaSection").forEach(function(section) {
          var visible = section.querySelectorAll(
            '.didaMovieCard:not([style*="display: none"])'
          ).length;

          section.style.display = visible ? "" : "none";
        });
      });

      allLink.addEventListener("click",function(e) {
        e.preventDefault();

        document.getElementById("all-movies").scrollIntoView({
          behavior:"smooth",
          block:"start"
        });
      });

      document.addEventListener("keydown",function(e) {
        var code = e.keyCode || e.which;

        if (code === 27 || code === 8 || code === 4) {
          if (modal.style.display === "flex") {
            e.preventDefault();
            modal.style.display = "none";
          }
        }
      },true);

      setTimeout(function() {
        var first = main.querySelector(".didaMovieCard");
        if (first) first.focus();
      },500);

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
    }

    // =========================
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
    }

    // =========================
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
