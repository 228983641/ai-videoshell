<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_launcher_art.png" width="108" height="108" alt="AI 影壳 Icon" />

# AI 影壳（AI VideoShell）

**免写规则 · AI 自动建源 · 端侧离线 OCR 水印过滤 · 跨站同名秒切的原生 Android 手机 / 平板 / TV 影视聚合壳**

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white)](#快速安装与编译)
[![Version](https://img.shields.io/badge/Release-v3.0.0-E11D48)](#版本与性能基准)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%2B%20Media3-7F52FF?logo=kotlin&logoColor=white)](#核心架构与亮点)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

</div>

---

## ✨ 为什么做「AI 影壳」？

传统影视聚合壳（如 TVBox / OK影视 / 蜂蜜）强依赖第三方维护的订阅源 JSON，源一挂就全军覆没；而直接用浏览器看网页影视站，又充斥着弹窗广告、赌博跑马灯、操作繁琐且无法适配平板与电视遥控器。

**AI 影壳** 把两者合二为一：
- **丢进去一个网址就能变身原生影视 APP**：支持接入任意 OpenAI 兼容大模型（DeepSeek / 豆包 / 通义 / Gemini 等），自动分析网页结构并生成本地站点规则；也支持 TXT/MD/JSON 批量导入网址一键解析。
- **广泛的接口兼容性**：已完成对 **36 个常见公开接口/网页站点的端到端穿透兼容性测试（API → `.m3u8`/`.mp4` → 真实分片下载）**，覆盖标准 MacCMS JSON、HLS 网页直连与现代签名 SPA 站点。
- **把家人和孩子从赌博/低俗广告中保护出来**：首创**端侧离线中文 OCR 画面水印巡检**（0 API 费用、隐私零上传）+ **HLS 贴片切片过滤**，自动识别「开元棋牌 / 百家乐 / 赞助发布 / 美女直播」等硬烧录水印，自动挂红标警示并降权沉底，纯净源自动提权置顶。

---

## 📸 真机界面实拍（OPPO Pad 平板横屏实测）

| 首页自适应海报墙 + 速度/纯净度智能排行 | 平板横屏四象限播放页（1080P + 纯净无广徽章） |
| :---: | :---: |
| <img src="docs/screenshots/01_home_ranked.png" width="420" alt="首页排行" /> | <img src="docs/screenshots/02_player_quadrant.png" width="420" alt="平板四象限播放页" /> |

| 跨站严格同名换源（防切错片 + 续播进度与集数） | 端侧 OCR 预设 + 自定义广告水印词库 |
| :---: | :---: |
| <img src="docs/screenshots/03_cross_site_switch.png" width="420" alt="跨站同名换源" /> | <img src="docs/screenshots/04_ocr_keywords.png" width="420" alt="自定义广告水印词库" /> |

| 实时红底水印警示徽章（首页 + 播放页联动） | Apple HIG 极简深色分组设置页 |
| :---: | :---: |
| <img src="docs/screenshots/05_watermark_badge.png" width="420" alt="水印警示徽章" /> | <img src="docs/screenshots/06_settings.png" width="420" alt="设置页" /> |

---

## 🚀 核心功能与技术架构

1. **AI 自动建源 + 三层 0 费用播错自愈（v2.4.0+）**
   - 接入任意影视网址即可由 AI 自动解析目录/详情/流规则，支持批量文件导入与换机 JSON 备份。
   - **三层 0 费用自愈**：当网页型站点因流地址迁移导致播放出错时，自动唤起内置 `HiddenWebViewBridge` 打开原详情页实时重抓最新流（支持无后缀 CDN 流与 `#EXTM3U` 正文识别），并**自动反推泛化新模板写回规则库**，之后全站恢复 0ms 原生直连。
2. **端侧离线中文 OCR 画面水印识别 & 纯净度加权排行（v2.3.0+）**
   - 集成 Google ML Kit 离线中文 OCR 模型 + `PixelCopy` 无感抽帧，**0 API 费用、100% 本地运行**。
   - 三段式采样（起播 `2–4s` 拦片头赌博贴片 + `20–45s` + `90–150s` 拦正片跑马灯）。
   - 内置 **37 个高频预设词**，并在设置页支持**随时自定义增删/批量粘贴/一键恢复预设**；自动给含广告源挂红底 `⚠ 含xxx水印` 徽章并降权，给干净源挂绿底 `✓ 纯净无广` 徽章并置顶；巡检闲置 25 秒自动 `close()` 释放 Native Heap 内存。
3. **跨站严格同名秒切 + 贝叶斯稳定性权重排行**
   - 内置 `CrossSiteTitleMatcher`（核心片名 + 季数 + 排除解说/预告/花絮严格校验），**宁可不切也绝不切错片**，且跨站自动继承当前集数与播放进度；命中首家即刻 `cancel` 其余并发请求（Hedged First-Win Cancellation）。
   - 自动记录每个站点的真实起播延迟、播放成功率、连续失败熔断（连错 5 次自动移入关闭列表），结合纯净度动态排序。
4. **全能原生 Media3 ExoPlayer 影院体验**
   - **三层 AI 自动跳片头片尾**（默认开启）：弹幕空降语义 + AniSkip + 跨集 HLS 分片指纹比对。
   - **150MB 环形 LRU 磁盘缓存 + 温热播放器复用池 + 下一集静默预加载**（支持 MacCMS 与搜剧AI，切集 <80ms）。
   - **Canvas 单画布高频弹幕渲染**（二分查找 + TextMeasurer LRU，零 Compose 重组开销）。
   - 左侧亮度/右侧音量手势、长按 2x 倍速、5 档倍速、画质切换、正/倒序 40 集分页选集、定时关闭、画中画 (PiP)、DLNA 电视投屏、局域网扫码传网址、DoH 加密 DNS、无痕模式。
5. **手机 / 平板 / Android TV 自适应布局**
   - 平板横屏自动切换 **左 56% 详情卡片 + 右上角 44% 16:9 画窗 + 下方能力/线路/选集** 齐平四象限布局；支持 TV 遥控器 D-Pad 焦点导航。

---

## 🌐 36 个站点兼容性实测清单

> **合规与测试说明**：本软件仅为开源播放器与页面解析框架，**不提供、不托管任何影视资源**。以下 **36 个公开站点**为开发阶段用于验证解析引擎、流媒体协议与自愈能力的**兼容性实测清单**（均已通过 `接口 200 OK → 真实影片列表 → 真实详情与 .m3u8/.mp4 流 → 真实媒体分片下载` 端到端穿透测试）。用户可自行配置任意合法站点，软件运行时会结合当前网络环境自动测速并按「起播速度 × 播放成功率 × OCR 纯净度」动态排序。

### A. 特色直连 / 原生协议站（4 个）

| # | 站点名称 | 域名 / 协议 | 特点与实测状态 |
| :---: | :--- | :--- | :--- |
| 1 | **搜剧AI** | `https://souju3.com` | ✅ 原生 HMAC-SHA256 直连引擎，1080P 官方字节 CDN，48 部首屏 + 真翻页，实测 `✓ 纯净无广` 榜首 |
| 2 | **PPnix中文** | `https://www.ppnix.com/cn/` | ✅ 支持全题材动态分类与 IPFS 1080P 直连流 + 原生弹幕 + 播错自动重抓自愈 |
| 3 | **247看** | `https://247kan.com` | ✅ 完整电影/剧集/综艺/动漫/短剧分页 + 原生弹幕接口 |
| 4 | **ZIP0** | `https://zip0.com` | ✅ 热门房直连 HLS + 弹幕历史接口，实测流畅起播 |

### B. MacCMS 标准高速直连资源站（32 个，全量穿透 `.m3u8 → .ts` 验真）

| # | 站点名称 | 接口地址 | 实测状态 | # | 站点名称 | 接口地址 | 实测状态 |
| :---: | :--- | :--- | :---: | :---: | :--- | :--- | :---: |
| 5 | **牛牛影视** | `https://api.niuniuzy.me/api.php/provide/vod/` | ✅ TS 验真 | 21 | **优质影视** | `https://api.1080zyku.com/inc/apijson.php` | ✅ TS 验真 |
| 6 | **樱花影视** | `https://m3u8.apiyhzy.com/api.php/provide/vod/` | ✅ TS 验真 | 22 | **U酷主站** | `https://api.ukuapi.com/api.php/provide/vod/` | ✅ TS 验真 |
| 7 | **魔都动漫** | `https://www.mdzyapi.com/api.php/provide/vod/` | ✅ TS 验真 | 23 | **U酷影视** | `https://api.ukuapi88.com/api.php/provide/vod/` | ✅ TS 验真 |
| 8 | **最大影视** | `https://api.zuidapi.com/api.php/provide/vod/` | ✅ TS 验真 | 24 | **魔都资源** | `https://caiji.moduapi.cc/api.php/provide/vod/` | ✅ TS 验真 |
| 9 | **如意影视** | `https://cj.rycjapi.com/api.php/provide/vod/` | ✅ TS 验真 | 25 | **无尽影视** | `https://api.wujinapi.me/api.php/provide/vod/` | ✅ TS 验真 |
| 10 | **非凡影视** | `https://ffzy5.tv/api.php/provide/vod/` | ✅ TS 验真 | 26 | **无尽净源** | `https://api.wujinapi.net/api.php/provide/vod/` | ✅ TS 验真 |
| 11 | **非凡专线** | `https://cj.ffzyapi.com/api.php/provide/vod/from/ffm3u8/` | ✅ TS 验真 | 27 | **无尽资源** | `https://api.wujinapi.com/api.php/provide/vod/` | ✅ TS 验真 |
| 12 | **红牛影视** | `https://www.hongniuzy2.com/api.php/provide/vod/` | ✅ TS 验真 | 28 | **百度影视** | `https://api.apibdzy.com/api.php/provide/vod/` | ✅ TS 验真 |
| 13 | **新浪影视** | `https://api.xinlangapi.com/xinlangapi.php/provide/vod/` | ✅ TS 验真 | 29 | **量子影视** | `https://cj.lziapi.com/api.php/provide/vod/` | ✅ TS 验真 |
| 14 | **电影天堂** | `https://caiji.dyttzyapi.com/api.php/provide/vod/` | ✅ TS 验真 | 30 | **量子专线** | `https://cj.lziapi.com/api.php/provide/vod/from/lzm3u8/` | ✅ TS 验真 |
| 15 | **360影视** | `https://360zy.com/api.php/provide/vod/` | ✅ TS 验真 | 31 | **鸭鸭影视** | `https://cj.yayazy.net/api.php/provide/vod/` | ✅ TS 验真 |
| 16 | **豪华影视** | `https://hhzyapi.com/api.php/provide/vod/` | ✅ TS 验真 | 32 | **CK影视** | `https://ckzy.me/api.php/provide/vod/` | ✅ TS 验真 |
| 17 | **极速影视** | `https://jszyapi.com/api.php/provide/vod/` | ✅ TS 验真 | 33 | **爱奇艺源** | `https://iqiyizyapi.com/api.php/provide/vod/` | ✅ TS 验真 |
| 18 | **速播影视** | `https://subocaiji.com/api.php/provide/vod/` | ✅ TS 验真 | 34 | **OK影视** | `https://api.okzyw.net/api.php/provide/vod/` | ✅ TS 验真 |
| 19 | **光速影视** | `https://api.guangsuapi.com/api.php/provide/vod/` | ✅ TS 验真 | 35 | **茅台影视** | `https://caiji.maotaizy.cc/api.php/provide/vod/` | ⚠️ 可播（OCR 已自动标出含水印并降权） |
| 20 | **闪电影视** | `https://sdzyapi.com/api.php/provide/vod/` | ✅ TS 验真 | 36 | **索尼影视** | `https://suoniapi.com/api.php/provide/vod/` | ⚠️ 部分片源上游 403（自动同名秒切兜底） |

---

## ⚡ 版本与性能基准（v3.0.0）

- **ABI 分包瘦身**：针对现代 64 位设备提供轻量 `arm64-v8a` 专版（约 16 MB，相比全架构包瘦身 63%），同时提供 `armeabi-v7a` 与全架构 `universal` 包。
- **低内存占用**：OCR 识别器采用闲置 25 秒自动 `close()` 回收机制，归还 45–55 MB Native Heap，兼顾低配电视盒子。
- **并发与缓存极限**：OkHttp 24 连接池 + 96 并发 + 12 路全站测速 + 单键紧凑状态快照冷启 + 搜剧AI 详情/选集并行拉取与下一集预热 + 40 集分块选集防掉帧。

---

## 🛠️ 快速安装与编译

### 方式一：直接下载安装包
前往本仓库 [Releases](../../releases) 页面，下载最新版 `app-arm64-v8a-release.apk`（绝大多数现代手机/平板/盒子推荐，体积最小）或 `app-universal-release.apk` 直接安装。

### 方式二：从源码编译
- 环境要求：JDK 17、Android SDK 35、Gradle 8.9+
```bash
git clone https://github.com/228983641/ai-videoshell.git
cd ai-videoshell
./gradlew assembleRelease
# 编译产物位于 app/build/outputs/apk/release/
```

---

## ☕ 请作者喝杯咖啡（打赏支持）

本项目完全免费、开源且无任何商业广告。如果 **AI 影壳** 帮到了你或你的家人，欢迎打赏支持作者继续维护更新与迭代新功能 ❤️

| 微信收款码 | 微信赞赏码 | 支付宝收款码 |
| :---: | :---: | :---: |
| <img src="docs/donate/wechat_pay.png" width="210" alt="微信收款码" /> | <img src="docs/donate/wechat_reward.png" width="210" alt="微信赞赏码" /> | <img src="docs/donate/alipay.png" width="210" alt="支付宝收款码" /> |

---

## ⚠️ 免责声明

- 本项目为开源技术学习与研究项目，软件本身仅为通用页面解析与媒体播放框架，**不存储、不制作、不分发、不提供任何视频内容**。
- 文中列举的测试站点仅用于说明本框架的接口协议兼容性与实测表现，所有第三方站点内容、版权与合法性均由对应第三方网站自行负责。
- 请严格遵守当地法律法规，仅限个人学习与技术研究使用，严禁用于任何商业用途。
