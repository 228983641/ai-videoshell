package com.videoshell.app.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.videoshell.app.core.data.PlayHistoryEntity
import com.videoshell.app.core.data.ShellRepository
import com.videoshell.app.ui.theme.CinemaCard
import com.videoshell.app.ui.theme.CinemaCoral
import com.videoshell.app.ui.theme.CinemaElevated
import com.videoshell.app.ui.theme.CinemaHairline
import com.videoshell.app.ui.theme.CinemaObsidian
import com.videoshell.app.ui.theme.CinemaSilver
import com.videoshell.app.ui.theme.CinemaWhite
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(
    repository: ShellRepository,
    onResumeHistory: (PlayHistoryEntity) -> Unit
) {
    val histories by repository.histories.collectAsState(initial = emptyList())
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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "观看记录",
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = CinemaWhite
            )
            if (histories.isNotEmpty()) {
                IconButton(onClick = { scope.launch { repository.clearHistory() } }) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "清空历史", tint = CinemaSilver)
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (histories.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(CinemaElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(26.dp), tint = CinemaSilver)
                    }
                    Text("暂无播放记录", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = CinemaWhite)
                    Text("观影后将自动记录断点，下次秒续播", fontSize = 13.sp, color = CinemaSilver)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(histories, key = { it.id }) { item ->
                    val progress = if (item.durationMs > 0L) {
                        (item.positionMs.toFloat() / item.durationMs).coerceIn(0f, 1f)
                    } else 0f

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.6.dp, CinemaHairline, RoundedCornerShape(14.dp))
                            .clickable { onResumeHistory(item) },
                        shape = RoundedCornerShape(14.dp),
                        color = CinemaCard
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = CinemaWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "${item.siteHost} · ${formatPos(item.positionMs)} / ${formatPos(item.durationMs)}",
                                        fontSize = 12.sp,
                                        color = CinemaSilver
                                    )
                                }
                                IconButton(onClick = { scope.launch { repository.deleteHistory(item.id) } }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "删除", tint = CinemaSilver)
                                }
                            }
                            if (progress > 0f) {
                                Spacer(modifier = Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    color = CinemaCoral,
                                    trackColor = CinemaElevated,
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatPos(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val m = sec / 60L
    val s = sec % 60L
    return "%02d:%02d".format(m, s)
}
