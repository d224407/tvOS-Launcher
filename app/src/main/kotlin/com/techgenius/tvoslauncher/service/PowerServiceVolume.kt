package com.techgenius.tvoslauncher.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.PowerService.Companion.VOL_REPEAT_INITIAL_MS
import com.techgenius.tvoslauncher.PowerService.Companion.VOL_REPEAT_INTERVAL_MS
import com.techgenius.tvoslauncher.PowerService.Companion.handler
import com.techgenius.tvoslauncher.PowerService.Companion.instance
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.grantVolumeLongPressPermissionIfNeeded
import com.techgenius.tvoslauncher.adb.hasDumpPermission
import com.techgenius.tvoslauncher.adb.hasVolumeLongPressPermission
import com.techgenius.tvoslauncher.present.BootReceiver
import java.util.ArrayList

internal fun PowerService.stepVolume(dir: Int) {
    if (dir == 0) return
    if (audioManager == null) {
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager?
    }
    if (audioManager == null) return
    lastStepTime = SystemClock.uptimeMillis()
    val adjust = if (dir > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
    try {
        var before = -1
        if (Build.VERSION.SDK_INT <= 28) {
            try {
                before = audioManager!!.getStreamVolume(AudioManager.STREAM_MUSIC)
            } catch (ignored: Throwable) {}
        }
        audioManager!!.adjustSuggestedStreamVolume(
            adjust,
            AudioManager.USE_DEFAULT_STREAM_TYPE,
            AudioManager.FLAG_SHOW_UI,
        )
        if (Build.VERSION.SDK_INT <= 28) {
            val after = audioManager!!.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (before >= 0 && after == before) {
                audioManager!!.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    adjust,
                    AudioManager.FLAG_SHOW_UI,
                )
            }
        }
    } catch (t: Throwable) {
        try {
            audioManager!!.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                adjust,
                AudioManager.FLAG_SHOW_UI,
            )
        } catch (ignored: Throwable) {}
    }
}

internal fun PowerService.onVolumeKeyState(dir: Int, down: Boolean, isRepeat: Boolean) {
    if (!ButtonMapper.isVolumeHoldFixEnabled(this)) {
        volDir = 0
        handler.removeCallbacks(volRepeatRunnable)
        return
    }
    val mode = ButtonMapper.getVolumeHoldFixMode(this)
    if (mode == ButtonMapper.VOLUME_FIX_MODE_3) {
        // Mode 3 (Onn TV Box): Zero-overshoot release speed for both ADB and Secure modes
        if (isRepeat) {
            return
        }
        if (!down) {
            volDir = 0
            mode3LastReleaseMs = SystemClock.uptimeMillis()
            handler.removeCallbacks(volRepeatRunnable)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - mode3LastReleaseMs < 180L) {
            return
        }
        if (volDir == dir) {
            return
        }
        handler.removeCallbacks(volRepeatRunnable)
        volDir = dir
        volDownTime = now
        lastKeyActiveTime = now
        handler.postDelayed(volRepeatRunnable, 270L)
        return
    }
    if (mode == ButtonMapper.VOLUME_FIX_MODE_1) {
        // Mode 1 (Standard - Default): Original v2.0.5 timing & behavior (320ms initial delay,
        // no pulse-burst/repeat injection)
        if (isRepeat) {
            return
        }
        if (!down) {
            handler.removeCallbacks(volRepeatRunnable)
            if (dir == 0 || volDir == dir) {
                volDir = 0
            }
            return
        }
        if (volDir == dir) {
            return
        }
        handler.removeCallbacks(volRepeatRunnable)
        volDir = dir
        val now = SystemClock.uptimeMillis()
        volDownTime = now
        lastKeyActiveTime = now
        handler.postDelayed(volRepeatRunnable, 320L)
        return
    }

    // Mode 2 (HY320 / Projector): 280ms initial delay + IR repeat & pulse-burst handling
    val now = SystemClock.uptimeMillis()
    if (down) {
        lastKeyActiveTime = now
        if (volDir != dir) {
            volDownTime = now
        }
        if (isRepeat) {
            if (now - lastStepTime >= 70L) {
                stepVolume(dir)
            }
            volDir = dir
            handler.removeCallbacks(volRepeatRunnable)
            handler.postDelayed(volRepeatRunnable, VOL_REPEAT_INTERVAL_MS)
            return
        }
        // Magcubic HY320 rapid DOWN/UP pulse burst when holding volume button:
        // if the previous press was a short IR pulse (<110ms) and a new DOWN in the same
        // direction arrives within 240ms
        if (lastDownDir == dir && lastPulseDuration < 110L && (now - lastDownTime) < 240L) {
            lastDownTime = now
            if (now - lastStepTime >= 70L) {
                stepVolume(dir)
            }
            volDir = dir
            handler.removeCallbacks(volRepeatRunnable)
            handler.postDelayed(volRepeatRunnable, VOL_REPEAT_INTERVAL_MS)
            return
        }
        lastDownDir = dir
        lastDownTime = now
        if (volDir != dir) {
            volDir = dir
            volDownTime = now
            handler.removeCallbacks(volRepeatRunnable)
            handler.postDelayed(volRepeatRunnable, VOL_REPEAT_INITIAL_MS)
        }
    } else {
        if (volDownTime > 0L) {
            lastPulseDuration = Math.max(0L, now - volDownTime)
        }
        if (dir == 0 || volDir == dir) {
            volDir = 0
            handler.removeCallbacks(volRepeatRunnable)
        }
    }
}

