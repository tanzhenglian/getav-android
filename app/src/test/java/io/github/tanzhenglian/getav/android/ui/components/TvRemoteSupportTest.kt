package io.github.tanzhenglian.getav.android.ui.components

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRemoteSupportTest {

    @Test
    fun hiddenOverlayMapsDpadAndCenterKeysToPlaybackControls() {
        assertEquals(
            TvPlayerRemoteAction.TOGGLE_PLAY_PAUSE,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER,
                overlayVisible = false,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.TOGGLE_PLAY_PAUSE,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_ENTER,
                overlayVisible = false,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.SKIP_BACKWARD,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_LEFT,
                overlayVisible = false,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.SKIP_FORWARD,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_RIGHT,
                overlayVisible = false,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.SHOW_CONTROLS,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_UP,
                overlayVisible = false,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.SHOW_CONTROLS,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_DOWN,
                overlayVisible = false,
                isNativeMode = true
            )
        )
    }

    @Test
    fun visibleOverlayLeavesDpadForFocusNavigationWhileKeepingMediaKeysActive() {
        assertEquals(
            TvPlayerRemoteAction.NONE,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_LEFT,
                overlayVisible = true,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.NONE,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER,
                overlayVisible = true,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.TOGGLE_PLAY_PAUSE,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                overlayVisible = true,
                isNativeMode = true
            )
        )
        assertEquals(
            TvPlayerRemoteAction.SKIP_FORWARD,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                overlayVisible = true,
                isNativeMode = true
            )
        )
    }

    @Test
    fun nonNativeModeIgnoresRemoteKeys() {
        assertEquals(
            TvPlayerRemoteAction.NONE,
            TvRemoteKeyDecisions.resolvePlayerAction(
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER,
                overlayVisible = false,
                isNativeMode = false
            )
        )
    }

    @Test
    fun longHoldAcceleratesSkipStepAcrossFourTiersAndThrottlesRepeats() {
        assertEquals(10, TvRemoteKeyDecisions.computeSkipStepSeconds(0))
        assertEquals(10, TvRemoteKeyDecisions.computeSkipStepSeconds(4))
        assertEquals(30, TvRemoteKeyDecisions.computeSkipStepSeconds(5))
        assertEquals(30, TvRemoteKeyDecisions.computeSkipStepSeconds(11))
        assertEquals(60, TvRemoteKeyDecisions.computeSkipStepSeconds(12))
        assertEquals(60, TvRemoteKeyDecisions.computeSkipStepSeconds(21))
        assertEquals(120, TvRemoteKeyDecisions.computeSkipStepSeconds(22))
        assertEquals(120, TvRemoteKeyDecisions.computeSkipStepSeconds(35))

        assertEquals("快进 10 秒", TvRemoteKeyDecisions.formatSkipFeedbackLabel(10))
        assertEquals("后退 30 秒", TvRemoteKeyDecisions.formatSkipFeedbackLabel(-30))
        assertEquals("快进 1 分钟", TvRemoteKeyDecisions.formatSkipFeedbackLabel(60))
        assertEquals("后退 2 分钟", TvRemoteKeyDecisions.formatSkipFeedbackLabel(-120))

        // 首次点按始终放行，长按 repeat 受 220ms 节流约束
        assertTrue(TvRemoteKeyDecisions.shouldConsumeRepeatSkip(repeatCount = 0, nowMs = 1000L, lastTriggerMs = 990L))
        assertFalse(TvRemoteKeyDecisions.shouldConsumeRepeatSkip(repeatCount = 1, nowMs = 1100L, lastTriggerMs = 1000L))
        assertTrue(TvRemoteKeyDecisions.shouldConsumeRepeatSkip(repeatCount = 1, nowMs = 1220L, lastTriggerMs = 1000L))
    }

    @Test
    fun miniPlayerOkOnlyEntersFullscreenWhenContainerItselfIsFocused() {
        assertTrue(
            TvRemoteKeyDecisions.shouldEnterFullscreenOnOk(
                isTv = true,
                isFullscreen = false,
                playerContainerSelfFocused = true,
                isNativeMode = true,
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER
            )
        )
        // 子按钮聚焦（playerContainerSelfFocused = false）或非原生播放态（错误/加载页）必须放行给子按钮
        assertFalse(
            TvRemoteKeyDecisions.shouldEnterFullscreenOnOk(
                isTv = true,
                isFullscreen = false,
                playerContainerSelfFocused = false,
                isNativeMode = true,
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER
            )
        )
        assertFalse(
            TvRemoteKeyDecisions.shouldEnterFullscreenOnOk(
                isTv = true,
                isFullscreen = false,
                playerContainerSelfFocused = true,
                isNativeMode = false,
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER
            )
        )
    }

    @Test
    fun playerContainerNeverStealsFocusOutsideFullscreen() {
        assertTrue(
            TvRemoteKeyDecisions.shouldRequestPlayerContainerFocus(
                isTv = true,
                isFullscreen = true,
                overlayVisible = false,
                isNativeMode = true
            )
        )
        assertFalse(
            TvRemoteKeyDecisions.shouldRequestPlayerContainerFocus(
                isTv = true,
                isFullscreen = false,
                overlayVisible = false,
                isNativeMode = true
            )
        )
        assertFalse(
            TvRemoteKeyDecisions.shouldRequestPlayerContainerFocus(
                isTv = true,
                isFullscreen = true,
                overlayVisible = true,
                isNativeMode = true
            )
        )
    }
}
