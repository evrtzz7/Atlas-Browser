package com.project.atlas.core

object PrivacyScripts {
    val WEBRTC_BLOCK_JS: String = """
        (function(){
          try {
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
            + '<h1 style="font:700 24px/1.3 sans-serif;margin:0 0 18px;color:#FFFFFF;">' + title.replace(/</g,'&lt;') + '</h1>'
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
