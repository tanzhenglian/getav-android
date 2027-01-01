package io.github.tanzhenglian.getav.android.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import kotlin.math.abs

/**
 * 判断当前设备是否为 Android TV / 电视盒子（如小米电视 S Pro 65 寸）。
 */
fun isTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = runCatching {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }.getOrDefault(false)
    val noTouchscreen = runCatching {
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }.getOrDefault(false)
    return isTvMode || hasLeanback || noTouchscreen
}

@Composable
fun rememberIsTvDevice(): Boolean {
    val context = LocalContext.current
    return remember(context) { isTvDevice(context) }
}

/**
 * 电视端自动跳过下拉刷新手势容器，避免无触屏电视上方向键滚动误触发并浮留圆形刷新图标；
 * 手机和平板端仍保持原生 PullToRefreshBox 下拉刷新。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSafePullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    if (rememberIsTvDevice()) {
        Box(modifier = modifier, content = content)
    } else {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = modifier,
            content = content
        )
    }
}

/**
 * 电视端固定居中弹窗容器：替代会随方向键/滚轮下滑收起的 ModalBottomSheet，
 * 手机和平板端仍保留原生的底部抽屉体验。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSafeModalSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    if (rememberIsTvDevice()) {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = true
            )
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = containerColor,
                contentColor = contentColor,
                border = BorderStroke(1.dp, SubtleBorder),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .widthIn(max = 680.dp)
                    .heightIn(max = 560.dp)
                    .padding(vertical = 12.dp)
            ) {
                Column(content = content)
            }
        }
    } else {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            containerColor = containerColor,
            contentColor = contentColor,
            content = content
        )
    }
}

/**
 * 弹窗确认/取消按钮：手机端保持常规 TextButton，电视遥控器聚焦时整块变亮底色并加白框，
 * 远距离一眼分辨当前选中的是“确认”还是“取消”。
 */
@Composable
fun TvDialogTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDestructive: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val interactionFocused by interactionSource.collectIsFocusedAsState()
    var modifierFocused by remember { mutableStateOf(false) }
    val focused = interactionFocused || modifierFocused

    val activeBg = when {
        !focused -> Color.Transparent
        isDestructive -> MaterialTheme.colorScheme.error
        else -> Rose
    }
    val activeTextColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        focused && isDestructive -> Color.White
        focused -> Color(0xFF2A0014)
        isDestructive -> MaterialTheme.colorScheme.error
        else -> Color.White
    }
    TextButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(
            containerColor = activeBg,
            contentColor = activeTextColor,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        ),
        border = if (focused) BorderStroke(2.dp, Color.White) else null,
        modifier = modifier.onFocusChanged { state ->
            val next = state.isFocused || state.hasFocus
            if (modifierFocused != next) modifierFocused = next
        }
    ) {
        Text(
            text = text,
            color = activeTextColor,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium
        )
    }
}

/**
 * 遥控器 / 键盘焦点高亮修饰符：
 * - 触屏手机和平板日常点击不会驻留焦点，视觉零影响；
 * - 同时监听 isFocused / hasFocus 并通过 drawWithContent 在子 Surface 之上绘制高亮边框，
 *   确保 Material3 Button / AssistChip / TextButton / IconButton 与卡片均清晰可见且零 graphicsLayer 开销。
 */
fun Modifier.tvFocusHighlight(
    shape: Shape = RoundedCornerShape(10.dp),
    borderWidth: Dp = 2.5.dp,
    borderColor: Color = Rose,
    focusedContainerAlpha: Float = 0.14f,
    scaleOnFocus: Float = 1.0f
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { state ->
            val next = state.isFocused || state.hasFocus
            if (focused != next) {
                focused = next
            }
        }
        .drawWithContent {
            drawContent()
            if (focused && borderWidth > 0.dp) {
                val outline = shape.createOutline(size, layoutDirection, this)
                if (focusedContainerAlpha > 0f) {
                    drawOutline(
                        outline = outline,
                        color = borderColor.copy(alpha = focusedContainerAlpha)
                    )
                }
                drawOutline(
                    outline = outline,
                    color = borderColor,
                    style = Stroke(width = borderWidth.toPx())
                )
            }
        }
}

enum class TvPlayerRemoteAction {
    NONE,
    TOGGLE_PLAY_PAUSE,
    PLAY,
    PAUSE,
    SKIP_BACKWARD,
    SKIP_FORWARD,
    SHOW_CONTROLS
}

/**
 * 播放器遥控器按键决策纯逻辑（供 Compose 按键拦截与 JVM 单元测试共用）：
 * - 控栏隐藏时：OK 键直接播放/暂停，左右键直接 ±10 秒快退/快进，上下/菜单键呼出控栏；
 * - 控栏展开时：保留方向键给系统焦点系统切换画质/倍速/全屏等按钮，专用媒体键始终生效。
 */
object TvRemoteKeyDecisions {
    /**
     * 四段式遥控器长按快进/快退步长：
     * - 点按（repeat 0..3）：10 秒
     * - 短按住（repeat 4..9）：30 秒
     * - 持续按住（repeat 10..17）：2 分钟（120 秒）
     * - 长时间按住（repeat >= 18）：5 分钟（300 秒）
     */
    fun computeSkipStepSeconds(repeatCount: Int): Int = when {
        repeatCount >= 18 -> 300
        repeatCount >= 10 -> 120
        repeatCount >= 4 -> 30
        else -> 10
    }

    fun formatSkipFeedbackLabel(deltaSeconds: Int): String {
        val dir = if (deltaSeconds < 0) "后退" else "快进"
        val absSec = abs(deltaSeconds)
        return if (absSec >= 60 && absSec % 60 == 0) {
            "$dir ${absSec / 60} 分钟"
        } else {
            "$dir $absSec 秒"
        }
    }

    fun resolvePlayerAction(
        keyCode: Int,
        overlayVisible: Boolean,
        isNativeMode: Boolean
    ): TvPlayerRemoteAction {
        if (!isNativeMode) return TvPlayerRemoteAction.NONE
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> TvPlayerRemoteAction.TOGGLE_PLAY_PAUSE
            KeyEvent.KEYCODE_MEDIA_PLAY -> TvPlayerRemoteAction.PLAY
            KeyEvent.KEYCODE_MEDIA_PAUSE -> TvPlayerRemoteAction.PAUSE
            KeyEvent.KEYCODE_MEDIA_REWIND -> TvPlayerRemoteAction.SKIP_BACKWARD
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> TvPlayerRemoteAction.SKIP_FORWARD
            KeyEvent.KEYCODE_MENU -> TvPlayerRemoteAction.SHOW_CONTROLS
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE -> if (!overlayVisible) {
                TvPlayerRemoteAction.TOGGLE_PLAY_PAUSE
            } else {
                TvPlayerRemoteAction.NONE
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (!overlayVisible) {
                TvPlayerRemoteAction.SKIP_BACKWARD
            } else {
                TvPlayerRemoteAction.NONE
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (!overlayVisible) {
                TvPlayerRemoteAction.SKIP_FORWARD
            } else {
                TvPlayerRemoteAction.NONE
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN -> if (!overlayVisible) {
                TvPlayerRemoteAction.SHOW_CONTROLS
            } else {
                TvPlayerRemoteAction.NONE
            }
            else -> TvPlayerRemoteAction.NONE
        }
    }
}
