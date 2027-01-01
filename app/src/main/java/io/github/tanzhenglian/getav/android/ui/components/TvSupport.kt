package io.github.tanzhenglian.getav.android.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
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
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import kotlinx.coroutines.delay
import kotlin.math.abs

private val TvFocusBlue = Color(0xFF38BDF8)
private val TvDialogFocusBlue = Color(0xFF2563EB)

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
 * 电视端主窗口内模态弹窗托管器：
 * 小米电视澎湃 OS 4 的 MediaTek OpenGLRenderer 在独立 Dialog 窗口（无 WebView 时）会出现
 * "Unable to match the desired swap behavior" 导致窗口首帧冻结不重绘；
 * 将电视端确认弹窗与筛选弹窗直接托管在主 Activity 窗口最顶层渲染，彻底消除冻结并确保 60fps 焦点变色。
 */
class TvModalOverlayController {
    private val entries = mutableStateListOf<Pair<Any, @Composable () -> Unit>>()

    val hasActiveModal: Boolean
        get() = entries.isNotEmpty()

    val activeEntries: List<Pair<Any, @Composable () -> Unit>>
        get() = entries

    fun upsert(key: Any, content: @Composable () -> Unit) {
        val idx = entries.indexOfFirst { it.first == key }
        if (idx >= 0) {
            entries[idx] = key to content
        } else {
            entries.add(key to content)
        }
    }

    fun remove(key: Any) {
        entries.removeAll { it.first == key }
    }
}

val LocalTvModalOverlayController = staticCompositionLocalOf<TvModalOverlayController?> { null }

/**
 * 电视端弹窗或筛选浮层关闭后，待主窗口顶层模态层移除并在下一帧恢复原触发控件焦点。
 */
@Composable
fun TvModalFocusRestoreEffect(
    pendingTarget: FocusRequester?,
    isModalOpen: Boolean,
    canFocusTarget: (FocusRequester) -> Boolean = { true },
    onConsumed: () -> Unit
) {
    val hasActiveTvModal = LocalTvModalOverlayController.current?.hasActiveModal == true
    LaunchedEffect(pendingTarget, isModalOpen, hasActiveTvModal) {
        if (pendingTarget != null && !isModalOpen && !hasActiveTvModal) {
            withFrameNanos { }
            if (canFocusTarget(pendingTarget)) {
                runCatching { pendingTarget.requestFocus() }
            }
            onConsumed()
        }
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
    val isTv = rememberIsTvDevice()
    val overlayController = LocalTvModalOverlayController.current
    if (isTv && overlayController != null) {
        val modalKey = remember { Any() }
        val focusRequester = remember { FocusRequester() }
        val overlayBody: @Composable () -> Unit = {
            BackHandler(onBack = onDismissRequest)
            LaunchedEffect(modalKey) {
                delay(60L)
                runCatching { focusRequester.requestFocus() }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.68f)),
                contentAlignment = Alignment.Center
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
                        .focusRequester(focusRequester)
                        .focusGroup()
                ) {
                    Column(content = content)
                }
            }
        }
        SideEffect { overlayController.upsert(modalKey, overlayBody) }
        DisposableEffect(modalKey) {
            onDispose { overlayController.remove(modalKey) }
        }
    } else if (isTv) {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = true
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f)),
                contentAlignment = Alignment.Center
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
 * 电视端安全确认弹窗：
 * 托管在主 Activity 窗口最顶层渲染（规避小米电视澎湃 OS 4 独立 Dialog 窗口不交换帧缓冲区的问题），
 * 手机和平板端仍保持原生 Material3 AlertDialog。
 */
@Composable
fun TvSafeAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null
) {
    val isTv = rememberIsTvDevice()
    val overlayController = LocalTvModalOverlayController.current
    if (isTv && overlayController != null) {
        val modalKey = remember { Any() }
        val buttonsFocusRequester = remember { FocusRequester() }
        val overlayBody: @Composable () -> Unit = {
            BackHandler(onBack = onDismissRequest)
            LaunchedEffect(modalKey) {
                delay(60L)
                runCatching { buttonsFocusRequester.requestFocus() }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.68f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = InkCard,
                    contentColor = Color.White,
                    border = BorderStroke(1.dp, SubtleBorder),
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .widthIn(min = 340.dp, max = 500.dp)
                        .padding(horizontal = 24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (title != null) {
                            ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                                CompositionLocalProvider(LocalContentColor provides Color.White) {
                                    title()
                                }
                            }
                        }
                        if (text != null) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                                CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = 0.82f)) {
                                    text()
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(buttonsFocusRequester)
                                .focusGroup(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            dismissButton?.invoke()
                            confirmButton()
                        }
                    }
                }
            }
        }
        SideEffect { overlayController.upsert(modalKey, overlayBody) }
        DisposableEffect(modalKey) {
            onDispose { overlayController.remove(modalKey) }
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            title = title,
            text = text
        )
    }
}

