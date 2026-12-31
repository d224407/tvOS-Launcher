package com.techgenius.tvoslauncher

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
import com.techgenius.tvoslauncher.present.BootReceiver
import java.util.ArrayList

/**
 * AccessibilityService for:
 * - Global remote key interception & remapping (Button Mapper: 1x, 2x, 3x tap over any app + Send
 *   Key Code)
 * - Control Panel overlay & Recent Apps overlay over any app
 * - Fast boot launch & stock launcher interception on boot (when Launch on System Boot is enabled)
 * - Volume key hold repeat fix (including Android 9 projectors like Magcubic HY320, without ADB
 *   getevent)
 * - Turning the screen off (Android 9+ GLOBAL_ACTION_LOCK_SCREEN)
 * - Pressing Force stop -> OK when cleaning background apps
 */
class PowerService : AccessibilityService() {

    // Volume hold repeat state (handles both LocalAdb getevent and Android 9 IR projector
    // repeat/pulses)
    private var audioManager: AudioManager? = null
    @Volatile private var volDir = 0
    @Volatile private var volDownTime = 0L
    @Volatile private var lastKeyActiveTime = 0L
    @Volatile private var lastDownTime = 0L
    @Volatile private var lastDownDir = 0
    @Volatile private var lastPulseDuration = 999L
    @Volatile private var lastStepTime = 0L
    @Volatile private var mode3LastReleaseMs = 0L
    @Volatile private var cachedInputBinder: android.os.IBinder? = null
    @Volatile private var volWatchActive = false
    @Volatile private var volLongPressRegistered = false
    private var volLongPressProxy: Any? = null
    private var volWatchThread: Thread? = null
    @Volatile private var audioDumpWatchActive = false
    private var audioDumpWatchThread: Thread? = null
    private val volDumpWakeLock = java.lang.Object()
    private var volumeChangedReceiver: android.content.BroadcastReceiver? = null
    @Volatile private var volumeReceiverRegistered = false
    @Volatile private var pendingBroadcastVolDir = 0
    @Volatile private var pendingBroadcastVolMs = 0L
    @Volatile private var serviceConnectedElapsedMs = 0L
    @Volatile private var lastDpadEventUptimeMs = 0L
    @Volatile private var foregroundIsGame = false
    @Volatile private var keyFilterCurrentlyEnabled = true

    private val volRepeatRunnable =
        object : Runnable {
            public override fun run() {
                val d = volDir
                if (d == 0) return
                val mode = ButtonMapper.getVolumeHoldFixMode(this@PowerService)
                if (mode == ButtonMapper.VOLUME_FIX_MODE_3) {
                    if (SystemClock.uptimeMillis() - mode3LastReleaseMs < 240L) {
                        volDir = 0
                        return
                    }
                    val ib = cachedInputBinder
                    if (ib != null && checkHardwareKeyDownState(ib) == 0) {
                        volDir = 0
                        mode3LastReleaseMs = SystemClock.uptimeMillis()
                        return
                    }
                }
                val activeRef = Math.max(volDownTime, lastKeyActiveTime)
                if (SystemClock.uptimeMillis() - activeRef > 4500L) {
                    volDir = 0
                    return
                }
                if (volDir != d) return
                stepVolume(d)
                if (volDir == d) {
                    handler.postDelayed(this, VOL_REPEAT_INTERVAL_MS)
                }
            }
        }

    private fun setKeyFilteringEnabled(enable: Boolean) {
        if (keyFilterCurrentlyEnabled == enable) return
        try {
            val info = getServiceInfo()
            if (info != null) {
                if (enable) {
                    info.flags =
                        info.flags or
                            (AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS)
                } else {
                    info.flags =
                        info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
                }
                setServiceInfo(info)
                keyFilterCurrentlyEnabled = enable
            }
        } catch (ignored: Throwable) {}
    }

