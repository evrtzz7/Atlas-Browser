package com.project.atlas.core

object PrivacyScripts {
    val WEBRTC_BLOCK_JS: String = """
        (function(){
          try {
            var shouldBlock = true;
            if (window.AtlasPolicy && typeof window.AtlasPolicy.shouldBlockWebRtc === 'function') {
              try {
                shouldBlock = Boolean(window.AtlasPolicy.shouldBlockWebRtc(location.href || ''));
              } catch(_) { shouldBlock = true; }
            }
            if (!shouldBlock) return;
            if (window.__atlas_webrtc_blocked) return;
            window.__atlas_webrtc_blocked = true;
            var noop = function(){ throw new DOMException('WebRTC disabled by Atlas', 'NotAllowedError'); };
            ['RTCPeerConnection','webkitRTCPeerConnection','mozRTCPeerConnection','RTCDataChannel'].forEach(function(k){
              try {
                Object.defineProperty(window, k, { value: noop, writable: false, configurable: false });
              } catch(_) { window[k] = noop; }
            });
          } catch(e) {}
        })();
    """.trimIndent()

    /**
     * Anti-popup, anti-popunder, anti-redirect and click-hijack overlay shield.
     * Injected at document start and re-verified on page finish when AdBlock is active.
     */
    val AD_SHIELD_JS: String = """
        (function(){
          try {
            if (window.__atlas_ad_shield) return;
            window.__atlas_ad_shield = true;

            var AD_PATTERNS = [
              'doubleclick.', 'googlesyndication.', 'googleadservices.', 'adservice.google.',
              'popads.', 'popcash.', 'popmyads.', 'propellerads.', 'propellerclick.',
              'adsterra.', 'highperformanceformat.', 'highcpmgate.', 'profitabledisplaynetwork.',
              'profitablecpmrate.', 'effectivegatecpm.', 'topcreativeformat.', 'hilltopads.',
              'clickadu.', 'galaksion.', 'monetag.', 'alwingulla.', 'dolohen.', 'gloaphoo.',
              'tzegilo.', 'upgulpinon.', 'whoursie.', 'oackorow.', 'acscdn.', 'onclickalgo.',
              'onclickmax.', 'onclickperformance.', 'onclkds.', 'deloton.', 'oclasrv.',
              'admaven.', 'evadav.', 'richads.', 'rollerads.', 'bidvertiser.', 'clickaine.',
              'revenuehits.', 'adcash.', 'adskeeper.', 'yllix.', 'popunder', 'exoclick.',
              'exosrv.', 'exdynsrv.', 'realsrv.', 'magsrv.', 'pemsrv.', 'juicyads.',
              'jads.co', 'trafficjunky.', 'trafficstars.', 'tsyndicate.', 'plugrush.',
              'ero-advertising.', 'clickadilla.', 'xlirdr.', 'taboola.', 'outbrain.',
              'mgid.', 'revcontent.', 'zergnet.', 'bidgear.', 'adf.ly', 'ouo.press',
              'linkvertise.', 'sh.st', 'cuty.io', 'exe.io', 'fc.lc', '/pop.js', '/pops.js',
              '/directlink', 'zoneid=', 'pop_under='
            ];

            function isAdUrl(u) {
              if (!u || typeof u !== 'string') return false;
              var l = u.toLowerCase();
              for (var i = 0; i < AD_PATTERNS.length; i++) {
                if (l.indexOf(AD_PATTERNS[i]) !== -1) return true;
              }
              return false;
            }

            function sameRoot(u) {
              try {
                var parsed = new URL(u, location.href);
                var a = location.hostname.replace(/^www\./, '').toLowerCase();
                var b = parsed.hostname.replace(/^www\./, '').toLowerCase();
                if (a === b) return true;
                var pa = a.split('.').slice(-2).join('.');
                var pb = b.split('.').slice(-2).join('.');
                return pa.length > 0 && pa === pb;
              } catch(_) { return false; }
            }

            function fakePopup() {
              return {
                closed: false,
                close: function(){ this.closed = true; },
                focus: function(){},
                blur: function(){},
                postMessage: function(){},
                location: { href: '', replace: function(){}, assign: function(){} },
                document: { write: function(){}, writeln: function(){}, open: function(){}, close: function(){} }
              };
            }

            // 1. Block popups & popunders via window.open
            var SAFE_DOWNLOAD_HOSTS = [
              'google.com', 'googleusercontent.com', 'googleapis.com', 'gstatic.com',
              'github.com', 'githubusercontent.com', 'gitlab.com', 'drive.google.com',
              'docs.google.com', 'mediafire.com', 'mega.nz', 'dropbox.com', 'archive.org',
              'apkmirror.com', 'apkcombo.com', 'f-droid.org', 'onedrive.live.com', 'box.com'
            ];

            function isAllowedPopup(s) {
              if (!s) return false;
              var l = s.toLowerCase();
              if (l.indexOf('blob:') === 0 || l.indexOf('data:') === 0) return true;
              if (/\.(zip|apk|aab|xapk|apks|pdf|svg|png|jpe?g|webp|gif|mp3|mp4|mkv|webm|flac|wav|m4a|rar|7z|tar|gz|txt|md|json|csv|xml|docx?|xlsx?|pptx?|epub)(\?|$|#)/i.test(l)) return true;
              try {
                var h = new URL(s, location.href).hostname.replace(/^www\./, '').toLowerCase();
                for (var i = 0; i < SAFE_DOWNLOAD_HOSTS.length; i++) {
                  var d = SAFE_DOWNLOAD_HOSTS[i];
                  if (h === d || h.slice(-d.length - 1) === '.' + d) return true;
                }
              } catch(_) {}
              return sameRoot(s);
            }

            var origOpen = window.open;
            function guardedOpen(url, name, specs) {
              var s = (url == null ? '' : String(url)).trim();
              if (!s || s === 'about:blank') return fakePopup();
              if (isAdUrl(s)) return fakePopup();
              if (!isAllowedPopup(s)) return fakePopup();
              return origOpen ? origOpen.call(window, url, name, specs) : fakePopup();
            }
            try {
              Object.defineProperty(window, 'open', {
                configurable: true,
                writable: false,
                value: guardedOpen
              });
            } catch(_) {
              window.open = guardedOpen;
            }

            // 2. Neutralize capture-phase ad links & full-screen invisible click-hijack overlays
            document.addEventListener('click', function(e) {
              var el = e.target;
              if (!el || el === document.body || el === document.documentElement) return;
              // Check invisible click-capture overlay
              var cur = el;
              var steps = 0;
              while (cur && cur !== document.body && steps < 4) {
                if (cur.tagName === 'A' && cur.href) {
                  if (isAdUrl(cur.href)) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    return false;
                  }
                }
                try {
                  var cs = window.getComputedStyle(cur);
                  var z = parseInt(cs.zIndex, 10);
                  var r = cur.getBoundingClientRect();
                  var fullCover = r.width >= window.innerWidth * 0.7 && r.height >= window.innerHeight * 0.5;
                  var invisible = cs.opacity === '0' || (cs.backgroundColor === 'rgba(0, 0, 0, 0)' && !cur.innerText.trim() && cur.children.length === 0);
                  if (fullCover && invisible && (cs.position === 'fixed' || cs.position === 'absolute') && z >= 999) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    cur.remove();
                    return false;
                  }
                } catch(_) {}
                cur = cur.parentElement;
                steps++;
              }
            }, true);

            // 3. Remove cross-origin meta-refresh ad redirects
            function cleanMetaRefresh() {
              var metas = document.querySelectorAll('meta[http-equiv="refresh" i]');
              for (var i = 0; i < metas.length; i++) {
                var c = metas[i].getAttribute('content') || '';
                var m = c.match(/url\s*=\s*['"]?([^'">\s]+)/i);
                if (m && m[1] && (isAdUrl(m[1]) || !sameRoot(m[1]))) {
                  metas[i].remove();
                }
              }
            }

            // 4. Remove injected ad/popunder iframes & overlays dynamically
            function cleanAdNodes() {
              cleanMetaRefresh();
              var bad = document.querySelectorAll('iframe[src*="doubleclick"],iframe[src*="googlesyndication"],iframe[src*="exoclick"],iframe[src*="juicyads"],iframe[src*="adsterra"],iframe[src*="popads"],iframe[src*="realsrv"],iframe[src*="magsrv"],iframe[src*="tsyndicate"],ins.adsbygoogle');
              for (var i = 0; i < bad.length; i++) {
                try { bad[i].remove(); } catch(_) {}
              }
            }

            if (document.readyState === 'loading') {
              document.addEventListener('DOMContentLoaded', cleanAdNodes, { once: true });
            } else {
              cleanAdNodes();
            }

            // Block common popunder globals
            ['PopAds', 'PopCash', 'popns', '_pop', 'exoNoExternalUI38djdj', 'ad_pop'].forEach(function(g){
              try {
                Object.defineProperty(window, g, { value: undefined, writable: false, configurable: false });
              } catch(_) {}
            });
          } catch(e) {}
        })();
    """.trimIndent()

