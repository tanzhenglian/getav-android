package io.github.tanzhenglian.getav.android.ui.components

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import io.github.tanzhenglian.getav.android.data.CoverCache
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.ui.screens.ExoVideoSurface
import io.github.tanzhenglian.getav.android.ui.theme.BadgeIndigo
import io.github.tanzhenglian.getav.android.ui.theme.CoverGradientEnd
import io.github.tanzhenglian.getav.android.ui.theme.CoverGradientStart
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.web.MediaPlaybackSession
import io.github.tanzhenglian.getav.android.web.PlaybackMode
import kotlinx.coroutines.delay

@Composable
fun ShimmerBox(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.04f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerAlpha"
    )
    Box(modifier = modifier.background(Color.White.copy(alpha = alpha)))
}

/** 首页及电视端所有电影卡片网格共用的内容边距。 */
internal val homeFilmGridPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)

/** 按网格可用宽度计算列数，电视端沿用首页的四列条件。 */
internal fun filmGridColumns(width: Dp, isTv: Boolean): Int = when {
    isTv && width >= 780.dp -> 4
    width >= 900.dp -> 4
    width >= 600.dp -> 3
    else -> 2
}

@Composable
fun CoverImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    showFallbackIcon: Boolean = true
) {
    var retryKey by remember(url) { mutableIntStateOf(0) }
    val context = LocalContext.current

    Box(
        modifier = modifier.background(
            Brush.linearGradient(listOf(CoverGradientStart, CoverGradientEnd))
        ),
        contentAlignment = Alignment.Center
    ) {
        if (showFallbackIcon) {
            Icon(
                imageVector = Icons.Default.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.22f),
                modifier = Modifier.size(34.dp)
            )
        }
        if (!url.isNullOrEmpty()) {
            val request = remember(url, retryKey) {
                ImageRequest.Builder(context)
                    .data(url)
                    .memoryCacheKey(if (retryKey == 0) url else "$url#$retryKey")
                    .build()
            }
            key(url, retryKey) {
            SubcomposeAsyncImage(
                model = request,
                imageLoader = CoverCache.imageLoader,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                loading = {
                    ShimmerBox(modifier = Modifier.fillMaxSize())
                },
                error = {
                    LaunchedEffect(url, retryKey) {
                        if (retryKey == 0) {
                            delay(600L)
                            retryKey = 1
                        }
                    }
                    if (retryKey > 0) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.58f))
                                    .tvActionFocus(CircleShape)
                                    .combinedClickable(onClick = { retryKey++ })
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "重试",
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "重试",
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            )
            }
        }
    }
}

@Composable
fun FilmCoverMetadata(film: Film, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            film.badges.forEach { badge ->
                Text(
                    text = badge,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(BadgeIndigo)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        if (!film.duration.isNullOrEmpty()) {
            Text(
                text = film.duration,
                color = Color.White,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.76f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun ThumbnailPreview(film: Film, modifier: Modifier = Modifier) {
    var useExcerpt by remember(film.id) { mutableStateOf(film.preview.isNullOrEmpty()) }

    if (!useExcerpt && !film.preview.isNullOrEmpty()) {
        PreviewClipPlayer(
            url = film.preview,
            modifier = modifier,
            onFallback = { useExcerpt = true }
        )
    } else {
        FilmExcerptPlayer(film = film, modifier = modifier)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewClipPlayer(
    url: String,
    modifier: Modifier = Modifier,
    onFallback: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var started by remember(url) { mutableStateOf(false) }

    val exoPlayer = remember(url) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                mapOf("Referer" to "https://${Site.activeHost}/")
            )
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(Uri.parse(url)))
                playWhenReady = true
                prepare()
            }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                Lifecycle.Event.ON_RESUME -> exoPlayer.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) started = true
            }

            override fun onPlayerError(error: PlaybackException) {
                onFallback()
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(url) {
        delay(10_000L)
        if (!started) onFallback()
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        ExoVideoSurface(
            player = exoPlayer,
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            modifier = Modifier.fillMaxSize()
        )
        if (!started) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FilmExcerptPlayer(film: Film, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val resolvedUrl = remember(film.url) { Site.rewritingToActiveHost(film.url) }
    val session = remember(resolvedUrl) {
        MediaPlaybackSession(context.applicationContext, resolvedUrl, excerptLengthSec = 10.0)
    }
    val mode by session.mode.collectAsState()

    DisposableEffect(session) {
        session.start(atSeconds = 0.0, rate = 1.0, volume = 0.0)
        onDispose { session.stop() }
    }

    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> session.pause()
                Lifecycle.Event.ON_RESUME -> session.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (mode) {
            PlaybackMode.Native -> {
                ExoVideoSurface(
                    player = session.player,
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    modifier = Modifier.fillMaxSize()
                )
            }
            PlaybackMode.Loading -> {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp)
                )
            }
            is PlaybackMode.Error -> {
                Text(
                    text = "预览不可用",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilmTile(
    film: Film,
    featured: Boolean = false,
    isPreviewing: Boolean = false,
    previewsEnabled: Boolean = true,
    isFavorite: Boolean = false,
    onOpenDetail: (Film) -> Unit,
    onTogglePreview: () -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isTv = rememberIsTvDevice()
    val cornerRadius = if (featured) 12.dp else 7.dp
    val focusShape = RoundedCornerShape(cornerRadius + 3.dp)

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(focusShape)
                .tvFocusHighlight(
                    shape = focusShape,
                    borderWidth = 2.5.dp,
                    scaleOnFocus = if (isTv) 1.03f else 1.0f
                )
                .combinedClickable(
                    onClick = { onOpenDetail(film) },
                    onLongClick = { menuExpanded = true }
                )
                .padding(if (isTv) 4.dp else 0.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(cornerRadius))
            ) {
                CoverImage(
                    url = film.cover,
                    modifier = Modifier.fillMaxSize()
                )
                if (isPreviewing && previewsEnabled) {
                    ThumbnailPreview(
                        film = film,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                FilmCoverMetadata(
                    film = film,
                    modifier = Modifier.align(Alignment.BottomStart)
                )
                if (previewsEnabled && !isTv) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.72f))
                            .combinedClickable(onClick = onTogglePreview)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = if (isPreviewing) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = if (isPreviewing) "停止预览" else "预览影片",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (isPreviewing) "停止" else "预览",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(7.dp))
            Text(
                text = film.title,
                style = if (featured) {
                    MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                } else {
                    MaterialTheme.typography.bodyMedium
                },
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = if (featured) 3 else 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            DropdownMenuItem(
                modifier = Modifier.tvActionFocus(),
                text = { Text("查看详情") },
                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onOpenDetail(film)
                }
            )
            if (previewsEnabled) {
                DropdownMenuItem(
                    modifier = Modifier.tvActionFocus(),
                    text = { Text(if (isPreviewing) "停止预览" else "预览影片") },
                    leadingIcon = {
                        Icon(
                            if (isPreviewing) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onTogglePreview()
                    }
                )
            }
            DropdownMenuItem(
                modifier = Modifier.tvActionFocus(),
                text = { Text(if (isFavorite) "取消收藏" else "收藏影片") },
                leadingIcon = {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = null,
                        tint = if (isFavorite) Rose else MaterialTheme.colorScheme.onSurface
                    )
                },
                onClick = {
                    menuExpanded = false
                    onToggleFavorite()
                }
            )
        }
    }
}
