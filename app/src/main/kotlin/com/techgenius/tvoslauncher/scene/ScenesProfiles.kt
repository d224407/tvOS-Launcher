package com.techgenius.tvoslauncher.scene

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.view.View
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.I18n
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.HashMap
import java.util.Locale

internal fun Scenes.isSmallClockEnabled(c: Context?): Boolean {
    if (c == null) return false
    return prefs(c)!!.getBoolean("scene_small_clock", false)
}

internal fun Scenes.setSmallClockEnabled(c: Context?, enabled: Boolean) {
    if (c == null) return
    val ed = prefs(c)!!.edit()!!.putBoolean("scene_small_clock", enabled)
    if (
        enabled &&
            CLOCK_POS_DYNAMIC == prefs(c)!!.getString("default_clock_pos", CLOCK_POS_DYNAMIC)
    ) {
        ed!!.putString("default_clock_pos", CLOCK_POS_CENTER)
    }
    ed!!.apply()
}

// ─── Default Night Scenes Clock Alignment (Dynamic / Left / Center / Right) ───

internal fun Scenes.getDefaultClockPos(c: Context?): String {
    val pos = prefs(c!!)!!.getString("default_clock_pos", CLOCK_POS_DYNAMIC)
    if (CLOCK_POS_LEFT == pos || CLOCK_POS_CENTER == pos || CLOCK_POS_RIGHT == pos) {
        return pos
    }
    if (isSmallClockEnabled(c)) {
        return CLOCK_POS_CENTER
    }
    return CLOCK_POS_DYNAMIC
}

internal fun Scenes.setDefaultClockPos(c: Context?, pos: String?) {
    prefs(c!!)!!.edit()!!.putString("default_clock_pos", pos)!!.apply()
}

internal fun Scenes.cycleDefaultClockPos(c: Context?): String? {
    val opts = if (isSmallClockEnabled(c)) CLOCK_POSITIONS else DEFAULT_CLOCK_POSITIONS
    val cur = getDefaultClockPos(c)
    var next: String? = opts[0]
    for (i in opts.indices) {
        if (opts[i] == cur) {
            next = opts[(i + 1) % opts.size]
            break
        }
    }
    setDefaultClockPos(c, next)
    return next
}

internal fun Scenes.defaultClockPosLabel(c: Context?): String? {
    val pos = getDefaultClockPos(c)
    if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_align_left)
    if (CLOCK_POS_CENTER == pos) return I18n.resourceString(c, R.string.text_align_center)
    if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_align_right)
    return I18n.resourceString(c, R.string.text_align_dynamic)
}

// ─── Custom Night Scenes Clock Alignment (Left / Center / Right) ───

internal fun Scenes.getCustomClockPos(c: Context?): String {
    val pos = prefs(c!!)!!.getString("custom_clock_pos", CLOCK_POS_CENTER)
    if (CLOCK_POS_LEFT == pos || CLOCK_POS_RIGHT == pos) return pos
    return CLOCK_POS_CENTER
}

internal fun Scenes.setCustomClockPos(c: Context?, pos: String?) {
    prefs(c!!)!!.edit()!!.putString("custom_clock_pos", pos)!!.apply()
}

internal fun Scenes.cycleCustomClockPos(c: Context?): String? {
    val cur = getCustomClockPos(c)
    var next: String? = CLOCK_POS_LEFT
    for (i in CLOCK_POSITIONS.indices) {
        if (CLOCK_POSITIONS[i] == cur) {
            next = CLOCK_POSITIONS[(i + 1) % CLOCK_POSITIONS.size]
            break
        }
    }
    setCustomClockPos(c, next)
    return next
}

internal fun Scenes.customClockPosLabel(c: Context?): String? {
    val pos = getCustomClockPos(c)
    if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_align_left)
    if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_align_right)
    return I18n.resourceString(c, R.string.text_align_center)
}

// ─── Classic Appearance Big Clock & Clock Alignment ───

internal fun Scenes.isClassicBigClockEnabled(c: Context?): Boolean {
    return prefs(c!!)!!.getBoolean("classic_big_clock", true)
}

