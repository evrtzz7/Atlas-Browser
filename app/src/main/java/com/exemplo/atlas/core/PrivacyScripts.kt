package com.exemplo.atlas.core

object PrivacyScripts {
    /**
     * Disables WebRTC peer connection constructors and mediaDevices enumeration
     * to prevent local/public IP leaks when WebRTC blocking is enabled.
     */
    const val WEBRTC_BLOCK_JS: String = """
        (function(){
          if (window.__atlasWebRtcBlocked) return;
          window.__atlasWebRtcBlocked = true;
          const noop = function(){ throw new Error('WebRTC disabled by Atlas'); };
          ['RTCPeerConnection','webkitRTCPeerConnection','mozRTCPeerConnection','RTCDataChannel','RTCSessionDescription','RTCIceCandidate'].forEach(function(k){
            try { Object.defineProperty(window, k, { value: undefined, writable: false, configurable: false }); } catch(e) {}
          });
          try {
            if (navigator.mediaDevices) {
              Object.defineProperty(navigator.mediaDevices, 'getUserMedia', { value: function(){ return Promise.reject(new DOMException('Blocked by Atlas','NotAllowedError')); }, configurable: false });
              Object.defineProperty(navigator.mediaDevices, 'enumerateDevices', { value: function(){ return Promise.resolve([]); }, configurable: false });
            }
          } catch(e) {}
          try { navigator.getUserMedia = noop; navigator.webkitGetUserMedia = noop; navigator.mozGetUserMedia = noop; } catch(e) {}
        })();
    """

    /**
     * Clean high-contrast AMOLED reader stylesheet toggle.
     */
    fun toggleReaderCssJs(enable: Boolean): String = if (enable) {
        """
        (function(){
          var id = '__atlas_reader_style';
          if (document.getElementById(id)) return;
          var s = document.createElement('style');
          s.id = id;
          s.textContent = 'html,body{background:#000!important;color:#E5E7EB!important;max-width:740px!important;margin:0 auto!important;padding:12px 16px!important;line-height:1.68!important;font-size:17px!important;}' +
            'nav,aside,footer,header,.ad,.ads,.sidebar,.cookie,.banner,[role="banner"],[role="complementary"]{display:none!important;}' +
            'a{color:#60A5FA!important;}img{max-width:100%!important;height:auto!important;}';
          (document.head || document.documentElement).appendChild(s);
        })();
        """
    } else {
        """
        (function(){
          var el = document.getElementById('__atlas_reader_style');
          if (el) el.remove();
        })();
        """
    }
}
