package com.techgenius.tvoslauncher.service

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.KeyEvent
import android.widget.Toast
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SearchOverlayActivity
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.isPaired
import com.techgenius.tvoslauncher.adb.sendKeyEventViaAdbAsync
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.controlpanel.openInputs
import com.techgenius.tvoslauncher.controlpanel.powerOffDevice
import com.techgenius.tvoslauncher.controlpanel.rebootDevice
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.controlpanel.startAmbientMode
import com.techgenius.tvoslauncher.controlpanel.toggle
import com.techgenius.tvoslauncher.controlpanel.toggleInputsOverlay
import com.techgenius.tvoslauncher.controlpanel.toggleSearchOverlay
import com.techgenius.tvoslauncher.home.AllAppsOverlay
import com.techgenius.tvoslauncher.home.RecentAppsOverlay
import com.techgenius.tvoslauncher.home.appLabel
import com.techgenius.tvoslauncher.home.dismiss
import com.techgenius.tvoslauncher.home.saveOrder
import com.techgenius.tvoslauncher.home.show
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.home.toggle
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.settings.openButtonKeySubMenu
import com.techgenius.tvoslauncher.settings.row
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.LinkedHashSet

/**
 * System-wide Remote Button Mapper powered by [PowerService] (AccessibilityService). Remaps any
 * remote control button with independent actions for Single Tap (1x), Double Tap (2x), and Triple
 * Tap (3x) to open the Control Panel overlay, Recent Apps Switcher overlay, or launch any installed
 * app.
 */
object ButtonMapper {

    val TARGET_CONTROL_PANEL = "control_panel"
    val TARGET_RECENT_APPS = "recent_apps"
    val TARGET_INPUTS_OVERLAY = "inputs_overlay"
    val TARGET_SEARCH_OVERLAY = "search_overlay"
    val TARGET_AMBIENT = "ambient"
    val TARGET_LOCK_SCREEN = "lock_screen"
    val TARGET_ALL_APPS = "all_apps"
    val TARGET_STANDBY = "standby"
    val TARGET_POWER_OFF = "power_off"
    val TARGET_REBOOT = "reboot"
    val TARGET_SHUTDOWN = "shutdown"
    val TARGET_APP_PREFIX = "app:"
    val TARGET_KEYCODE_PREFIX = "keycode:"
    val TARGET_PICK_KEYCODE = "__pick_keycode__"

    @Volatile private var injectedKeyCode = -1
    @Volatile private var injectedKeyTimeMs = 0L