    val COSMETIC_GLOBAL_CSS_JS: String = """
        (function(){
          try {
            var id = '__atlas_cosmetic_global';
            if (document.getElementById(id)) return;
            var s = document.createElement('style');
            s.id = id;
            s.textContent = [
              'ins.adsbygoogle',
              '[id^="google_ads_"]',
              '[id^="div-gpt-ad"]',
              '[id*="taboola-"]',
              '[class*="taboola"]',
              '[id*="outbrain"]',
              '[class*="OUTBRAIN"]',
              '[id*="mgid"]',
              '[class*="mgbox"]',
              '[class*="ad-banner"]',
              '[class*="ad_banner"]',
              '[class*="ad-container"]',
              '[class*="ad_container"]',
              '[class*="ad-overlay"]',
              '[class*="ad_overlay"]',
              '[class*="sticky-ad"]',
              '[class*="sticky_ad"]',
              '[class*="floating-ad"]',
              '[class*="popup-ad"]',
              '[class*="popunder"]',
              '[class*="interstitial-ad"]',
              '[data-ad-slot]',
              '[data-ad-client]',
              '[data-google-query-id]',
              'iframe[src*="doubleclick"]',
              'iframe[src*="googlesyndication"]',
              'iframe[src*="adsterra"]',
              'iframe[src*="exoclick"]',
              'iframe[src*="juicyads"]',
              'iframe[src*="popads"]',
              'iframe[src*="realsrv"]',
              'iframe[src*="magsrv"]',
              'iframe[src*="tsyndicate"]',
              'iframe[src*="trafficjunky"]',
              'a[href*="highperformanceformat.com"]',
              'a[href*="effectivegatecpm.com"]',
              'a[href*="adsterra.com"]',
              'a[href*="exoclick.com"]',
              'a[href*="juicyads.com"]'
            ].join(',') + '{display:none!important;visibility:hidden!important;height:0!important;min-height:0!important;pointer-events:none!important;}';
            (document.head || document.documentElement).appendChild(s);
          } catch(e) {}
        })();
    """.trimIndent()