/**
 * 弹窗确认/取消按钮：手机端保持常规文本样式，电视遥控器聚焦时整块变亮底色并加白框，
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
    // 非电视设备保持原生 Material3 TextButton 与水波纹交互，与电视端完全隔离
    if (!rememberIsTvDevice()) {
        TextButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier
        ) {
            Text(
                text = text,
                color = if (isDestructive) MaterialTheme.colorScheme.error else Color.Unspecified
            )
        }
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val interactionFocused by interactionSource.collectIsFocusedAsState()
    var eventFocused by remember { mutableStateOf(false) }
    val focused = interactionFocused || eventFocused

    val activeBg = when {
        !focused -> Color.Transparent
        isDestructive -> Color(0xFFDC2626)
        else -> TvDialogFocusBlue
    }
    val activeBorder = if (focused) TvFocusBlue else Color.Transparent
    val activeTextColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        focused -> Color.White
        isDestructive -> MaterialTheme.colorScheme.error
        else -> Color.White
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(CircleShape)
            .background(activeBg, CircleShape)
            .border(2.5.dp, activeBorder, CircleShape)
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (eventFocused != next) eventFocused = next
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 10.dp)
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
    borderColor: Color = TvFocusBlue,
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

/** 仅给电视操作控件绘制遥控器焦点，手机和平板保留原修饰符。 */
@Composable
internal fun Modifier.tvActionFocus(shape: Shape = RoundedCornerShape(8.dp)): Modifier =
    if (rememberIsTvDevice()) tvFocusHighlight(shape = shape, borderWidth = 2.dp) else this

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
     * 电视端小窗态仅在播放器容器自身获得焦点（非子按钮聚焦）且已进入原生播放态时，
     * 才允许确认键直接一键进全屏，避免拦截“重新载入/站点确认/控栏按钮”的确认键。
     */
    fun shouldEnterFullscreenOnOk(
        isTv: Boolean,
        isFullscreen: Boolean,
        playerContainerSelfFocused: Boolean,
        isNativeMode: Boolean,
        keyCode: Int
    ): Boolean = isTv && !isFullscreen && playerContainerSelfFocused && isNativeMode &&
        (keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)

    /**
     * 仅全屏且控栏隐藏时才主动把焦点拉回播放器容器，避免小窗控栏自动隐藏时抢走详情页焦点。
     */
    fun shouldRequestPlayerContainerFocus(
        isTv: Boolean,
        isFullscreen: Boolean,
        overlayVisible: Boolean,
        isNativeMode: Boolean
    ): Boolean = isTv && isFullscreen && !overlayVisible && isNativeMode

    /**
     * 电视原生全屏控栏可见，或小窗控栏子按钮获焦时，将外层播放器容器设为不可直接获焦，
     * 避免子按钮获焦时 Compose 将返回键映射为 FocusDirection.Exit 退到父容器而吞掉第一次返回；
     * 小窗无子按钮获焦时仍保持容器自身可获焦（支持 OK 键进全屏）。
     */
    fun shouldAllowPlayerContainerFocus(
        isTv: Boolean,
        isFullscreen: Boolean,
        overlayVisible: Boolean,
        isNativeMode: Boolean,
        hasChildFocus: Boolean = false
    ): Boolean = !(isTv && overlayVisible && isNativeMode && (isFullscreen || hasChildFocus))

    /**
     * 长按快进 repeat 节流：首次点按（repeatCount == 0）零延迟响应；
     * 连续长按 repeat 事件至少间隔 minRepeatIntervalMs 才触发步进，避免高频遥控器瞬间飞过几十分钟。
     */
    fun shouldConsumeRepeatSkip(
        repeatCount: Int,
        nowMs: Long,
        lastTriggerMs: Long,
        minRepeatIntervalMs: Long = 220L
    ): Boolean = repeatCount <= 0 || (nowMs - lastTriggerMs) >= minRepeatIntervalMs

    /**
     * 四段式遥控器长按快进/快退步长（配合 220ms repeat 节流，兼顾 2-4 小时大片快进与可控刹车）：
     * - 点按（repeat 0..4）：10 秒
     * - 短按住（repeat 5..11）：30 秒
     * - 持续按住（repeat 12..21）：1 分钟（60 秒）
     * - 长时间按住（repeat >= 22）：2 分钟（120 秒）
     */
    fun computeSkipStepSeconds(repeatCount: Int): Int = when {
        repeatCount >= 22 -> 120
        repeatCount >= 12 -> 60
        repeatCount >= 5 -> 30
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
