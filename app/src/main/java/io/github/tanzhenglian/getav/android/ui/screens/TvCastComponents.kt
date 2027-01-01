package io.github.tanzhenglian.getav.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.tanzhenglian.getav.android.cast.CastTransportState
import io.github.tanzhenglian.getav.android.cast.DlnaDevice
import io.github.tanzhenglian.getav.android.cast.TvCastState
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.PlayerPreferences
import io.github.tanzhenglian.getav.android.ui.components.CoverImage
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import kotlin.math.max

/**
 * 投屏进行中的播放器内嵌遥控层：替代本地画面显示已连接电视、进度条、快进/快退、音量与切换/退出投屏。
 */
@Composable
fun TvCastStageOverlay(
    film: Film,
    castState: TvCastState,
    isFullscreen: Boolean,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onOpenDevicePicker: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Double) -> Unit,
    onSkip: (Int) -> Unit,
    onAdjustVolume: (Int) -> Unit,
    onStopCast: () -> Unit,
    modifier: Modifier = Modifier
) {
    val device = castState.connectedDevice ?: return
    var scrubValue by remember { mutableStateOf<Double?>(null) }

    val duration = max(0.0, castState.durationSeconds)
    val displayedPosition = (scrubValue ?: castState.positionSeconds).coerceAtLeast(0.0)
    val sliderMax = if (duration > 0.0) duration.toFloat() else 1f
    val canSeek = duration > 0.0
    val isPlaying = castState.transportState == CastTransportState.PLAYING
    val isBusy = castState.transportState == CastTransportState.CONNECTING ||
        castState.transportState == CastTransportState.BUFFERING

    val statusText = when (castState.transportState) {
        CastTransportState.CONNECTING -> "正在连接电视…"
        CastTransportState.BUFFERING -> "电视缓冲中…"
        CastTransportState.PLAYING -> "正在播放"
        CastTransportState.PAUSED -> "已暂停"
        CastTransportState.STOPPED -> "已停止"
        CastTransportState.ERROR -> "连接异常"
    }

    Box(modifier = modifier.background(Color.Black)) {
        CoverImage(
            url = film.cover,
            modifier = Modifier.fillMaxSize(),
            showFallbackIcon = false
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                .padding(horizontal = if (isFullscreen) 20.dp else 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 顶部栏：返回 + 电视名称与状态 + 切换设备 + 全屏切回
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = if (isFullscreen) onToggleFullscreen else onBack,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tv,
                        contentDescription = null,
                        tint = Rose,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = device.friendlyName,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "· $statusText",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                    val quality = castState.activeQualityLabel
                    if (!quality.isNullOrBlank()) {
                        Text(
                            text = quality,
                            color = Rose,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Rose.copy(alpha = 0.16f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onOpenDevicePicker,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                ) {
                    Icon(
                        imageVector = Icons.Default.CastConnected,
                        contentDescription = "切换投屏设备",
                        tint = Rose,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onToggleFullscreen,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                ) {
                    Icon(
                        imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = if (isFullscreen) "退出全屏" else "全屏",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            // 中部遥控按钮：-15s / 播放暂停 / +15s + 可选音量加减
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isFullscreen) 12.dp else 4.dp)
            ) {
                castState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        color = Color(0xFFFB923C),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (isFullscreen) 24.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (device.renderingControlUrl != null) {
                        IconButton(
                            onClick = { onAdjustVolume(-8) },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeDown,
                                contentDescription = "减小音量",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { onSkip(-15) },
                        enabled = canSeek,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay10,
                            contentDescription = "后退 15 秒",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(if (isFullscreen) 56.dp else 48.dp)
                            .clip(CircleShape)
                            .background(Rose)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                color = Color(0xFF2A0014),
                                strokeWidth = 2.4.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                                tint = Color(0xFF2A0014),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { onSkip(15) },
                        enabled = canSeek,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forward10,
                            contentDescription = "快进 15 秒",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    if (device.renderingControlUrl != null) {
                        IconButton(
                            onClick = { onAdjustVolume(8) },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "增大音量",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            // 底部进度条与快捷动作
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = PlayerPreferences.clock(displayedPosition),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Slider(
                        value = displayedPosition.toFloat().coerceIn(0f, sliderMax),
                        onValueChange = { scrubValue = it.toDouble() },
                        onValueChangeFinished = {
                            val target = scrubValue
                            scrubValue = null
                            if (target != null && canSeek) {
                                onSeek(target)
                            }
                        },
                        enabled = canSeek,
                        valueRange = 0f..sliderMax,
                        colors = SliderDefaults.colors(
                            thumbColor = Rose,
                            activeTrackColor = Rose,
                            inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                    )
                    Text(
                        text = if (duration > 0.0) PlayerPreferences.clock(duration) else "--:--",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val volText = castState.volume?.let { "电视音量 $it%" } ?: "锁屏也可持续投屏"
                    Text(
                        text = volText,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = onOpenDevicePicker,
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("切换电视", color = Color.White, fontSize = 12.sp)
                        }
                        TextButton(
                            onClick = onStopCast,
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("退出投屏", color = Rose, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 投屏设备选择弹窗：横竖屏与平板均自适应，支持即时搜索、显示已连接设备及断开投屏。
 */
@Composable
fun TvCastDeviceDialog(
    castState: TvCastState,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onSelectDevice: (DlnaDevice) -> Unit,
    onStopCast: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = InkCard,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 380.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 标题栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (castState.isCasting) Icons.Default.CastConnected else Icons.Default.Cast,
                        contentDescription = null,
                        tint = Rose,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "投屏到电视",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (castState.scanning) {
                        CircularProgressIndicator(
                            color = Rose,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        IconButton(
                            onClick = onRescan,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "重新搜索电视",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                castState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        color = Color(0xFFFB923C),
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFB923C).copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }

                HorizontalDivider(color = SubtleBorder)

                when {
                    castState.devices.isNotEmpty() -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(castState.devices, key = { it.stableId }) { device ->
                                val isCurrent = castState.connectedDevice?.stableId == device.stableId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isCurrent) Rose.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f)
                                        )
                                        .clickable { onSelectDevice(device) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tv,
                                        contentDescription = null,
                                        tint = if (isCurrent) Rose else Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = device.friendlyName,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = device.subtitleLabel,
                                            color = Color.White.copy(alpha = 0.58f),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isCurrent) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "已连接",
                                            tint = Rose,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    castState.scanning -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = Rose,
                                strokeWidth = 2.4.dp,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = "正在搜索同一 Wi-Fi 下的电视…",
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 13.sp
                            )
                        }
                    }
                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "未发现可用电视设备\n请确认手机与电视连接在同一 Wi-Fi，且电视已开启无线投屏 / DLNA 接收。",
                                color = Color.White.copy(alpha = 0.74f),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(onClick = onRescan) {
                                Text("重新搜索", color = Color.White)
                            }
                        }
                    }
                }

                // 底部按钮栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (castState.isCasting) {
                        Button(
                            onClick = {
                                onStopCast()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Rose.copy(alpha = 0.20f),
                                contentColor = Rose
                            )
                        ) {
                            Text("断开投屏")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    TextButton(onClick = onDismiss) {
                        Text("关闭", color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }
}