    private fun stepVolume(dir: Int) {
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

    private fun onVolumeKeyState(dir: Int, down: Boolean, isRepeat: Boolean) {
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

    protected override fun onServiceConnected() {
        instance = this
        LocalAdb.onAccessibilityServiceConnected()
        serviceConnectedElapsedMs = SystemClock.elapsedRealtime()

        // If "Launch Automatically on System Boot" is enabled and the system just booted,
        // AccessibilityService connects much earlier than BOOT_COMPLETED on many TVs: launch Home
        // immediately!
        if (SystemClock.elapsedRealtime() < 150_000L) {
            try {
                if (BootReceiver.isLaunchOnBootEnabled(this)) {
                    BootReceiver.triggerFastBootSequenceIfNeeded(this)
                }
            } catch (ignored: Throwable) {}
        }

        try {
            val info = getServiceInfo()
            if (info != null) {
                info.flags =
                    info.flags or
                        (AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                            AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS)
                setServiceInfo(info)
            }
        } catch (ignored: Throwable) {}

        handler.post({
            try {
                audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager?
                syncVolumeHoldFix()
                syncCaffeine(this)
                LocalAdb.ensureKeepAliveWatchdog(this)
                MediaWatchService.ensureSessionTracking(this)
            } catch (ignored: Throwable) {}
        })
    }

    public override fun onUnbind(intent: Intent?): Boolean {
        unregisterVolumeLongPressListener()
        stopVolumeWatcher()
        stopAudioDumpVolumeWatcher()
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    public override fun onDestroy() {
        unregisterVolumeLongPressListener()
        unregisterVolumeChangedReceiver()
        stopVolumeWatcher()
        stopAudioDumpVolumeWatcher()
        if (instance === this) instance = null
        val appCtx = getApplicationContext()
        if (LocalAdb.shouldAutoRepairAccessibility(appCtx)) {
            LocalAdb.scheduleKeepAliveRepair(appCtx, 1000L)
        }
        super.onDestroy()
    }

    @Synchronized
    private fun registerVolumeChangedReceiver() {
        if (volumeReceiverRegistered) return
        try {
            if (volumeChangedReceiver == null) {
                volumeChangedReceiver =
                    object : android.content.BroadcastReceiver() {
                        public override fun onReceive(context: Context?, intent: Intent?) {
                            if (
                                intent == null ||
                                    "android.media.VOLUME_CHANGED_ACTION" != intent.getAction()
                            ) {
                                return
                            }
                            if (!ButtonMapper.isVolumeHoldFixEnabled(this@PowerService)) return
                            val now = SystemClock.uptimeMillis()
                            // Ignore broadcasts triggered by our own stepVolume() repeat ticks
                            if (now - lastStepTime < 160L) return
                            val stream =
                                intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
                            if (
                                (stream != AudioManager.STREAM_MUSIC &&
                                    stream != AudioManager.STREAM_SYSTEM &&
                                    stream != AudioManager.STREAM_RING &&
                                    stream != AudioManager.STREAM_ALARM &&
                                    stream != AudioManager.STREAM_VOICE_CALL &&
                                    stream != -1)
                            ) {
                                return
                            }
                            val cur =
                                intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)
                            val prev =
                                intent.getIntExtra(
                                    "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE",
                                    -1,
                                )
                            var dir = 0
                            if (cur >= 0 && prev >= 0 && cur != prev) {
                                dir = if (cur > prev) 1 else -1
                            }
                            if (dir != 0) {
                                pendingBroadcastVolDir = dir
                                pendingBroadcastVolMs = now
                                synchronized(volDumpWakeLock) { volDumpWakeLock.notifyAll() }
                            }
                        }
                    }
            }
            val filter = android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION")
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(volumeChangedReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(volumeChangedReceiver, filter)
            }
            volumeReceiverRegistered = true
        } catch (ignored: Throwable) {
            volumeReceiverRegistered = false
        }
    }

    @Synchronized
    private fun unregisterVolumeChangedReceiver() {
        if (!volumeReceiverRegistered) return
        volumeReceiverRegistered = false
        pendingBroadcastVolDir = 0
        pendingBroadcastVolMs = 0L
        try {
            if (volumeChangedReceiver != null) {
                unregisterReceiver(volumeChangedReceiver)
            }
        } catch (ignored: Throwable) {}
    }

    private fun ensureHiddenApiPolicyForBinderDump() {
        if (LocalAdb.hasWriteSecureSettings(this)) {
            try {
                val cr = getContentResolver()
                Settings.Global.putInt(cr, "hidden_api_policy", 1)
                Settings.Global.putInt(cr, "hidden_api_policy_p_apps", 1)
                Settings.Global.putInt(cr, "hidden_api_policy_pre_p_apps", 1)
            } catch (ignored: Throwable) {}
        }
    }

    fun syncVolumeHoldFix() {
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

    @Synchronized
    private fun registerVolumeLongPressListener(): Boolean {
        if (volLongPressRegistered) return true
        if (!LocalAdb.hasVolumeLongPressPermission(this)) return false
        try {
            if (LocalAdb.hasWriteSecureSettings(this)) {
                try {
                    val cr = getContentResolver()
                    Settings.Global.putInt(cr, "hidden_api_policy", 1)
                    Settings.Global.putInt(cr, "hidden_api_policy_p_apps", 1)
                    Settings.Global.putInt(cr, "hidden_api_policy_pre_p_apps", 1)
                } catch (ignored: Throwable) {}
            }
            val msm =
                getSystemService(Context.MEDIA_SESSION_SERVICE)
                    as android.media.session.MediaSessionManager?
            if (msm == null) return false
            val listenerClass =
                Class.forName(
                    "android.media.session.MediaSessionManager\$OnVolumeKeyLongPressListener"
                )
            val setMethod =
                android.media.session.MediaSessionManager::class
                    .java
                    .getMethod(
                        "setOnVolumeKeyLongPressListener",
                        listenerClass,
                        Handler::class.java,
                    )
            if (volLongPressProxy == null) {
                volLongPressProxy =
                    java.lang.reflect.Proxy.newProxyInstance(
                        listenerClass.getClassLoader(),
                        arrayOf<Class<*>?>(listenerClass),
                        { proxy, method, args ->
                            val mName = method!!.getName()
                            if (
                                ("onVolumeKeyLongPress" == mName &&
                                    args != null &&
                                    args.size == 1 &&
                                    args[0] is KeyEvent)
                            ) {
                                onSystemVolumeKeyLongPress(args[0] as KeyEvent)
                                return@newProxyInstance null
                            }
                            if ("equals" == mName && args != null && args.size == 1) {
                                return@newProxyInstance proxy === args[0]
                            }
                            if ("hashCode" == mName) {
                                return@newProxyInstance System.identityHashCode(proxy)
                            }
                            if ("toString" == mName) {
                                return@newProxyInstance "PowerServiceVolumeKeyLongPressListener"
                            }
                            null
                        },
                    )
            }
            setMethod.invoke(msm, volLongPressProxy, handler)
            volLongPressRegistered = true
            return true
        } catch (t: Throwable) {
            volLongPressRegistered = false
            return false
        }
    }

    @Synchronized
    private fun unregisterVolumeLongPressListener() {
        volDir = 0
        handler.removeCallbacks(volRepeatRunnable)
        if (!volLongPressRegistered) return
        volLongPressRegistered = false
        try {
            val msm =
                getSystemService(Context.MEDIA_SESSION_SERVICE)
                    as android.media.session.MediaSessionManager?
            if (msm != null) {
                val listenerClass =
                    Class.forName(
                        "android.media.session.MediaSessionManager\$OnVolumeKeyLongPressListener"
                    )
                val setMethod =
                    android.media.session.MediaSessionManager::class
                        .java
                        .getMethod(
                            "setOnVolumeKeyLongPressListener",
                            listenerClass,
                            Handler::class.java,
                        )
                setMethod.invoke(msm, null, null)
            }
        } catch (ignored: Throwable) {}
    }

    private fun onSystemVolumeKeyLongPress(event: KeyEvent?) {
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

    @Synchronized
    private fun startVolumeWatcher() {
        if (volWatchActive && volWatchThread != null && volWatchThread!!.isAlive()) {
            return
        }
        volWatchActive = true
        val appCtx = getApplicationContext()
        volWatchThread =
            Thread(
                {
                    LocalAdb.watchVolumeKeys(
                        appCtx,
                        { dir, down, isRepeat ->
                            if (
                                !down &&
                                    ButtonMapper.getVolumeHoldFixMode(appCtx) ==
                                        ButtonMapper.VOLUME_FIX_MODE_3
                            ) {
                                volDir = 0
                                mode3LastReleaseMs = SystemClock.uptimeMillis()
                                handler.removeCallbacks(volRepeatRunnable)
                            }
                            handler.post({ onVolumeKeyState(dir, down, isRepeat) })
                        },
                        {
                            (instance === this &&
                                volWatchActive &&
                                LocalAdb.getAdbMode(appCtx) == LocalAdb.ADB_MODE_PERSISTENT &&
                                ButtonMapper.isVolumeHoldFixEnabled(appCtx) &&
                                ((ButtonMapper.getVolumeHoldFixMode(appCtx) ==
                                    ButtonMapper.VOLUME_FIX_MODE_1 ||
                                    ButtonMapper.getVolumeHoldFixMode(appCtx) ==
                                        ButtonMapper.VOLUME_FIX_MODE_3 ||
                                    !LocalAdb.hasDumpPermission(appCtx))))
                        },
                    )
                },
                "vol-hold-watch",
            )
        volWatchThread!!.setDaemon(true)
        volWatchThread!!.start()
    }

    @Synchronized
    private fun stopVolumeWatcher() {
        volWatchActive = false
        volDir = 0
        handler.removeCallbacks(volRepeatRunnable)
        if (volWatchThread != null) {
            volWatchThread!!.interrupt()
            volWatchThread = null
        }
    }

    @Synchronized
    private fun startAudioDumpVolumeWatcher() {
        if (
            audioDumpWatchActive && audioDumpWatchThread != null && audioDumpWatchThread!!.isAlive()
        ) {
            return
        }
        audioDumpWatchActive = true
        val appCtx = getApplicationContext()
        val myPkg = appCtx!!.getPackageName()
        audioDumpWatchThread =
            Thread(
                {
                    var audioBinder: android.os.IBinder? = null
                    var inputBinder: android.os.IBinder? = null
                    val pm =
                        appCtx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager?
                    var prevLastWmLine: String? = null
                    var baselineInitialized = false
                    var wmKeyIsDown = false
                    var zeroKeyDownTicks = 0
                    var lastFastPulseMs = 0L
                    var lastFastPulseDir = 0

                    while (
                        instance === this &&
                            audioDumpWatchActive &&
                            ButtonMapper.isVolumeHoldFixEnabled(appCtx)
                    ) {
                        try {
                            val nowLoopMs = SystemClock.uptimeMillis()
                            val hasPendingBroadcast =
                                pendingBroadcastVolDir != 0 &&
                                    (nowLoopMs - pendingBroadcastVolMs) < 350L
                            // Pause binder dump polling while a game/emulator is in the foreground
                            // or during brief D-Pad bursts
                            // (never pause if a volume key is actively held or a VOLUME_CHANGED
                            // broadcast just arrived)
                            if (
                                foregroundIsGame ||
                                    (!wmKeyIsDown &&
                                        !hasPendingBroadcast &&
                                        (nowLoopMs - lastDpadEventUptimeMs) < 250L)
                            ) {
                                Thread.sleep(if (foregroundIsGame) 250L else 80L)
                                continue
                            }
                            val mode = ButtonMapper.getVolumeHoldFixMode(appCtx)
                            // In Mode 1 or Mode 3, when Persistent ADB Mode is active and getevent
                            // stream is connected, let getevent handle it
                            if (
                                ((mode == ButtonMapper.VOLUME_FIX_MODE_1 ||
                                    mode == ButtonMapper.VOLUME_FIX_MODE_3) &&
                                    LocalAdb.volWatchConnected)
                            ) {
                                if (wmKeyIsDown) {
                                    wmKeyIsDown = false
                                    volDir = 0
                                    handler.removeCallbacks(volRepeatRunnable)
                                    handler.post({ onVolumeKeyState(0, false, false) })
                                }
                                prevLastWmLine = null
                                baselineInitialized = false
                                Thread.sleep(1000L)
                                continue
                            }
                            // Require android.permission.DUMP and interactive screen
                            if (
                                !LocalAdb.hasDumpPermission(appCtx) ||
                                    (pm != null && !pm.isInteractive())
                            ) {
                                if (wmKeyIsDown) {
                                    wmKeyIsDown = false
                                    volDir = 0
                                    handler.removeCallbacks(volRepeatRunnable)
                                    handler.post({ onVolumeKeyState(0, false, false) })
                                }
                                prevLastWmLine = null
                                baselineInitialized = false
                                Thread.sleep(1200L)
                                continue
                            }
                            if (audioBinder == null || inputBinder == null) {
                                try {
                                    val sm = Class.forName("android.os.ServiceManager")
                                    val getService = sm.getMethod("getService", String::class.java)
                                    if (audioBinder == null) {
                                        audioBinder =
                                            getService.invoke(null, Context.AUDIO_SERVICE)
                                                as android.os.IBinder?
                                    }
                                    if (inputBinder == null) {
                                        inputBinder =
                                            getService.invoke(null, Context.INPUT_SERVICE)
                                                as android.os.IBinder?
                                        cachedInputBinder = inputBinder
                                    }
                                } catch (ignored: Throwable) {}

                                if (audioBinder == null && inputBinder == null) {
                                    Thread.sleep(2000L)
                                    continue
                                }
                            }

                            // Fast universal broadcast + InputReader trigger (works on Android 8
                            // Philips, Android 9 MiTV-AXS00,
                            // and any OEM TV even when dumpsys audio lacks or formats volume event
                            // logs differently!)
                            if (!wmKeyIsDown && pendingBroadcastVolDir != 0) {
                                val bDir = pendingBroadcastVolDir
                                val bAge = SystemClock.uptimeMillis() - pendingBroadcastVolMs
                                pendingBroadcastVolDir = 0
                                if (
                                    (bAge < 350L &&
                                        !((mode == ButtonMapper.VOLUME_FIX_MODE_3 &&
                                            SystemClock.uptimeMillis() - mode3LastReleaseMs <
                                                260L)))
                                ) {
                                    val kd = checkHardwareKeyDownState(inputBinder)
                                    if (kd == 1) {
                                        wmKeyIsDown = true
                                        zeroKeyDownTicks = 0
                                        lastKeyActiveTime = SystemClock.uptimeMillis()
                                        val d = bDir
                                        handler.post({ onVolumeKeyState(d, true, false) })
                                    }
                                }
                            }

                            // Mode 3 (Onn TV Box) fast release loop: while key is down, skip
                            // AudioService dump completely
                            // and poll InputReader KeyDowns every 10ms so release stops volume
                            // steps with 0 overshoot!
                            if (
                                mode == ButtonMapper.VOLUME_FIX_MODE_3 &&
                                    (wmKeyIsDown || volDir != 0)
                            ) {
                                val kd = checkHardwareKeyDownState(inputBinder)
                                if (kd == 0) {
                                    wmKeyIsDown = false
                                    zeroKeyDownTicks = 0
                                    volDir = 0
                                    mode3LastReleaseMs = SystemClock.uptimeMillis()
                                    handler.removeCallbacks(volRepeatRunnable)
                                    handler.post({ onVolumeKeyState(0, false, false) })
                                    Thread.sleep(25L)
                                    continue
                                } else if (kd == 1) {
                                    lastKeyActiveTime = SystemClock.uptimeMillis()
                                    Thread.sleep(10L)
                                    continue
                                }
                            }

                            // Fast idle path: on Android 10+ Mode 1 with native
                            // OnVolumeKeyLongPressListener active,
                            // avoid polling AudioService.dump() while completely idle;
                            // VOLUME_CHANGED_ACTION still
                            // wakes this thread in <1ms via volDumpWakeLock.notifyAll().
                            if (
                                (mode == ButtonMapper.VOLUME_FIX_MODE_1 &&
                                    volLongPressRegistered &&
                                    Build.VERSION.SDK_INT >= 29 &&
                                    !wmKeyIsDown &&
                                    !hasPendingBroadcast &&
                                    volDir == 0)
                            ) {
                                synchronized(volDumpWakeLock) { volDumpWakeLock.wait(1000L) }
                                continue
                            }

                            var secondLastWmLine: String? = null
                            var lastWmLine: String? = null
                            if (audioBinder != null) {
                                val pipe = android.os.ParcelFileDescriptor.createPipe()
                                val readPfd = pipe!![0]
                                val writePfd = pipe[1]
                                val binderRef = audioBinder

                                // Run dump() on the shared daemon writer pool (zero per-tick thread
                                // creation)
                                DUMP_WRITER_EXEC.execute({
                                    try {
                                        binderRef.dump(
                                            writePfd!!.getFileDescriptor(),
                                            arrayOfNulls<String?>(0),
                                        )
                                    } catch (ignored: Throwable) {} finally {
                                        try {
                                            writePfd!!.close()
                                        } catch (ignored: Throwable) {}
                                    }
                                })

                                try {
                                    java.io
                                        .BufferedReader(
                                            java.io.InputStreamReader(
                                                android.os.ParcelFileDescriptor
                                                    .AutoCloseInputStream(readPfd),
                                                java.nio.charset.StandardCharsets.UTF_8,
                                            ),
                                            8192,
                                        )
                                        .use({ br ->
                                            var line: String?
                                            var inVolumeEvents = false
                                            while (br.readLine().also { line = it } != null) {
                                                if (!inVolumeEvents) {
                                                    if (line!!.contains("volume changes")) {
                                                        inVolumeEvents = true
                                                    }
                                                    continue
                                                }
                                                if (isExternalVolumeEventLine(line, myPkg)) {
                                                    secondLastWmLine = lastWmLine
                                                    lastWmLine = line
                                                } else if (
                                                    line!!.startsWith("Events log:") ||
                                                        line!!.startsWith("Audio event log:")
                                                ) {
                                                    break
                                                }
                                            }
                                        })
                                } catch (ignored: Throwable) {}
                            }

                            if (!baselineInitialized) {
                                prevLastWmLine = lastWmLine
                                baselineInitialized = true
                            } else if (lastWmLine == null) {
                                if (!wmKeyIsDown) {
                                    prevLastWmLine = null
                                }
                            } else if (lastWmLine != prevLastWmLine) {
                                val dir = parseVolumeEventDirection(lastWmLine)
                                if (mode == ButtonMapper.VOLUME_FIX_MODE_3) {
                                    // Mode 3 (Onn TV Box): Ignore trailing AudioService lines
                                    // during 260ms cooldown after release,
                                    // and require live hardware KeyDowns == 1 before starting
                                    // repeat
                                    if (SystemClock.uptimeMillis() - mode3LastReleaseMs < 260L) {
                                        prevLastWmLine = lastWmLine
                                    } else if (dir != 0) {
                                        val kd = checkHardwareKeyDownState(inputBinder)
                                        if (kd == 1) {
                                            wmKeyIsDown = true
                                            zeroKeyDownTicks = 0
                                            lastKeyActiveTime = SystemClock.uptimeMillis()
                                            prevLastWmLine = lastWmLine
                                            val d = dir
                                            handler.post({ onVolumeKeyState(d, true, false) })
                                        } else {
                                            prevLastWmLine = lastWmLine
                                            if (wmKeyIsDown || volDir != 0) {
                                                wmKeyIsDown = false
                                                volDir = 0
                                                mode3LastReleaseMs = SystemClock.uptimeMillis()
                                                handler.removeCallbacks(volRepeatRunnable)
                                                handler.post({ onVolumeKeyState(0, false, false) })
                                            }
                                        }
                                    } else {
                                        prevLastWmLine = lastWmLine
                                        if (wmKeyIsDown || volDir != 0) {
                                            wmKeyIsDown = false
                                            volDir = 0
                                            mode3LastReleaseMs = SystemClock.uptimeMillis()
                                            handler.removeCallbacks(volRepeatRunnable)
                                            handler.post({ onVolumeKeyState(0, false, false) })
                                        }
                                    }
                                } else if (mode == ButtonMapper.VOLUME_FIX_MODE_1) {
                                    // Mode 1 (Standard): Use InputReader hardware key-down state to
                                    // distinguish active hold vs released tap
                                    val singleNewEvent =
                                        ((prevLastWmLine == null && secondLastWmLine == null) ||
                                            (prevLastWmLine != null &&
                                                secondLastWmLine != null &&
                                                secondLastWmLine == prevLastWmLine))
                                    if (dir != 0) {
                                        val kd = checkHardwareKeyDownState(inputBinder)
                                        if (
                                            kd == 1 || (kd == -1 && !wmKeyIsDown && singleNewEvent)
                                        ) {
                                            wmKeyIsDown = true
                                            zeroKeyDownTicks = 0
                                            lastKeyActiveTime = SystemClock.uptimeMillis()
                                            prevLastWmLine = lastWmLine
                                            val d = dir
                                            handler.post({ onVolumeKeyState(d, true, false) })
                                        } else {
                                            prevLastWmLine = lastWmLine
                                            if (wmKeyIsDown) {
                                                wmKeyIsDown = false
                                                zeroKeyDownTicks = 0
                                                handler.post({ onVolumeKeyState(0, false, false) })
                                            }
                                        }
                                    } else {
                                        // dir == 0 (e.g. dir:ADJUST_SAME logged on ACTION_UP)
                                        prevLastWmLine = lastWmLine
                                        if (wmKeyIsDown) {
                                            wmKeyIsDown = false
                                            zeroKeyDownTicks = 0
                                            handler.post({ onVolumeKeyState(0, false, false) })
                                        }
                                    }
                                } else {
                                    // Mode 2 (HY320 / Projector): Combine AudioService dump with
                                    // InputReader hardware key state
                                    // so holding longer than ~1.5s never gets out-of-phase or
                                    // mistakes ACTION_UP for ACTION_DOWN
                                    val kd = checkHardwareKeyDownState(inputBinder)
                                    if (dir == 0 || kd == 0) {
                                        // Hardware key is already UP (released) or dir is
                                        // ADJUST_SAME
                                        prevLastWmLine = lastWmLine
                                        if (wmKeyIsDown) {
                                            wmKeyIsDown = false
                                            zeroKeyDownTicks = 0
                                            handler.post({ onVolumeKeyState(0, false, false) })
                                        } else if (dir != 0) {
                                            val nowMs = SystemClock.uptimeMillis()
                                            if (
                                                lastFastPulseDir == dir &&
                                                    (nowMs - lastFastPulseMs) < 220L
                                            ) {
                                                val d = dir
                                                handler.post({ stepVolume(d) })
                                            }
                                            lastFastPulseDir = dir
                                            lastFastPulseMs = nowMs
                                        }
                                    } else if (kd == 1) {
                                        // Hardware key is physically held DOWN right now
                                        zeroKeyDownTicks = 0
                                        lastKeyActiveTime = SystemClock.uptimeMillis()
                                        prevLastWmLine = lastWmLine
                                        if (!wmKeyIsDown) {
                                            wmKeyIsDown = true
                                            val d = dir
                                            handler.post({ onVolumeKeyState(d, true, false) })
                                        }
                                    } else {
                                        // Fallback when InputReader state is unavailable (kd == -1)
                                        if (!wmKeyIsDown) {
                                            val singleNewEvent =
                                                ((prevLastWmLine == null &&
                                                    secondLastWmLine == null) ||
                                                    (prevLastWmLine != null &&
                                                        secondLastWmLine != null &&
                                                        secondLastWmLine == prevLastWmLine))
                                            if (singleNewEvent && dir != 0) {
                                                wmKeyIsDown = true
                                                zeroKeyDownTicks = 0
                                                lastKeyActiveTime = SystemClock.uptimeMillis()
                                                prevLastWmLine = lastWmLine
                                                val d = dir
                                                handler.post({ onVolumeKeyState(d, true, false) })
                                            } else {
                                                val nowMs = SystemClock.uptimeMillis()
                                                if (
                                                    dir != 0 &&
                                                        lastFastPulseDir == dir &&
                                                        (nowMs - lastFastPulseMs) < 250L
                                                ) {
                                                    val d = dir
                                                    handler.post({ stepVolume(d) })
                                                }
                                                lastFastPulseDir = dir
                                                lastFastPulseMs = nowMs
                                                prevLastWmLine = lastWmLine
                                            }
                                        } else {
                                            wmKeyIsDown = false
                                            zeroKeyDownTicks = 0
                                            prevLastWmLine = lastWmLine
                                            handler.post({ onVolumeKeyState(0, false, false) })
                                        }
                                    }
                                }
                            }

                            // While wmKeyIsDown is true (Mode 1, Mode 2, Mode 3), poll InputReader
                            // hardware KeyDowns
                            // so releasing the button after a short or long hold always stops
                            // volume adjustment immediately.
                            if (wmKeyIsDown) {
                                val kd = checkHardwareKeyDownState(inputBinder)
                                if (kd == 0) {
                                    zeroKeyDownTicks++
                                    if (mode == ButtonMapper.VOLUME_FIX_MODE_3) {
                                        wmKeyIsDown = false
                                        zeroKeyDownTicks = 0
                                        volDir = 0
                                        mode3LastReleaseMs = SystemClock.uptimeMillis()
                                        handler.removeCallbacks(volRepeatRunnable)
                                        handler.post({ onVolumeKeyState(0, false, false) })
                                    } else if (
                                        mode == ButtonMapper.VOLUME_FIX_MODE_1 ||
                                            zeroKeyDownTicks >= 2
                                    ) {
                                        wmKeyIsDown = false
                                        zeroKeyDownTicks = 0
                                        handler.post({ onVolumeKeyState(0, false, false) })
                                    }
                                } else if (kd == 1) {
                                    zeroKeyDownTicks = 0
                                    lastKeyActiveTime = SystemClock.uptimeMillis()
                                }
                            }

                            val sleepMs =
                                if ((mode == ButtonMapper.VOLUME_FIX_MODE_3))
                                    (if (wmKeyIsDown) 12L else 80L)
                                else (if (wmKeyIsDown) 45L else 160L)
                            synchronized(volDumpWakeLock) { volDumpWakeLock.wait(sleepMs) }
                        } catch (ie: InterruptedException) {
                            break
                        } catch (t: Throwable) {
                            try {
                                Thread.sleep(500L)
                            } catch (ie: InterruptedException) {
                                break
                            }
                        }
                    }
                    if (wmKeyIsDown) {
                        handler.post({ onVolumeKeyState(0, false, false) })
                    }
                },
                "vol-audio-dump-watch",
            )
        audioDumpWatchThread!!.setDaemon(true)
        audioDumpWatchThread!!.start()
    }

    @Synchronized
    private fun stopAudioDumpVolumeWatcher() {
        audioDumpWatchActive = false
        volDir = 0
        handler.removeCallbacks(volRepeatRunnable)
        synchronized(volDumpWakeLock) { volDumpWakeLock.notifyAll() }
        if (audioDumpWatchThread != null) {
            audioDumpWatchThread!!.interrupt()
            audioDumpWatchThread = null
        }
    }

    public override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        val code = event.getKeyCode()
        // Fast-bypass D-Pad arrow keys immediately so holding down arrow keys never stutters or
        // gets stuck
        if (
            (code == KeyEvent.KEYCODE_DPAD_UP ||
                code == KeyEvent.KEYCODE_DPAD_DOWN ||
                code == KeyEvent.KEYCODE_DPAD_LEFT ||
                code == KeyEvent.KEYCODE_DPAD_RIGHT)
        ) {
            lastDpadEventUptimeMs = SystemClock.uptimeMillis()
            return false
        }
        // Fast-bypass standard gamepad controller buttons
        // (A/B/X/Y/L1/R1/L2/R2/Start/Select/Thumb/Mode)
        // without checking SOURCE_GAMEPAD/SOURCE_JOYSTICK, because many Bluetooth TV remotes
        // (Xiaomi, TCL, etc.)
        // advertise SOURCE_GAMEPAD in their HID descriptor. Games/emulators also disable key
        // filtering via foregroundIsGame.
        if (code >= KeyEvent.KEYCODE_BUTTON_A && code <= KeyEvent.KEYCODE_BUTTON_MODE) {
            return false
        }
        if (
            (event.getAction() == KeyEvent.ACTION_DOWN &&
                event.getRepeatCount() == 0 &&
                ((code == KeyEvent.KEYCODE_BACK ||
                    code == KeyEvent.KEYCODE_HOME ||
                    code == KeyEvent.KEYCODE_ESCAPE ||
                    code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
                    code == KeyEvent.KEYCODE_MEDIA_STOP ||
                    code == KeyEvent.KEYCODE_MEDIA_PAUSE ||
                    code == KeyEvent.KEYCODE_DPAD_CENTER)))
        ) {
            MediaWatchService.pollActiveSessionsImmediate(this)
        }
        // Fallback when LocalAdb getevent watcher is not connected (all modes)
        val vMode = ButtonMapper.getVolumeHoldFixMode(this)
        if (
            (!LocalAdb.volWatchConnected &&
                (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) &&
                ButtonMapper.isVolumeHoldFixEnabled(this) &&
                !ButtonMapper.isKeyCustomMapped(this, code))
        ) {
            val dir = if ((code == KeyEvent.KEYCODE_VOLUME_UP)) 1 else -1
            val action = event.getAction()
            if (action == KeyEvent.ACTION_DOWN) {
                onVolumeKeyState(dir, true, event.getRepeatCount() > 0)
            } else if (action == KeyEvent.ACTION_UP) {
                if (vMode == ButtonMapper.VOLUME_FIX_MODE_3) {
                    volDir = 0
                    mode3LastReleaseMs = SystemClock.uptimeMillis()
                    handler.removeCallbacks(volRepeatRunnable)
                }
                onVolumeKeyState(dir, false, false)
            }
            return false
        }
        if (ButtonMapper.handleKeyEvent(this, event)) {
            return true
        }
        return super.onKeyEvent(event)
    }

    public override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (
            e != null &&
                e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                e.getPackageName() != null
        ) {
            try {
                val fgPkg = e.getPackageName()!!.toString()
                val clsName = if (e.getClassName() != null) e.getClassName()!!.toString() else ""
                // Ignore system UI overlays (volume dialog, toast, status bar) when updating
                // game/foreground state
                if (!isTransientOverlayOrIme(fgPkg)) {
                    val isOwnOverlay =
                        (fgPkg == getPackageName() &&
                            ((ControlPanelOverlay.isShowing ||
                                RecentAppsOverlay.isShowing ||
                                AllAppsOverlay.isShowing ||
                                PinLock.isShowing ||
                                clsName.startsWith("android.widget."))))
                    if (!isOwnOverlay) {
                        lastForegroundAppPackage = fgPkg
                        if (fgPkg != getPackageName()) {
                            lastExternalForegroundPackage = fgPkg
                        }
                    }
                    val isGame = isGameOrEmulatorPackage(this, fgPkg)
                    foregroundIsGame = isGame
                    setKeyFilteringEnabled(!isGame)
                }
                try {
                    RecentAppsOverlay.recordAppUsed(this, fgPkg)
                } catch (ignored: Throwable) {}

                try {
                    MediaWatchService.pollActiveSessionsAsync(this)
                } catch (ignored: Throwable) {}

                // Escape Android FallbackHome (e.g. Xiaomi MiTV-ASTP0 when stock launcher is
                // disabled)
                val lowCls = clsName.toLowerCase(java.util.Locale.US)
                if (lowCls.contains("fallbackhome")) {
                    var unlocked = true
                    if (Build.VERSION.SDK_INT >= 24) {
                        try {
                            val um =
                                getSystemService(Context.USER_SERVICE) as android.os.UserManager?
                            if (um != null && !um.isUserUnlocked()) unlocked = false
                        } catch (ignored: Throwable) {}
                    }
                    if (unlocked) {
                        BootReceiver.launchHomeImmediately(this)
                        return
                    }
                }

                // Caffeine Mode: deny Android TV's automatic Ambient Mode / Backdrop / Dream
                // screensaver
                if (
                    (isCaffeineEnabled(this) &&
                        (("com.google.android.backdrop" == fgPkg ||
                            clsName.contains("Somnambulator") ||
                            clsName.contains("DreamService"))))
                ) {
                    ensureCaffeineWakeLock(getApplicationContext(), true)
                    performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    return
                }

                // OEM Home Button Fix (Fire TV, Google TV, Android TV):
                // On Google TV & Fire OS, the OS intercepts KEYCODE_HOME before onKeyEvent and
                // launches the stock launcher.
                // When Home Button Fix is enabled, intercept its window immediately!
                if (ButtonMapper.isHomeFixEnabled(this)) {
                    if (Perms.isAnySystemLauncherPackage(this, fgPkg)) {
                        val cls = e.getClassName()
                        if (
                            ("com.google.android.apps.tv.launcherx" == fgPkg &&
                                (cls == null || !cls.toString().contains("HomeActivity")))
                        ) {
                            // Allow Google TV Dashboard / Quick Settings and ReauthActivity through
                        } else {
                            BootReceiver.launchHomeImmediately(this)
                            return
                        }
                    }
                }

                // Fast boot guard: during the first 60s after system boot, if "Launch on System
                // Boot" is enabled
                // and any stock OEM/Chinese TV launcher pops to the foreground, immediately bring
                // tvOS Launcher to front!
                if (
                    (SystemClock.elapsedRealtime() < 180_000L &&
                        (SystemClock.elapsedRealtime() - serviceConnectedElapsedMs) < 60_000L &&
                        BootReceiver.isLaunchOnBootEnabled(this))
                ) {
                    if (Perms.isAnySystemLauncherPackage(this, fgPkg)) {
                        val cls = e.getClassName()
                        if (
                            ("com.google.android.apps.tv.launcherx" == fgPkg &&
                                (cls == null || !cls.toString().contains("HomeActivity")))
                        ) {
                            // Allow Google TV settings/dialogs
                        } else {
                            BootReceiver.launchHomeImmediately(this)
                            return
                        }
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.w("tvOSLauncher", "onAccessibilityEvent error", t)
            }
        }
        if (current == null) return
        var root: AccessibilityNodeInfo? = null
        try {
            root = getRootInActiveWindow()
            if (root == null) return
            if (!clickedStop) {
                val stop =
                    findButton(
                        root,
                        "force stop",
                        "force_stop",
                        "forcestop",
                        "zorla durdur",
                        "durdurmaya zorla",
                        "arr\u00eater",
                        "forzar detenci\u00f3n",
                        "beenden erzwingen",
                        "\u5f3a\u884c\u505c\u6b62",
                        "\u05d0\u05d9\u05dc\u05d5\u05e5 \u05e2\u05e6\u05d9\u05e8\u05d4",
                        "\u05e2\u05e6\u05d9\u05e8\u05d4 \u05d1\u05db\u05e4\u05d9\u05d9\u05d4",
                        "\u05e2\u05e6\u05d9\u05e8\u05d4 \u05de\u05d0\u05d5\u05dc\u05e6\u05ea",
                    )
                if (stop != null) {
                    if (!stop.isEnabled()) {
                        advance()
                        return
                    }
                    stop.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    clickedStop = true
                    handler.removeCallbacks(timeout)
                    handler.postDelayed(timeout, 1500)
                    return
                }
            }
            if (clickedStop && !clickedOk) {
                val ok =
                    findButton(
                        root,
                        "android:id/button1",
                        "ok",
                        "tamam",
                        "force stop",
                        "zorla durdur",
                        "\u05d0\u05d9\u05e9\u05d5\u05e8",
                    )
                if (ok != null && ok.isEnabled()) {
                    ok.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    clickedOk = true
                    handler.removeCallbacks(timeout)
                    handler.postDelayed(timeout, 250)
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("tvOSLauncher", "onAccessibilityEvent forceStop error", t)
        } finally {
            if (root != null) {
                try {
                    root.recycle()
                } catch (ignored: Throwable) {}
            }
        }
    }

    class PairingScreenScan {
        var pairCode: String? = ""
        var pairHost: String? = ""
        var pairPort = 0
        var connectHost: String? = ""
        var connectPort = 0
        var isPairingDialog = false
    }

    public override fun onInterrupt() {}

    companion object {
        var instance: PowerService? = null

        private val queue = ArrayList<String?>()
        private var onDone: Runnable? = null
        private var current: String? = null
        private var clickedStop: Boolean = false
        private var clickedOk: Boolean = false
        private val handler = Handler(Looper.getMainLooper())
        private val timeout = Runnable({ advance() })
        private val DUMP_WRITER_EXEC = Ui.newIdlePool(1, 15L, "vol-dump-writer")
        @Volatile var lastForegroundAppPackage: String? = ""
        @Volatile var lastExternalForegroundPackage: String? = ""
        private val VOL_REPEAT_INITIAL_MS = 280L
        private val VOL_REPEAT_INTERVAL_MS = 85L

        fun isTransientOverlayOrIme(pkg: String?): Boolean {
            if (pkg == null || pkg.isEmpty()) return true
            if ("com.android.systemui" == pkg || "android" == pkg) return true
            val lower = pkg.toLowerCase(java.util.Locale.US)
            return (lower.contains("inputmethod") ||
                lower.contains("keyboard") ||
                lower.contains("gboard") ||
                lower.contains("leanback.ime") ||
                lower.endsWith(".ime") ||
                "com.google.android.katniss" == pkg)
        }

        /**
         * Returns the package name of the topmost live application window (ignoring accessibility
         * overlays, system UI, and IMEs). Returns `selfPkg` when our own Activity is on top, an
         * external package name when another app is in the foreground, or `""` if unavailable.
         */
        fun getTopApplicationWindowPackage(c: Context?): String {
            val svc = instance
            if (svc == null) return ""
            try {
                if (Build.VERSION.SDK_INT >= 21) {
                    val windows = svc.getWindows()
                    if (windows != null && !windows.isEmpty()) {
                        var bestPkg: String? = ""
                        var bestLayer = Integer.MIN_VALUE
                        for (w in windows) {
                            if (w == null) continue
                            if (
                                w.getType() !=
                                    android.view.accessibility.AccessibilityWindowInfo
                                        .TYPE_APPLICATION
                            ) {
                                continue
                            }
                            var root: AccessibilityNodeInfo? = null
                            try {
                                root = w.getRoot()
                                if (root == null || root.getPackageName() == null) continue
                                val pkg = root.getPackageName()!!.toString()
                                if (isTransientOverlayOrIme(pkg)) continue
                                val layer = w.getLayer()
                                if (bestPkg!!.isEmpty() || layer >= bestLayer) {
                                    bestLayer = layer
                                    bestPkg = pkg
                                }
                            } catch (ignored: Throwable) {} finally {
                                if (root != null) {
                                    try {
                                        root.recycle()
                                    } catch (ignored: Throwable) {}
                                }
                            }
                        }
                        if (!bestPkg!!.isEmpty()) return bestPkg
                    }
                }
            } catch (ignored: Throwable) {}

            var activeRoot: AccessibilityNodeInfo? = null
            try {
                activeRoot = svc.getRootInActiveWindow()
                if (activeRoot != null && activeRoot.getPackageName() != null) {
                    val pkg = activeRoot.getPackageName()!!.toString()
                    if (!isTransientOverlayOrIme(pkg)) {
                        return pkg
                    }
                }
            } catch (ignored: Throwable) {} finally {
                if (activeRoot != null) {
                    try {
                        activeRoot.recycle()
                    } catch (ignored: Throwable) {}
                }
            }
            return ""
        }

        fun getActiveContextOr(fallback: Context?): Context? {
            val s = instance
            return if (s != null) s else fallback
        }

        /**
         * Repairs Accessibility Service on unlocked boot / package update (fixes MIUI TV resetting
         * enabled_accessibility_services on reboot or adb install -r) and reports whether Home
         * should be forced to foreground because FallbackHome or Home Fix is active.
         */
        fun onBootOrPackageReplaced(c: Context?, isLockedBoot: Boolean): Boolean {
            if (c == null || isLockedBoot) return false
            val appCtx = c.getApplicationContext()
            if (Build.VERSION.SDK_INT >= 24) {
                try {
                    val um =
                        appCtx!!.getSystemService(Context.USER_SERVICE) as android.os.UserManager?
                    if (um != null && !um.isUserUnlocked()) return false
                } catch (ignored: Throwable) {}
            }
            try {
                LocalAdb.ensureKeepAliveWatchdog(appCtx)
                LocalAdb.checkAndRepairPermissionsIfNeeded(appCtx, true)
                LocalAdb.scheduleKeepAliveRepair(appCtx, 4_000L)
                LocalAdb.scheduleKeepAliveRepair(appCtx, 12_000L)
            } catch (ignored: Throwable) {}

            try {
                return ButtonMapper.isHomeFixEnabled(appCtx) || Perms.isFallbackHomeActive(appCtx)
            } catch (ignored: Throwable) {
                return false
            }
        }

        private fun isGameOrEmulatorPackage(c: Context?, pkg: String?): Boolean {
            if (c == null || pkg == null || pkg.isEmpty()) return false
            if (pkg == c.getPackageName()) return false
            val lower = pkg.toLowerCase(java.util.Locale.US)
            if (
                (lower.contains("ppsspp") ||
                    lower.contains("retroarch") ||
                    lower.contains("dolphinemu") ||
                    lower.contains("aethersx2") ||
                    lower.contains("duckstation") ||
                    lower.contains("epsxe") ||
                    lower.contains("citra") ||
                    lower.contains("lime3ds") ||
                    lower.contains("lemuroid") ||
                    lower.contains("mupen64") ||
                    lower.contains("drastic") ||
                    lower.contains("redream") ||
                    lower.contains("flycast") ||
                    lower.contains("vita3k") ||
                    lower.contains("yuzu") ||
                    lower.contains("sudachi") ||
                    lower.contains("skyline") ||
                    lower.contains("winlator") ||
                    lower.contains("steamlink") ||
                    lower.contains("limelight") ||
                    lower.contains("moonlight") ||
                    lower.contains("geforcenow"))
            ) {
                return true
            }
            try {
                val ai = c.getPackageManager()!!.getApplicationInfo(pkg, 0)
                if (ai != null) {
                    if ((ai.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0) {
                        return true
                    }
                    if (
                        Build.VERSION.SDK_INT >= 26 &&
                            ai.category == android.content.pm.ApplicationInfo.CATEGORY_GAME
                    ) {
                        return true
                    }
                }
            } catch (ignored: Throwable) {}

            return false
        }

        // Caffeine Mode (denies Android TV idle / sleep / automatic ambient mode)
        private var caffeineWakeLock: android.os.PowerManager.WakeLock? = null
        private val caffeineHeartbeat =
            object : Runnable {
                public override fun run() {
                    val ctx = if (instance != null) instance else MainActivity.activeInstance
                    if (ctx != null && isCaffeineEnabled(ctx)) {
                        ensureCaffeineWakeLock(ctx, true)
                        handler.postDelayed(this, 45_000L)
                    }
                }
            }

        fun isCaffeineEnabled(c: Context?): Boolean {
            if (c == null) return false
            return c.getSharedPreferences("settings", Context.MODE_PRIVATE)!!.getBoolean(
                "caffeine_mode",
                false,
            )
        }

        fun setCaffeineEnabled(c: Context?, enabled: Boolean) {
            if (c == null) return
            c.getSharedPreferences("settings", Context.MODE_PRIVATE)!!
                .edit()!!
                .putBoolean("caffeine_mode", enabled)!!
                .apply()
            syncCaffeine(c)
        }

        fun syncCaffeine(c: Context?) {
            if (c == null) return
            val en = isCaffeineEnabled(c)
            ensureCaffeineWakeLock(c.getApplicationContext(), en)
            handler.removeCallbacks(caffeineHeartbeat)
            if (en) {
                handler.postDelayed(caffeineHeartbeat, 45_000L)
            }
            if (MainActivity.activeInstance != null) {
                MainActivity.activeInstance!!.runOnUiThread({
                    if (MainActivity.activeInstance != null) {
                        MainActivity.activeInstance!!.syncCaffeineWindowFlag()
                    }
                })
            }
        }

        @Synchronized
        private fun ensureCaffeineWakeLock(appCtx: Context?, acquire: Boolean) {
            try {
                if (acquire) {
                    if (caffeineWakeLock == null) {
                        val pm =
                            appCtx!!.getSystemService(Context.POWER_SERVICE)
                                as android.os.PowerManager?
                        if (pm != null) {
                            caffeineWakeLock =
                                pm.newWakeLock(
                                    (android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                                        android.os.PowerManager.ON_AFTER_RELEASE),
                                    "tvoslauncher:CaffeineWakeLock",
                                )
                            caffeineWakeLock!!.setReferenceCounted(false)
                        }
                    }
                    if (caffeineWakeLock != null && !caffeineWakeLock!!.isHeld()) {
                        caffeineWakeLock!!.acquire()
                    }
                } else {
                    if (caffeineWakeLock != null && caffeineWakeLock!!.isHeld()) {
                        caffeineWakeLock!!.release()
                    }
                }
            } catch (ignored: Throwable) {}
        }

        /**
         * Queries InputManagerService ("input" binder) InputReader state in-process using DUMP
         * permission. Returns: 1 if at least one hardware input device reports KeyDowns > 0
         * ("KeyDowns: 1 keys currently down", etc.) 0 if InputReader state was read and all devices
         * report "KeyDowns: 0 keys currently down" -1 if inputBinder is unavailable or dump could
         * not be parsed
         */
        private fun checkHardwareKeyDownState(inputBinder: android.os.IBinder?): Int {
            if (inputBinder == null) return -1
            var pipe: Array<android.os.ParcelFileDescriptor?>? = null
            try {
                pipe = android.os.ParcelFileDescriptor.createPipe()
                val readPfd = pipe!![0]
                val writePfd = pipe[1]
                DUMP_WRITER_EXEC.execute({
                    try {
                        inputBinder.dump(writePfd!!.getFileDescriptor(), arrayOfNulls<String?>(0))
                    } catch (ignored: Throwable) {} finally {
                        try {
                            writePfd!!.close()
                        } catch (ignored: Throwable) {}
                    }
                })

                var sawAnyKeyDownsLine = false
                var anyDown = false
                java.io
                    .BufferedReader(
                        java.io.InputStreamReader(
                            android.os.ParcelFileDescriptor.AutoCloseInputStream(readPfd),
                            java.nio.charset.StandardCharsets.UTF_8,
                        ),
                        4096,
                    )
                    .use({ br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            if (line!!.contains("KeyDowns:")) {
                                sawAnyKeyDownsLine = true
                                if (!line!!.contains("KeyDowns: 0 ")) {
                                    anyDown = true
                                    break
                                }
                            } else if (line!!.startsWith("Input Dispatcher State:")) {
                                break
                            }
                        }
                    })
                if (!sawAnyKeyDownsLine) return -1
                return if (anyDown) 1 else 0
            } catch (ignored: Throwable) {
                if (pipe != null) {
                    try {
                        pipe[0]!!.close()
                    } catch (ignored2: Throwable) {}

                    try {
                        pipe[1]!!.close()
                    } catch (ignored2: Throwable) {}
                }
                return -1
            }
        }

        /**
         * Volume Hold Fix Engine using AudioService + InputManagerService Binder dumps:
         * - Mode 1 (Standard - Default): Active when LocalAdb getevent is NOT connected (Secure
         *   Mode). Matches both "Audio event log: volume changes" (Android 9-12) and "Events log:
         *   volume changes" (Android 13-14+), and uses InputManagerService InputReader ("KeyDowns:
         *   N keys currently down") for instant, deterministic key-hold and key-release detection.
         * - Mode 2 (HY320 / Projector): Active in both Secure Mode and Persistent ADB Mode,
         *   matching "volume changes" plus IR pulse-burst handling.
         * - Mode 3 (Onn TV Box): Ultra-fast 10ms InputReader release polling while held + 260ms
         *   post-release cooldown so releasing the button stops volume steps immediately with 0
         *   extra taps.
         */
        private fun isExternalVolumeEventLine(line: String?, myPkg: String?): Boolean {
            if (line == null || line.isEmpty()) return false
            if (myPkg != null && !myPkg.isEmpty() && line.contains(myPkg)) return false
            val isAdjustCall =
                (line.contains("adjustSuggestedStreamVolume") ||
                    line.contains("adjustStreamVolume") ||
                    line.contains("adjustVolume"))
            if (!isAdjustCall) return false
            // Match AOSP ("from android/WindowManager", "from android"), SystemUI, Xiaomi MiTV /
            // PatchWall,
            // Philips, MediaTek, Amlogic, Realtek OEM volume dispatchers.
            return (line.contains("from android") ||
                line.contains("from com.android.systemui") ||
                line.contains("from com.xiaomi.") ||
                line.contains("from com.mitv.") ||
                line.contains("from com.miui.") ||
                line.contains("WindowManager") ||
                line.contains("MediaSession") ||
                line.contains("from system"))
        }

        private fun parseVolumeEventDirection(line: String?): Int {
            if (line == null) return 0
            if (
                (line.contains("dir:ADJUST_RAISE") ||
                    line.contains("dir:1 ") ||
                    line.contains("dir:1)") ||
                    line.contains("dir: 1 ") ||
                    line.contains("direction:1"))
            ) {
                return 1
            }
            if (
                (line.contains("dir:ADJUST_LOWER") ||
                    line.contains("dir:-1 ") ||
                    line.contains("dir:-1)") ||
                    line.contains("dir: -1 ") ||
                    line.contains("direction:-1"))
            ) {
                return -1
            }
            return 0
        }

        fun sleep(): Boolean {
            val s = instance
            return s != null &&
                Build.VERSION.SDK_INT >= 28 &&
                s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        }

        fun showPowerDialog(): Boolean {
            val s = instance
            return s != null &&
                Build.VERSION.SDK_INT >= 21 &&
                s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
        }

        fun sendGlobalAction(action: Int): Boolean {
            val s = instance
            return s != null && s.performGlobalAction(action)
        }

        fun forceStop(c: Context?, pkgs: List<String?>?, done: Runnable?) {
            if (instance == null || pkgs!!.isEmpty()) {
                if (done != null) done.run()
                return
            }
            queue.clear()
            queue.addAll(pkgs)
            onDone = done
            next(c)
        }

        private fun next(c: Context?) {
            handler.removeCallbacks(timeout)
            if (queue.isEmpty() || instance == null) {
                current = null
                val r = onDone
                onDone = null
                if (c != null) {
                    c.startActivity(
                        Intent(c, MainActivity::class.java)
                            .addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            )
                    )
                }
                if (r != null) r.run()
                return
            }
            current = queue.removeAt(0)
            clickedStop = false
            clickedOk = false
            try {
                c!!.startActivity(
                    Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + current!!),
                        )
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
                        )
                )
                handler.postDelayed(timeout, 2500)
            } catch (e: Exception) {
                next(c)
            }
        }

        private fun advance() {
            if (instance != null) next(instance)
        }

        private fun findButton(
            n: AccessibilityNodeInfo?,
            vararg needles: String?,
        ): AccessibilityNodeInfo? {
            if (n == null) return null
            val id =
                if (n.getViewIdResourceName() != null) n.getViewIdResourceName()!!.toLowerCase()
                else ""
            val txt = if (n.getText() != null) n.getText()!!.toString().toLowerCase() else ""
            val desc =
                if (n.getContentDescription() != null)
                    n.getContentDescription()!!.toString().toLowerCase()
                else ""
            for (s in needles) {
                if (id.contains(s!!) || txt == s || desc == s) {
                    var p = n
                    while (p != null) {
                        if (p.isClickable()) return p
                        p = p.getParent()
                    }
                }
            }
            for (i in 0 until n.getChildCount()) {
                val r = findButton(n.getChild(i), *needles)
                if (r != null) return r
            }
            return null
        }

        private val P_SIX_DIGITS = java.util.regex.Pattern.compile("^\\d{6}$")
        private val P_IPV4_PORT =
            java.util.regex.Pattern.compile("\\b((?:\\d{1,3}\\.){3}\\d{1,3}):(\\d{4,5})\\b")

        /**
         * Scans Android Settings' Wireless Debugging screen via AccessibilityNodeInfo (only called
         * while the ADB WiFi Auto-Pair overlay is active) to read the 6-digit pairing code and
         * IP:Port without leaving the pairing dialog.
         */
        fun scanWirelessPairingScreen(): PairingScreenScan? {
            val s = instance
            if (s == null) return null
            // Clear Android's client-side AccessibilityNodeInfo cache before scanning so fragment
            // transitions inside Android TV Settings (Wireless debugging -> Pair with code) are
            // read live even without listening to noisy TYPE_WINDOW_CONTENT_CHANGED events.
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    s.clearCache()
                } catch (ignored: Throwable) {}
            }
            val out = PairingScreenScan()
            val selfPkg = s.getPackageName()
            val roots = ArrayList<AccessibilityNodeInfo?>()
            try {
                val active = s.getRootInActiveWindow()
                if (active != null) roots.add(active)
            } catch (ignored: Throwable) {}

            try {
                if (Build.VERSION.SDK_INT >= 21) {
                    val wins = s.getWindows()
                    if (wins != null) {
                        for (w in wins) {
                            if (w == null) continue
                            try {
                                val r = w.getRoot()
                                if (r != null) roots.add(r)
                            } catch (ignored: Throwable) {}
                        }
                    }
                }
            } catch (ignored: Throwable) {}

            val fallbackCode = arrayOf<String?>("")
            val fallbackHost = arrayOf<String?>("")
            val fallbackPort = intArrayOf(0)
            val sawSettingsPkg = booleanArrayOf(false)

            for (r in roots) {
                try {
                    try {
                        r!!.refresh()
                    } catch (ignored: Throwable) {}

                    val pkgCs = r!!.getPackageName()
                    val pkg = if (pkgCs != null) pkgCs.toString() else ""
                    if (selfPkg == pkg) continue
                    if (pkg.contains("settings") || pkg.contains("systemui")) {
                        sawSettingsPkg[0] = true
                    }
                    walkPairingNodes(r, out, fallbackCode, fallbackHost, fallbackPort)
                } catch (ignored: Throwable) {} finally {
                    try {
                        r!!.recycle()
                    } catch (ignored: Throwable) {}
                }
            }

            if (
                (out.pairCode!!.isEmpty() &&
                    !fallbackCode[0]!!.isEmpty() &&
                    (out.isPairingDialog ||
                        (sawSettingsPkg[0] && (out.pairPort > 0 || fallbackPort[0] > 0))))
            ) {
                out.pairCode = fallbackCode[0]
                out.isPairingDialog = true
            }
            if (out.pairPort <= 0 && fallbackPort[0] > 0) {
                if (out.isPairingDialog || !out.pairCode!!.isEmpty()) {
                    out.pairHost = fallbackHost[0]
                    out.pairPort = fallbackPort[0]
                } else if (sawSettingsPkg[0]) {
                    // Main Wireless Debugging screen shows the live Connect IP:Port (e.g.
                    // 192.168.1.85:34069)
                    out.connectHost = fallbackHost[0]
                    out.connectPort = fallbackPort[0]
                }
            }
            return out
        }

        private fun walkPairingNodes(
            n: AccessibilityNodeInfo?,
            out: PairingScreenScan?,
            fallbackCode: Array<String?>?,
            fallbackHost: Array<String?>?,
            fallbackPort: IntArray?,
        ) {
            if (n == null) return
            if (Build.VERSION.SDK_INT < 33) {
                try {
                    n.refresh()
                } catch (ignored: Throwable) {}
            }
            val resId =
                if (n.getViewIdResourceName() != null) n.getViewIdResourceName()!!.toLowerCase()
                else ""
            val txt = if (n.getText() != null) n.getText()!!.toString().trim({ it <= ' ' }) else ""
            val desc =
                if (n.getContentDescription() != null)
                    n.getContentDescription()!!.toString().trim({ it <= ' ' })
                else ""
            val `val` = if (!txt.isEmpty()) txt else desc

            if (resId.endsWith(":id/pairing_code_title") || resId.contains("pairing_code")) {
                out!!.isPairingDialog = true
            }
            if (!`val`.isEmpty()) {
                val digitsOnly = `val`.replace(" ", "").replace("-", "")
                if (
                    resId.endsWith(":id/pairing_code") && P_SIX_DIGITS.matcher(digitsOnly).matches()
                ) {
                    out!!.pairCode = digitsOnly
                    out.isPairingDialog = true
                } else if (
                    fallbackCode!![0]!!.isEmpty() && P_SIX_DIGITS.matcher(digitsOnly).matches()
                ) {
                    fallbackCode[0] = digitsOnly
                }

                val m = P_IPV4_PORT.matcher(`val`)
                if (m.find()) {
                    val h = m.group(1)
                    var p = 0
                    try {
                        p = Integer.parseInt(m.group(2)!!)
                    } catch (ignored: Throwable) {}

                    if (p >= 1024 && p <= 65535) {
                        if (
                            (resId.endsWith(":id/ip_address_port") ||
                                resId.endsWith(":id/ip_addr") ||
                                resId.endsWith(":id/adb_ip_addr"))
                        ) {
                            out!!.pairHost = h
                            out.pairPort = p
                            out.isPairingDialog = true
                        } else if (fallbackPort!![0] <= 0) {
                            fallbackHost!![0] = h
                            fallbackPort[0] = p
                        }
                    }
                }
            }

            val count = n.getChildCount()
            for (i in 0 until count) {
                var ch: AccessibilityNodeInfo? = null
                try {
                    ch = n.getChild(i)
                    if (ch != null)
                        walkPairingNodes(ch, out, fallbackCode, fallbackHost, fallbackPort)
                } catch (ignored: Throwable) {} finally {
                    if (ch != null) {
                        try {
                            ch.recycle()
                        } catch (ignored: Throwable) {}
                    }
                }
            }
        }
    }
}
