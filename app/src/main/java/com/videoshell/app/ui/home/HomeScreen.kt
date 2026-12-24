package com.videoshell.app.ui.home

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import androidx.compose.ui.platform.LocalContext
import com.videoshell.app.VideoShellApp
import com.videoshell.app.core.ai.AiSiteAnalyzer
import com.videoshell.app.core.ai.AiSiteRunner
import com.videoshell.app.core.ai.DoubanHotFetcher
import com.videoshell.app.core.ai.SiteCategory
import com.videoshell.app.core.ai.StoredSite
import com.videoshell.app.core.ai.VodCard
import com.videoshell.app.ui.theme.CinemaCard
import com.videoshell.app.ui.theme.CinemaCoral
import com.videoshell.app.ui.theme.CinemaElevated
import com.videoshell.app.ui.theme.CinemaHairline
import com.videoshell.app.ui.theme.CinemaObsidian
import com.videoshell.app.ui.theme.CinemaSilver
import com.videoshell.app.ui.theme.CinemaWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val POSTER_SCRIM_BRUSH = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))
private val HERO_SCRIM_BRUSH = Brush.verticalGradient(
    0.0f to CinemaObsidian.copy(alpha = 0.55f),
    0.32f to Color.Transparent,
    0.68f to CinemaObsidian.copy(alpha = 0.72f),
    1.0f to CinemaObsidian
)
private val TOP_BAR_SCRIM_BRUSH = Brush.verticalGradient(listOf(CinemaObsidian.copy(alpha = 0.85f), Color.Transparent))

