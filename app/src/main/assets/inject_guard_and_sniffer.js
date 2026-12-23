(function () {
  if (window.__vsGuardInstalled) return;
  window.__vsGuardInstalled = true;

  // ==================== 1. 防劫持弹窗与假点击 ====================
  var nativeOpen = window.open;
  window.open = function (url) {
    try {
      if (url) {
        var u = new URL(url, location.href);
        if (u.origin === location.origin && !/(pop|ad_|advert|casino|bet365)/i.test(u.href)) {
          location.assign(u.href);
        }
      }
    } catch (e) {}
    return { closed: true, focus: function () {}, blur: function () {}, close: function () {} };
  };

  var nativeAnchorClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    try {
      if (this.href) {
        var u = new URL(this.href, location.href);
        if (u.origin !== location.origin) {
          return;
        }
      }
    } catch (e) {}
    return nativeAnchorClick.apply(this, arguments);
  };

  // ==================== 2. 视频流双通道 JS 嗅探钩子 ====================
  function reportStream(url, mime, dur, w, h, src) {
    try {
      if (!url || typeof url !== 'string') return;
      if (!/^https?:\/\//i.test(url)) return;
      if (window.VideoShellBridge && window.VideoShellBridge.onMediaHint) {
        window.VideoShellBridge.onMediaHint(
          url,
          mime || '',
          Number(dur) || 0,
          Number(w) || 0,
          Number(h) || 0,
          src || 'JS_HOOK'
        );
      }
    } catch (e) {}
  }

  function looksLikeMediaUrl(url, ct) {
    var u = (url || '').toLowerCase();
    var c = (ct || '').toLowerCase();
    if (c.indexOf('mpegurl') !== -1 || c.indexOf('video/mp4') !== -1 || c.indexOf('application/x-mpegurl') !== -1) {
      return true;
    }
    return /\.(m3u8|mp4)(\?|$|#)/i.test(u);
  }

  if (window.fetch) {
    var origFetch = window.fetch;
    window.fetch = function () {
      var args = arguments;
      return origFetch.apply(this, args).then(function (res) {
        try {
          var ct = res.headers ? (res.headers.get('content-type') || '') : '';
          var url = res.url || (typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url));
          if (looksLikeMediaUrl(url, ct)) {
            reportStream(url, ct, 0, 0, 0, 'JS_HOOK');
          }
        } catch (e) {}
        return res;
      });
    };
  }

  if (window.XMLHttpRequest) {
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function (method, url) {
      this.__vsUrl = url;
      this.addEventListener('load', function () {
        try {
          var ct = this.getResponseHeader('content-type') || '';
          var finalUrl = this.responseURL || this.__vsUrl;
          if (looksLikeMediaUrl(finalUrl, ct)) {
            reportStream(finalUrl, ct, 0, 0, 0, 'JS_HOOK');
          }
        } catch (e) {}
      });
      return origOpen.apply(this, arguments);
    };
  }

  function scanVideoElements() {
    try {
      var videos = document.querySelectorAll('video');
      for (var i = 0; i < videos.length; i++) {
        var v = videos[i];
        var src = v.currentSrc || v.src;
        if (src && src.indexOf('blob:') !== 0) {
          reportStream(src, '', v.duration, v.videoWidth, v.videoHeight, 'VIDEO_TAG');
        }
        var sources = v.querySelectorAll('source');
        for (var j = 0; j < sources.length; j++) {
          var s = sources[j].src;
          if (s && s.indexOf('blob:') !== 0) {
            reportStream(s, sources[j].type || '', v.duration, v.videoWidth, v.videoHeight, 'VIDEO_TAG');
          }
        }
      }
    } catch (e) {}
  }

  document.addEventListener('loadedmetadata', scanVideoElements, true);
  document.addEventListener('play', scanVideoElements, true);

  // ==================== 3. 启发式 DOM/CSS 悬浮与静态色情/棋牌广告清理 ====================
  var AD_KEYWORDS_RE = /(澳门|葡京|彩票|下注|开元棋牌|同城约|直播秀|官方下载|app下载|官方靠谱推荐|色情|菠菜|couplet|duilian|float[_-]?ad|pop[_-]?ad|adv[_-]?box|native-banner-ad|info-ad-slot)/i;
  var NUMERIC_AD_HOST_RE = /^(www\.)?\d{6,10}\.(com|net|cc|vip|xyz|top|app|tv|org)$/i;

  function injectStaticAdCss() {
    if (document.getElementById('__vs_ad_css')) return;
    var style = document.createElement('style');
    style.id = '__vs_ad_css';
    style.textContent = [
      '.native-banner-ad',
      '.movie-player-info-ad-slot',
      '[class*="native-banner"]',
      '[class*="ad-slot"]',
      'iframe[src*="/ads/"]'
    ].join(',') + '{ display: none !important; pointer-events: none !important; }';
    (document.head || document.documentElement).appendChild(style);
  }

  function isProtected(el) {
    if (!el || el.nodeType !== 1) return true;
    var tag = el.tagName;
    if (tag === 'HTML' || tag === 'BODY' || tag === 'VIDEO' || tag === 'HEADER' || tag === 'NAV' || tag === 'MAIN') {
      return true;
    }
    if (el.querySelector && el.querySelector('video')) return true;
    return false;
  }

  function scoreAdElement(el, cs, rect) {
    var score = 0;
    var vw = window.innerWidth || 360;
    var vh = window.innerHeight || 640;
    var z = parseInt(cs.zIndex, 10) || 0;
    var pos = cs.position;

    if ((pos === 'fixed' || pos === 'sticky') && z >= 99) score += 25;

    // 全屏透明劫持遮罩（排除 pointer-events: none 的纯视觉背景层）
    var areaRatio = (rect.width * rect.height) / Math.max(1, vw * vh);
    var opacity = parseFloat(cs.opacity);
    var bg = cs.backgroundColor || '';
    var isTransparent = opacity <= 0.08 || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)';
    if (areaRatio >= 0.65 && isTransparent && z >= 50 && cs.pointerEvents !== 'none') {
      score += 75;
    }

    // 外链动图横幅 / 对联 / 纯数字棋牌色情域名集群
    var links = el.querySelectorAll ? el.querySelectorAll('a[href]') : [];
    var hasExternalLink = false;
    var hasSameOriginNav = false;
    var numericAdLinks = 0;
    for (var i = 0; i < links.length; i++) {
      try {
        var u = new URL(links[i].href, location.href);
        if (u.origin !== location.origin) {
          hasExternalLink = true;
          if (NUMERIC_AD_HOST_RE.test(u.hostname)) numericAdLinks++;
        } else {
          hasSameOriginNav = true;
        }
      } catch (e) {}
    }

    if (numericAdLinks >= 2) {
      score += 70;
    }

    var imgs = el.querySelectorAll ? el.querySelectorAll('img') : [];
    var hasGif = false;
    for (var k = 0; k < imgs.length; k++) {
      var imgSrc = (imgs[k].src || '').toLowerCase();
      if (imgSrc.indexOf('.gif') !== -1 || imgSrc.indexOf('.webp') !== -1) {
        hasGif = true;
        break;
      }
    }

    if (hasExternalLink && (hasGif || (rect.width / Math.max(1, rect.height) >= 3.2 && rect.height <= 140))) {
      score += 45;
    }

    var textAndAttrs = ((el.className || '') + ' ' + (el.id || '') + ' ' + (el.innerText || '').slice(0, 80));
    if (AD_KEYWORDS_RE.test(textAndAttrs)) {
      score += 35;
    }

    // 贴边小悬浮块
    var nearEdge = rect.top <= 12 || (vh - rect.bottom) <= 12 || rect.left <= 12 || (vw - rect.right) <= 12;
    if ((pos === 'fixed' || pos === 'sticky') && nearEdge && hasExternalLink && areaRatio > 0.01 && areaRatio < 0.35) {
      score += 25;
    }

    // 保护同站正常菜单/选集条
    if (hasSameOriginNav && !hasExternalLink && !hasGif) {
      score -= 60;
    }

    return score;
  }

  var dirty = new Set();
  var timer = null;

  function inspectNode(el) {
    if (isProtected(el) || el.getAttribute('data-vs-hidden') === '1') return;
    try {
      var cs = window.getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden') return;
      var isPositioned = (cs.position === 'fixed' || cs.position === 'sticky' || cs.position === 'absolute');
      var cls = (el.className || '') + ' ' + (el.id || '');
      var looksLikeAdSlot = AD_KEYWORDS_RE.test(cls);
      if (!isPositioned && !looksLikeAdSlot) return;
      var rect = el.getBoundingClientRect();
      if (rect.width < 16 || rect.height < 16) return;
      if (scoreAdElement(el, cs, rect) >= 60) {
        el.style.setProperty('display', 'none', 'important');
        el.style.setProperty('pointer-events', 'none', 'important');
        el.setAttribute('data-vs-hidden', '1');
      }
    } catch (e) {}
  }

  function flushDirty() {
    timer = null;
    var budget = 50;
    dirty.forEach(function (node) {
      if (budget <= 0) return;
      dirty.delete(node);
      if (node.isConnected) inspectNode(node);
      budget--;
    });
    if (dirty.size > 0) scheduleFlush();
  }

  function scheduleFlush() {
    if (!timer) {
      timer = setTimeout(function () {
        requestAnimationFrame(flushDirty);
      }, 240);
    }
  }

  function startObserver() {
    injectStaticAdCss();
    scanVideoElements();
    try {
      var candidates = document.querySelectorAll('div,aside,section,a,iframe');
      for (var i = 0; i < candidates.length; i++) dirty.add(candidates[i]);
      scheduleFlush();
      var obs = new MutationObserver(function (mutations) {
        for (var i = 0; i < mutations.length; i++) {
          var m = mutations[i];
          if (m.type === 'childList') {
            for (var j = 0; j < m.addedNodes.length; j++) {
              if (m.addedNodes[j].nodeType === 1) dirty.add(m.addedNodes[j]);
            }
          } else if (m.type === 'attributes' && m.target && m.target.nodeType === 1) {
            dirty.add(m.target);
          }
        }
        if (dirty.size > 0) scheduleFlush();
        scanVideoElements();
      });
      obs.observe(document.documentElement, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['style', 'class', 'src']
      });
    } catch (e) {}
  }

  if (document.documentElement) startObserver();
  else document.addEventListener('DOMContentLoaded', startObserver, { once: true });
})();
