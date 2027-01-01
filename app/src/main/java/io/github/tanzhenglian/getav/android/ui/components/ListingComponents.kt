package io.github.tanzhenglian.getav.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.ListingControls
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.web.CatalogContinuationState
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import kotlinx.coroutines.delay

@Composable
fun CatalogSurface(
    catalog: CatalogSession,
    library: FilmLibrary,
    loadingLabel: String = "正在载入影片",
    content: @Composable () -> Unit
) {
    val state by catalog.state.collectAsState()
    val films by catalog.films.collectAsState()
    val previewFilms by catalog.previewFilms.collectAsState()
    val continuation by catalog.continuation.collectAsState()
    val isRetrying by catalog.isRetrying.collectAsState()
    val verificationNonce by catalog.verificationSheetNonce.collectAsState()
    val hasCatalogWebView by catalog.hasWebViewFlow.collectAsState()

    var showingSite by remember { mutableStateOf(false) }
    val needsVerification = state == CatalogState.Website || continuation == CatalogContinuationState.Verify
    val displayFilms = catalog.displayFilms(films, previewFilms, state)
    val hasPreviousRecommendations = catalog.isRecommendationFeed && displayFilms.isNotEmpty()

    LaunchedEffect(showingSite) {
        catalog.setVerificationPresented(showingSite)
    }
    LaunchedEffect(verificationNonce) {
        if (verificationNonce > 0 && needsVerification) {
            showingSite = true
        }
    }
    LaunchedEffect(needsVerification) {
        if (needsVerification) {
            showingSite = true
        } else if (showingSite) {
            delay(50L)
            if (!catalog.needsSiteVerification) {
                showingSite = false
            }
        }
    }
    LaunchedEffect(films) {
        library.updateMetadata(films)
    }

    Box(modifier = Modifier.fillMaxSize().background(Ink)) {
        // 非首页列表/目录回退到独立 WebView 加载时，挂载在不透明底层避免 Chromium 脱离窗口挂起
        if (!catalog.isRecommendationFeed && hasCatalogWebView && !showingSite) {
            WebViewContainer(
                webView = catalog.webView,
                modifier = Modifier.fillMaxSize(),
                hideFromAccessibility = true
            )
        }
        Box(modifier = Modifier.fillMaxSize().background(Ink)) {
            when {
                state == CatalogState.Website && !hasPreviousRecommendations -> {
                    EmptyStateView(
                        icon = Icons.Default.Security,
                        title = "需要站点安全验证",
                        description = "请在弹窗中完成安全验证，完成后将自动载入影片。",
                        actionLabel = "打开安全验证",
                        onAction = {
                            catalog.openSiteVerification()
                            showingSite = true
                        }
                    )
                }
                state == CatalogState.Loading && !hasPreviousRecommendations -> {
                    LoadingView(label = loadingLabel)
                }
                state is CatalogState.Error && !hasPreviousRecommendations -> {
                    if (isRetrying) {
                        LoadingView(label = "正在重新连接")
                    } else {
                        LoadErrorView(
                            message = (state as CatalogState.Error).message,
                            onRetry = { catalog.open() }
                        )
                    }
                }
                else -> {
                    content()
                }
            }
        }

        if (showingSite) {
            CenteredVerificationOverlay(
                catalog = catalog,
                onDismiss = { showingSite = false }
            )
        }
    }
}

@Composable
fun CatalogContinuationFooter(catalog: CatalogSession) {
    val cursor by catalog.cursor.collectAsState()
    val continuation by catalog.continuation.collectAsState()
    val isRetrying by catalog.isRetrying.collectAsState()

    if (cursor == null) return

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        when (continuation) {
            CatalogContinuationState.Idle -> {
                LaunchedEffect(cursor) {
                    catalog.activate()
                    catalog.loadMore()
                }
                Spacer(modifier = Modifier.height(36.dp))
            }
            CatalogContinuationState.Loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = Rose,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "正在载入更多",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            is CatalogContinuationState.Failed -> {
                if (isRetrying) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Rose,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("正在重新连接", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = (continuation as CatalogContinuationState.Failed).message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        if (rememberIsTvDevice()) {
                            TvRetryButton(onClick = { catalog.loadMore(retrying = true) }, text = "重试")
                        } else {
                            OutlinedButton(onClick = { catalog.loadMore(retrying = true) }) {
                                Text("重试")
                            }
                        }
                    }
                }
            }
            CatalogContinuationState.Verify -> {
                OutlinedButton(modifier = Modifier.tvActionFocus(CircleShape), onClick = { catalog.openSiteVerification() }) {
                    Text("完成站点验证以继续浏览")
                }
            }
        }
    }
}

