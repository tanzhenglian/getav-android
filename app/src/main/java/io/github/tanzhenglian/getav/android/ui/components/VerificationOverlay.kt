package io.github.tanzhenglian.getav.android.ui.components

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tanzhenglian.getav.android.data.OfficialDomain
import io.github.tanzhenglian.getav.android.data.RawOfficialDomainEntry
import io.github.tanzhenglian.getav.android.data.SiteRules
import io.github.tanzhenglian.getav.android.model.GateRect
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.InkSurface
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.ContentRuleProfile
import io.github.tanzhenglian.getav.android.web.WebSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 承载现有 WebView 的容器；支持传入 cropRect 保持内部完整移动端视口不变，
 * 仅在外层容器裁切并平移露出 Cloudflare Turnstile 验证控件。
 */
@Composable
fun WebViewContainer(
    webView: WebView,
    modifier: Modifier = Modifier,
    cropRect: GateRect? = null,
    hideFromAccessibility: Boolean = false
) {
    val density = LocalDensity.current.density
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                clipChildren = true
                clipToPadding = true
                importantForAccessibility = if (hideFromAccessibility) {
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                } else {
                    View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                }
                attachWebView(this, webView, cropRect, density)
            }
        },
        update = { container ->
            container.importantForAccessibility = if (hideFromAccessibility) {
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            } else {
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
            attachWebView(container, webView, cropRect, density)
        },
        onRelease = { container ->
            if (webView.parent === container) {
                container.removeView(webView)
            }
        }
    )
}

