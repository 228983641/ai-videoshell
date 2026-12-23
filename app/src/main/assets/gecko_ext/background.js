// 第一层：GeckoView 内置扩展网络拦截 + 视频流精准嗅探
(function () {
  const BLOCK_DOMAINS = new Set([
    "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
    "pagead2.googlesyndication.com", "pos.baidu.com", "cpro.baidu.com", "eclick.baidu.com",
    "hm.baidu.com", "union.sogou.com", "e.qq.com", "gdt.qq.com", "mi.gdt.qq.com",
    "pangolin-sdk-toutiao.com", "pangle.io", "umeng.com", "cnzz.com", "51.la",
    "popads.net", "popcash.net", "propellerads.com", "exoclick.com", "juicyads.com",
    "trafficjunky.net", "adsterra.com", "hilltopads.net", "clickadu.com", "a-ads.com",
    "mgid.com", "taboola.com", "outbrain.com", "revcontent.com", "adnxs.com",
    "criteo.com", "pubmatic.com", "openx.net", "inmobi.com", "applovin.com",
    "adjump.com", "adserver.org", "googletagmanager.com", "google-analytics.com",
    "clarity.ms", "bancadeltempoidea.org", "bihe365.com"
  ]);

  const BLOCK_KEYWORDS = [
    "/pagead/", "/popunder", "/pop_ad", "/float_ad", "/floatad", "/couplet", "/duilian",
    "/ad_js/", "/ads_js/", "/adv_js/", "/gg_ad/", "/guanggao", "/preroll", "/midroll",
    "/banner_ad", "/adsense", "/adserver", "/advert", "/tongji.js", "/cnzz.js",
    "/bet365", "/macau", "/casino", "/bo_cai", "/bocai", "/qp_ad", "/se_ad", "/av_ad",
    "/ads/native-banner", "nativebannerad"
  ];

  const NUMERIC_AD_HOST_RE = /^(www\.)?\d{6,10}\.(com|net|cc|vip|xyz|top|app|tv|org)$/i;
  const VIDEO_URL_RE = /(\.m3u8(\?|$|#)|\.mp4(\?|$|#)|\/lv\/play\?|\/playlist|\/manifest)/i;
  const IGNORE_MEDIA_EXT = [".ts", ".m4s", ".css", ".js", ".woff", ".woff2", ".svg", ".ico", ".png", ".gif"];

  const requestHeadersCache = new Map();

  function matchesDomainSuffix(host) {
    if (!host) return false;
    let h = host.toLowerCase();
    while (true) {
      if (BLOCK_DOMAINS.has(h)) return true;
      const dot = h.indexOf(".");
      if (dot < 0 || dot === h.length - 1) return false;
      h = h.slice(dot + 1);
    }
  }

  function sendNative(payload) {
    try {
      browser.runtime.sendNativeMessage("videoshell", payload);
    } catch (e) {}
  }

  // 接收 content.js 从任意页面/跨域 iframe 发来的广告屏蔽与 <video> 嗅探消息，统一转发给 Kotlin
  browser.runtime.onMessage.addListener(function (msg) {
    if (msg && typeof msg === "object") {
      sendNative(msg);
    }
  });

  // 1. 请求拦截：屏蔽色情/赌博/弹窗广告
  browser.webRequest.onBeforeRequest.addListener(
    function (details) {
      if (details.type === "main_frame") return {};
      const url = details.url || "";
      if (!url.startsWith("http://") && !url.startsWith("https://")) return {};
      try {
        const u = new URL(url);
        const host = u.hostname.toLowerCase();
        const lowerPath = u.pathname.toLowerCase();
        // 放行视频流本身，交给嗅探器与第三层 M3u8AdCleaner
        if (lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".ts") || lowerPath.endsWith(".m4s")) {
          return {};
        }
        const lowerUrl = url.toLowerCase();
        const isAd =
          matchesDomainSuffix(host) ||
          NUMERIC_AD_HOST_RE.test(host) ||
          BLOCK_KEYWORDS.some((kw) => lowerUrl.includes(kw));

        if (isAd) {
          sendNative({ type: "ad_blocked", url: url });
          return { cancel: true };
        }
      } catch (e) {}
      return {};
    },
    { urls: ["<all_urls>"] },
    ["blocking"]
  );

  // 2. 记录请求头（Referer / User-Agent / Origin / Cookie），供原生播放器防盗链透传
  browser.webRequest.onBeforeSendHeaders.addListener(
    function (details) {
      const url = details.url || "";
      if (VIDEO_URL_RE.test(url) || details.type === "media" || details.type === "xmlhttprequest") {
        const map = {};
        (details.requestHeaders || []).forEach((h) => {
          const k = (h.name || "").toLowerCase();
          if (k === "referer" || k === "user-agent" || k === "origin" || k === "cookie") {
            map[h.name] = h.value || "";
          }
        });
        if (requestHeadersCache.size > 300) requestHeadersCache.clear();
        requestHeadersCache.set(details.requestId, map);
      }
    },
    { urls: ["<all_urls>"] },
    ["requestHeaders"]
  );

  // 3. 响应头嗅探（支持 .m3u8、.mp4、无后缀代理流、伪装 .jpg 的 video/* HTTP 206 流！）
  browser.webRequest.onHeadersReceived.addListener(
    function (details) {
      const url = details.url || "";
      if (!url.startsWith("http://") && !url.startsWith("https://")) return;
      const lowerClean = url.split("?")[0].split("#")[0].toLowerCase();
      if (IGNORE_MEDIA_EXT.some((ext) => lowerClean.endsWith(ext))) return;

      let contentType = "";
      (details.responseHeaders || []).forEach((h) => {
        if ((h.name || "").toLowerCase() === "content-type") {
          contentType = (h.value || "").toLowerCase();
        }
      });

      const isHls =
        contentType.includes("mpegurl") ||
        lowerClean.endsWith(".m3u8") ||
        url.toLowerCase().includes(".m3u8");
      const isVideoMime =
        contentType.startsWith("video/") ||
        (details.type === "media" && details.statusCode === 206);
      const isHintUrl = VIDEO_URL_RE.test(url);

      if (isHls || isVideoMime || isHintUrl) {
        const headers = requestHeadersCache.get(details.requestId) || {};
        if (!headers["Referer"] && details.originUrl) {
          headers["Referer"] = details.originUrl;
        }
        sendNative({
          type: "media_sniffed",
          url: url,
          mime: contentType,
          source: "INTERCEPT",
          headers: headers
        });
      }
    },
    { urls: ["<all_urls>"] },
    ["responseHeaders"]
  );
})();