@Composable
fun ListingOptionsButton(
    controls: ListingControls?,
    currentPage: Int,
    onSort: (CatalogLink) -> Unit,
    onJump: (Int) -> Unit,
    showSorts: Boolean = true
) {
    val hasSorts = showSorts && controls?.sorts?.isNotEmpty() == true
    val hasJump = controls?.pageURL != null
    if (controls == null || (!hasSorts && !hasJump)) return

    val isTv = rememberIsTvDevice()
    val optionsButtonFocusRequester = remember { FocusRequester() }
    var menuExpanded by remember { mutableStateOf(false) }
    var showingJump by remember { mutableStateOf(false) }
    var pendingFocusRestore by remember { mutableStateOf<FocusRequester?>(null) }
    var pageInput by remember { mutableStateOf("") }

    TvModalFocusRestoreEffect(
        pendingTarget = pendingFocusRestore,
        isModalOpen = showingJump,
        onConsumed = { pendingFocusRestore = null }
    )

    Box {
        IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier
                .focusRequester(optionsButtonFocusRequester)
                .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
        ) {
            Icon(Icons.Default.MoreVert, contentDescription = "列表选项")
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            if (hasSorts) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "排序",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {},
                    enabled = false
                )
                controls.sorts.forEach { option ->
                    val selected = option.name == controls.selectedSort
                    DropdownMenuItem(
                        modifier = Modifier.tvActionFocus(),
                        text = { Text(option.name) },
                        trailingIcon = if (selected) {
                            { Icon(Icons.Default.Check, contentDescription = null, tint = Rose) }
                        } else null,
                        onClick = {
                            menuExpanded = false
                            onSort(option)
                        }
                    )
                }
            }
            if (hasSorts && hasJump) {
                HorizontalDivider()
            }
            if (hasJump) {
                DropdownMenuItem(
                    modifier = Modifier.tvActionFocus(),
                    text = { Text("跳至页码（当前第 $currentPage 页）") },
                    leadingIcon = { Icon(Icons.Default.Tag, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        pageInput = ""
                        pendingFocusRestore = null
                        showingJump = true
                    }
                )
            }
        }
    }

    if (showingJump) {
        val parsed = pageInput.trim().toIntOrNull()?.takeIf {
            it > 0 && it <= (controls.lastPage ?: Int.MAX_VALUE)
        }
        val dismissJumpDialog = {
            if (isTv) {
                pendingFocusRestore = optionsButtonFocusRequester
            }
            showingJump = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissJumpDialog,
            title = { Text("跳至页码") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = controls.lastPage?.let { "当前第 $currentPage 页，共 $it 页" }
                            ?: "当前第 $currentPage 页",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pageInput,
                        onValueChange = { pageInput = it.filter { ch -> ch.isDigit() } },
                        singleLine = true,
                        placeholder = { Text("页码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            },
            confirmButton = {
                TvDialogTextButton(
                    text = "跳转",
                    enabled = parsed != null,
                    onClick = {
                        parsed?.let(onJump)
                        pendingFocusRestore = null
                        showingJump = false
                    }
                )
            },
            dismissButton = {
                TvDialogTextButton(text = "取消", onClick = dismissJumpDialog)
            }
        )
    }
}

@Composable
fun LoadingView(label: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(color = Rose)
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun LoadErrorView(
    message: String,
    onRetry: () -> Unit,
    onVerifySite: (() -> Unit)? = null
) {
    val isTv = rememberIsTvDevice()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = "载入失败",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onVerifySite != null) {
                    if (isTv) {
                        TvRetryButton(onClick = onRetry)
                    } else {
                        OutlinedButton(
                            onClick = onRetry,
                            modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                        ) {
                            Text("重新载入")
                        }
                    }
                    Button(
                        onClick = onVerifySite,
                        colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color(0xFF2A0014)),
                        modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.5.dp, borderColor = Color.White)
                    ) {
                        Text("站点验证")
                    }
                } else if (isTv) {
                    TvRetryButton(onClick = onRetry)
                } else {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color(0xFF2A0014)),
                        modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.5.dp, borderColor = Color.White)
                    ) {
                        Text("重新载入")
                    }
                }
            }
        }
    }
}

/** 电视重试操作统一使用刷新图标和蓝色聚焦背景，保留各入口的文字与回调。 */
@Composable
internal fun TvRetryButton(onClick: () -> Unit, text: String = "重新载入") {
    val interactionSource = remember { MutableInteractionSource() }
    val interactionFocused by interactionSource.collectIsFocusedAsState()
    var eventFocused by remember { mutableStateOf(false) }
    val focused = interactionFocused || eventFocused
    val shape = RoundedCornerShape(10.dp)
    val bgColor = if (focused) Color(0xFF2563EB) else Color(0xFF2B2835)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .clip(shape)
            .background(bgColor, shape)
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (eventFocused != next) eventFocused = next
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Refresh,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    description: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(46.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (!description.isNullOrEmpty()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (!actionLabel.isNullOrEmpty() && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color(0xFF2A0014)),
                    modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.5.dp, borderColor = Color.White)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
