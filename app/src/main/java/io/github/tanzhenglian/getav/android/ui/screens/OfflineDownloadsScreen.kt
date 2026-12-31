package io.github.tanzhenglian.getav.android.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tanzhenglian.getav.android.data.OfflineDownloadManager
import io.github.tanzhenglian.getav.android.data.OfflineDownloadStatus
import io.github.tanzhenglian.getav.android.data.OfflineMovieRecord
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.ui.components.EmptyStateView
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import kotlin.math.roundToInt

private val OfflineGreen = Color(0xFF4ADE80)
private val OfflineOrange = Color(0xFFFB923C)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineDownloadsScreen(
    onBack: () -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val context = LocalContext.current
    val manager = remember(context) { OfflineDownloadManager.getInstance(context) }
    val records by manager.records.collectAsState()

    var confirmDeleteAll by remember { mutableStateOf(false) }
    var pendingDeleteRecord by remember { mutableStateOf<OfflineMovieRecord?>(null) }

    val totalBytes = remember(records) { records.sumOf { it.downloadedBytes } }
    val formattedTotal = remember(totalBytes) { Formatter.formatFileSize(context, totalBytes) }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                title = { Text("离线缓存", fontWeight = FontWeight.Bold) },
                actions = {
                    if (records.isNotEmpty()) {
                        TextButton(onClick = { confirmDeleteAll = true }) {
                            Text("全部删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (records.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                EmptyStateView(
                    icon = Icons.Default.DownloadForOffline,
                    title = "暂无离线缓存",
                    description = "在观看记录或影片详情页点击「离线缓存」，下载完成后即可断网流畅播放。"
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "header") {
                    Text(
                        text = "已缓存影片（共 $formattedTotal）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                item(key = "card_list") {
                    Surface(
                        color = InkCard,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            records.forEachIndexed { idx, rec ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        color = SubtleBorder,
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    )
                                }
                                OfflineRecordRow(
                                    record = rec,
                                    formattedSize = Formatter.formatFileSize(context, rec.downloadedBytes),
                                    onOpen = { onOpenDetail(rec.film) },
                                    onPause = { manager.pause(rec.id) },
                                    onResume = { manager.resume(rec.id) },
                                    onRequestDelete = { pendingDeleteRecord = rec }
                                )
                            }
                        }
                    }
                }

                item(key = "footer") {
                    Text(
                        text = "离线缓存独立保存，不会被视频播放临时缓存自动清理；下载过程需保持应用在前台，中断后支持断点续传。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("删除全部离线影片？") },
            text = { Text("将清空所有已下载的离线影片释放存储空间，不影响收藏和观看记录。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteAll = false
                    manager.deleteAll()
                }) {
                    Text("全部删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) { Text("取消") }
            }
        )
    }

    pendingDeleteRecord?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRecord = null },
            title = { Text("删除离线影片？") },
            text = { Text("将删除《${target.film.code}》的本地离线文件，不影响收藏和观看记录。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteRecord = null
                    manager.delete(target.id)
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecord = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun OfflineRecordRow(
    record: OfflineMovieRecord,
    formattedSize: String,
    onOpen: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val pct = (record.progress * 100f).roundToInt()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = record.film.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = record.film.code,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = Rose
                )
                Text(
                    text = record.qualityLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
                Text(
                    text = formattedSize,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            when (record.status) {
                OfflineDownloadStatus.COMPLETED -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = OfflineGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "已缓存 · 离线可播",
                            fontSize = 12.sp,
                            color = OfflineGreen
                        )
                    }
                }
                OfflineDownloadStatus.DOWNLOADING -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { record.progress },
                            color = Rose,
                            trackColor = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                        Text(
                            text = if (record.totalSegments > 0) {
                                "下载中 $pct%（${record.completedSegments}/${record.totalSegments} 片）"
                            } else {
                                "正在解析播放列表..."
                            },
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OfflineDownloadStatus.PAUSED -> {
                    Text(
                        text = record.errorMessage ?: "已暂停 $pct%（${record.completedSegments}/${record.totalSegments} 片）",
                        fontSize = 12.sp,
                        color = OfflineOrange,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OfflineDownloadStatus.FAILED -> {
                    Text(
                        text = record.errorMessage ?: "下载失败，点右侧重试",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            when (record.status) {
                OfflineDownloadStatus.COMPLETED -> {
                    IconButton(onClick = onOpen) {
                        Icon(
                            imageVector = Icons.Default.PlayCircle,
                            contentDescription = "离线播放",
                            tint = Rose,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                OfflineDownloadStatus.DOWNLOADING -> {
                    IconButton(onClick = onPause) {
                        Icon(
                            imageVector = Icons.Default.PauseCircle,
                            contentDescription = "暂停下载",
                            tint = OfflineOrange,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                OfflineDownloadStatus.PAUSED, OfflineDownloadStatus.FAILED -> {
                    IconButton(onClick = onResume) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "继续下载",
                            tint = Rose,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
            IconButton(onClick = onRequestDelete) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "删除离线影片",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