    val READER_MODE_JS: String = """
        (function(){
          if (document.getElementById('__atlas_reader')) {
            location.reload();
            return 'OFF';
          }
          var article = document.querySelector('article, main, [role=main]') || document.body;
          var paras = Array.from(article.querySelectorAll('h1,h2,h3,p,blockquote,li'))
            .map(function(el){ return el.innerText ? el.innerText.trim() : ''; })
            .filter(function(t){ return t.length > 20; });
          var title = document.title || 'Leitura';
          var html = '<div id="__atlas_reader" style="max-width:680px;margin:0 auto;padding:24px 20px 80px;font:18px/1.68 Georgia,serif;color:#E6E8EC;background:#000000;min-height:100vh;">'
            + '<h1 style="font:400 24px/1.3 sans-serif;margin:0 0 18px;color:#FFFFFF;">' + title.replace(/</g,'&lt;') + '</h1>'
            + paras.map(function(p){ return '<p style="margin:0 0 14px;">' + p.replace(/</g,'&lt;') + '</p>'; }).join('')
            + '</div>';
          document.body.innerHTML = html;
          document.body.style.background = '#000000';
          document.body.style.margin = '0';
          return 'ON';
        })();
    """.trimIndent()

    val EXTRACT_TEXT_JS: String = """
        (function(){
          var a = document.querySelector('article, main, [role=main]') || document.body;
          return (a ? a.innerText : '').replace(/\s+/g, ' ').trim().slice(0, 12000);
        })();
    """.trimIndent()

