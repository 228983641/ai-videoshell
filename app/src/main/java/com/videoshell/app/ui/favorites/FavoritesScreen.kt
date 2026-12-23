package com.videoshell.app.ui.favorites

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.videoshell.app.VideoShellApp
import com.videoshell.app.core.ai.StoredSite
import com.videoshell.app.core.ai.VodCard
import com.videoshell.app.core.data.FavoriteEntity
import com.videoshell.app.ui.theme.CinemaCoral
import com.videoshell.app.ui.theme.CinemaElevated
import com.videoshell.app.ui.theme.CinemaHairline
import com.videoshell.app.ui.theme.CinemaObsidian
import com.videoshell.app.ui.theme.CinemaSilver
import com.videoshell.app.ui.theme.CinemaWhite
import kotlinx.coroutines.launch

@Composable
fun FavoritesScreen(
    app: VideoShellApp,
    onOpenVod: (StoredSite, VodCard) -> Unit
) {
    val favorites by app.repository.favorites.collectAsState(initial = emptyList())
    val sites by app.siteStore.sites.collectAsState()
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaObsidian)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "我的收藏",
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = CinemaWhite
            )
            Text(
                text = "${favorites.size} 部",
                fontSize = 13.sp,
                color = CinemaSilver
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (favorites.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(CinemaCoral.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Favorite,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                            tint = CinemaCoral
                        )
                    }
                    Text("收藏夹还是空的", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = CinemaWhite)
                    Text("在播放页点击「收藏」即可加入追剧清单", fontSize = 13.sp, color = CinemaSilver)
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val cols = when {
                    maxWidth >= 900.dp -> 6
                    maxWidth >= 600.dp -> 5
                    else -> 3
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(favorites, key = { "${it.siteId}_${it.vodId}" }) { fav ->
                        FavoriteCardItem(
                            fav = fav,
                            onClick = {
                                val site = sites.firstOrNull { it.id == fav.siteId } ?: sites.firstOrNull()
                                if (site != null) {
                                    onOpenVod(
                                        site,
                                        VodCard(
                                            id = fav.vodId,
                                            title = fav.title,
                                            poster = fav.poster,
                                            remarks = fav.remarks,
                                            detailUrl = fav.detailUrl,
                                            siteId = fav.siteId
                                        )
                                    )
                                }
                            },
                            onRemove = {
                                scope.launch {
                                    app.repository.toggleFavorite(
                                        isFav = true,
                                        siteId = fav.siteId,
                                        siteName = fav.siteName,
                                        vodId = fav.vodId,
                                        title = fav.title,
                                        poster = fav.poster,
                                        remarks = fav.remarks,
                                        detailUrl = fav.detailUrl
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteCardItem(
    fav: FavoriteEntity,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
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
                model = fav.poster,
                contentDescription = fav.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))))
            )
            Surface(
                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
                shape = RoundedCornerShape(5.dp),
                color = CinemaCoral.copy(alpha = 0.9f)
            ) {
                Text(
                    text = fav.siteName,
                    color = Color.White,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
            ) {
                Icon(Icons.Default.Close, contentDescription = "取消收藏", tint = Color.White, modifier = Modifier.size(13.dp))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = fav.title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = CinemaWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
