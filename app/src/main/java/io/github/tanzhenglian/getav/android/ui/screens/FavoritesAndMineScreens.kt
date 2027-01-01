package io.github.tanzhenglian.getav.android.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tanzhenglian.getav.android.BuildConfig
import io.github.tanzhenglian.getav.android.data.CoverCache
import io.github.tanzhenglian.getav.android.data.DirectoryFetchResult
import io.github.tanzhenglian.getav.android.data.DomainAddResult
import io.github.tanzhenglian.getav.android.data.DomainAutoSelector
import io.github.tanzhenglian.getav.android.data.DomainProbe
import io.github.tanzhenglian.getav.android.data.DomainProbeResult
import io.github.tanzhenglian.getav.android.data.DomainProbeStatus
import io.github.tanzhenglian.getav.android.data.DomainRemoveResult
import io.github.tanzhenglian.getav.android.data.DomainSelectionMode
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.HistorySsrMediaResult
import io.github.tanzhenglian.getav.android.data.OfflineDownloadManager
import io.github.tanzhenglian.getav.android.data.OfflineDownloadRules
import io.github.tanzhenglian.getav.android.data.OfflineDownloadStatus
import io.github.tanzhenglian.getav.android.data.OfflineMovieRecord
import io.github.tanzhenglian.getav.android.data.OfflineQualityVariant
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.PlayerPreferences
import io.github.tanzhenglian.getav.android.model.ResolvedFilmMedia
import io.github.tanzhenglian.getav.android.model.SearchScript
import io.github.tanzhenglian.getav.android.ui.components.DomainDirectoryOverlay
import io.github.tanzhenglian.getav.android.ui.components.EmptyStateView
import io.github.tanzhenglian.getav.android.ui.components.FilmTile
import io.github.tanzhenglian.getav.android.ui.components.filmGridColumns
import io.github.tanzhenglian.getav.android.ui.components.homeFilmGridPadding
import io.github.tanzhenglian.getav.android.ui.components.TvDialogTextButton
import io.github.tanzhenglian.getav.android.ui.components.TvModalFocusRestoreEffect
import io.github.tanzhenglian.getav.android.ui.components.TvSafeAlertDialog
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.tvActionFocus
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.VideoDiskCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val MineOfflineGreen = Color(0xFF4ADE80)
private val MineOfflineOrange = Color(0xFFFB923C)