internal fun Scenes.setClassicBigClockEnabled(c: Context?, enabled: Boolean) {
    prefs(c!!)!!.edit()!!.putBoolean("classic_big_clock", enabled)!!.apply()
}

internal fun Scenes.getClockColor(c: Context?): String {
    if (c == null) return CLOCK_COLOR_GLASS
    val v = prefs(c)!!.getString("clock_color", CLOCK_COLOR_GLASS)
    for (col in CLOCK_COLORS) {
        if (col == v) return col!!
    }
    return CLOCK_COLOR_GLASS
}

internal fun Scenes.setClockColor(c: Context?, col: String?) {
    if (c == null) return
    prefs(c)!!
        .edit()!!
        .putString("clock_color", if (col != null) col else CLOCK_COLOR_GLASS)!!
        .apply()
}

internal fun Scenes.cycleClockColor(c: Context?): String {
    val cur = getClockColor(c)
    var next: String? = CLOCK_COLORS[0]
    for (i in CLOCK_COLORS.indices) {
        if (CLOCK_COLORS[i] == cur) {
            next = CLOCK_COLORS[(i + 1) % CLOCK_COLORS.size]
            break
        }
    }
    setClockColor(c, next)
    return next!!
}

internal fun Scenes.clockColorLabel(c: Context?): String? {
    val col = getClockColor(c)
    if (CLOCK_COLOR_WHITE == col) return I18n.resourceString(c, R.string.clock_color_white)
    if (CLOCK_COLOR_GOLD == col) return I18n.resourceString(c, R.string.clock_color_gold)
    if (CLOCK_COLOR_BLUE == col) return I18n.resourceString(c, R.string.clock_color_blue)
    if (CLOCK_COLOR_MINT == col) return I18n.resourceString(c, R.string.clock_color_mint)
    if (CLOCK_COLOR_ROSE == col) return I18n.resourceString(c, R.string.clock_color_rose)
    if (CLOCK_COLOR_VIOLET == col) return I18n.resourceString(c, R.string.clock_color_violet)
    return I18n.resourceString(c, R.string.clock_color_glass)
}

internal fun Scenes.clockColorTopArgb(col: String?): Int {
    if (CLOCK_COLOR_GOLD == col) return -0x724
    if (CLOCK_COLOR_BLUE == col) return -0x150801
    if (CLOCK_COLOR_MINT == col) return -0x17000a
    if (CLOCK_COLOR_ROSE == col) return -0x110c
    if (CLOCK_COLOR_VIOLET == col) return -0xa1301
    return -0x1
}

internal fun Scenes.clockColorBotArgb(col: String?): Int {
    if (CLOCK_COLOR_GOLD == col) return -0x35a8
    if (CLOCK_COLOR_BLUE == col) return -0x8b3f04
    if (CLOCK_COLOR_MINT == col) return -0x9c1942
    if (CLOCK_COLOR_ROSE == col) return -0x6949
    if (CLOCK_COLOR_VIOLET == col) return -0x4e6804
    return -0x171109
}

internal fun Scenes.getClassicClockPos(c: Context?): String {
    val pos = prefs(c!!)!!.getString("classic_clock_pos", CLOCK_POS_CENTER)
    if (CLOCK_POS_LEFT == pos || CLOCK_POS_RIGHT == pos) return pos
    return CLOCK_POS_CENTER
}

internal fun Scenes.setClassicClockPos(c: Context?, pos: String?) {
    prefs(c!!)!!.edit()!!.putString("classic_clock_pos", pos)!!.apply()
}

internal fun Scenes.cycleClassicClockPos(c: Context?): String? {
    val cur = getClassicClockPos(c)
    var next: String? = CLOCK_POS_LEFT
    for (i in CLOCK_POSITIONS.indices) {
        if (CLOCK_POSITIONS[i] == cur) {
            next = CLOCK_POSITIONS[(i + 1) % CLOCK_POSITIONS.size]
            break
        }
    }
    setClassicClockPos(c, next)
    return next
}

