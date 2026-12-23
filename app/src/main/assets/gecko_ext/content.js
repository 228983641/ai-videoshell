// 第二层：全帧(含跨域 iframe) DOM/CSS 色情广告清理 + <video> 嗅探 + 暂停控制
(function () {
  if (window.__vsGeckoContentLoaded) return;
  window.__vsGeckoContentLoaded = true;

  const AD_KEYWORDS_RE = /(澳门|葡京|彩票|下注|开元棋牌|同城约|直播秀|官方下载|app下载|官方靠谱推荐|色情|菠菜|couplet|duilian|float[_-]?ad|pop[_-]?ad|adv[_-]?box|native-banner-ad|info-ad-slot)/i;
  const NUMERIC_AD_HOST_RE = /^(www\.)?\d{6,10}\.(com|net|cc|vip|xyz|top|app|tv|org)$/i;

  function sendNative(payload) {
    try {
      browser.runtime.sendMessage(payload);
    } catch (e) {}
  }

  function injectStaticAdCss() {
    if (document.getElementById("__vs_ad_css")) return;
    const style = document.createElement("style");
    style.id = "__vs_ad_css";
    style.textContent = [
      ".native-banner-ad",
      ".movie-player-info-ad-slot",
      '[class*="native-banner"]',
      '[class*="ad-slot"]',
      'iframe[src*="/ads/"]'
    ].join(",") + "{ display: none !important; pointer-events: none !important; }";
    (document.head || document.documentElement).appendChild(style);
  }

  function scanVideos() {
    try {
      const videos = document.querySelectorAll("video");
      videos.forEach((v) => {
        const src = v.currentSrc || v.src;
        if (src && !src.startsWith("blob:") && /^https?:\/\//i.test(src)) {
          sendNative({
            type: "media_sniffed",
            url: src,
            mime: "",
            duration: Number(v.duration) || 0,
            width: Number(v.videoWidth) || 0,
            height: Number(v.videoHeight) || 0,
            source: "VIDEO_TAG",
            headers: {
              Referer: location.href,
              "User-Agent": navigator.userAgent
            }
          });
        }
      });
    } catch (e) {}
  }

  function isProtected(el) {
    if (!el || el.nodeType !== 1) return true;
    const tag = el.tagName;
    if (tag === "HTML" || tag === "BODY" || tag === "VIDEO" || tag === "HEADER" || tag === "NAV" || tag === "MAIN") {
      return true;
    }
    if (el.querySelector && el.querySelector("video")) return true;
    return false;
  }

  function scoreAdElement(el, cs, rect) {
    let score = 0;
    const vw = window.innerWidth || 360;
    const vh = window.innerHeight || 640;
    const z = parseInt(cs.zIndex, 10) || 0;
    const pos = cs.position;

    if ((pos === "fixed" || pos === "sticky") && z >= 99) score += 25;

    const areaRatio = (rect.width * rect.height) / Math.max(1, vw * vh);
    const opacity = parseFloat(cs.opacity);
    const bg = cs.backgroundColor || "";
    const isTransparent = opacity <= 0.08 || bg === "transparent" || bg === "rgba(0, 0, 0, 0)";
    if (areaRatio >= 0.65 && isTransparent && z >= 50 && cs.pointerEvents !== "none") {
      score += 75;
    }

    const links = el.querySelectorAll ? el.querySelectorAll("a[href]") : [];
    let hasExternal = false;
    let hasSameOrigin = false;
    let numericAdLinks = 0;
    for (let i = 0; i < links.length; i++) {
      try {
        const u = new URL(links[i].href, location.href);
        if (u.origin !== location.origin) {
          hasExternal = true;
          if (NUMERIC_AD_HOST_RE.test(u.hostname)) numericAdLinks++;
        } else {
          hasSameOrigin = true;
        }
      } catch (e) {}
    }

    if (numericAdLinks >= 2) score += 70;

    const imgs = el.querySelectorAll ? el.querySelectorAll("img") : [];
    let hasGif = false;
    for (let k = 0; k < imgs.length; k++) {
      const s = (imgs[k].src || "").toLowerCase();
      if (s.includes(".gif") || s.includes(".webp")) {
        hasGif = true;
        break;
      }
    }

    if (hasExternal && (hasGif || (rect.width / Math.max(1, rect.height) >= 3.2 && rect.height <= 140))) {
      score += 45;
    }

    const textAndAttrs = (el.className || "") + " " + (el.id || "") + " " + (el.innerText || "").slice(0, 80);
    if (AD_KEYWORDS_RE.test(textAndAttrs)) score += 35;

    if (hasSameOrigin && !hasExternal && !hasGif) score -= 60;
    return score;
  }

  const dirty = new Set();
  let timer = null;

  function inspectNode(el) {
    if (isProtected(el) || el.getAttribute("data-vs-hidden") === "1") return;
    try {
      const cs = window.getComputedStyle(el);
      if (cs.display === "none" || cs.visibility === "hidden") return;
      const isPos = cs.position === "fixed" || cs.position === "sticky" || cs.position === "absolute";
      const cls = (el.className || "") + " " + (el.id || "");
      const headText = (el.innerText || "").slice(0, 40);
      const looksLikePromo = AD_KEYWORDS_RE.test(cls) || headText.includes("官方靠谱推荐");
      if (!isPos && !looksLikePromo) return;
      const rect = el.getBoundingClientRect();
      if (rect.width < 16 || rect.height < 16) return;
      // 保护非悬浮的主页面大容器，避免误隐藏整页内容
      const vh = window.innerHeight || 640;
      if (!isPos && rect.height > vh * 0.7) return;
      if (scoreAdElement(el, cs, rect) >= 60) {
        el.style.setProperty("display", "none", "important");
        el.style.setProperty("pointer-events", "none", "important");
        el.setAttribute("data-vs-hidden", "1");
        sendNative({ type: "ad_blocked", url: "dom://promo-slot" });
      }
    } catch (e) {}
  }

  function flushDirty() {
    timer = null;
    let budget = 50;
    for (const node of dirty) {
      if (budget-- <= 0) break;
      dirty.delete(node);
      if (node.isConnected) inspectNode(node);
    }
    if (dirty.size > 0) schedule();
  }

  function schedule() {
    if (!timer) timer = setTimeout(() => requestAnimationFrame(flushDirty), 250);
  }

  function boot() {
    injectStaticAdCss();
    scanVideos();
    document.addEventListener("loadedmetadata", scanVideos, true);
    document.addEventListener("play", scanVideos, true);

    try {
      document.querySelectorAll("div,aside,section,a,iframe").forEach((el) => dirty.add(el));
      schedule();
      new MutationObserver((mutations) => {
        for (const m of mutations) {
          if (m.type === "childList") {
            m.addedNodes.forEach((n) => { if (n.nodeType === 1) dirty.add(n); });
          } else if (m.type === "attributes" && m.target && m.target.nodeType === 1) {
            dirty.add(m.target);
          }
        }
        if (dirty.size > 0) schedule();
        scanVideos();
      }).observe(document.documentElement, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ["style", "class", "src"]
      });
    } catch (e) {}
  }

  if (document.documentElement) boot();
  else document.addEventListener("DOMContentLoaded", boot, { once: true });
})();
