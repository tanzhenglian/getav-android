package io.github.tanzhenglian.getav.android.ui.components

import android.view.KeyEvent
import org.junit.Assert.assertEquals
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
    fun longHoldAcceleratesSkipStepFrom10sTo30s() {
        assertEquals(10, TvRemoteKeyDecisions.computeSkipStepSeconds(0))
        assertEquals(10, TvRemoteKeyDecisions.computeSkipStepSeconds(3))
        assertEquals(30, TvRemoteKeyDecisions.computeSkipStepSeconds(4))
        assertEquals(30, TvRemoteKeyDecisions.computeSkipStepSeconds(12))
    }
}