internal fun PowerService.syncVolumeHoldFix() {
    volDir = 0
    handler.removeCallbacks(volRepeatRunnable)
    if (ButtonMapper.isVolumeHoldFixEnabled(this)) {
        val mode = ButtonMapper.getVolumeHoldFixMode(this)
        val persistentAdbMode = LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_PERSISTENT
        ensureHiddenApiPolicyForBinderDump()
        registerVolumeChangedReceiver()
        // On Android 8/9 (API <= 28), MediaSessionManager.setOnVolumeKeyLongPressListener
        // buffers
        // ACTION_DOWN in MediaSessionService until ACTION_UP when
        // FLAG_REQUEST_FILTER_KEY_EVENTS is set,
        // which blocks AudioService/VOLUME_CHANGED_ACTION during hold on Xiaomi MiTV-AXS00 &
        // Philips TVs.
        // Only register it on API >= 29 OR when DUMP + getevent are both unavailable.
        val avoidLongPressApi =
            (Build.VERSION.SDK_INT <= 28 &&
                (LocalAdb.hasDumpPermission(this) || persistentAdbMode))
        if (avoidLongPressApi) {
            unregisterVolumeLongPressListener()
        } else {
            registerVolumeLongPressListener()
        }
        // Only connect to Local ADB in the background when Persistent ADB Mode is selected
        if (
            persistentAdbMode &&
                (!LocalAdb.hasDumpPermission(this) ||
                    !LocalAdb.hasVolumeLongPressPermission(this))
        ) {
            LocalAdb.grantVolumeLongPressPermissionIfNeeded(
                this,
                {
                    if (instance === this && ButtonMapper.isVolumeHoldFixEnabled(this)) {
                        ensureHiddenApiPolicyForBinderDump()
                        val avoidLp =
                            (Build.VERSION.SDK_INT <= 28 &&
                                ((LocalAdb.hasDumpPermission(this) ||
                                    LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_PERSISTENT)))
                        if (avoidLp) {
                            unregisterVolumeLongPressListener()
                        } else {
                            registerVolumeLongPressListener()
                        }
                        startAudioDumpVolumeWatcher()
                        if (
                            (ButtonMapper.getVolumeHoldFixMode(this) ==
                                ButtonMapper.VOLUME_FIX_MODE_2 &&
                                LocalAdb.hasDumpPermission(this))
                        ) {
                            stopVolumeWatcher()
                        }
                    }
                },
            )
        }
        if (mode == ButtonMapper.VOLUME_FIX_MODE_2) {
            // Mode 2 (HY320 / Projector): AudioService binder dump watcher for both Secure &
            // Persistent modes
            startAudioDumpVolumeWatcher()
            if (persistentAdbMode && !LocalAdb.hasDumpPermission(this)) {
                startVolumeWatcher()
            } else {
                stopVolumeWatcher()
            }
        } else {
            // Mode 1 (Standard - Default) & Mode 3 (Onn): LocalAdb getevent only in Persistent
            // ADB Mode;
            // AudioService + VOLUME_CHANGED_ACTION + InputReader dump in Secure / ADB WiFi
            // Mode.
            if (persistentAdbMode) {
                startVolumeWatcher()
            } else {
                stopVolumeWatcher()
            }
            startAudioDumpVolumeWatcher()
        }
    } else {
        unregisterVolumeLongPressListener()
        unregisterVolumeChangedReceiver()
        stopVolumeWatcher()
        stopAudioDumpVolumeWatcher()
    }
}

internal fun PowerService.onSystemVolumeKeyLongPress(event: KeyEvent?) {
    if (event == null || !ButtonMapper.isVolumeHoldFixEnabled(this)) {
        volDir = 0
        handler.removeCallbacks(volRepeatRunnable)
        return
    }
    val code = event.getKeyCode()
    if (ButtonMapper.isKeyCustomMapped(this, code)) {
        return
    }
    val dir =
        if ((code == KeyEvent.KEYCODE_VOLUME_UP)) 1
        else (if (code == KeyEvent.KEYCODE_VOLUME_DOWN) -1 else 0)
    if (dir == 0) return
    val action = event.getAction()
    val mode = ButtonMapper.getVolumeHoldFixMode(this)
    if (action == KeyEvent.ACTION_DOWN) {
        if (
            (mode == ButtonMapper.VOLUME_FIX_MODE_3 &&
                SystemClock.uptimeMillis() - mode3LastReleaseMs < 180L)
        ) {
            return
        }
        volDownTime = SystemClock.uptimeMillis()
        if (volDir != dir) {
            volDir = dir
            stepVolume(dir)
            handler.removeCallbacks(volRepeatRunnable)
            handler.postDelayed(volRepeatRunnable, VOL_REPEAT_INTERVAL_MS)
        }
    } else if (action == KeyEvent.ACTION_UP) {
        volDir = 0
        if (mode == ButtonMapper.VOLUME_FIX_MODE_3) {
            mode3LastReleaseMs = SystemClock.uptimeMillis()
        }
        handler.removeCallbacks(volRepeatRunnable)
    }
}