internal fun Scenes.classicClockPosLabel(c: Context?): String? {
    val pos = getClassicClockPos(c)
    if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_align_left)
    if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_align_right)
    return I18n.resourceString(c, R.string.text_align_center)
}

internal fun Scenes.getLockClockPos(c: Context?): String {
    val pos = prefs(c!!)!!.getString("lock_clock_pos", CLOCK_POS_CENTER)
    if (CLOCK_POS_LEFT == pos || CLOCK_POS_RIGHT == pos) return pos
    return CLOCK_POS_CENTER
}

internal fun Scenes.setLockClockPos(c: Context?, pos: String?) {
    prefs(c!!)!!.edit()!!.putString("lock_clock_pos", pos)!!.apply()
}

internal fun Scenes.cycleLockClockPos(c: Context?): String? {
    val cur = getLockClockPos(c)
    var next: String? = CLOCK_POS_LEFT
    for (i in CLOCK_POSITIONS.indices) {
        if (CLOCK_POSITIONS[i] == cur) {
            next = CLOCK_POSITIONS[(i + 1) % CLOCK_POSITIONS.size]
            break
        }
    }
    setLockClockPos(c, next)
    return next
}

internal fun Scenes.lockClockPosLabel(c: Context?): String? {
    val pos = getLockClockPos(c)
    if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_left)
    if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_right)
    return I18n.resourceString(c, R.string.text_center)
}

internal fun Scenes.getLockIdleMinutes(c: Context?): Int {
    return Math.max(0, prefs(c!!)!!.getInt("lock_idle_minutes", 0))
}

internal fun Scenes.setLockIdleMinutes(c: Context?, minutes: Int) {
    prefs(c!!)!!.edit()!!.putInt("lock_idle_minutes", Math.max(0, minutes))!!.apply()
}

internal fun Scenes.cycleLockIdleMinutes(c: Context?): Int {
    val cur = getLockIdleMinutes(c)
    var next = LOCK_IDLE_OPTIONS[0]
    for (i in LOCK_IDLE_OPTIONS.indices) {
        if (LOCK_IDLE_OPTIONS[i] == cur) {
            next = LOCK_IDLE_OPTIONS[(i + 1) % LOCK_IDLE_OPTIONS.size]
            break
        }
    }
    setLockIdleMinutes(c, next)
    return next
}

internal fun Scenes.lockIdleLabel(c: Context?): String? {
    val m = getLockIdleMinutes(c)
    if (m <= 0) return I18n.resourceString(c, R.string.status_off)
    return m.toString() + " " + I18n.resourceString(c, R.string.text_min_938b57)
}

internal fun Scenes.isClock24h(c: Context?): Boolean {
    return prefs(c!!)!!.getBoolean("clock_24h", false)
}

internal fun Scenes.setClock24h(c: Context?, is24h: Boolean) {
    prefs(c!!)!!.edit()!!.putBoolean("clock_24h", is24h)!!.apply()
}

internal fun Scenes.getClockStyle(c: Context?): String? {
    return prefs(c!!)!!.getString("clock_style", CLOCK_STYLE_DUO)
}

internal fun Scenes.setClockStyle(c: Context?, style: String?) {
    prefs(c!!)!!.edit()!!.putString("clock_style", style)!!.apply()
}

internal fun Scenes.cycleClockStyle(c: Context?): String? {
    val cur = getClockStyle(c)
    var next: String? = CLOCK_STYLES[0]
    for (i in CLOCK_STYLES.indices) {
        if (CLOCK_STYLES[i] == cur) {
            next = CLOCK_STYLES[(i + 1) % CLOCK_STYLES.size]
            break
        }
    }
    setClockStyle(c, next)
    return next
}

internal fun Scenes.clockStyleLabel(c: Context?): String? {
    val st = getClockStyle(c)
    if (CLOCK_STYLE_ROUNDED == st) return I18n.resourceString(c, R.string.text_iphone_rounded)
    if (CLOCK_STYLE_TALL == st) return I18n.resourceString(c, R.string.text_tall_glass)
    return I18n.resourceString(c, R.string.text_iphone_duo)
}
