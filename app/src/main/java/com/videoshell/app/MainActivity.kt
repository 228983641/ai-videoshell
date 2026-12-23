package com.videoshell.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.videoshell.app.core.ai.StoredSite
import com.videoshell.app.core.ai.VodCard
import com.videoshell.app.core.sniffer.SniffSource
import com.videoshell.app.core.sniffer.SniffedStream
import com.videoshell.app.core.sniffer.StreamType
import com.videoshell.app.ui.favorites.FavoritesScreen
import com.videoshell.app.ui.history.HistoryScreen
import com.videoshell.app.ui.home.HomeScreen
import com.videoshell.app.ui.player.NativePlayerScreen
import com.videoshell.app.ui.player.VodPlayerScreen
import com.videoshell.app.ui.settings.SettingsScreen
import com.videoshell.app.ui.theme.CinemaCoral
import com.videoshell.app.ui.theme.CinemaHairline
import com.videoshell.app.ui.theme.CinemaObsidian
import com.videoshell.app.ui.theme.CinemaSilver
import com.videoshell.app.ui.theme.WebVideoShellTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0D0F14"))
        )
        val app = application as VideoShellApp
        setContent {
            WebVideoShellTheme {
                AiVodAppRoot(app = app)
            }
        }
    }
}

private sealed interface ActivePage {
    data class VodDetailPlayer(val site: StoredSite, val card: VodCard) : ActivePage
    data class DirectHistoryPlayer(val stream: SniffedStream) : ActivePage
}

private data class NavTabItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
private fun AiVodAppRoot(app: VideoShellApp) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var activePage by remember { mutableStateOf<ActivePage?>(null) }
    val allSites by app.siteStore.sites.collectAsState()

    val navItems = remember {
        listOf(
            NavTabItem("发现", Icons.Filled.Home, Icons.Outlined.Home),
            NavTabItem("收藏", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
            NavTabItem("记录", Icons.Filled.History, Icons.Outlined.History),
            NavTabItem("设置", Icons.Filled.Settings, Icons.Outlined.Settings)
        )
    }

    when (val page = activePage) {
        is ActivePage.VodDetailPlayer -> {
            VodPlayerScreen(
                app = app,
                site = page.site,
                card = page.card,
                onBack = { activePage = null }
            )
        }

        is ActivePage.DirectHistoryPlayer -> {
            NativePlayerScreen(
                stream = page.stream,
                okHttpClient = app.okHttpClient,
                repository = app.repository,
                m3u8AdFilterEnabled = app.m3u8AdFilterEnabled,
                onBack = { activePage = null }
            )
        }

        null -> {
            val contentBody: @Composable () -> Unit = {
                when (selectedTab) {
                    0 -> HomeScreen(
                        app = app,
                        onOpenVod = { site, card ->
                            activePage = ActivePage.VodDetailPlayer(site, card)
                        }
                    )

                    1 -> FavoritesScreen(
                        app = app,
                        onOpenVod = { site, card ->
                            activePage = ActivePage.VodDetailPlayer(site, card)
                        }
                    )

                    2 -> HistoryScreen(
                        repository = app.repository,
                        onResumeHistory = { history ->
                            // 统一播放入口：优先跳回完整版 VodPlayerScreen（带选集/弹幕/跨站换源/跳过片头尾）
                            val matchedSite = allSites.firstOrNull { it.id == history.siteId }
                            if (matchedSite != null && history.vodId.isNotBlank()) {
                                val cleanTitle = history.title.substringBefore(" · ").ifBlank { history.title }
                                activePage = ActivePage.VodDetailPlayer(
                                    site = matchedSite,
                                    card = VodCard(
                                        id = history.vodId,
                                        title = cleanTitle,
                                        poster = history.poster,
                                        detailUrl = history.pageUrl,
                                        siteId = matchedSite.id
                                    )
                                )
                            } else {
                                val stream = SniffedStream(
                                    canonicalKey = history.pageKey,
                                    url = history.streamUrl,
                                    type = runCatching { StreamType.valueOf(history.streamType) }.getOrDefault(StreamType.HLS),
                                    headers = app.repository.decodeHeaders(history.headersJson),
                                    source = SniffSource.INTERCEPT,
                                    pageUrl = history.pageUrl,
                                    pageTitle = history.title
                                )
                                activePage = ActivePage.DirectHistoryPlayer(stream)
                            }
                        }
                    )

                    3 -> SettingsScreen(app = app)
                }
            }

            // 手机 / 平板 / Android TV 自适应布局：<600dp 用底栏，>=600dp 自动切左侧大屏导航轨
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaObsidian)
            ) {
                val isWideScreen = maxWidth >= 600.dp

                if (isWideScreen) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .width(76.dp)
                                .fillMaxHeight()
                                .background(Color(0xF50D0F14))
                                .statusBarsPadding()
                                .padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(22.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(CinemaCoral)
                            )
                            navItems.forEachIndexed { idx, item ->
                                val isSel = selectedTab == idx
                                val tint = if (isSel) Color.White else CinemaSilver.copy(alpha = 0.72f)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { selectedTab = idx }
                                        .padding(vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSel) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                        tint = tint,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = item.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = tint
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(width = 16.dp, height = 2.5.dp)
                                            .clip(CircleShape)
                                            .background(if (isSel) CinemaCoral else Color.Transparent)
                                    )
                                }
                            }
                        }
                        VerticalDivider(thickness = 0.5.dp, color = CinemaHairline)
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            contentBody()
                        }
                    }
                } else {
                    Scaffold(
                        containerColor = CinemaObsidian,
                        bottomBar = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xF20D0F14))
                                    .navigationBarsPadding()
                            ) {
                                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(58.dp),
                                    horizontalArrangement = Arrangement.SpaceAround,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    navItems.forEachIndexed { idx, item ->
                                        val isSel = selectedTab == idx
                                        val tint = if (isSel) Color.White else CinemaSilver.copy(alpha = 0.72f)
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) { selectedTab = idx }
                                                .padding(vertical = 6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isSel) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label,
                                                tint = tint,
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = item.label,
                                                fontSize = 10.sp,
                                                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                                color = tint
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(width = 14.dp, height = 2.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isSel) CinemaCoral else Color.Transparent)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = innerPadding.calculateBottomPadding())
                        ) {
                            contentBody()
                        }
                    }
                }
            }
        }
    }
}