    val ELEMENT_PICKER_JS: String = """
        (function(){
          if (window.__atlas_picker_active) return;
          window.__atlas_picker_active = true;
          var handler = function(e){
            e.preventDefault();
            e.stopPropagation();
            var el = e.target;
            if (!el || el === document.body || el === document.documentElement) return;
            var sel = el.id ? ('#' + el.id) : (el.tagName.toLowerCase() + (el.className && typeof el.className === 'string' ? ('.' + el.className.trim().split(/\s+/).slice(0,2).join('.')) : ''));
            el.style.setProperty('display', 'none', 'important');
            document.removeEventListener('click', handler, true);
            window.__atlas_picker_active = false;
            if (window.AtlasBridge && window.AtlasBridge.onCosmeticPicked) {
              window.AtlasBridge.onCosmeticPicked(location.hostname, sel);
            }
          };
          document.addEventListener('click', handler, true);
        })();
    """.trimIndent()

    val FREE_SELECT_JS: String = """
        (function(){
          try {
            var id = '__atlas_free_select';
            var st = document.getElementById(id);
            if (!st) {
              st = document.createElement('style');
              st.id = id;
              st.textContent = '*{-webkit-user-select:text!important;user-select:text!important;-webkit-touch-callout:default!important;}';
              (document.head || document.documentElement).appendChild(st);
            }
            ['selectstart', 'copy', 'cut', 'contextmenu', 'dragstart'].forEach(function(ev){
              window.addEventListener(ev, function(e){ e.stopPropagation(); }, true);
            });
            document.onselectstart = null;
            document.oncopy = null;
            document.oncontextmenu = null;
            return 'ON';
          } catch(e) { return 'ERR'; }
        })();
    """.trimIndent()

    val THEME_COLOR_JS: String = """
        (function(){
          var m = document.querySelector('meta[name="theme-color"]');
          return m ? (m.getAttribute('content') || '') : '';
        })();
    """.trimIndent()

    val MEDIA_DETECTOR_JS: String = """
        (function(){
          if (window.__atlas_media_hook) return;
          window.__atlas_media_hook = true;
          var seen = {};
          function report(u, k) {
            if (!u || typeof u !== 'string') return;
            if (u.indexOf('blob:') === 0 || u.indexOf('data:') === 0) return;
            if (seen[u]) return;
            seen[u] = 1;
            if (window.AtlasBridge && window.AtlasBridge.onMediaDetected) {
              window.AtlasBridge.onMediaDetected(u, k || 'video');
            }
          }
          function scan() {
            var els = document.querySelectorAll('video, audio, video source, audio source');
            for (var i = 0; i < els.length; i++) {
              var el = els[i];
              var tag = (el.tagName || '').toLowerCase();
              var kind = (tag === 'audio' || (el.parentElement && el.parentElement.tagName.toLowerCase() === 'audio')) ? 'audio' : 'video';
              report(el.currentSrc || el.src || el.getAttribute('src'), kind);
            }
          }
          document.addEventListener('play', function(e){
            var el = e.target;
            if (el && (el.tagName === 'VIDEO' || el.tagName === 'AUDIO')) {
              report(el.currentSrc || el.src, el.tagName.toLowerCase());
            }
          }, true);
          document.addEventListener('loadedmetadata', function(e){
            var el = e.target;
            if (el && (el.tagName === 'VIDEO' || el.tagName === 'AUDIO')) {
              report(el.currentSrc || el.src, el.tagName.toLowerCase());
            }
          }, true);
          var timer = null;
          var obs = new MutationObserver(function(){
            if (timer) return;
            timer = setTimeout(function(){ timer = null; scan(); }, 450);
          });
          if (document.documentElement) obs.observe(document.documentElement, { childList: true, subtree: true });
          scan();
        })();
    """.trimIndent()

    fun cosmeticCssJs(selectors: List<String>): String {
        if (selectors.isEmpty()) return ""
        val joined = selectors.joinToString(",") { it.replace("'", "") }
        return "(function(){try{var id='__atlas_cosmetic';var s=document.getElementById(id);if(!s){s=document.createElement('style');s.id=id;(document.head||document.documentElement).appendChild(s);}s.textContent='$joined{display:none!important;}';}catch(e){}})();"
    }
}