private data class PendingHistoryOfflineDownload(
    val film: Film,
    val media: ResolvedFilmMedia,
    val pageUrl: String,
    val variants: List<OfflineQualityVariant>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    library: FilmLibrary,
    activePreviewId: String?,
    onTogglePreview: (String?) -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val isTv = rememberIsTvDevice()
    val favorites by library.favorites.collectAsState()
    val cardPreviews by library.cardPreviews.collectAsState()

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                title = { Text("收藏", fontWeight = FontWeight.Bold) }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (favorites.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Default.FavoriteBorder,
                    title = "还没有收藏",
                    description = "在播放页点爱心，或长按影片卡片收藏。"
                )
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val columns = filmGridColumns(maxWidth, isTv)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        contentPadding = if (isTv) homeFilmGridPadding else PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(items = favorites, key = { it.id }) { film ->
                            FilmTile(
                                film = film,
                                isPreviewing = activePreviewId == film.id,
                                previewsEnabled = cardPreviews,
                                isFavorite = true,
                                onOpenDetail = {
                                    onTogglePreview(null)
                                    onOpenDetail(it)
                                },
                                onTogglePreview = {
                                    onTogglePreview(if (activePreviewId == film.id) null else film.id)
                                },
                                onToggleFavorite = { library.toggleFavorite(film) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MineScreen(
    library: FilmLibrary,
    onOpenDomainSettings: () -> Unit,
    onOpenOfflineDownloads: () -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val context = LocalContext.current
    val isTv = rememberIsTvDevice()
    val coroutineScope = rememberCoroutineScope()
    val rateFocusRequester = remember { FocusRequester() }
    val scriptFocusRequester = remember { FocusRequester() }
    val clearCacheFocusRequester = remember { FocusRequester() }
    val clearVideoCacheFocusRequester = remember { FocusRequester() }
    val clearHistoryFocusRequester = remember { FocusRequester() }
    val offlineDownloads = remember(context) { OfflineDownloadManager.getInstance(context) }
    val offlineRecords by offlineDownloads.records.collectAsState()
    val offlineRecordByKey = remember(offlineRecords) { offlineRecords.associateBy { it.id } }

    val activeHost by Site.activeHostFlow.collectAsState()
    val cardPreviews by library.cardPreviews.collectAsState()
    val rate by library.playerRate.collectAsState()
    val remembersHistory by library.remembersHistory.collectAsState()
    val searchScript by library.searchScript.collectAsState()
    val history by library.history.collectAsState()

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var videoCacheBytes by remember { mutableLongStateOf(0L) }
    var showRatePicker by remember { mutableStateOf(false) }
    var showScriptPicker by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var confirmClearVideoCache by remember { mutableStateOf(false) }
    var pendingFocusRestore by remember { mutableStateOf<FocusRequester?>(null) }
    var resolvingHistoryFilmKey by remember { mutableStateOf<String?>(null) }
    var pendingHistoryDownload by remember { mutableStateOf<PendingHistoryOfflineDownload?>(null) }
    var historyDownloadNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val (coverSize, videoSize) = withContext(Dispatchers.IO) {
            CoverCache.cacheSizeBytes() to VideoDiskCache.getInstance(context).totalSizeBytes()
        }
        cacheBytes = coverSize
        videoCacheBytes = videoSize
    }

    val hasAnyMineDialog = showRatePicker || showScriptPicker || confirmClearHistory ||
        confirmClearCache || confirmClearVideoCache

    fun scheduleFocusRestore(target: FocusRequester) {
        if (isTv) {
            pendingFocusRestore = target
        }
    }

    TvModalFocusRestoreEffect(
        pendingTarget = pendingFocusRestore,
        isModalOpen = hasAnyMineDialog,
        canFocusTarget = { target ->
            when (target) {
                clearCacheFocusRequester -> cacheBytes > 0L
                clearVideoCacheFocusRequester -> videoCacheBytes > 0L
                clearHistoryFocusRequester -> history.isNotEmpty()
                else -> true
            }
        },
        onConsumed = { pendingFocusRestore = null }
    )

    val formattedCache = remember(cacheBytes) {
        Formatter.formatFileSize(context, cacheBytes)
    }
    val formattedVideoCache = remember(videoCacheBytes) {
        Formatter.formatFileSize(context, videoCacheBytes)
    }
    val formattedOfflineSummary = remember(offlineRecords) {
        if (offlineRecords.isEmpty()) {
            "暂无"
        } else {
            val bytes = offlineRecords.sumOf { it.downloadedBytes }
            "${offlineRecords.size} 部 · ${Formatter.formatFileSize(context, bytes)}"
        }
    }

    fun prepareHistoryDownload(film: Film) {
        if (resolvingHistoryFilmKey != null) return
        resolvingHistoryFilmKey = film.libraryKey
        coroutineScope.launch {
            try {
                when (val result = offlineDownloads.fetchSsrMediaForHistory(film.url)) {
                    is HistorySsrMediaResult.IpBanned -> {
                        historyDownloadNotice = result.message
                        return@launch
                    }
                    HistorySsrMediaResult.Unavailable -> {
                        historyDownloadNotice = "暂未直接读取到该片源，请先点进影片详情页播放后再点「离线缓存」。"
                        return@launch
                    }
                    is HistorySsrMediaResult.Success -> {
                        val media = result.media
                        if (!media.isHls && media.masterPlaylist.isNullOrBlank()) {
                            historyDownloadNotice = "当前片源非 HLS 流，暂不支持离线缓存。"
                            return@launch
                        }
                        val variants = OfflineDownloadRules.parseSelectableVariants(
                            masterPlaylist = media.masterPlaylist,
                            fallbackUrl = media.url,
                            baseUrl = result.pageUrl
                        )
                        if (variants.isEmpty()) {
                            historyDownloadNotice = "未找到可下载的清晰度档位，请点进影片详情页尝试缓存。"
                            return@launch
                        }
                        pendingHistoryDownload = PendingHistoryOfflineDownload(
                            film = film,
                            media = media,
                            pageUrl = result.pageUrl,
                            variants = variants
                        )
                    }
                }
            } finally {
                resolvingHistoryFilmKey = null
            }
        }
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                title = { Text("我的", fontWeight = FontWeight.Bold) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "sec_domain") {
                MineSectionHeader("站点域名")
                MineCard {
                    MineNavRow(
                        label = "默认主域名",
                        value = activeHost,
                        onClick = onOpenDomainSettings
                    )
                }
            }

            if (!isTv) {
                item(key = "sec_browse") {
                    MineSectionHeader("浏览偏好")
                    MineCard {
                        MineSwitchRow(
                            label = "显示卡片预览按钮",
                            checked = cardPreviews,
                            onCheckedChange = { library.setCardPreviews(it) }
                        )
                    }
                    Text(
                        text = "轻点卡片直接进入详情；开启后可在封面右上角点击独立按钮静音预览。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
                    )
                }
            }

            item(key = "sec_playback") {
                MineSectionHeader("播放偏好")
                MineCard {
                    MineNavRow(
                        label = "默认倍速",
                        value = PlayerPreferences.rateLabel(rate),
                        onClick = {
                            pendingFocusRestore = null
                            showRatePicker = true
                        },
                        modifier = Modifier.focusRequester(rateFocusRequester)
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                    MineSwitchRow(
                        label = "记录观看进度",
                        checked = remembersHistory,
                        onCheckedChange = { library.setRemembersHistory(it) }
                    )
                }
            }

            item(key = "sec_search") {
                MineSectionHeader("搜索偏好")
                MineCard {
                    MineNavRow(
                        label = "搜索用字",
                        value = searchScript.title,
                        onClick = {
                            pendingFocusRestore = null
                            showScriptPicker = true
                        },
                        modifier = Modifier.focusRequester(scriptFocusRequester)
                    )
                }
            }

            if (!isTv) {
                item(key = "sec_offline") {
                    MineSectionHeader("离线缓存")
                    MineCard {
                        MineNavRow(
                            label = "已缓存影片",
                            value = formattedOfflineSummary,
                            onClick = onOpenOfflineDownloads
                        )
                    }
                }
            }

            item(key = "sec_cache") {
                MineSectionHeader("存储与缓存")
                MineCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("图片与推荐缓存", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(
                            text = formattedCache,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("视频播放缓存", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(
                            text = formattedVideoCache,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(clearCacheFocusRequester)
                            .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                            .clickable(enabled = cacheBytes > 0L) {
                                pendingFocusRestore = null
                                confirmClearCache = true
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "清理图片缓存",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (cacheBytes > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                    }
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(clearVideoCacheFocusRequester)
                            .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                            .clickable(enabled = videoCacheBytes > 0L) {
                                pendingFocusRestore = null
                                confirmClearVideoCache = true
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "清理视频缓存",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (videoCacheBytes > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                    }
                }
                Text(
                    text = "已看过的视频分片自动缓存到本地（上限 512 MB，满额自动清理最久未看片段），不影响已保存的离线影片。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
                )
            }

            item(key = "sec_version") {
                MineCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("版本", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(
                            text = BuildConfig.VERSION_NAME,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "sec_history") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "观看记录",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (history.isNotEmpty()) {
                        Text(
                            text = "清空",
                            style = MaterialTheme.typography.labelLarge,
                            color = Rose,
                            modifier = Modifier
                                .focusRequester(clearHistoryFocusRequester)
                                .clip(RoundedCornerShape(6.dp))
                                .tvFocusHighlight(shape = RoundedCornerShape(6.dp), borderWidth = 2.dp)
                                .clickable {
                                    pendingFocusRestore = null
                                    confirmClearHistory = true
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                MineCard {
                    if (history.isEmpty()) {
                        Text(
                            text = "暂无观看记录",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    } else {
                        history.forEachIndexed { idx, entry ->
                            if (idx > 0) {
                                HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                            }
                            val rec = offlineRecordByKey[entry.film.libraryKey]
                            val isResolving = resolvingHistoryFilmKey == entry.film.libraryKey
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                    .clickable { onOpenDetail(entry.film) }
                                    .padding(start = 14.dp, end = if (isTv) 14.dp else 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = entry.film.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "${entry.film.code} · ${PlayerPreferences.clock(entry.seconds)}",
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (!isTv && rec != null) {
                                            HistoryOfflineBadge(record = rec)
                                        }
                                    }
                                }
                                if (!isTv) {
                                Box {
                                    HistoryOfflineAction(
                                        record = rec,
                                        isResolving = isResolving,
                                        onDownload = { prepareHistoryDownload(entry.film) },
                                        onPause = { rec?.let { offlineDownloads.pause(it.id) } },
                                        onResume = { rec?.let { offlineDownloads.resume(it.id) } },
                                        onOpen = { onOpenDetail(entry.film) }
                                    )
                                    val pending = pendingHistoryDownload
                                    DropdownMenu(
                                        expanded = pending != null && pending.film.libraryKey == entry.film.libraryKey,
                                        onDismissRequest = {
                                            if (pendingHistoryDownload?.film?.libraryKey == entry.film.libraryKey) {
                                                pendingHistoryDownload = null
                                            }
                                        },
                                        containerColor = InkCard,
                                        modifier = Modifier
                                            .widthIn(min = 76.dp, max = 104.dp)
                                            .heightIn(max = 160.dp)
                                    ) {
                                        if (pending != null && pending.film.libraryKey == entry.film.libraryKey) {
                                            pending.variants.forEach { variant ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            if (!offlineDownloads.hasEnoughFreeStorage()) {
                                                                historyDownloadNotice = OfflineDownloadManager.LOW_STORAGE_NOTICE
                                                            } else {
                                                                offlineDownloads.startDownload(
                                                                    film = pending.film,
                                                                    variant = variant,
                                                                    media = pending.media,
                                                                    pageUrl = pending.pageUrl
                                                                )
                                                            }
                                                            pendingHistoryDownload = null
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = variant.shortLabel,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRatePicker) {
        val dismissRatePicker = {
            scheduleFocusRestore(rateFocusRequester)
            showRatePicker = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissRatePicker,
            title = { Text("默认倍速") },
            text = {
                Column {
                    PlayerPreferences.rates.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                .clickable {
                                    pendingFocusRestore = null
                                    library.setPlayerRate(option)
                                    showRatePicker = false
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = option == rate,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = Rose)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(PlayerPreferences.rateLabel(option))
                        }
                    }
                }
            },
            confirmButton = {
                TvDialogTextButton(text = "关闭", onClick = dismissRatePicker)
            }
        )
    }

    if (showScriptPicker) {
        val dismissScriptPicker = {
            scheduleFocusRestore(scriptFocusRequester)
            showScriptPicker = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissScriptPicker,
            title = { Text("搜索用字") },
            text = {
                Column {
                    SearchScript.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                .clickable {
                                    pendingFocusRestore = null
                                    library.setSearchScript(mode)
                                    showScriptPicker = false
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = mode == searchScript,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = Rose)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(mode.title)
                        }
                    }
                }
            },
            confirmButton = {
                TvDialogTextButton(text = "关闭", onClick = dismissScriptPicker)
            }
        )
    }

    if (confirmClearHistory) {
        val dismissClearHistoryDialog = {
            scheduleFocusRestore(clearHistoryFocusRequester)
            confirmClearHistory = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissClearHistoryDialog,
            title = { Text("清空本机观看记录？") },
            text = { Text("仅清空本机观看记录，不会影响收藏内容。") },
            confirmButton = {
                TvDialogTextButton(
                    text = "清空观看记录",
                    isDestructive = true,
                    onClick = {
                        pendingFocusRestore = null
                        library.clearHistory()
                        confirmClearHistory = false
                    }
                )
            },
            dismissButton = {
                TvDialogTextButton(text = "取消", onClick = dismissClearHistoryDialog)
            }
        )
    }

    if (confirmClearCache) {
        val dismissClearCacheDialog = {
            scheduleFocusRestore(clearCacheFocusRequester)
            confirmClearCache = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissClearCacheDialog,
            title = { Text("清理图片与首页缓存？") },
            text = { Text("仅清理封面图片与首页缓存，不会影响收藏、观看记录和已保存的离线影片。") },
            confirmButton = {
                TvDialogTextButton(
                    text = "清理图片缓存",
                    isDestructive = true,
                    onClick = {
                        pendingFocusRestore = null
                        confirmClearCache = false
                        coroutineScope.launch {
                            cacheBytes = withContext(Dispatchers.IO) {
                                CoverCache.clearAllCaches()
                                CoverCache.cacheSizeBytes()
                            }
                        }
                    }
                )
            },
            dismissButton = {
                TvDialogTextButton(text = "取消", onClick = dismissClearCacheDialog)
            }
        )
    }

    if (confirmClearVideoCache) {
        val dismissClearVideoCacheDialog = {
            scheduleFocusRestore(clearVideoCacheFocusRequester)
            confirmClearVideoCache = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissClearVideoCacheDialog,
            title = { Text("清理本地视频缓存？") },
            text = { Text("将清空临时播放缓存的视频分片，下次在线播放需重新加载；不会影响收藏、观看记录和已保存的离线影片。") },
            confirmButton = {
                TvDialogTextButton(
                    text = "清理视频缓存",
                    isDestructive = true,
                    onClick = {
                        pendingFocusRestore = null
                        confirmClearVideoCache = false
                        coroutineScope.launch {
                            videoCacheBytes = withContext(Dispatchers.IO) {
                                val disk = VideoDiskCache.getInstance(context)
                                disk.clearAll()
                                disk.totalSizeBytes()
                            }
                        }
                    }
                )
            },
            dismissButton = {
                TvDialogTextButton(text = "取消", onClick = dismissClearVideoCacheDialog)
            }
        )
    }

    historyDownloadNotice?.let { notice ->
        TvSafeAlertDialog(
            onDismissRequest = { historyDownloadNotice = null },
            title = { Text("无法离线缓存") },
            text = { Text(notice) },
            confirmButton = {
                TvDialogTextButton(text = "知道了", onClick = { historyDownloadNotice = null })
            }
        )
    }
}

@Composable
private fun HistoryOfflineBadge(record: OfflineMovieRecord) {
    val pct = (record.progress * 100f).roundToInt()
    val (text, color) = when (record.status) {
        OfflineDownloadStatus.COMPLETED -> "已离线 · ${record.qualityLabel}" to MineOfflineGreen
        OfflineDownloadStatus.DOWNLOADING -> "缓存 $pct%" to Rose
        OfflineDownloadStatus.PAUSED -> "已暂停 $pct%" to MineOfflineOrange
        OfflineDownloadStatus.FAILED -> "缓存失败" to MaterialTheme.colorScheme.error
    }
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = color
    )
}

@Composable
private fun HistoryOfflineAction(
    record: OfflineMovieRecord?,
    isResolving: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit
) {
    when {
        isResolving -> {
            Box(
                modifier = Modifier.size(36.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = Rose,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        record == null -> {
            IconButton(onClick = onDownload, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "离线缓存",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        record.status == OfflineDownloadStatus.COMPLETED -> {
            IconButton(onClick = onOpen, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "已离线可播",
                    tint = MineOfflineGreen,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        record.status == OfflineDownloadStatus.DOWNLOADING -> {
            IconButton(onClick = onPause, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.PauseCircle,
                    contentDescription = "暂停缓存",
                    tint = MineOfflineOrange,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        else -> {
            IconButton(onClick = onResume, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "继续缓存",
                    tint = Rose,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun MineSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun MineCard(content: @Composable () -> Unit) {
    Surface(
        color = InkCard,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column { content() }
    }
}

@Composable
private fun MineNavRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun MineSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Rose, checkedThumbColor = Color.White)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DomainSettingsScreen(onBack: () -> Unit) {
    val isTv = rememberIsTvDevice()
    val activeHost by Site.activeHostFlow.collectAsState()
    val selectionMode by Site.selectionModeFlow.collectAsState()
    val officialDomains by Site.officialDomainsFlow.collectAsState()
    val customDomains by Site.customDomainsFlow.collectAsState()
    val probeResults by DomainAutoSelector.probeResults.collectAsState()
    val isProbing by DomainAutoSelector.isProbing.collectAsState()
    val probeNotice by DomainAutoSelector.notice.collectAsState()
    val scope = rememberCoroutineScope()
    val topAddFocusRequester = remember { FocusRequester() }
    val bottomAddFocusRequester = remember { FocusRequester() }

    var showingAdd by remember { mutableStateOf(false) }
    var addDialogFocusTarget by remember { mutableStateOf<FocusRequester?>(null) }
    var pendingFocusRestore by remember { mutableStateOf<FocusRequester?>(null) }
    var showingDirectory by remember { mutableStateOf(false) }
    var isRefreshingDirectory by remember { mutableStateOf(false) }
    var domainInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    TvModalFocusRestoreEffect(
        pendingTarget = pendingFocusRestore,
        isModalOpen = showingAdd,
        onConsumed = { pendingFocusRestore = null }
    )

    fun refreshOfficialAddresses() {
        if (isRefreshingDirectory) return
        errorMessage = null
        statusMessage = "正在从官方发布页刷新地址..."
        isRefreshingDirectory = true
        scope.launch {
            try {
                when (val result = DomainProbe.fetchOfficialDomainsDetailed()) {
                    is DirectoryFetchResult.Success -> {
                        DomainAutoSelector.onOfficialDomainsUpdated(result.domains)
                        statusMessage = "已同步 ${result.domains.size} 个官方地址，正在测速"
                    }
                    DirectoryFetchResult.VerificationRequired -> {
                        statusMessage = "发布页需要人机验证，请完成验证后自动同步"
                        showingDirectory = true
                    }
                    DirectoryFetchResult.Failed -> {
                        statusMessage = null
                        errorMessage = "刷新官方地址失败，请检查网络后重试。"
                    }
                }
            } finally {
                isRefreshingDirectory = false
            }
        }
    }

    val officialHostSet = remember(officialDomains) { officialDomains.map { it.host }.toSet() }
    val fastestHost = remember(officialDomains, probeResults) {
        DomainProbe.selectFastestAvailable(
            officialDomains.map { it.host },
            probeResults
        )
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvActionFocus(CircleShape)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("站点域名", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(
                        onClick = {
                            errorMessage = null
                            domainInput = ""
                            pendingFocusRestore = null
                            addDialogFocusTarget = topAddFocusRequester
                            showingAdd = true
                        },
                        modifier = Modifier.focusRequester(topAddFocusRequester).tvActionFocus(CircleShape)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "添加自定义地址")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "selection_mode_section") {
                MineSectionHeader("选择模式")
                MineCard {
                    MineSwitchRow(
                        label = "自动选择最快地址",
                        checked = selectionMode == DomainSelectionMode.AUTO,
                        onCheckedChange = { enableAuto ->
                            errorMessage = null
                            if (enableAuto) {
                                if (officialDomains.isEmpty()) {
                                    Site.enableAutoMode()
                                    refreshOfficialAddresses()
                                } else {
                                    DomainAutoSelector.enableAutoAndProbe()
                                    statusMessage = "已开启自动选择，正在测速选出当前网络最快官方地址"
                                }
                            } else {
                                DomainAutoSelector.selectManual(activeHost)
                                statusMessage = "已锁定当前地址 $activeHost（手动模式，不再自动切换）"
                            }
                        }
                    )
                }
                Text(
                    text = if (selectionMode == DomainSelectionMode.AUTO) {
                        "当前为自动模式：按当前网络测速结果选择可正常访问且延迟最低的官方地址；手动点击任意域名将切为手动模式。"
                    } else {
                        "当前为手动模式：永久保留你的选择（$activeHost），重启或刷新官方地址均不会自动切换。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
                )
            }

            item(key = "official_domains_section") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "官方地址",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (isRefreshingDirectory) {
                        CircularProgressIndicator(
                            color = Rose,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Text(
                            text = "刷新地址",
                            style = MaterialTheme.typography.labelLarge,
                            color = Rose,
                            modifier = Modifier
                                .tvActionFocus()
                                .clickable { refreshOfficialAddresses() }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    if (officialDomains.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        if (isProbing) {
                            CircularProgressIndicator(
                                color = Rose,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Text(
                                text = "重新测速",
                                style = MaterialTheme.typography.labelLarge,
                                color = Rose,
                                modifier = Modifier
                                    .tvActionFocus()
                                    .clickable {
                                        errorMessage = null
                                        statusMessage = null
                                        DomainAutoSelector.reprobeNow()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                MineCard {
                    if (officialDomains.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvActionFocus()
                                .clickable { refreshOfficialAddresses() }
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = Rose,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "从 getav.info 获取官方地址",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White
                                )
                                Text(
                                    text = "动态读取发布页 Official domains 区域并自动测速",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        officialDomains.forEachIndexed { idx, domain ->
                            if (idx > 0) {
                                HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                            }
                            val isActive = domain.host == activeHost
                            val probe = probeResults[domain.host]
                            val isFastest = fastestHost == domain.host
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                    .clickable {
                                        DomainAutoSelector.selectManual(domain.host)
                                        errorMessage = null
                                        statusMessage = "已手动选择 ${domain.host}，后续不再自动切换"
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = domain.host,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (domain.label.isNotEmpty()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = domain.label,
                                        fontSize = 11.sp,
                                        color = Color.White.copy(alpha = 0.78f),
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.10f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                                if (isActive) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (selectionMode == DomainSelectionMode.AUTO) "自动" else "手动",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Rose,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Rose.copy(alpha = 0.16f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                ProbeStatusBadge(
                                    probe = probe,
                                    isProbing = isProbing,
                                    isFastest = isFastest
                                )
                                if (isActive) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "当前生效",
                                        tint = Rose,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (!probeNotice.isNullOrEmpty()) {
                    Text(
                        text = probeNotice.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFFB74D),
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
                    )
                }
                if (!statusMessage.isNullOrEmpty()) {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Rose,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
                    )
                }
            }

            item(key = "custom_domains_section") {
                MineSectionHeader("自定义地址")
                MineCard {
                    val displayedCustom = customDomains.filterNot { it in officialHostSet && it != activeHost }
                    displayedCustom.forEachIndexed { idx, host ->
                        if (idx > 0) {
                            HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                        }
                        val isActive = host == activeHost
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                .clickable {
                                    DomainAutoSelector.selectManual(host)
                                    errorMessage = null
                                    statusMessage = "已手动切换为自定义地址 $host"
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = host,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isActive) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "手动",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Rose,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Rose.copy(alpha = 0.16f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            if (isActive) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "当前生效",
                                    tint = Rose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    when (Site.removeCustom(host)) {
                                        DomainRemoveResult.Removed -> {
                                            errorMessage = null
                                            statusMessage = "已删除自定义地址 $host"
                                        }
                                        DomainRemoveResult.BlockedActiveManual -> {
                                            errorMessage = "当前正手动使用 $host，请先选择其他地址或开启自动选择后再删除。"
                                        }
                                        DomainRemoveResult.NotFound -> Unit
                                    }
                                },
                                modifier = Modifier.size(34.dp).tvActionFocus(CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "删除自定义地址",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (displayedCustom.isNotEmpty()) {
                        HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(horizontal = 14.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(bottomAddFocusRequester)
                            .tvActionFocus()
                            .clickable {
                                errorMessage = null
                                domainInput = ""
                                pendingFocusRestore = null
                                addDialogFocusTarget = bottomAddFocusRequester
                                showingAdd = true
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddCircleOutline,
                            contentDescription = null,
                            tint = Rose,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("添加自定义地址", style = MaterialTheme.typography.bodyLarge, color = Rose)
                    }
                }
                if (!errorMessage.isNullOrEmpty()) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
                    )
                }
            }
        }
    }

    if (showingDirectory) {
        DomainDirectoryOverlay(
            onDismiss = { showingDirectory = false },
            onOfficialDomainsSynced = { domains ->
                DomainAutoSelector.onOfficialDomainsUpdated(domains)
                showingDirectory = false
                statusMessage = "已同步 ${domains.size} 个官方地址，正在测速"
                errorMessage = null
            },
            onManualSelectDomain = { host ->
                DomainAutoSelector.selectManual(host)
                showingDirectory = false
                statusMessage = "已手动选择 $host，后续不再自动切换"
                errorMessage = null
            }
        )
    }

    if (showingAdd) {
        val dismissAddDialog = {
            if (isTv) {
                pendingFocusRestore = addDialogFocusTarget
            }
            addDialogFocusTarget = null
            showingAdd = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissAddDialog,
            title = { Text("添加自定义地址") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "输入站点域名或完整网址，仅添加到自定义列表，不会改变当前选择模式。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = domainInput,
                        onValueChange = { domainInput = it },
                        singleLine = true,
                        placeholder = { Text("例如 getav.live") }
                    )
                }
            },
            confirmButton = {
                TvDialogTextButton(
                    text = "添加",
                    onClick = {
                        when (val res = Site.addCustom(domainInput)) {
                            is DomainAddResult.Added -> {
                                domainInput = ""
                                errorMessage = null
                                statusMessage = "已添加自定义地址 ${res.host}（点击可手动切换）"
                            }
                            is DomainAddResult.Duplicate -> {
                                errorMessage = "自定义地址「${res.host}」已在列表中。"
                            }
                            DomainAddResult.Invalid -> {
                                errorMessage = "请输入有效的域名，例如 getav.live。"
                            }
                        }
                        pendingFocusRestore = null
                        addDialogFocusTarget = null
                        showingAdd = false
                    }
                )
            },
            dismissButton = {
                TvDialogTextButton(text = "取消", onClick = dismissAddDialog)
            }
        )
    }
}

@Composable
private fun ProbeStatusBadge(
    probe: DomainProbeResult?,
    isProbing: Boolean,
    isFastest: Boolean
) {
    when {
        probe == null && isProbing -> {
            Text(
                text = "测速中",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        probe == null -> Unit
        probe.status == DomainProbeStatus.AVAILABLE -> {
            val text = probe.latencyMs?.let { "${it}ms" } ?: "可访问"
            Text(
                text = if (isFastest) "$text · 最快" else text,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (isFastest) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isFastest) Color(0xFF4CAF50) else Color(0xFF81C784)
            )
        }
        probe.status == DomainProbeStatus.VERIFICATION_REQUIRED -> {
            Text(
                text = "需要验证",
                fontSize = 11.sp,
                color = Color(0xFFFFB74D)
            )
        }
        probe.status == DomainProbeStatus.RATE_LIMITED -> {
            Text(
                text = "IP 受限",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.90f)
            )
        }
        probe.status == DomainProbeStatus.INVALID_PAGE -> {
            Text(
                text = "页面异常",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        probe.status == DomainProbeStatus.UNREACHABLE -> {
            Text(
                text = "连接失败",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
            )
        }
    }
}