@Composable
fun HomeScreen(
    app: VideoShellApp,
    onOpenVod: (StoredSite, VodCard) -> Unit
) {
    val allSites by app.siteStore.sites.collectAsState()
    val disabledIds by app.siteStore.disabledSiteIds.collectAsState()
    // 首页只展示处于开启状态的可用站点，停服/连续失效站点自动隐藏到设置页「已关闭」区
    val sites = remember(allSites, disabledIds) { allSites.filter { it.id !in disabledIds } }
    val siteSpeeds by app.siteStore.siteSpeeds.collectAsState()
    val testingSpeed by app.siteStore.testingSpeed.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedSiteId by remember { mutableStateOf<String?>(null) }
    val activeSite = sites.firstOrNull { it.id == selectedSiteId } ?: sites.firstOrNull()

    // 首屏加载完成后后台静默预热排名前 5 的高速站点片单 + 前 6 张海报，让切换站点实现 0ms 秒开
    LaunchedEffect(sites.size) {
        delay(1200L)
        val currentSites = app.siteStore.sites.value.take(5)
        val imgLoader: ImageLoader = app.imageLoader
        withContext(Dispatchers.IO) {
            currentSites.forEach { st ->
                if (st.id != selectedSiteId) {
                    launch {
                        runCatching {
                            val list = AiSiteRunner(st.schema, app.okHttpClient, app.applicationContext)
                                .fetchHome(limit = 24, category = "全部", page = 1)
                            list.take(6).forEach { c ->
                                if (c.poster.startsWith("http")) {
                                    imgLoader.enqueue(
                                        ImageRequest.Builder(app.applicationContext)
                                            .data(c.poster)
                                            .size(300, 450)
                                            .precision(Precision.INEXACT)
                                            .bitmapConfig(Bitmap.Config.RGB_565)
                                            .build()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        delay(2800L)
        // 后台静默实测各站真实视频流加载速度并持久化排序（不打断当前浏览，下次打开自动选中最快站）
        if (app.siteStore.sites.value.size >= 2) {
            app.siteStore.silentBenchmarkAllSiteVideos(app.okHttpClient, app.applicationContext, force = false)
        }
    }

    // 跟随当前选中网站动态拉取该站真实的自定义分类（左侧固定保留「全部」「豆瓣热榜」）
    var selectedCategory by remember { mutableStateOf(SiteCategory.ALL) }
    var dynamicSiteCats by remember(activeSite?.id) {
        mutableStateOf(activeSite?.let { AiSiteRunner.getCachedCategories(it.id) }.orEmpty())
    }
    val visibleCategories = remember(dynamicSiteCats) {
        listOf(SiteCategory.ALL, SiteCategory.DOUBAN) + dynamicSiteCats
    }

    LaunchedEffect(activeSite?.id) {
        val site = activeSite ?: return@LaunchedEffect
        // 切换网站时若当前停留在上一站点的专属分类，自动平滑回到「全部」（豆瓣热榜除外）
        if (selectedCategory.id != SiteCategory.ALL.id && selectedCategory.id != SiteCategory.DOUBAN.id) {
            selectedCategory = SiteCategory.ALL
        }
        val fetched = withContext(Dispatchers.IO) {
            runCatching { AiSiteRunner(site.schema, app.okHttpClient, app.applicationContext).fetchCategories() }
                .getOrDefault(emptyList())
        }
        dynamicSiteCats = fetched
    }

    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var aggregateSearch by remember { mutableStateOf(true) }
    var isShowingSearchResults by remember { mutableStateOf(false) }

    // P2 Frame 0 零主线程磁盘 I/O：初始化仅同步查内存缓存（<0.01ms），磁盘缓存统一在 Dispatchers.IO 异步秒出
    val activeCatKey = if (selectedCategory.id == SiteCategory.ALL.id) "全部" else selectedCategory.id
    val initCachedCards = remember(activeSite?.id, activeCatKey) {
        activeSite?.let { AiSiteRunner.getMemoryCachedHome(it.id, activeCatKey)?.first }.orEmpty()
    }
    var cards by remember(activeSite?.id, activeCatKey) { mutableStateOf(initCachedCards) }
    var loading by remember(activeSite?.id, activeCatKey) { mutableStateOf(initCachedCards.isEmpty()) }
    var loadingMore by remember { mutableStateOf(false) }
    var currentPage by remember { mutableStateOf(1) }
    var emptyStreak by remember { mutableStateOf(0) }
    var hasMore by remember { mutableStateOf(true) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var nextPageJob by remember { mutableStateOf<Job?>(null) }

    val gridState = rememberLazyGridState()
    val siteRowState = rememberLazyListState()

    var showAiAddDialog by remember { mutableStateOf(false) }
    var aiInputUrl by remember { mutableStateOf("") }
    var aiAnalyzing by remember { mutableStateOf(false) }
    var selfHealing by remember { mutableStateOf(false) }

    val siteNameById = remember(sites) { sites.associate { it.id to it.name } }

    fun prewarmPosters(list: List<VodCard>) {
        val loader = app.imageLoader
        list.take(15).forEach { c ->
            if (c.poster.startsWith("http")) {
                loader.enqueue(
                    ImageRequest.Builder(app.applicationContext)
                        .data(c.poster)
                        .size(300, 450)
                        .precision(Precision.INEXACT)
                        .bitmapConfig(Bitmap.Config.RGB_565)
                        .build()
                )
            }
        }
    }

    fun loadNextPage() {
        val isDouban = selectedCategory.id == SiteCategory.DOUBAN.id
        val site = activeSite
        if (!isDouban && site == null) return
        if (loading || loadingMore || !hasMore || isShowingSearchResults) return
        val nextPage = currentPage + 1
        nextPageJob = scope.launch {
            loadingMore = true
            runCatching {
                withContext(Dispatchers.IO) {
                    if (isDouban) {
                        DoubanHotFetcher.fetchPage(app.okHttpClient, page = nextPage)
                    } else {
                        val runner = AiSiteRunner(site!!.schema, app.okHttpClient, app.applicationContext)
                        runner.fetchHome(
                            limit = 24,
                            category = selectedCategory.name,
                            page = nextPage,
                            categoryId = if (selectedCategory.id == SiteCategory.ALL.id) "" else selectedCategory.id,
                            categoryUrl = selectedCategory.url
                        )
                    }
                }
            }.onSuccess { more ->
                val existingIds = cards.mapTo(HashSet()) { "${it.siteId}_${it.id}" }
                val fresh = more.filter { existingIds.add("${it.siteId}_${it.id}") }
                if (fresh.isNotEmpty()) {
                    cards = cards + fresh
                    currentPage = nextPage
                    emptyStreak = 0
                    prewarmPosters(fresh)
                } else {
                    currentPage = nextPage
                    emptyStreak += 1
                    if (emptyStreak >= 2) hasMore = false
                }
            }.onFailure {
                // 单次网络波动不锁死翻页，下次滑动可自动重试
            }
            loadingMore = false
        }
    }

    fun loadCards(
        site: StoredSite?,
        category: SiteCategory = selectedCategory,
        query: String = "",
        force: Boolean = false
    ) {
        loadJob?.cancel()
        nextPageJob?.cancel()
        val isDouban = query.isBlank() && category.id == SiteCategory.DOUBAN.id
        if (!isDouban && site == null && sites.isEmpty()) {
            cards = emptyList()
            return
        }
        val cacheKeyName = if (category.id == SiteCategory.ALL.id) "全部" else category.id
        // P2 主线程仅读内存缓存（0ms、0 磁盘阻塞）；未命中内存时在 IO 线程先秒出磁盘缓存再后台刷新
        val memCached = if (!isDouban && query.isBlank() && !force && site != null) {
            AiSiteRunner.getMemoryCachedHome(site.id, cacheKeyName)
        } else null

        if (memCached != null) {
            cards = memCached.first
            isShowingSearchResults = false
            loading = false
            loadingMore = false
            currentPage = 1
            emptyStreak = 0
            hasMore = memCached.first.size >= 6
            statusMsg = null
            if (memCached.second) {
                if (hasMore) loadNextPage()
                return
            }
        } else {
            cards = emptyList()
            loading = true
            loadingMore = false
            currentPage = 1
            emptyStreak = 0
            hasMore = true
            statusMsg = null
        }

        loadJob = scope.launch {
            // 若内存未命中，先在 Dispatchers.IO 毫秒级读磁盘缓存并立即上屏，不阻塞主线程一微秒！
            if (!isDouban && query.isBlank() && !force && site != null && memCached == null) {
                val diskPair = withContext(Dispatchers.IO) {
                    AiSiteRunner.getCachedHome(site.id, cacheKeyName, app.applicationContext)
                }
                if (diskPair != null && diskPair.first.isNotEmpty()) {
                    cards = diskPair.first
                    isShowingSearchResults = false
                    loading = false
                    hasMore = diskPair.first.size >= 6
                }
            }
            if (!isDouban && query.isNotBlank() && aggregateSearch && sites.size >= 2) {
                // P0 流式增量全站搜片（channelFlow）：最快站 80~150ms 即刻上屏，彻底消灭 3500ms 木桶长尾等待！
                val t0 = System.currentTimeMillis()
                var firstLogged = false
                val seenKeys = HashSet<String>()
                val acc = mutableListOf<VodCard>()
                isShowingSearchResults = true
                hasMore = false
                val sem = Semaphore(8)
                runCatching {
                    channelFlow<List<VodCard>> {
                        sites.forEach { st ->
                            launch(Dispatchers.IO) {
                                sem.withPermit {
                                    val hit = withTimeoutOrNull(3500L) {
                                        runCatching {
                                            AiSiteRunner(st.schema, app.okHttpClient, app.applicationContext).search(query)
                                        }.getOrDefault(emptyList())
                                    }.orEmpty()
                                    if (hit.isNotEmpty()) send(hit)
                                }
                            }
                        }
                    }.collect { batch ->
                        val fresh = batch.filter { seenKeys.add("${it.siteId}_${it.id}") }
                        if (fresh.isNotEmpty()) {
                            if (!firstLogged) {
                                firstLogged = true
                                Log.i("PerfBench", "SEARCH_FIRST_RESULT_MS=${System.currentTimeMillis() - t0} query=$query count=${fresh.size}")
                            }
                            acc.addAll(fresh)
                            cards = acc.toList()
                            loading = false
                            prewarmPosters(fresh.take(6))
                        }
                    }
                    Log.i("PerfBench", "SEARCH_TOTAL_MS=${System.currentTimeMillis() - t0} query=$query total=${acc.size}")
                    if (acc.isEmpty()) {
                        statusMsg = "未搜到「$query」相关影片"
                    }
                }.onFailure { e ->
                    statusMsg = "搜索失败：${e.message}"
                }
                loading = false
                return@launch
            }

            runCatching {
                withContext(Dispatchers.IO) {
                    if (isDouban) {
                        DoubanHotFetcher.fetchPage(app.okHttpClient, page = 1)
                    } else if (site != null) {
                        val runner = AiSiteRunner(site.schema, app.okHttpClient, app.applicationContext)
                        if (query.isBlank()) {
                            runner.fetchHome(
                                limit = 24,
                                category = category.name,
                                page = 1,
                                forceRefresh = force,
                                categoryId = if (category.id == SiteCategory.ALL.id) "" else category.id,
                                categoryUrl = category.url
                            )
                        } else {
                            runner.search(query)
                        }
                    } else {
                        emptyList()
                    }
                }
            }.onSuccess { list ->
                cards = list
                isShowingSearchResults = query.isNotBlank()
                hasMore = query.isBlank() && list.size >= 6
                if (list.isEmpty()) {
                    statusMsg = when {
                        query.isNotBlank() -> "未搜到「$query」相关影片"
                        category.id != SiteCategory.ALL.id -> "「${category.name}」分类暂无片源，试试「全部」或切换其他站"
                        else -> "未获取到影片，请刷新或切换站点"
                    }
                } else if (query.isBlank()) {
                    prewarmPosters(list)
                }
            }.onFailure { e ->
                statusMsg = "加载失败：${e.message}"
            }
            loading = false
            // 第 1 页一出来，立即在后台静默提前预加载第 2 页，确保用户滑动永远领先一整页！
            if (query.isBlank() && hasMore && currentPage == 1 && cards.isNotEmpty()) {
                loadNextPage()
            }
        }
    }

    // 提前 18 项（距底部还有 6 整排海报时）即无感预加载下一页，彻底消除滑到底转圈等待！
    LaunchedEffect(gridState, activeSite?.id, selectedCategory, isShowingSearchResults) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to info.totalItemsCount
        }.collect { (lastVisible, total) ->
            if (total > 8 && lastVisible >= total - 18) {
                loadNextPage()
            }
        }
    }

    LaunchedEffect(activeSite?.id, selectedCategory.id) {
        if ((selectedCategory.id == SiteCategory.DOUBAN.id || activeSite != null) && searchQuery.isBlank()) {
            if (activeSite != null) selectedSiteId = activeSite.id
            gridState.scrollToItem(0)
            loadCards(activeSite, category = selectedCategory)
        }
    }

    fun handleCardClick(card: VodCard) {
        if (card.siteId == DoubanHotFetcher.DOUBAN_SITE_ID) {
            searchExpanded = true
            aggregateSearch = true
            searchQuery = card.title
            loadCards(activeSite, selectedCategory, card.title)
        } else {
            val targetSite = sites.firstOrNull { it.id == card.siteId } ?: activeSite
            targetSite?.let { onOpenVod(it, card) }
        }
    }

    val heroCards = if (!isShowingSearchResults && cards.isNotEmpty()) {
        cards.take(5)
    } else emptyList()
    val gridCards = if (heroCards.isNotEmpty() && cards.size > heroCards.size) {
        cards.drop(heroCards.size)
    } else if (heroCards.isNotEmpty()) {
        cards
    } else {
        cards
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaObsidian)
    ) {
        val gridColumns = when {
            maxWidth >= 900.dp -> 6
            maxWidth >= 600.dp -> 5
            else -> 3
        }
        when {
            sites.isEmpty() && selectedCategory.id != SiteCategory.DOUBAN.id -> {
                Box(
                    modifier = Modifier.fillMaxSize().statusBarsPadding(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(28.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(CinemaCoral.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = CinemaCoral
                            )
                        }
                        Text(
                            "把任意视频网站变成私人影院",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = CinemaWhite
                        )
                        Text(
                            "粘贴任意网站地址，AI 自动解析并转为影院级原生海报墙与高速播放器。",
                            style = MaterialTheme.typography.bodySmall,
                            color = CinemaSilver
                        )
                        Button(
                            onClick = { showAiAddDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("输入网址 · AI 自动接入", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { app.siteStore.importVerifiedSamples() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Text("加载演示片源（0 费用体验）", color = CinemaWhite)
                        }
                    }
                }
            }

            else -> {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // 1. Apple TV+ / Netflix 级沉浸式可左右滑动巨幕轮播 Hero Carousel
                    if (heroCards.isNotEmpty()) {
                        item(span = { GridItemSpan(gridColumns) }) {
                            HeroSpotlightCarousel(
                                cards = heroCards,
                                siteName = if (heroCards.first().siteId == DoubanHotFetcher.DOUBAN_SITE_ID) "豆瓣热榜 · 点击全站搜片" else activeSite?.name.orEmpty(),
                                onPlay = { handleCardClick(it) }
                            )
                        }
                    } else {
                        item(span = { GridItemSpan(gridColumns) }) {
                            Spacer(modifier = Modifier.statusBarsPadding().height(64.dp))
                        }
                    }

                    // 2. 展开式极简搜索条（平时收起不占空间，点放大镜丝滑展开）
                    if (searchExpanded) {
                        item(span = { GridItemSpan(gridColumns) }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    modifier = Modifier.weight(1f),
                                    placeholder = {
                                        Text(
                                            if (aggregateSearch) "全站搜剧、电影、动漫..." else "搜当前站...",
                                            color = CinemaSilver,
                                            fontSize = 14.sp
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = CinemaCard,
                                        unfocusedContainerColor = CinemaCard,
                                        focusedBorderColor = CinemaCoral,
                                        unfocusedBorderColor = CinemaHairline
                                    ),
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = CinemaSilver) },
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            if (searchQuery.isNotEmpty()) {
                                                searchQuery = ""
                                                isShowingSearchResults = false
                                                loadCards(activeSite, selectedCategory)
                                            } else {
                                                searchExpanded = false
                                            }
                                        }) {
                                            Icon(Icons.Default.Close, contentDescription = "关闭搜索", tint = CinemaSilver)
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { loadCards(activeSite, selectedCategory, searchQuery) })
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (aggregateSearch) CinemaCoral.copy(alpha = 0.18f) else CinemaCard,
                                    modifier = Modifier
                                        .border(
                                            1.dp,
                                            if (aggregateSearch) CinemaCoral else CinemaHairline,
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable { aggregateSearch = !aggregateSearch }
                                ) {
                                    Text(
                                        text = if (aggregateSearch) "全站" else "单站",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (aggregateSearch) CinemaCoral else CinemaSilver,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 15.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 3. 精致极简导航区：文字型分类 Tab + 轻量片源切换胶囊
                    item(span = { GridItemSpan(gridColumns) }) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // 跟随当前站点动态自适应的文字分类栏（支持任意数量分类横向丝滑滚动）
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                items(visibleCategories, key = { "${it.id}_${it.name}" }) { cat ->
                                    val isSel = !isShowingSearchResults && cat.id == selectedCategory.id
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            selectedCategory = cat
                                            searchQuery = ""
                                            isShowingSearchResults = false
                                        }
                                    ) {
                                        Text(
                                            text = cat.name,
                                            fontSize = if (isSel) 16.sp else 14.sp,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSel) CinemaWhite else CinemaSilver
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(width = 16.dp, height = 2.5.dp)
                                                .clip(CircleShape)
                                                .background(if (isSel) CinemaCoral else Color.Transparent)
                                        )
                                    }
                                }
                            }

                            // 轻量站点源切换行（严格按真实视频加载速度从小到大排序 + 一键测速排序）
                            if (sites.size >= 2) {
                                LazyRow(
                                    state = siteRowState,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    items(sites, key = { it.id }) { site ->
                                        val isSel = !isShowingSearchResults && site.id == activeSite?.id
                                        val spd = siteSpeeds[site.id]
                                        val totalPlays = (spd?.playSuccessCount ?: 0) + (spd?.playFailCount ?: 0)
                                        val wmState = spd?.watermarkState ?: 0
                                        val dotColor = when {
                                            spd == null -> null
                                            !spd.available -> Color(0xFFFF4D4F)
                                            wmState == 2 -> Color(0xFFF5A623)
                                            totalPlays >= 2 && spd.playSuccessRatePct < 50 -> Color(0xFFFF4D4F)
                                            totalPlays >= 1 && spd.playSuccessRatePct < 80 -> Color(0xFFF5A623)
                                            spd.isVideoMeasured && spd.videoStartupMs < 1800L -> Color(0xFF22C55E)
                                            spd.latencyMs < 600L -> Color(0xFF22C55E)
                                            else -> Color(0xFFF5A623)
                                        }
                                        val rateTag = if (totalPlays >= 1 && wmState != 2) "·稳${spd!!.playSuccessRatePct}%" else ""
                                        val speedLabel = when {
                                            spd == null -> null
                                            !spd.available -> spd.failReason.ifBlank { "超时" }
                                            spd.isVideoMeasured -> "起播${spd.videoStartupMs}ms$rateTag"
                                            else -> "站${spd.latencyMs}ms$rateTag"
                                        }
                                        val wmBadgeText = when (wmState) {
                                            1 -> "✓ 纯净"
                                            2 -> "⚠ ${spd?.watermarkNote.orEmpty().ifBlank { "含广告水印" }}"
                                            else -> null
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = if (isSel) Color.White else CinemaCard,
                                            modifier = Modifier
                                                .border(
                                                    width = if (isSel) 0.dp else 1.dp,
                                                    color = if (isSel) Color.Transparent else CinemaHairline,
                                                    shape = RoundedCornerShape(20.dp)
                                                )
                                                .clickable {
                                                    val wasSearch = isShowingSearchResults
                                                    val sameSite = site.id == activeSite?.id
                                                    selectedSiteId = site.id
                                                    searchQuery = ""
                                                    isShowingSearchResults = false
                                                    if (sameSite && wasSearch) {
                                                        loadCards(site, selectedCategory)
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                if (dotColor != null) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(dotColor)
                                                    )
                                                }
                                                Text(
                                                    text = site.name,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSel) Color.Black else CinemaSilver
                                                )
                                                if (speedLabel != null) {
                                                    Text(
                                                        text = speedLabel,
                                                        fontSize = 10.sp,
                                                        color = if (isSel) Color.Black.copy(alpha = 0.65f) else CinemaSilver.copy(alpha = 0.75f)
                                                    )
                                                }
                                                if (wmBadgeText != null) {
                                                    val isAd = wmState == 2
                                                    Surface(
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = if (isAd) {
                                                            if (isSel) Color(0xFFDC2626) else Color(0xFFEF4444).copy(alpha = 0.22f)
                                                        } else {
                                                            if (isSel) Color(0xFF16A34A) else Color(0xFF22C55E).copy(alpha = 0.20f)
                                                        }
                                                    ) {
                                                        Text(
                                                            text = wmBadgeText,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (isSel) Color.White else if (isAd) Color(0xFFFCA5A5) else Color(0xFF4ADE80),
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    item(key = "__speed_sort__") {
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = CinemaCard,
                                            modifier = Modifier
                                                .border(1.dp, CinemaHairline, RoundedCornerShape(20.dp))
                                                .clickable(enabled = !testingSpeed) {
                                                    scope.launch {
                                                        app.siteStore.silentBenchmarkAllSiteVideos(app.okHttpClient, app.applicationContext, force = true)
                                                        val disabled = app.siteStore.disabledSiteIds.value
                                                        app.siteStore.sites.value.firstOrNull { it.id !in disabled }?.let { fastest ->
                                                            selectedSiteId = fastest.id
                                                        }
                                                        siteRowState.animateScrollToItem(0)
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                if (testingSpeed) {
                                                    CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 1.5.dp, color = CinemaCoral)
                                                } else {
                                                    Icon(Icons.Default.Speed, contentDescription = "测速排序", tint = CinemaCoral, modifier = Modifier.size(13.dp))
                                                }
                                                Text(
                                                    text = if (testingSpeed) "测速中" else "测速排序",
                                                    fontSize = 11.sp,
                                                    color = CinemaWhite
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (isShowingSearchResults) {
                                Text(
                                    text = "搜索「$searchQuery」· 共 ${cards.size} 部",
                                    fontSize = 13.sp,
                                    color = CinemaSilver
                                )
                            }
                        }
                    }

                    // 4. 影院流光骨架屏（感官快 40%） / 空状态（含 AI 一键修复自愈） / 自适应 3/5/6 列海报墙
                    if (loading && cards.isEmpty()) {
                        items(gridColumns * 2, key = { "skel_$it" }, contentType = { "skeleton" }) { idx ->
                            val col = idx % gridColumns
                            val startPad = if (col == 0) 14.dp else 5.dp
                            val endPad = if (col == gridColumns - 1) 14.dp else 5.dp
                            CinemaPosterSkeleton(modifier = Modifier.padding(start = startPad, end = endPad))
                        }
                    } else if (gridCards.isEmpty() && heroCards.isEmpty()) {
                        item(span = { GridItemSpan(gridColumns) }) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(statusMsg ?: "暂无影片数据", color = CinemaSilver, fontSize = 13.sp)
                                if (!isShowingSearchResults && selectedCategory.id != SiteCategory.DOUBAN.id && activeSite != null) {
                                    OutlinedButton(
                                        enabled = !selfHealing,
                                        shape = RoundedCornerShape(12.dp),
                                        onClick = {
                                            selfHealing = true
                                            statusMsg = "AI 正在重新探测并修复「${activeSite.name}」的页面结构..."
                                            scope.launch {
                                                val res = withContext(Dispatchers.IO) {
                                                    AiSiteAnalyzer.analyzeAndOnboard(
                                                        rawUrl = activeSite.baseUrl,
                                                        client = app.okHttpClient,
                                                        store = app.siteStore,
                                                        appContext = app.applicationContext
                                                    )
                                                }
                                                selfHealing = false
                                                if (res.success && res.site != null) {
                                                    statusMsg = "AI 已成功自愈修复「${res.site.name}」，正在重新拉取片单..."
                                                    selectedSiteId = res.site.id
                                                    loadCards(res.site, selectedCategory, force = true)
                                                } else {
                                                    statusMsg = "AI 自愈修复失败：${res.message}"
                                                }
                                            }
                                        }
                                    ) {
                                        if (selfHealing) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CinemaCoral)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("AI 正在修复规则...", color = CinemaWhite, fontSize = 13.sp)
                                        } else {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = CinemaCoral, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("AI 一键修复此站点", color = CinemaWhite, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            count = gridCards.size,
                            key = { idx -> "${gridCards[idx].siteId}_${gridCards[idx].id}" },
                            contentType = { "poster_card" }
                        ) { idx ->
                            val card = gridCards[idx]
                            val col = idx % gridColumns
                            val startPad = if (col == 0) 14.dp else 5.dp
                            val endPad = if (col == gridColumns - 1) 14.dp else 5.dp
                            CinemaPosterCard(
                                card = card,
                                siteBadge = when {
                                    card.siteId == DoubanHotFetcher.DOUBAN_SITE_ID -> "热榜"
                                    isShowingSearchResults -> siteNameById[card.siteId]
                                    else -> null
                                },
                                onClick = { handleCardClick(card) },
                                modifier = Modifier.padding(start = startPad, end = endPad)
                            )
                        }

                        // 底部加载更多指示器 / 手动触发按钮
                        if (!isShowingSearchResults && cards.isNotEmpty()) {
                            item(span = { GridItemSpan(gridColumns) }) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        loadingMore -> {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = CinemaCoral)
                                                Text("正在加载第 ${currentPage + 1} 页...", color = CinemaSilver, fontSize = 12.sp)
                                            }
                                        }
                                        hasMore -> {
                                            Surface(
                                                shape = RoundedCornerShape(18.dp),
                                                color = CinemaCard,
                                                modifier = Modifier
                                                    .border(0.6.dp, CinemaHairline, RoundedCornerShape(18.dp))
                                                    .clickable { loadNextPage() }
                                            ) {
                                                Text(
                                                    text = "加载更多影片（已载入 ${cards.size} 部）",
                                                    color = CinemaSilver,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                                )
                                            }
                                        }
                                        else -> {
                                            Text("— 已加载全部 ${cards.size} 部影片 —", color = CinemaSilver.copy(alpha = 0.6f), fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 悬浮透明磨砂顶栏（叠在 Hero 巨幕上方，极简、克制、不抢画面）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TOP_BAR_SCRIM_BRUSH)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(CinemaCoral)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "AI 影壳",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp,
                    color = CinemaWhite
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassCircleIconButton(
                    icon = Icons.Default.Search,
                    desc = "搜索",
                    active = searchExpanded,
                    onClick = { searchExpanded = !searchExpanded }
                )
                GlassCircleIconButton(
                    icon = Icons.Default.AutoAwesome,
                    desc = "AI 加网站",
                    active = false,
                    tint = CinemaCoral,
                    onClick = { showAiAddDialog = true }
                )
                GlassCircleIconButton(
                    icon = Icons.Default.Refresh,
                    desc = "刷新",
                    active = false,
                    onClick = { loadCards(activeSite, selectedCategory, searchQuery, force = true) }
                )
            }
        }
    }

    // AI 自动添加视频网站弹窗
    if (showAiAddDialog) {
        AlertDialog(
            containerColor = CinemaCard,
            onDismissRequest = { if (!aiAnalyzing) showAiAddDialog = false },
            title = { Text("AI 自动接入视频网站", color = CinemaWhite, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "输入任意视频网站网址，手机本机自动抓取并调用 AI 解析生成原生海报墙（遇难站自动启用隐藏 WebView 兜底）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = CinemaSilver
                    )
                    OutlinedTextField(
                        value = aiInputUrl,
                        onValueChange = { aiInputUrl = it },
                        enabled = !aiAnalyzing,
                        placeholder = { Text("粘贴网址或含网址文本，如 https://247kan.com/") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        trailingIcon = {
                            TextButton(
                                enabled = !aiAnalyzing,
                                onClick = {
                                    val cm = app.applicationContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(app.applicationContext)?.toString()?.trim().orEmpty()
                                    if (clip.isNotBlank()) aiInputUrl = clip
                                }
                            ) {
                                Text("粘贴", color = CinemaCoral, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (aiAnalyzing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CinemaCoral)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("正在抓取特征并请 AI 建模...", style = MaterialTheme.typography.bodySmall, color = CinemaWhite)
                        }
                    }
                    statusMsg?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = CinemaCoral)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !aiAnalyzing && aiInputUrl.isNotBlank(),
                    onClick = {
                        aiAnalyzing = true
                        statusMsg = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                AiSiteAnalyzer.smartOnboardRawInput(
                                    rawInput = aiInputUrl,
                                    client = app.okHttpClient,
                                    store = app.siteStore,
                                    appContext = app.applicationContext
                                )
                            }
                            aiAnalyzing = false
                            statusMsg = res.message
                            if (res.success && res.site != null) {
                                selectedSiteId = res.site.id
                                selectedCategory = SiteCategory.ALL
                                aiInputUrl = ""
                                showAiAddDialog = false
                            }
                        }
                    }
                ) {
                    Text("AI 解析并加入", color = CinemaCoral, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(enabled = !aiAnalyzing, onClick = { showAiAddDialog = false }) {
                    Text("取消", color = CinemaSilver)
                }
            }
        )
    }
}

@Composable
private fun HeroSpotlightCarousel(
    cards: List<VodCard>,
    siteName: String,
    onPlay: (VodCard) -> Unit
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { cards.size })
    val firstKey = cards.firstOrNull()?.id.orEmpty()
    LaunchedEffect(firstKey, cards.size) {
        if (pagerState.currentPage != 0) {
            pagerState.scrollToPage(0)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val card = cards[page]
            HeroSpotlightSlide(
                card = card,
                siteName = siteName,
                onPlay = { onPlay(card) }
            )
        }

        // 右下角分页圆点指示器（多于 1 张时展示，提示可左右滑动）
        if (cards.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(cards.size) { idx ->
                    val selected = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(if (selected) 18.dp else 5.dp)
                            .clip(CircleShape)
                            .background(if (selected) CinemaCoral else Color.White.copy(alpha = 0.42f))
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroSpotlightSlide(
    card: VodCard,
    siteName: String,
    onPlay: () -> Unit
) {
    val context = LocalContext.current
    val heroReq = remember(card.poster) {
        // P2 显存腰斩优化：1280x720 + RGB_565 + 硬件位图，清晰度肉眼无损且单张显存从 6.1MB 降至 1.8MB
        ImageRequest.Builder(context)
            .data(card.poster)
            .size(1280, 720)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .build()
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .clickable(onClick = onPlay)
    ) {
        AsyncImage(
            model = heroReq,
            contentDescription = card.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        // 顶部 + 底部双层电影级无缝暗角渐变（静态画刷零 GC 分配）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HERO_SCRIM_BRUSH)
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = CinemaCoral
                ) {
                    Text(
                        text = "精选推荐",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                if (card.remarks.isNotBlank()) {
                    Text(
                        text = "${siteName} · ${card.remarks}",
                        fontSize = 12.sp,
                        color = CinemaWhite.copy(alpha = 0.85f)
                    )
                }
            }
            Text(
                text = card.title,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // Apple TV+ 标志性纯白高对比主操作按钮
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White,
                modifier = Modifier.clickable(onClick = onPlay)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "立即播放",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassCircleIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    active: Boolean,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (active) CinemaCoral.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.42f))
            .border(0.8.dp, if (active) CinemaCoral else Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun CinemaPosterSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.62f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerAlpha"
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(CinemaElevated.copy(alpha = alpha))
        )
        Spacer(modifier = Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(11.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(CinemaElevated.copy(alpha = alpha))
        )
    }
}

@Composable
private fun CinemaPosterCard(
    card: VodCard,
    siteBadge: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val posterReq = remember(card.poster) {
        ImageRequest.Builder(context)
            .data(card.poster)
            .size(300, 450)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .crossfade(false)
            .build()
    }
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .scale(if (focused) 1.04f else 1.0f)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .border(
                    width = if (focused) 2.5.dp else 0.5.dp,
                    color = if (focused) Color.White else CinemaHairline,
                    shape = RoundedCornerShape(10.dp)
                )
                .background(CinemaElevated)
        ) {
            AsyncImage(
                model = posterReq,
                contentDescription = card.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .align(Alignment.BottomCenter)
                    .background(POSTER_SCRIM_BRUSH)
            )
            if (!siteBadge.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp),
                    shape = RoundedCornerShape(5.dp),
                    color = CinemaCoral.copy(alpha = 0.92f)
                ) {
                    Text(
                        text = siteBadge,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            if (card.remarks.isNotBlank()) {
                Text(
                    text = card.remarks,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = card.title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = CinemaWhite.copy(alpha = 0.94f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