private fun attachWebView(
    container: FrameLayout,
    webView: WebView,
    cropRect: GateRect?,
    density: Float
) {
    if (webView.parent !== container) {
        (webView.parent as? ViewGroup)?.removeView(webView)
        container.addView(webView)
    }
    if (cropRect != null) {
        val metrics = webView.resources.displayMetrics
        val baseWidthPx = max(metrics.widthPixels, ((cropRect.x + cropRect.width + 20.0) * density).roundToInt())
        val baseHeightPx = max(metrics.heightPixels, ((cropRect.y + cropRect.height + 20.0) * density).roundToInt())
        val lp = (webView.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(baseWidthPx, baseHeightPx)
        if (lp.width != baseWidthPx || lp.height != baseHeightPx) {
            lp.width = baseWidthPx
            lp.height = baseHeightPx
            webView.layoutParams = lp
        }
        webView.scrollTo(0, 0)
        webView.translationX = -(cropRect.x * density).toFloat()
        webView.translationY = -(cropRect.y * density).toFloat()
    } else {
        val lp = (webView.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            webView.layoutParams = lp
        }
        webView.translationX = 0f
        webView.translationY = 0f
    }
}

@Composable
fun CenteredVerificationOverlay(
    catalog: CatalogSession,
    onDismiss: () -> Unit
) {
    val gateRect by catalog.gateRect.collectAsState()
    val compactCrop = gateRect?.takeIf { it.width >= 160.0 && it.height >= 40.0 && it.height <= 140.0 }
    val isTv = rememberIsTvDevice()
    val coroutineScope = rememberCoroutineScope()
    val ageConfirmFocusRequester = remember { FocusRequester() }
    val leaveFocusRequester = remember { FocusRequester() }
    val refreshFocusRequester = remember { FocusRequester() }
    val closeFocusRequester = remember { FocusRequester() }
    var ageButtonLabel by remember { mutableStateOf<String?>(null) }

    // 仅检测常规“年龄确认”按钮（严格排除人机安全验证/Cloudflare 挑战），以便电视遥控器用原生确认键点选
    LaunchedEffect(catalog, compactCrop) {
        if (compactCrop != null) {
            ageButtonLabel = null
            return@LaunchedEffect
        }
        while (true) {
            val detected = catalog.evaluateJsString(AGE_GATE_DETECT_SCRIPT)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (detected != ageButtonLabel) {
                ageButtonLabel = detected
            }
            delay(400L)
        }
    }

    LaunchedEffect(isTv, ageButtonLabel, compactCrop) {
        if (!isTv || compactCrop != null) return@LaunchedEffect
        delay(120L)
        if (ageButtonLabel != null) {
            runCatching { ageConfirmFocusRequester.requestFocus() }
        } else {
            runCatching { refreshFocusRequester.requestFocus() }
        }
    }

    // 使用独立模态 Dialog 窗口彻底隔离底层片单与导航栏的遥控器焦点，避免方向键穿透到背景影片上
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            val maxCropWidth = (maxWidth.value - 24f).coerceAtLeast(280f)
            if (compactCrop != null && compactCrop.width <= maxCropWidth) {
                val boxWidth = max(280.0, compactCrop.width).dp
                val boxHeight = max(62.0, compactCrop.height).dp
                Box(
                    modifier = Modifier
                        .size(width = boxWidth, height = boxHeight)
                        .shadow(18.dp, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    WebViewContainer(
                        webView = catalog.webView,
                        modifier = Modifier.fillMaxSize(),
                        cropRect = compactCrop
                    )
                }
            } else {
                val cardWidth = (maxWidth * 0.92f).coerceAtMost(480.dp)
                val cardHeight = (maxHeight * 0.80f).coerceAtMost(640.dp)
                val hasAgeBtn = ageButtonLabel != null
                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .height(cardHeight)
                        .shadow(22.dp, RoundedCornerShape(18.dp))
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, SubtleBorder, RoundedCornerShape(18.dp))
                        .background(InkSurface)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "站点访问确认",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { catalog.open(ignoreCache = true) },
                            modifier = Modifier
                                .focusRequester(refreshFocusRequester)
                                .focusProperties {
                                    right = closeFocusRequester
                                    if (hasAgeBtn) down = ageConfirmFocusRequester
                                }
                                .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                        ) {
                            Text("刷新", color = Rose)
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .focusRequester(closeFocusRequester)
                                .focusProperties {
                                    left = refreshFocusRequester
                                    if (hasAgeBtn) down = leaveFocusRequester
                                }
                                .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                        ) {
                            Text("关闭", color = Color.White.copy(alpha = 0.78f))
                        }
                    }
                    HorizontalDivider(color = SubtleBorder)
                    WebViewContainer(
                        webView = catalog.webView,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                    val confirmLabel = ageButtonLabel
                    if (confirmLabel != null) {
                        HorizontalDivider(color = SubtleBorder)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(InkCard)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    coroutineScope.launch {
                                        catalog.evaluateJsString(AGE_GATE_CLICK_SCRIPT)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Rose,
                                    contentColor = Color(0xFF2A0014)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(ageConfirmFocusRequester)
                                    .focusProperties {
                                        up = refreshFocusRequester
                                        right = leaveFocusRequester
                                    }
                                    .tvFocusHighlight(
                                        shape = RoundedCornerShape(10.dp),
                                        borderWidth = 3.dp,
                                        borderColor = Color.White
                                    )
                            ) {
                                Text(confirmLabel, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .focusRequester(leaveFocusRequester)
                                    .focusProperties {
                                        up = closeFocusRequester
                                        left = ageConfirmFocusRequester
                                    }
                                    .tvFocusHighlight(shape = RoundedCornerShape(10.dp), borderWidth = 2.dp)
                            ) {
                                Text("离开", color = Color.White.copy(alpha = 0.8f))
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val AGE_GATE_GUARD_JS = """
  var compact = function(v) { return String(v || '').replace(/\s+/g, ' ').trim(); };
  if (document.querySelector('#challenge-stage, #challenge-running, #challenge-form, #turnstile-wrapper, iframe[src*="challenges.cloudflare.com"]')) {
    return '';
  }
  var bodyText = compact(document.body ? document.body.innerText : '');
  if (/verify you are human|performing security verification|正在进行安全验证|正在進行安全驗證|验证您是真人|驗證您是真人/i.test(bodyText)) {
    return '';
  }
  var visible = function(el) {
    if (!el) return false;
    var r = el.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    var s = getComputedStyle(el);
    return s.display !== 'none' && s.visibility !== 'hidden' && parseFloat(s.opacity || '1') > 0;
  };
  var findAgeConfirmBtn = function() {
    var nodes = document.querySelectorAll('button, a, [role="button"]');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (!visible(el)) continue;
      var t = compact(el.innerText || el.textContent || '');
      if (!t || t.length > 36) continue;
      if (/离开|離開|退出|未满|未滿|leave|exit|cancel/i.test(t)) continue;
      if (/(?:我已)?(?:年满|年滿|满|滿)\s*(?:18|21)|(?:18|21)\s*(?:岁|歲|\+)/i.test(t)) {
        return el;
      }
    }
    return null;
  };
"""

private const val AGE_GATE_DETECT_SCRIPT = """
(function() {
  try {
    $AGE_GATE_GUARD_JS
    var btn = findAgeConfirmBtn();
    return btn ? compact(btn.innerText || btn.textContent || '我已满 18 岁 - 进入') : '';
  } catch (e) {
    return '';
  }
})();
"""

private const val AGE_GATE_CLICK_SCRIPT = """
(function() {
  try {
    $AGE_GATE_GUARD_JS
    var btn = findAgeConfirmBtn();
    if (!btn) return '0';
    btn.click();
    return '1';
  } catch (e) {
    return '0';
  }
})();
"""

@Composable
fun DomainDirectoryOverlay(
    directoryUrl: String = SiteRules.directoryPageUrl,
    onDismiss: () -> Unit,
    onOfficialDomainsSynced: (List<OfficialDomain>) -> Unit,
    onManualSelectDomain: (String) -> Unit
) {
    val context = LocalContext.current
    val json = remember { Json { ignoreUnknownKeys = true } }
    var discoveredDomains by remember { mutableStateOf<List<OfficialDomain>>(emptyList()) }
    var syncedOnce by remember { mutableStateOf(false) }

    val session = remember(directoryUrl) {
        WebSession(
            appContext = context.applicationContext,
            entryUrl = directoryUrl,
            autoplay = false,
            ruleProfile = ContentRuleProfile.NONE,
            injectCatalogExtractor = false,
            injectMediaObservers = false,
            lazy = false,
            extraAllowedHosts = listOf(SiteRules.directoryPageHost)
        ).apply {
            onExternalMainFrameUrl = { targetUrl ->
                val host = SiteRules.normalizeHost(targetUrl)
                // 仅允许已识别出的官方域名触发手动切换，拒绝任意第三方外链误切换主站
                if (host != null && discoveredDomains.any { it.host == host }) {
                    onManualSelectDomain(host)
                }
                true
            }
            open(ignoreCache = true)
        }
    }

    LaunchedEffect(session) {
        // 仅定位 getav.info/zh/ 的 Official domains 官方区域，不做全文扫描或黑名单猜测
        val extractScript = """
            (function() {
              try {
                var compact = function(v) { return String(v || '').replace(/\s+/g, ' ').trim(); };
                var container = document.querySelector('[aria-label="Official domains" i], [aria-label*="official domain" i], [aria-label*="官方域名" i]');
                if (!container) {
                  var nodes = document.querySelectorAll('h1,h2,h3,h4,div,p,span,section');
                  for (var i = 0; i < nodes.length; i++) {
                    var n = nodes[i];
                    if (n.childElementCount > 2) continue;
                    var t = compact(n.textContent);
                    if (/^(?:Official domains|官方域名|官方地址|最新地址)$/i.test(t)) {
                      var candidate = n.nextElementSibling || n.parentElement;
                      if (candidate && candidate.querySelectorAll('a[href]').length > 0) {
                        container = candidate;
                        break;
                      }
                    }
                  }
                }
                if (!container) return '[]';
                var links = container.querySelectorAll('a[href]');
                var out = [];
                for (var j = 0; j < links.length; j++) {
                  var a = links[j];
                  var href = a.href || a.getAttribute('href') || '';
                  if (!/^https?:\/\//i.test(href)) continue;
                  var text = compact(a.innerText || a.textContent || '');
                  var label = '';
                  if (/主站|primary|main/i.test(text)) label = '主站';
                  else if (/备用|備用|backup|mirror/i.test(text)) label = '备用';
                  out.push({ url: href, label: label });
                }
                return JSON.stringify(out);
              } catch (e) {
                return '[]';
              }
            })();
        """.trimIndent()

        while (true) {
            val raw = session.evaluateJsString(extractScript)
            if (!raw.isNullOrBlank() && raw != "[]") {
                val entries = runCatching {
                    json.decodeFromString<List<RawOfficialDomainEntry>>(raw)
                }.getOrDefault(emptyList())
                val parsed = SiteRules.parseOfficialDomains(entries)
                if (parsed.isNotEmpty() && parsed != discoveredDomains) {
                    discoveredDomains = parsed
                    if (!syncedOnce) {
                        syncedOnce = true
                        onOfficialDomainsSynced(parsed)
                    }
                }
            }
            delay(1000L)
        }
    }

    DisposableEffect(session) {
        onDispose { session.destroy() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        val cardWidth = (maxWidth * 0.94f).coerceAtMost(540.dp)
        val cardHeight = (maxHeight * 0.86f).coerceAtMost(720.dp)
        Column(
            modifier = Modifier
                .width(cardWidth)
                .height(cardHeight)
                .shadow(22.dp, RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, SubtleBorder, RoundedCornerShape(18.dp))
                .background(InkSurface)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "官方发布页（getav.info）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = if (discoveredDomains.isEmpty()) {
                            "如遇人机验证请在下方手动勾选，通过后自动同步官方地址"
                        } else {
                            "已同步 ${discoveredDomains.size} 个官方地址并开始测速，点下方可手动锁定"
                        },
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
                TextButton(onClick = {
                    syncedOnce = false
                    session.open(ignoreCache = true)
                }) {
                    Text("刷新", color = Rose)
                }
                TextButton(onClick = onDismiss) {
                    Text("完成", color = Color.White.copy(alpha = 0.85f))
                }
            }
            if (discoveredDomains.isNotEmpty()) {
                HorizontalDivider(color = SubtleBorder)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(InkCard)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    discoveredDomains.forEach { domain ->
                        val tag = if (domain.label.isNotEmpty()) " (${domain.label})" else ""
                        AssistChip(
                            onClick = { onManualSelectDomain(domain.host) },
                            label = {
                                Text(
                                    text = "${domain.host}$tag",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = Rose.copy(alpha = 0.18f),
                                labelColor = Color.White
                            )
                        )
                    }
                }
            }
            HorizontalDivider(color = SubtleBorder)
            WebViewContainer(
                webView = session.webView,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@Composable
fun FilmAccessConfirmationOverlay(
    url: String,
    onDismiss: () -> Unit,
    onResume: () -> Unit
) {
    val context = LocalContext.current
    val session = remember(url) {
        WebSession(
            appContext = context.applicationContext,
            entryUrl = url,
            autoplay = false,
            ruleProfile = ContentRuleProfile.NONE,
            injectCatalogExtractor = false,
            injectMediaObservers = false,
            lazy = false
        ).also { it.open(ignoreCache = true) }
    }

    DisposableEffect(session) {
        onDispose { session.destroy() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        val cardWidth = (maxWidth * 0.92f).coerceAtMost(480.dp)
        val cardHeight = (maxHeight * 0.80f).coerceAtMost(640.dp)
        Column(
            modifier = Modifier
                .width(cardWidth)
                .height(cardHeight)
                .shadow(22.dp, RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, SubtleBorder, RoundedCornerShape(18.dp))
                .background(InkSurface)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            WebViewContainer(
                webView = session.webView,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
            HorizontalDivider(color = SubtleBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("关闭", color = Color.White.copy(alpha = 0.75f))
                }
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    onClick = onResume,
                    colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color(0xFF2A0014))
                ) {
                    Text("完成并续播")
                }
            }
        }
    }
}
