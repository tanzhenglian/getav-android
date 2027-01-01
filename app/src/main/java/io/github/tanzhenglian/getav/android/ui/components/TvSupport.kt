package io.github.tanzhenglian.getav.android.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.tanzhenglian.getav.android.ui.theme.Rose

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
 * 遥控器 / 键盘焦点高亮修饰符：
 * - 触屏手机和平板日常点击不会驻留焦点，视觉零影响；
 * - 电视遥控器方向键移动到该元素时显示清晰的玫红高亮边框与轻缩放，3 米外清晰可见。
 */
fun Modifier.tvFocusHighlight(
    shape: Shape = RoundedCornerShape(10.dp),
    borderWidth: Dp = 2.5.dp,
    borderColor: Color = Rose,
    focusedContainerAlpha: Float = 0.12f,
    scaleOnFocus: Float = 1.0f
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) scaleOnFocus else 1f,
        animationSpec = tween(durationMillis = 110),
        label = "tvFocusScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .onFocusChanged { state ->
            focused = state.isFocused
        }
        .then(
            if (focused) {
                Modifier
                    .background(borderColor.copy(alpha = focusedContainerAlpha), shape)
                    .border(borderWidth, borderColor, shape)
            } else {
                Modifier
            }
        )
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
    fun computeSkipStepSeconds(repeatCount: Int): Int =
        if (repeatCount >= 4) 30 else 10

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
