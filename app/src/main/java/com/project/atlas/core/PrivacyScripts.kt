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
          var themes = {
            dark: { bg: '#000000', fg: '#E6E8EC', h1: '#FFFFFF', bar: '#111318', br: '#262A33', btn: '#C7CDD8' },
            sepia: { bg: '#F4ECD8', fg: '#3B2F1E', h1: '#241B10', bar: '#EAE0C8', br: '#D4C6A8', btn: '#4A3B26' },
            light: { bg: '#FFFFFF', fg: '#1A1D24', h1: '#0D0F14', bar: '#F2F4F7', br: '#D8DDE6', btn: '#2B303A' }
          };
          var state = { theme: 'dark', size: 18 };
          try {
            var st = localStorage.getItem('__atlas_reader_theme');
            var ss = parseInt(localStorage.getItem('__atlas_reader_size') || '18', 10);
            if (themes[st]) state.theme = st;
            if (!isNaN(ss)) state.size = Math.min(30, Math.max(14, ss));
          } catch(e) {}
          var btnStyle = 'padding:5px 9px;border-radius:8px;border:1px solid;font:400 12px/1 sans-serif;background:transparent;';
          var html = '<div id="__atlas_reader" style="max-width:680px;margin:0 auto;padding:16px 20px 80px;font:18px/1.68 Georgia,serif;min-height:100vh;box-sizing:border-box;">'
            + '<div id="__atlas_rbar" style="display:flex;flex-wrap:wrap;gap:6px;align-items:center;padding:8px 10px;margin:0 0 18px;border-radius:10px;border:1px solid;">'
            + '<button type="button" data-rt="dark" style="' + btnStyle + '">Escuro</button>'
            + '<button type="button" data-rt="sepia" style="' + btnStyle + '">Sépia</button>'
            + '<button type="button" data-rt="light" style="' + btnStyle + '">Claro</button>'
            + '<span style="flex:1 1 auto;"></span>'
            + '<button type="button" data-rs="-2" style="' + btnStyle + '">A-</button>'
            + '<button type="button" data-rs="2" style="' + btnStyle + '">A+</button>'
            + '<button type="button" id="__atlas_rexit" style="' + btnStyle + '">Sair</button>'
            + '</div>'
            + '<h1 id="__atlas_rtitle" style="font:400 24px/1.3 sans-serif;margin:0 0 18px;">' + title.replace(/</g,'&lt;') + '</h1>'
            + paras.map(function(p){ return '<p style="margin:0 0 14px;">' + p.replace(/</g,'&lt;') + '</p>'; }).join('')
            + '</div>';
          document.body.innerHTML = html;
          document.body.style.margin = '0';
          var root = document.getElementById('__atlas_reader');
          var bar = document.getElementById('__atlas_rbar');
          var h1 = document.getElementById('__atlas_rtitle');
          function apply() {
            var t = themes[state.theme] || themes.dark;
            document.body.style.background = t.bg;
            root.style.background = t.bg;
            root.style.color = t.fg;
            root.style.fontSize = state.size + 'px';
            h1.style.color = t.h1;
            bar.style.background = t.bar;
            bar.style.borderColor = t.br;
            bar.querySelectorAll('button').forEach(function(b){
              var active = b.getAttribute('data-rt') === state.theme;
              b.style.color = active ? '#3B76F6' : t.btn;
              b.style.borderColor = active ? '#3B76F6' : t.br;
            });
            try {
              localStorage.setItem('__atlas_reader_theme', state.theme);
              localStorage.setItem('__atlas_reader_size', String(state.size));
            } catch(e) {}
          }
          bar.querySelectorAll('[data-rt]').forEach(function(b){
            b.addEventListener('click', function(){ state.theme = b.getAttribute('data-rt'); apply(); });
          });
          bar.querySelectorAll('[data-rs]').forEach(function(b){
            b.addEventListener('click', function(){
              var d = parseInt(b.getAttribute('data-rs'), 10) || 0;
              state.size = Math.min(30, Math.max(14, state.size + d));
              apply();
            });
          });
          document.getElementById('__atlas_rexit').addEventListener('click', function(){ location.reload(); });
          apply();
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