    val COMMON_SEND_KEYCODES: Array<IntArray?> =
        arrayOf<IntArray?>(
            intArrayOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_PLAY, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_PAUSE, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_STOP, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_NEXT, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_PREVIOUS, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_REWIND, 0),
            intArrayOf(KeyEvent.KEYCODE_VOLUME_MUTE, 0),
            intArrayOf(KeyEvent.KEYCODE_VOLUME_UP, 0),
            intArrayOf(KeyEvent.KEYCODE_VOLUME_DOWN, 0),
            intArrayOf(KeyEvent.KEYCODE_TV_INPUT, 0),
            intArrayOf(KeyEvent.KEYCODE_GUIDE, 0),
            intArrayOf(KeyEvent.KEYCODE_INFO, 0),
            intArrayOf(KeyEvent.KEYCODE_CAPTIONS, 0),
            intArrayOf(KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, 0),
            intArrayOf(KeyEvent.KEYCODE_CHANNEL_UP, 0),
            intArrayOf(KeyEvent.KEYCODE_CHANNEL_DOWN, 0),
            intArrayOf(KeyEvent.KEYCODE_LAST_CHANNEL, 0),
            intArrayOf(KeyEvent.KEYCODE_MENU, 0),
            intArrayOf(KeyEvent.KEYCODE_SETTINGS, 0),
            intArrayOf(KeyEvent.KEYCODE_SEARCH, 0),
            intArrayOf(KeyEvent.KEYCODE_BACK, 0),
            intArrayOf(KeyEvent.KEYCODE_HOME, 0),
            intArrayOf(KeyEvent.KEYCODE_APP_SWITCH, 0),
            intArrayOf(KeyEvent.KEYCODE_NOTIFICATION, 0),
            intArrayOf(KeyEvent.KEYCODE_SLEEP, 0),
            intArrayOf(KeyEvent.KEYCODE_PROG_RED, 0),
            intArrayOf(KeyEvent.KEYCODE_PROG_GREEN, 0),
            intArrayOf(KeyEvent.KEYCODE_PROG_YELLOW, 0),
            intArrayOf(KeyEvent.KEYCODE_PROG_BLUE, 0),
        )

    val TAP_SINGLE = 1
    val TAP_DOUBLE = 2
    val TAP_TRIPLE = 3

    /**
     * Mode 1 (Default): Original standard volume hold repeat timing (320ms delay, no IR pulse-burst
     * injection).
     */
    val VOLUME_FIX_MODE_1 = 1
    /**
     * Mode 2 (HY320 / Projector): AudioService dump watcher (Android 9-14) + IR pulse-burst
     * handling.
     */
    val VOLUME_FIX_MODE_2 = 2
    /**
     * Mode 3 (Onn TV Box): Fast key-release polling & zero-overshoot stop on release (ADB & Secure
     * Mode).
     */
    val VOLUME_FIX_MODE_3 = 3

    private val MULTI_TAP_WINDOW_MS = 300L
    private val PREFS = "button_mapper"
    private val KEY_ORDER = "mapped_keys"
    private val KEY_VOLUME_HOLD_FIX = "volume_hold_fix"
    private val KEY_VOLUME_HOLD_FIX_MODE = "volume_hold_fix_mode"
    private val MAIN = Handler(Looper.getMainLooper())

    private val pendingTapCounts = HashMap<Int?, Int?>()
    private val pendingTapRunnables = HashMap<Int?, Runnable?>()

    @Volatile var captureListener: KeyCaptureListener? = null
    @Volatile private var captureDialogRef: java.lang.ref.WeakReference<AlertDialog?>? = null

    private val KEY_HOME_FIX = "home_button_fix"

    fun sendKeyCodeName(c: Context?, code: Int): String? {
        when (code) {
            KeyEvent.KEYCODE_VOLUME_MUTE ->
                return I18n.resourceString(c, R.string.text_mute_unmute_164)
            KeyEvent.KEYCODE_VOLUME_UP -> return I18n.resourceString(c, R.string.text_volume_up_24)
            KeyEvent.KEYCODE_VOLUME_DOWN ->
                return I18n.resourceString(c, R.string.text_volume_down_25)
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK ->
                return I18n.resourceString(c, R.string.text_audio_track_222)
            KeyEvent.KEYCODE_BACK -> return I18n.resourceString(c, R.string.text_back_4)
            KeyEvent.KEYCODE_HOME -> return I18n.resourceString(c, R.string.text_home_3)
            KeyEvent.KEYCODE_APP_SWITCH ->
                return I18n.resourceString(c, R.string.text_app_switch_recents_187)
            KeyEvent.KEYCODE_NOTIFICATION ->
                return I18n.resourceString(c, R.string.text_notifications_83)
            KeyEvent.KEYCODE_SLEEP -> return I18n.resourceString(c, R.string.text_sleep_standby_223)
            else -> return keyLabel(c, code) + " (" + code + ")"
        }
    }

    fun interface KeyCaptureListener {
        fun onKeyCaptured(keyCode: Int)
    }

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun isVolumeHoldFixEnabled(c: Context?): Boolean {
        val sp = prefs(c!!)
        if (!sp!!.getBoolean("volume_hold_fix_default_on", false)) {
            sp.edit()!!
                .putBoolean("volume_hold_fix_default_on", true)!!
                .putBoolean(KEY_VOLUME_HOLD_FIX, true)!!
                .apply()
        }
        return sp.getBoolean(KEY_VOLUME_HOLD_FIX, true)
    }

    fun setVolumeHoldFixEnabled(c: Context?, enabled: Boolean) {
        prefs(c!!)!!.edit()!!.putBoolean(KEY_VOLUME_HOLD_FIX, enabled)!!.apply()
        if (PowerService.instance != null) {
            PowerService.instance!!.syncVolumeHoldFix()
        }
    }

    fun getVolumeHoldFixMode(c: Context?): Int {
        if (c == null) return VOLUME_FIX_MODE_1
        val m = prefs(c)!!.getInt(KEY_VOLUME_HOLD_FIX_MODE, VOLUME_FIX_MODE_1)
        if (m == VOLUME_FIX_MODE_2 || m == VOLUME_FIX_MODE_3) return m
        return VOLUME_FIX_MODE_1
    }

    fun setVolumeHoldFixMode(c: Context?, mode: Int) {
        if (c == null) return
        val valid =
            if ((mode == VOLUME_FIX_MODE_2 || mode == VOLUME_FIX_MODE_3)) mode
            else VOLUME_FIX_MODE_1
        prefs(c)!!.edit()!!.putInt(KEY_VOLUME_HOLD_FIX_MODE, valid)!!.apply()
        if (PowerService.instance != null) {
            PowerService.instance!!.syncVolumeHoldFix()
        }
    }

    fun getVolumeHoldFixModeLabel(c: Context?): String? {
        val m = getVolumeHoldFixMode(c)
        if (m == VOLUME_FIX_MODE_2) {
            return I18n.resourceString(c, R.string.text_mode_2_hy320_projector)
        }
        if (m == VOLUME_FIX_MODE_3) {
            return I18n.resourceString(c, R.string.bm_vol_fix_mode_3)
        }
        return I18n.resourceString(c, R.string.text_mode_1_standard_default)
    }

    fun extractKeyCode(keyId: Int): Int {
        return if (keyId > 0) (keyId and 0xFFFF) else keyId
    }

    fun extractScanCode(keyId: Int): Int {
        return if (keyId > 0) ((keyId.ushr(16)) and 0xFFFF) else 0
    }

    fun makeKeyId(keyCode: Int, scanCode: Int): Int {
        if (keyCode <= 0) return keyCode
        if (scanCode > 0 && scanCode <= 0x7FFF) {
            return ((scanCode and 0x7FFF) shl 16) or (keyCode and 0xFFFF)
        }
        return keyCode and 0xFFFF
    }

    fun isKeyCustomMapped(c: Context?, keyCode: Int): Boolean {
        if (hasAnyMapping(c, keyCode)) return true
        val rawCode = extractKeyCode(keyCode)
        for (mapped in getMappedKeys(c)) {
            if (extractKeyCode(mapped!!) == rawCode) return true
        }
        return false
    }

    /**
     * Home button fix (off by default): when on, tvOS Launcher's accessibility service catches the
     * remote's HOME key and opens tvOS Launcher, for TVs whose firmware keeps sending HOME to the
     * stock launcher even after another home app was chosen.
     */
    fun isHomeFixEnabled(c: Context?): Boolean {
        return c != null && prefs(c)!!.getBoolean(KEY_HOME_FIX, true)
    }

    fun setHomeFixEnabled(c: Context?, enabled: Boolean) {
        if (c == null) return
        prefs(c)!!.edit()!!.putBoolean(KEY_HOME_FIX, enabled)!!.apply()
    }

    /** Opens tvOS Launcher's Home screen from anywhere (used by the Home button fix). */
    fun launchHome(c: Context?) {
        if (c == null) return
        try {
            ControlPanelOverlay.dismiss()
            RecentAppsOverlay.dismiss()
            SearchOverlayActivity.dismissActive()
        } catch (ignored: Throwable) {}

        try {
            val home =
                Intent(c, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(
                        (Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
            c.startActivity(home)
        } catch (ignored: Throwable) {}
    }

    fun isServiceEnabled(c: Context?): Boolean {
        if (PowerService.instance != null) return true
        try {
            val enabled =
                Settings.Secure.getString(
                    c!!.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                )
            if (enabled != null) {
                val comp1 = c.getPackageName() + "/" + PowerService::class.java.getName()
                val comp2 = c.getPackageName()!! + "/.PowerService"
                return enabled.contains(comp1) || enabled.contains(comp2)
            }
        } catch (ignored: Exception) {}

        return false
    }

    fun isCapturableKey(keyId: Int): Boolean {
        val keyCode = extractKeyCode(keyId)
        when (keyCode) {
            KeyEvent.KEYCODE_UNKNOWN,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE -> return false
            else -> return keyCode > 0
        }
    }

    /**
     * Returns ordered list of all keyCodes that have at least one tap action (1x, 2x, or 3x)
     * mapped.
     */
    fun getMappedKeys(c: Context?): MutableList<Int?> {
        val sp = prefs(c!!)
        val keys = LinkedHashSet<Int?>()
        val order = sp!!.getString(KEY_ORDER, "")
        if (!order!!.isEmpty()) {
            for (part in
                order.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
                try {
                    val code = Integer.parseInt(part.trim({ it <= ' ' }))
                    if (hasAnyMapping(c, code)) {
                        keys.add(code)
                    }
                } catch (ignored: NumberFormatException) {}
            }
        }
        for (e in sp.getAll()!!.entries) {
            val k = e.key
            if (k!!.startsWith("key_") && e.value is String) {
                val `val` = e.value as String
                if (`val`.isEmpty()) continue
                var sub: String? = k.substring(4)
                val us = sub!!.indexOf('_')
                if (us > 0) sub = sub.substring(0, us)
                try {
                    val code = Integer.parseInt(sub)
                    if (hasAnyMapping(c, code)) {
                        keys.add(code)
                    }
                } catch (ignored: NumberFormatException) {}
            }
        }
        return ArrayList<Int?>(keys)
    }

    /** Backward-compatible map of keyCode -> summary or primary target. */
    fun getMappings(c: Context?): Map<Int?, String?> {
        val out = LinkedHashMap<Int?, String?>()
        for (code in getMappedKeys(c)) {
            out.put(code, keySummaryLabel(c, code!!))
        }
        return out
    }

    fun hasAnyMapping(c: Context?, keyCode: Int): Boolean {
        return (!getTarget(c, keyCode, TAP_SINGLE).isEmpty() ||
            !getTarget(c, keyCode, TAP_DOUBLE).isEmpty() ||
            !getTarget(c, keyCode, TAP_TRIPLE).isEmpty())
    }

    @JvmOverloads
    fun getTarget(c: Context?, keyCode: Int, tapCount: Int = TAP_SINGLE): String {
        val sp = prefs(c!!)
        if (tapCount == TAP_SINGLE) {
            val t1 = sp!!.getString("key_" + keyCode + "_1", null)
            if (t1 != null) return t1
            val legacy = sp.getString("key_" + keyCode, "")
            return if (legacy != null) legacy else ""
        }
        val t = sp!!.getString("key_" + keyCode + "_" + tapCount, "")
        return if (t != null) t else ""
    }

    fun setMapping(c: Context?, keyCode: Int, target: String?) {
        setTarget(c, keyCode, TAP_SINGLE, target)
    }

    fun setTarget(c: Context?, keyCode: Int, tapCount: Int, target: String?) {
        val order = getMappedKeys(c)
        val sp = prefs(c!!)
        val ed = sp!!.edit()
        val cleanTarget = if (target == null) "" else target.trim({ it <= ' ' })
        if (cleanTarget.isEmpty()) {
            ed!!.remove("key_" + keyCode + "_" + tapCount)
            if (tapCount == TAP_SINGLE) ed.remove("key_" + keyCode)
        } else {
            ed!!.putString("key_" + keyCode + "_" + tapCount, cleanTarget)
            if (tapCount == TAP_SINGLE) ed.putString("key_" + keyCode, cleanTarget)
            if (!order.contains(keyCode)) order.add(keyCode)
        }
        ed.apply()

        // Clean up order list if all taps for this key were cleared
        if (!hasAnyMapping(c, keyCode)) {
            order.remove(Integer.valueOf(keyCode))
        }
        saveOrder(c, order)
    }

    fun removeMapping(c: Context?, keyCode: Int) {
        val order = getMappedKeys(c)
        order.remove(Integer.valueOf(keyCode))
        val ed = prefs(c!!)!!.edit()
        ed!!.remove("key_" + keyCode)
        ed.remove("key_" + keyCode + "_1")
        ed.remove("key_" + keyCode + "_2")
        ed.remove("key_" + keyCode + "_3")
        ed.apply()
        saveOrder(c, order)
    }

    fun clearAll(c: Context?) {
        val volFix = isVolumeHoldFixEnabled(c)
        val homeFix = isHomeFixEnabled(c)
        prefs(c!!)!!
            .edit()!!
            .clear()!!
            .putBoolean(KEY_VOLUME_HOLD_FIX, volFix)!!
            .putBoolean("volume_hold_fix_default_on", true)!!
            .putBoolean(KEY_HOME_FIX, homeFix)!!
            .apply()
        cancelPendingTaps()
    }

    /** Drops any half-finished multi-tap detection so no key can stay swallowed. */
    fun cancelPendingTaps() {
        try {
            for (r in pendingTapRunnables.values) MAIN.removeCallbacks(r!!)
        } catch (ignored: Throwable) {}

        pendingTapRunnables.clear()
        pendingTapCounts.clear()
    }

    private fun saveOrder(c: Context?, order: List<Int?>) {
        val sb = StringBuilder()
        for (code in order) {
            if (sb.length > 0) sb.append(',')
            sb.append(code)
        }
        prefs(c!!)!!.edit()!!.putString(KEY_ORDER, sb.toString())!!.apply()
    }

    fun tapTypeLabel(c: Context?, tapCount: Int): String? {
        when (tapCount) {
            TAP_SINGLE -> return I18n.resourceString(c, R.string.text_single_tap_1x)
            TAP_DOUBLE -> return I18n.resourceString(c, R.string.text_double_tap_2x)
            TAP_TRIPLE -> return I18n.resourceString(c, R.string.text_triple_tap_3x)
            else -> return tapCount.toString() + "x"
        }
    }

    /**
     * Human-readable summary of all configured tap actions on a key (e.g. "1x: Control Panel · 2x:
     * Recent Apps").
     */
    fun keySummaryLabel(c: Context?, keyCode: Int): String? {
        val t1 = getTarget(c, keyCode, TAP_SINGLE)
        val t2 = getTarget(c, keyCode, TAP_DOUBLE)
        val t3 = getTarget(c, keyCode, TAP_TRIPLE)
        val parts = ArrayList<String?>()
        if (!t1.isEmpty()) parts.add("1x: " + targetLabel(c, t1)!!)
        if (!t2.isEmpty()) parts.add("2x: " + targetLabel(c, t2)!!)
        if (!t3.isEmpty()) parts.add("3x: " + targetLabel(c, t3)!!)
        if (parts.isEmpty()) return I18n.resourceString(c, R.string.text_none)
        if (parts.size == 1 && !t1.isEmpty() && t2.isEmpty() && t3.isEmpty()) {
            return "1x: " + targetLabel(c, t1)!!
        }
        return TextUtils.join("  ·  ", parts)
    }

    fun removedMappingMessage(c: Context?, keyName: String?): String? {
        val label = (keyName).toString()
        if (label.isEmpty()) return I18n.resourceString(c, R.string.button_remap_removed_empty)
        return I18n.resourceString(c, R.string.button_remap_removed, label)
    }

    fun keyLabel(c: Context?, keyId: Int): String? {
        val keyCode = extractKeyCode(keyId)
        val scanCode = extractScanCode(keyId)
        // Philips TV remote special buttons sharing keyCode 602 with distinct scanCodes
        if (keyCode == 602) {
            if (scanCode == 757) {
                return I18n.resourceString(c, R.string.text_sources_input_602_scan_757)
            }
            if (scanCode == 641) {
                return I18n.resourceString(c, R.string.text_settings_602_scan_641)
            }
        }
        val base: String?
        when (keyCode) {
            KeyEvent.KEYCODE_PROG_RED -> base = I18n.resourceString(c, R.string.text_red_button)
            KeyEvent.KEYCODE_PROG_GREEN -> base = I18n.resourceString(c, R.string.text_green_button)
            KeyEvent.KEYCODE_PROG_YELLOW ->
                base = I18n.resourceString(c, R.string.text_yellow_button)
            KeyEvent.KEYCODE_PROG_BLUE -> base = I18n.resourceString(c, R.string.text_blue_button)
            KeyEvent.KEYCODE_MENU -> base = I18n.resourceString(c, R.string.text_menu_button)
            KeyEvent.KEYCODE_GUIDE -> base = I18n.resourceString(c, R.string.text_guide_button)
            KeyEvent.KEYCODE_INFO -> base = I18n.resourceString(c, R.string.text_info_button)
            KeyEvent.KEYCODE_CAPTIONS -> base = I18n.resourceString(c, R.string.text_subtitles_cc)
            KeyEvent.KEYCODE_TV_INPUT ->
                base = I18n.resourceString(c, R.string.text_tv_input_source)
            KeyEvent.KEYCODE_CHANNEL_UP -> base = I18n.resourceString(c, R.string.text_channel_up)
            KeyEvent.KEYCODE_CHANNEL_DOWN ->
                base = I18n.resourceString(c, R.string.text_channel_down)
            KeyEvent.KEYCODE_BOOKMARK ->
                base = I18n.resourceString(c, R.string.text_bookmark_favorite)
            KeyEvent.KEYCODE_DVR -> base = "DVR"
            KeyEvent.KEYCODE_LAST_CHANNEL ->
                base = I18n.resourceString(c, R.string.text_last_channel)
            KeyEvent.KEYCODE_SETTINGS ->
                base = I18n.resourceString(c, R.string.text_settings_button)
            KeyEvent.KEYCODE_SEARCH -> base = I18n.resourceString(c, R.string.text_search_button)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                base = I18n.resourceString(c, R.string.text_play_pause)
            KeyEvent.KEYCODE_MEDIA_PLAY -> base = I18n.resourceString(c, R.string.text_play)
            KeyEvent.KEYCODE_MEDIA_PAUSE -> base = I18n.resourceString(c, R.string.text_pause)
            KeyEvent.KEYCODE_MEDIA_STOP -> base = I18n.resourceString(c, R.string.text_stop)
            KeyEvent.KEYCODE_MEDIA_REWIND -> base = I18n.resourceString(c, R.string.text_rewind)
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                base = I18n.resourceString(c, R.string.text_fast_forward)
            KeyEvent.KEYCODE_MEDIA_NEXT -> base = I18n.resourceString(c, R.string.text_next_track)
            KeyEvent.KEYCODE_MEDIA_PREVIOUS ->
                base = I18n.resourceString(c, R.string.text_previous_track)
            KeyEvent.KEYCODE_MEDIA_RECORD ->
                base = I18n.resourceString(c, R.string.text_record_button)
            else -> {
                var raw = KeyEvent.keyCodeToString(keyCode)
                if (raw != null && raw.startsWith("KEYCODE_")) {
                    raw = raw.substring(8).replace('_', ' ')
                }
                if (scanCode > 0) {
                    return raw + " (#" + keyCode + " · Scan " + scanCode + ")"
                }
                return raw + " (#" + keyCode + ")"
            }
        }
        if (scanCode > 0 && c != null) {
            for (mapped in getMappedKeys(c)) {
                if (mapped != keyId && extractKeyCode(mapped!!) == keyCode) {
                    return base + " (Scan " + scanCode + ")"
                }
            }
        }
        return base
    }

    fun targetLabel(c: Context?, target: String?): String? {
        if (target == null || target.isEmpty()) return I18n.resourceString(c, R.string.text_none)
        if (TARGET_CONTROL_PANEL == target) {
            return I18n.resourceString(c, R.string.text_control_panel)
        }
        if (TARGET_RECENT_APPS == target) {
            return I18n.resourceString(c, R.string.text_recent_apps_switcher)
        }
        if (TARGET_INPUTS_OVERLAY == target) {
            return I18n.resourceString(c, R.string.text_bm_inputs_overlay)
        }
        if (TARGET_SEARCH_OVERLAY == target) {
            return I18n.resourceString(c, R.string.bm_search_overlay)
        }
        if (TARGET_AMBIENT == target || TARGET_STANDBY == target) {
            return I18n.resourceString(c, R.string.text_ambient_mode_standby)
        }
        if (TARGET_LOCK_SCREEN == target) {
            return I18n.resourceString(c, R.string.text_lock_screen)
        }
        if (TARGET_ALL_APPS == target) {
            return I18n.resourceString(c, R.string.bm_open_all_apps)
        }
        if (TARGET_POWER_OFF == target) {
            return I18n.resourceString(c, R.string.text_power_off_screen_off)
        }
        if (TARGET_REBOOT == target) {
            return I18n.resourceString(c, R.string.bm_reboot_device)
        }
        if (TARGET_SHUTDOWN == target) {
            return I18n.resourceString(c, R.string.bm_power_off_shutdown)
        }
        if (target.startsWith(TARGET_KEYCODE_PREFIX)) {
            try {
                val kc =
                    Integer.parseInt(
                        target.substring(TARGET_KEYCODE_PREFIX.length).trim({ it <= ' ' })
                    )
                return I18n.resourceString(c, R.string.text_key) + sendKeyCodeName(c, kc)!!
            } catch (ignored: Exception) {
                return target
            }
        }
        if (target.startsWith(TARGET_APP_PREFIX)) {
            val pkg = target.substring(TARGET_APP_PREFIX.length)
            try {
                val pm = c!!.getPackageManager()
                val ai = pm!!.getApplicationInfo(pkg, 0)
                return pm.getApplicationLabel(ai).toString()
            } catch (e: Exception) {
                return pkg
            }
        }
        return target
    }

    /**
     * Intercepts key events from [PowerService.onKeyEvent] or [MainActivity.dispatchKeyEvent].
     * Supports Single Tap (1x), Double Tap (2x), and Triple Tap (3x) detection per key. Returns
     * true if the key event was consumed.
     */
    fun handleKeyEvent(c: Context?, ev: KeyEvent?): Boolean {
        // Never let a bug in remapping lock the remote: any failure lets the key through untouched.
        try {
            return handleKeyEventInner(c, ev)
        } catch (t: Throwable) {
            cancelPendingTaps()
            return false
        }
    }

    private fun handleKeyEventInner(c: Context?, ev: KeyEvent?): Boolean {
        if (ev == null || c == null) return false
        val code = ev.getKeyCode()
        val action = ev.getAction()

        // Do not intercept key events synthesized by our own "Send Key Code" action
        if (
            code == injectedKeyCode &&
                (android.os.SystemClock.uptimeMillis() - injectedKeyTimeMs) < 600L
        ) {
            return false
        }

        // While StandBy / Ambient Mode or Screen Off Blackout is active:
        // ignore trailing events within 600ms of entry, and after 600ms let any key press wake/exit
        // cleanly.
        if (
            (MainActivity.activeInstance != null &&
                MainActivity.activeInstance!!.resumed &&
                MainActivity.activeInstance!!.ambientShowcase)
        ) {
            val elapsed =
                android.os.SystemClock.uptimeMillis() -
                    MainActivity.activeInstance!!.ambientEnterTime
            if (elapsed <= 600L) {
                return true
            }
            return false
        }
        if (ControlPanelOverlay.isScreenOffShowing) {
            val elapsed =
                android.os.SystemClock.uptimeMillis() - ControlPanelOverlay.screenOffEnterTime
            if (elapsed <= 600L) {
                return true
            }
            return false
        }

        // Never intercept standard gamepad controller buttons
        // (A/B/X/Y/L1/R1/L2/R2/Start/Select/Thumb/Mode).
        // Do NOT filter by SOURCE_GAMEPAD/SOURCE_JOYSTICK because many Bluetooth TV remotes
        // advertise those flags.
        if (code >= KeyEvent.KEYCODE_BUTTON_A && code <= KeyEvent.KEYCODE_BUTTON_MODE) {
            return false
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE -> return false
        }

        // Home button fix (off by default): intercept KEYCODE_HOME via Accessibility to launch tvOS
        // Launcher
        if (code == KeyEvent.KEYCODE_HOME) {
            if (isHomeFixEnabled(c)) {
                if (action == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                    val appCtx = c.getApplicationContext()
                    MAIN.post({ launchHome(appCtx) })
                }
                return true
            }
            return false
        }

        val scanCode = ev.getScanCode()
        val compositeKeyId = makeKeyId(code, scanCode)

        val cap = captureListener
        if (cap != null) {
            val activeDlg = if (captureDialogRef != null) captureDialogRef!!.get() else null
            if (activeDlg == null || !activeDlg.isShowing()) {
                captureListener = null
                captureDialogRef = null
            } else {
                if (isCapturableKey(code)) {
                    if (action == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                        MAIN.post({ cap.onKeyCaptured(compositeKeyId) })
                    }
                    return true
                }
                return false
            }
        }

        // Resolve scanCode+keyCode mapping first; fall back to keyCode-only mapping for legacy
        // saved mappings
        val activeKeyId = if (hasAnyMapping(c, compositeKeyId)) compositeKeyId else code
        val t1 = getTarget(c, activeKeyId, TAP_SINGLE)
        val t2 = getTarget(c, activeKeyId, TAP_DOUBLE)
        val t3 = getTarget(c, activeKeyId, TAP_TRIPLE)
        if (t1.isEmpty() && t2.isEmpty() && t3.isEmpty()) {
            return false
        }

        if (action == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
            val appCtx = c.getApplicationContext()
            val maxTap =
                if (!t3.isEmpty()) TAP_TRIPLE else (if (!t2.isEmpty()) TAP_DOUBLE else TAP_SINGLE)

            val existing = pendingTapRunnables.remove(activeKeyId)
            if (existing != null) {
                MAIN.removeCallbacks(existing)
            }

            val prevCount = pendingTapCounts[activeKeyId] ?: 0
            val newCount = prevCount + 1

            if (newCount >= maxTap) {
                pendingTapCounts.remove(activeKeyId)
                val targetToRun = getTargetForTapOrFallback(c, activeKeyId, newCount)
                if (!targetToRun.isEmpty()) {
                    MAIN.post({ executeTarget(appCtx, targetToRun) })
                }
            } else {
                pendingTapCounts.put(activeKeyId, newCount)
                val dispatch = Runnable {
                    pendingTapRunnables.remove(activeKeyId)
                    val finalCountObj = pendingTapCounts.remove(activeKeyId)
                    val finalCount = if (finalCountObj != null) finalCountObj else newCount
                    val targetToRun = getTargetForTapOrFallback(appCtx, activeKeyId, finalCount)
                    if (!targetToRun.isEmpty()) {
                        executeTarget(appCtx, targetToRun)
                    }
                }
                pendingTapRunnables.put(activeKeyId, dispatch)
                MAIN.postDelayed(dispatch, MULTI_TAP_WINDOW_MS)
            }
        }
        return true
    }

    private fun getTargetForTapOrFallback(c: Context?, keyCode: Int, tapCount: Int): String {
        val exact = getTarget(c, keyCode, tapCount)
        if (!exact.isEmpty()) return exact
        if (tapCount == TAP_TRIPLE) {
            val t2 = getTarget(c, keyCode, TAP_DOUBLE)
            if (!t2.isEmpty()) return t2
        }
        return getTarget(c, keyCode, TAP_SINGLE)
    }

    fun executeTarget(c: Context?, target: String?) {
        if (target == null || target.isEmpty()) return
        if (TARGET_CONTROL_PANEL == target) {
            RecentAppsOverlay.dismiss()
            AllAppsOverlay.dismiss()
            ControlPanelOverlay.toggle(c)
            return
        }
        if (TARGET_RECENT_APPS == target) {
            ControlPanelOverlay.dismiss()
            AllAppsOverlay.dismiss()
            RecentAppsOverlay.toggle(c)
            return
        }
        if (TARGET_INPUTS_OVERLAY == target) {
            RecentAppsOverlay.dismiss()
            AllAppsOverlay.dismiss()
            SearchOverlayActivity.dismissActive()
            ControlPanelOverlay.toggleInputsOverlay(c)
            return
        }
        if (TARGET_SEARCH_OVERLAY == target) {
            AllAppsOverlay.dismiss()
            ControlPanelOverlay.toggleSearchOverlay(c)
            return
        }
        if (TARGET_AMBIENT == target || TARGET_STANDBY == target) {
            ControlPanelOverlay.dismiss()
            RecentAppsOverlay.dismiss()
            AllAppsOverlay.dismiss()
            SearchOverlayActivity.dismissActive()
            ControlPanelOverlay.startAmbientMode(c)
            return
        }
        if (TARGET_LOCK_SCREEN == target) {
            ControlPanelOverlay.dismiss()
            RecentAppsOverlay.dismiss()
            AllAppsOverlay.dismiss()
            SearchOverlayActivity.dismissActive()
            MainActivity.triggerLockScreen(c)
            return
        }
        if (TARGET_ALL_APPS == target) {
            AllAppsOverlay.toggle(c)
            return
        }
        if (TARGET_POWER_OFF == target) {
            ControlPanelOverlay.dismiss()
            RecentAppsOverlay.dismiss()
            AllAppsOverlay.dismiss()
            SearchOverlayActivity.dismissActive()
            SleepReceiver.sleepNow(c)
            return
        }
        if (TARGET_REBOOT == target) {
            ControlPanelOverlay.rebootDevice(c)
            return
        }
        if (TARGET_SHUTDOWN == target) {
            ControlPanelOverlay.powerOffDevice(c)
            return
        }
        if (target.startsWith(TARGET_KEYCODE_PREFIX)) {
            try {
                val kc =
                    Integer.parseInt(
                        target.substring(TARGET_KEYCODE_PREFIX.length).trim({ it <= ' ' })
                    )
                sendKeyCode(c, kc)
            } catch (ignored: Exception) {}

            return
        }
        if (target.startsWith(TARGET_APP_PREFIX)) {
            ControlPanelOverlay.dismiss()
            RecentAppsOverlay.dismiss()
            AllAppsOverlay.dismiss()
            SearchOverlayActivity.dismissActive()
            val pkg = target.substring(TARGET_APP_PREFIX.length)
            val pm = c!!.getPackageManager()
            var label: String? = pkg
            try {
                label = pm!!.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (ignored: Throwable) {}

            PinLock.guardAppLaunch(
                c,
                pkg,
                label,
                {
                    RecentAppsOverlay.recordAppUsed(c, pkg)
                    var launch = pm!!.getLeanbackLaunchIntentForPackage(pkg)
                    if (launch == null) launch = pm.getLaunchIntentForPackage(pkg)
                    if (launch != null) {
                        launch.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        )
                        try {
                            c.startActivity(launch)
                        } catch (ignored: Exception) {}
                    }
                },
            )
        }
    }

    // ---------------------------------------------------------------- Shared UI Dialogs (Settings
    // & Setup Assistant)

    private fun themedDialog(a: Activity?, title: String?): AlertDialog.Builder? {
        return AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
    }

    /**
     * Shows the "Press any button on your remote" capture dialog, then opens the 1x/2x/3x tap
     * editor.
     */
    fun showCaptureAndConfigureDialog(a: Activity?, onChanged: Runnable?) {
        val dlgRef = arrayOfNulls<AlertDialog?>(1)
        captureListener = KeyCaptureListener { keyCode ->
            a!!.runOnUiThread({
                captureListener = null
                if (dlgRef[0] != null && dlgRef[0]!!.isShowing()) {
                    try {
                        dlgRef[0]!!.dismiss()
                    } catch (ignored: Exception) {}
                }
                if (a is SettingsActivity) {
                    (a as SettingsActivity).openButtonKeySubMenu(keyCode)
                } else {
                    showConfigureKeyDialog(a, keyCode, onChanged)
                }
            })
        }

        val dlg =
            themedDialog(a, I18n.resourceString(a, R.string.text_add_new_button_to_remap_e322f7))!!
                .setMessage(
                    I18n.resourceString(a, R.string.text_press_the_button_on_your_remote_that_you)
                )!!
                .setNegativeButton(
                    I18n.resourceString(a, R.string.text_cancel),
                    { d, w -> captureListener = null },
                )!!
                .setOnCancelListener({ d -> captureListener = null })!!
                .setOnDismissListener({ d ->
                    captureListener = null
                    captureDialogRef = null
                })!!
                .create()
        dlgRef[0] = dlg
        captureDialogRef = java.lang.ref.WeakReference<AlertDialog?>(dlg)
        dlg!!.setOnKeyListener({ d, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event!!.getAction() == KeyEvent.ACTION_UP) {
                    captureListener = null
                    d!!.dismiss()
                }
                return@setOnKeyListener true
            }
            if (isCapturableKey(keyCode)) {
                if (event!!.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    val capturedKeyId = makeKeyId(keyCode, event.getScanCode())
                    captureListener = null
                    d!!.dismiss()
                    if (a is SettingsActivity) {
                        (a as SettingsActivity).openButtonKeySubMenu(capturedKeyId)
                    } else {
                        showConfigureKeyDialog(a, capturedKeyId, onChanged)
                    }
                }
                return@setOnKeyListener true
            }
            false
        })
        dlg.show()
    }

    /**
     * Shows the Single Tap (1x) / Double Tap (2x) / Triple Tap (3x) action configuration dialog for
     * a key.
     */
    fun showConfigureKeyDialog(a: Activity?, keyCode: Int, onChanged: Runnable?) {
        val keyName = keyLabel(a, keyCode)
        val t1 = getTarget(a, keyCode, TAP_SINGLE)
        val t2 = getTarget(a, keyCode, TAP_DOUBLE)
        val t3 = getTarget(a, keyCode, TAP_TRIPLE)
        val hasAny = !t1.isEmpty() || !t2.isEmpty() || !t3.isEmpty()

        val items = ArrayList<String?>()
        items.add(tapTypeLabel(a, TAP_SINGLE) + ":  " + targetLabel(a, t1))
        items.add(tapTypeLabel(a, TAP_DOUBLE) + ":  " + targetLabel(a, t2))
        items.add(tapTypeLabel(a, TAP_TRIPLE) + ":  " + targetLabel(a, t3))
        items.add("✓  " + I18n.resourceString(a, R.string.text_done))
        if (hasAny) {
            items.add("🗑  " + I18n.resourceString(a, R.string.text_remove_button_remap))
        }

        GlassChoices(a!!, keyName!!)
            .setItems(
                items.toTypedArray<String?>(),
                { d, which ->
                    if (which == 0) {
                        showTargetPickerForKeyTap(a, keyCode, TAP_SINGLE, onChanged)
                    } else if (which == 1) {
                        showTargetPickerForKeyTap(a, keyCode, TAP_DOUBLE, onChanged)
                    } else if (which == 2) {
                        showTargetPickerForKeyTap(a, keyCode, TAP_TRIPLE, onChanged)
                    } else if (which == 3) {
                        if (onChanged != null) onChanged.run()
                    } else if (which == 4) {
                        removeMapping(a, keyCode)
                        if (onChanged != null) onChanged.run()
                        Toast.makeText(a, removedMappingMessage(a, keyName), Toast.LENGTH_SHORT)!!
                            .show()
                    }
                },
            )
            .setNegativeButton(
                I18n.resourceString(a, R.string.text_close),
                { d, w -> if (onChanged != null) onChanged.run() },
            )
            .show()
    }

    /**
     * Shows the target action picker (Control Panel Overlay, Recent Apps Switcher Overlay,
     * Installed Apps, or None) for a specific tap count.
     */
    fun showTargetPickerForKeyTap(a: Activity?, keyCode: Int, tapCount: Int, onChanged: Runnable?) {
        val keyName = keyLabel(a, keyCode)
        val tapName = tapTypeLabel(a, tapCount)
        val current = getTarget(a, keyCode, tapCount)

        val labels = ArrayList<String?>()
        val targets = ArrayList<String?>()

        // 1. Control Panel (Overlay)
        labels.add("🎛  " + I18n.resourceString(a, R.string.text_control_panel_overlay))
        targets.add(TARGET_CONTROL_PANEL)

        // 2. Recent Apps Switcher (Overlay)
        labels.add("🗂  " + I18n.resourceString(a, R.string.text_recent_apps_switcher_overlay))
        targets.add(TARGET_RECENT_APPS)

        // 2b. Inputs Panel (Overlay)
        labels.add("📺  " + I18n.resourceString(a, R.string.text_bm_inputs_overlay))
        targets.add(TARGET_INPUTS_OVERLAY)

        // 2c. Search (Overlay)
        labels.add("🔍  " + I18n.resourceString(a, R.string.bm_search_overlay))
        targets.add(TARGET_SEARCH_OVERLAY)

        // 2d. Open All Apps
        labels.add("⊞  " + I18n.resourceString(a, R.string.bm_open_all_apps))
        targets.add(TARGET_ALL_APPS)

        // 3. Ambient Mode / StandBy
        labels.add("🌙  " + I18n.resourceString(a, R.string.text_ambient_mode_standby))
        targets.add(TARGET_AMBIENT)

        // 4. Power Off (Screen Off), Reboot, Shutdown
        labels.add("⏻  " + I18n.resourceString(a, R.string.text_power_off_screen_off))
        targets.add(TARGET_POWER_OFF)
        labels.add("↻  " + I18n.resourceString(a, R.string.bm_reboot_device))
        targets.add(TARGET_REBOOT)
        labels.add("⏻  " + I18n.resourceString(a, R.string.bm_power_off_shutdown))
        targets.add(TARGET_SHUTDOWN)

        // 5. Send Key Code (Media, Mute, Input, Subtitles, Custom KeyCode...)
        labels.add("⌨  " + I18n.resourceString(a, R.string.text_send_key_code_566257))
        targets.add(TARGET_PICK_KEYCODE)

        // 6. Clear / None option if already set
        if (!current.isEmpty()) {
            labels.add("🚫  " + I18n.resourceString(a, R.string.text_none_clear_action))
            targets.add("")
        }

        // 7. Installed apps (Leanback + Launcher)
        val pm = a!!.getPackageManager()
        val seenPkgs = HashSet<String?>()
        val appPairs = ArrayList<Array<String?>?>()
        val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        for (cat in cats) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm!!.queryIntentActivities(q, 0)) {
                if (ri!!.activityInfo == null) continue
                val pkg = ri.activityInfo!!.packageName
                if (pkg == a.getPackageName() || seenPkgs.contains(pkg)) continue
                seenPkgs.add(pkg)
                val appLabel = ri.loadLabel(pm).toString()
                appPairs.add(arrayOf<String?>(appLabel, TARGET_APP_PREFIX + pkg!!))
            }
        }
        Collections.sort<Array<String?>?>(
            appPairs,
            { x, y -> x!![0]!!.compareTo(y!![0]!!, ignoreCase = true) },
        )
        for (pair in appPairs) {
            labels.add(pair!![0])
            targets.add(pair[1])
        }

        GlassChoices(a, keyName + " · " + tapName)
            .setItems(
                labels.toTypedArray<String?>(),
                { d, which ->
                    val chosenTarget = targets.get(which)
                    if (TARGET_PICK_KEYCODE == chosenTarget) {
                        showSendKeyCodePickerDialog(
                            a,
                            keyCode,
                            tapCount,
                            {
                                if (onChanged != null) onChanged.run()
                                showConfigureKeyDialog(a, keyCode, onChanged)
                            },
                        )
                        return@setItems
                    }
                    setTarget(a, keyCode, tapCount, chosenTarget)
                    if (onChanged != null) onChanged.run()
                    // Re-open the key's 1x/2x/3x tap dialog so user can easily configure
                    // double/triple tap too
                    showConfigureKeyDialog(a, keyCode, onChanged)
                },
            )
            .setNegativeButton(
                I18n.resourceString(a, R.string.text_back),
                { d, w -> showConfigureKeyDialog(a, keyCode, onChanged) },
            )
            .show()
    }

    fun showSendKeyCodePickerDialog(a: Activity?, keyCode: Int, tapCount: Int, onDone: Runnable?) {
        val items = ArrayList<String?>()
        val codes = ArrayList<Int?>()
        items.add("🔢  " + I18n.resourceString(a, R.string.text_custom_key_code_enter_number))
        codes.add(-1)
        for (row in COMMON_SEND_KEYCODES) {
            val kc = row!![0]
            items.add(sendKeyCodeName(a, kc))
            codes.add(kc)
        }
        GlassChoices(a!!, I18n.resourceString(a, R.string.text_send_key_code_fb16e1))
            .setItems(
                items.toTypedArray<String?>(),
                { d, which ->
                    val picked = codes.get(which)!!
                    if (picked == -1) {
                        showCustomKeyCodeInputDialog(a, keyCode, tapCount, onDone)
                    } else {
                        setTarget(a, keyCode, tapCount, TARGET_KEYCODE_PREFIX + picked)
                        if (onDone != null) onDone.run()
                    }
                },
            )
            .setNegativeButton(I18n.resourceString(a, R.string.text_cancel), null)
            .show()
    }

    fun showCustomKeyCodeInputDialog(a: Activity?, keyCode: Int, tapCount: Int, onDone: Runnable?) {
        val `in` = android.widget.EditText(a)
        `in`.setSingleLine(true)
        `in`.setInputType(android.text.InputType.TYPE_CLASS_NUMBER)
        `in`.setHint(I18n.resourceString(a, R.string.text_e_g_85_play_pause_164_mute_178_tv_input))
        val box = android.widget.FrameLayout(a!!)
        val pad = Math.round(16 * Ui.unit(a))
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            themedDialog(a, I18n.resourceString(a, R.string.text_enter_android_key_code))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(a, R.string.text_save),
                    { d, w ->
                        try {
                            val customKc =
                                Integer.parseInt(`in`.getText()!!.toString().trim({ it <= ' ' }))
                            if (customKc > 0) {
                                setTarget(a, keyCode, tapCount, TARGET_KEYCODE_PREFIX + customKc)
                                if (onDone != null) onDone.run()
                            }
                        } catch (ignored: Exception) {}
                    },
                )!!
                .setNegativeButton(I18n.resourceString(a, R.string.text_cancel), null)!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    /**
     * Dispatches any Android KeyEvent keycode across the system:
     * 1. Uses AccessibilityService global actions for Back/Home/Recents/Notifications/Sleep.
     * 2. Uses AudioManager for Volume Up/Down/Mute and Media keys
     *    (Play/Pause/Next/Prev/Stop/FF/Rew) so it works immediately across all apps without needing
     *    root or ADB.
     * 3. Uses Instrumentation / Local ADB fallback for arbitrary hardware keycodes.
     */
    fun sendKeyCode(c: Context?, keyCode: Int) {
        if (c == null || keyCode <= 0) return
        injectedKeyCode = keyCode
        injectedKeyTimeMs = android.os.SystemClock.uptimeMillis()

        // 1. System / Navigation Global Actions via AccessibilityService
        when (keyCode) {
            KeyEvent.KEYCODE_BACK ->
                if (
                    PowerService.sendGlobalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
                    )
                ) {
                    return
                }
            KeyEvent.KEYCODE_HOME -> {
                if (
                    PowerService.sendGlobalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
                    )
                ) {
                    return
                }
                launchHome(c)
                return
            }
            KeyEvent.KEYCODE_APP_SWITCH -> {
                if (
                    PowerService.sendGlobalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
                    )
                ) {
                    return
                }
                RecentAppsOverlay.toggle(c)
                return
            }
            KeyEvent.KEYCODE_NOTIFICATION ->
                if (
                    PowerService.sendGlobalAction(
                        android.accessibilityservice.AccessibilityService
                            .GLOBAL_ACTION_NOTIFICATIONS
                    )
                ) {
                    return
                }
            KeyEvent.KEYCODE_SLEEP -> {
                SleepReceiver.sleepNow(c)
                return
            }
        }

        // 2. Volume & Media Session keys via AudioManager (works over every app with zero ADB
        // requirement!)
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager?
            if (am != null) {
                if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    am.adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC,
                        android.media.AudioManager.ADJUST_RAISE,
                        android.media.AudioManager.FLAG_SHOW_UI,
                    )
                    return
                }
                if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    am.adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC,
                        android.media.AudioManager.ADJUST_LOWER,
                        android.media.AudioManager.FLAG_SHOW_UI,
                    )
                    return
                }
                if (keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
                    am.adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC,
                        android.media.AudioManager.ADJUST_TOGGLE_MUTE,
                        android.media.AudioManager.FLAG_SHOW_UI,
                    )
                    return
                }
                when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    KeyEvent.KEYCODE_MEDIA_PLAY,
                    KeyEvent.KEYCODE_MEDIA_PAUSE,
                    KeyEvent.KEYCODE_MEDIA_STOP,
                    KeyEvent.KEYCODE_MEDIA_NEXT,
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                    KeyEvent.KEYCODE_MEDIA_REWIND,
                    KeyEvent.KEYCODE_MEDIA_RECORD,
                    KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK,
                    KeyEvent.KEYCODE_CAPTIONS -> {
                        val now = android.os.SystemClock.uptimeMillis()
                        am.dispatchMediaKeyEvent(
                            KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
                        )
                        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
                        if (
                            keyCode != KeyEvent.KEYCODE_CAPTIONS &&
                                keyCode != KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK
                        ) {
                            return
                        }
                    }
                }
            }
        } catch (ignored: Throwable) {}

        // 3. Inject via Instrumentation (if inside our own process) or Local ADB (if paired &
        // open),
        //    plus intent fallbacks for Settings / TV Input
        val appCtx = c.getApplicationContext()
        Thread(
                {
                    var sent = false
                    try {
                        android.app.Instrumentation().sendKeyDownUpSync(keyCode)
                        sent = true
                    } catch (ignored: Throwable) {}

                    if (!sent) {
                        if (LocalAdb.portReachable && LocalAdb.isPaired(appCtx)) {
                            LocalAdb.sendKeyEventViaAdbAsync(appCtx, keyCode)
                            return@Thread
                        }
                        // Non-ADB fallback for Settings / TV Input / Search keycodes
                        MAIN.post({
                            try {
                                if (keyCode == KeyEvent.KEYCODE_SETTINGS) {
                                    appCtx!!.startActivity(
                                        Intent(Settings.ACTION_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } else if (keyCode == KeyEvent.KEYCODE_TV_INPUT) {
                                    ControlPanelOverlay.openInputs(appCtx, null)
                                } else if (keyCode == KeyEvent.KEYCODE_SEARCH) {
                                    ControlPanelOverlay.showSearchOverlay(appCtx)
                                }
                            } catch (ignored: Throwable) {}
                        })
                    }
                },
                "btn-send-keycode",
            )
            .start()
    }
}
