package com.techgenius.tvoslauncher.profile

import android.animation.ObjectAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.controlpanel.getOverlayGlassBitmap
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.home.appLabel
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.OverlayTree
import com.techgenius.tvoslauncher.ui.OverlayUi
import com.techgenius.tvoslauncher.ui.Ui
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HashSet

/**
 * Shared PIN / password protection system for both App Lock and User Profiles, backed by salted
 * SHA-256 hashes and a tvOS-style 4-digit TV number keypad.
 */
object PinLock {

    private val PREFS = "pin_lock"
    private val KEY_APP_PIN = "app_lock_pin_hash"
    private val KEY_LOCKED_APPS = "app_lock_pkgs"
    private val KEY_PROFILE_PREFIX = "profile_pin_hash_"
    private val KEY_BOOT_UNLOCKED_COUNT = "boot_unlocked_count"
    private val KEY_BOOT_UNLOCKED_EPOCH = "boot_unlocked_epoch"
    private val PIN_LEN = 4

    private val MAIN = Handler(Looper.getMainLooper())
    private var inMemoryBootUnlocked = false
    private var activeDialog: Dialog? = null
    private var activeWm: WindowManager? = null
    private var activeOverlayRoot: FrameLayout? = null
    private var activeCleanup: Runnable? = null

    val isShowing: Boolean
        get() {
            return activeOverlayRoot != null || (activeDialog != null && activeDialog!!.isShowing())
        }

    fun interface PinCallback {
        fun onPin(pin: String?)
    }

    fun interface PinVerifier {
        fun verify(pin: String?): Boolean
    }

    fun dismissActive() {
        if (activeDialog != null) {
            val d = activeDialog
            activeDialog = null
            try {
                if (d!!.isShowing()) d.dismiss()
            } catch (ignored: Throwable) {}
        }
        if (activeOverlayRoot != null && activeWm != null) {
            val root = activeOverlayRoot
            val wm = activeWm
            activeOverlayRoot = null
            activeWm = null
            try {
                wm!!.removeViewImmediate(root)
            } catch (ignored: Throwable) {}
        }
        if (activeCleanup != null) {
            val r = activeCleanup
            activeCleanup = null
            r!!.run()
        }
    }

    private fun prefs(c: Context): SharedPreferences? {
        return c.getApplicationContext()!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun hashPin(scope: String?, pin: String?): String {
        if (pin == null) return ""
        try {
            val md = MessageDigest.getInstance("SHA-256")
            val dig =
                md.digest(("tvos-pin-v1:" + scope + ":" + pin).toByteArray(StandardCharsets.UTF_8))
            val sb = StringBuilder(dig.size * 2)
            for (b in dig) {
                sb.append(Character.forDigit((b.toInt().ushr(4)) and 0xF, 16))
                sb.append(Character.forDigit(b.toInt() and 0xF, 16))
            }
            return sb.toString()
        } catch (t: Throwable) {
            return ""
        }
    }

    // ---------------------------------------------------------------- App Lock API

    fun isAppLockPinSet(c: Context?): Boolean {
        if (c == null) return false
        val h = prefs(c)!!.getString(KEY_APP_PIN, "")
        return h != null && !h.isEmpty()
    }

    fun verifyAppLockPin(c: Context?, pin: String?): Boolean {
        if (c == null || pin == null || pin.isEmpty()) return false
        val saved = prefs(c)!!.getString(KEY_APP_PIN, "")
        return saved != null && !saved.isEmpty() && saved == hashPin("app_lock", pin)
    }

    fun setAppLockPin(c: Context?, pin: String?) {
        if (c == null || pin == null || pin.length != PIN_LEN) return
        prefs(c)!!.edit()!!.putString(KEY_APP_PIN, hashPin("app_lock", pin))!!.apply()
    }

    fun clearAppLockPin(c: Context?) {
        if (c == null) return
        prefs(c)!!.edit()!!.remove(KEY_APP_PIN)!!.remove(KEY_LOCKED_APPS)!!.apply()
    }

    fun getLockedApps(c: Context?): MutableSet<String?> {
        if (c == null) return HashSet<String?>()
        val s = prefs(c)!!.getStringSet(KEY_LOCKED_APPS, emptySet<String?>())
        return if (s != null) HashSet<String?>(s) else HashSet<String?>()
    }

    fun isAppLocked(c: Context?, pkg: String?): Boolean {
        if (c == null || pkg == null || pkg.isEmpty() || pkg == c.getPackageName()) return false
        return isAppLockPinSet(c) && getLockedApps(c).contains(pkg)
    }

    fun setAppLocked(c: Context?, pkg: String?, locked: Boolean) {
        if (c == null || pkg == null || pkg.isEmpty()) return
        val next = getLockedApps(c)
        if (locked) next.add(pkg) else next.remove(pkg)
        prefs(c)!!.edit()!!.putStringSet(KEY_LOCKED_APPS, next)!!.apply()
    }

    // ---------------------------------------------------------------- Profile PIN API

    fun hasProfilePin(c: Context?, profileId: String?): Boolean {
        if (c == null || profileId == null || profileId.isEmpty()) return false
        val h = prefs(c)!!.getString(KEY_PROFILE_PREFIX + profileId, "")
        return h != null && !h.isEmpty()
    }

    fun verifyProfilePin(c: Context?, profileId: String?, pin: String?): Boolean {
        if (c == null || profileId == null || profileId.isEmpty() || pin == null || pin.isEmpty())
            return false
        val saved = prefs(c)!!.getString(KEY_PROFILE_PREFIX + profileId, "")
        return saved != null && !saved.isEmpty() && saved == hashPin("profile:" + profileId, pin)
    }

    fun setProfilePin(c: Context?, profileId: String?, pin: String?) {
        if (
            c == null ||
                profileId == null ||
                profileId.isEmpty() ||
                pin == null ||
                pin.length != PIN_LEN
        )
            return
        prefs(c)!!
            .edit()!!
            .putString(KEY_PROFILE_PREFIX + profileId, hashPin("profile:" + profileId, pin))!!
            .apply()
        markBootUnlocked(c)
    }

    fun clearProfilePin(c: Context?, profileId: String?) {
        if (c == null || profileId == null || profileId.isEmpty()) return
        prefs(c)!!.edit()!!.remove(KEY_PROFILE_PREFIX + profileId)!!.apply()
    }

    // ---------------------------------------------------------------- Boot Lock State

    private fun currentBootCount(c: Context?): Int {
        if (c == null || Build.VERSION.SDK_INT < 24) return -1
        try {
            return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1)
        } catch (ignored: Throwable) {
            return -1
        }
    }

    private fun currentBootEpochMin(): Long {
        return (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L
    }

    fun needsBootUnlock(c: Context?): Boolean {
        if (c == null || inMemoryBootUnlocked) return false
        val cur = Profiles.current(c)
        if (cur == null || !hasProfilePin(c, cur.id)) {
            markBootUnlocked(c)
            return false
        }
        val p = prefs(c)
        val bc = currentBootCount(c)
        if (bc >= 0) {
            val saved = p!!.getInt(KEY_BOOT_UNLOCKED_COUNT, -1)
            if (saved == bc) {
                inMemoryBootUnlocked = true
                return false
            }
            return true
        }
        val savedEpoch = p!!.getLong(KEY_BOOT_UNLOCKED_EPOCH, java.lang.Long.MIN_VALUE)
        val curEpoch = currentBootEpochMin()
        if (savedEpoch != java.lang.Long.MIN_VALUE && Math.abs(curEpoch - savedEpoch) <= 2L) {
            inMemoryBootUnlocked = true
            return false
        }
        return true
    }

    fun markBootUnlocked(c: Context?) {
        inMemoryBootUnlocked = true
        if (c == null) return
        val ed = prefs(c)!!.edit()
        val bc = currentBootCount(c)
        if (bc >= 0) {
            ed!!.putInt(KEY_BOOT_UNLOCKED_COUNT, bc)
        }
        ed!!.putLong(KEY_BOOT_UNLOCKED_EPOCH, currentBootEpochMin())
        ed.apply()
    }

    // ---------------------------------------------------------------- Guard Helpers

    fun guardAppLaunch(c: Context?, pkg: String?, appLabel: String?, launchAction: Runnable?) {
        if (launchAction == null) return
        if (!isAppLocked(c, pkg)) {
            launchAction.run()
            return
        }
        val label = if ((appLabel != null && !appLabel.isEmpty())) appLabel else pkg
        val title = I18n.resourceString(c, R.string.applock_unlock_title, label)
        val sub = I18n.resourceString(c, R.string.pin_enter_to_open_app)
        promptVerifyPin(c, title, sub, { pin -> verifyAppLockPin(c, pin) }, launchAction)
    }

    fun guardProfileSwitch(
        c: Context?,
        target: Profiles.Profile?,
        requireEvenIfCurrent: Boolean,
        switchAction: Runnable?,
    ) {
        if (switchAction == null) return
        if (target == null || !hasProfilePin(c, target.id)) {
            switchAction.run()
            return
        }
        if (!requireEvenIfCurrent && Profiles.current(c)!!.id == target.id) {
            switchAction.run()
            return
        }
        val name = I18n.profileName(c, target.name)
        val title = I18n.resourceString(c, R.string.profile_unlock_title, name)
        val sub = I18n.resourceString(c, R.string.pin_enter_to_switch_profile)
        promptVerifyPin(
            c,
            title,
            sub,
            { pin -> verifyProfilePin(c, target.id, pin) },
            {
                markBootUnlocked(c)
                switchAction.run()
            },
        )
    }

    // ---------------------------------------------------------------- TV Number Keypad UI

    fun promptSetPin(c: Context?, title: String?, onSet: PinCallback?) {
        if (c == null || onSet == null) return
        showKeypad(
            c,
            true,
            true,
            title,
            I18n.resourceString(c, R.string.pin_enter_new_sub),
            null,
            onSet,
            null,
            null,
        )
    }

    fun promptVerifyPin(
        c: Context?,
        title: String?,
        subtitle: String?,
        verifier: PinVerifier?,
        onUnlocked: Runnable?,
    ) {
        promptVerifyPin(c, title, subtitle, true, verifier, onUnlocked, null)
    }

    fun promptVerifyPin(
        c: Context?,
        title: String?,
        subtitle: String?,
        cancellable: Boolean,
        verifier: PinVerifier?,
        onUnlocked: Runnable?,
        onCancel: Runnable?,
    ) {
        if (c == null || verifier == null) return
        showKeypad(c, false, cancellable, title, subtitle, verifier, null, onUnlocked, onCancel)
    }

    private fun showKeypad(
        rawCtx: Context?,
        isSetFlow: Boolean,
        cancellable: Boolean,
        titleText: String?,
        initialSub: String?,
        verifier: PinVerifier?,
        onSet: PinCallback?,
        onUnlocked: Runnable?,
        onCancel: Runnable?,
    ) {
        dismissActive()

        var act: Activity? = null
        if (
            rawCtx is Activity &&
                !(rawCtx as Activity).isFinishing() &&
                !(rawCtx as Activity).isDestroyed()
        ) {
            act = rawCtx as Activity?
        } else if (
            (PowerService.instance == null &&
                MainActivity.activeInstance != null &&
                MainActivity.activeInstance!!.resumed &&
                !MainActivity.activeInstance!!.isFinishing())
        ) {
            act = MainActivity.activeInstance
        }

        val hostCtx =
            if (act != null) act
            else (if (PowerService.instance != null) PowerService.instance else null)
        if (hostCtx == null) return

        val screen = Ui.screen(hostCtx)
        val screenW = screen.x
        val screenH = screen.y
        val u = Ui.unit(hostCtx)
        val ownsBackdrop = booleanArrayOf(false)
        val blurredBackdrop = captureBlurredBackdrop(hostCtx, act, screenW, screenH, ownsBackdrop)
        val glassBackdrop =
            LiquidGlass.Backdrop {
                if ((blurredBackdrop != null && !blurredBackdrop.isRecycled())) blurredBackdrop
                else null
            }
        val entry = StringBuilder(PIN_LEN)
        val firstStepPin = arrayOf<String?>(null)
        val busy = booleanArrayOf(false)

        val subRef = arrayOfNulls<TextView?>(1)
        val dotViews = arrayOfNulls<View?>(PIN_LEN)
        val dotBgs = arrayOfNulls<GradientDrawable?>(PIN_LEN)
        val dotsRowRef = arrayOfNulls<LinearLayout?>(1)
        val dismissRunner = arrayOfNulls<Runnable?>(1)
        val cancelAction = Runnable {
            if (!cancellable) return@Runnable
            if (dismissRunner[0] != null) dismissRunner[0]!!.run()
            if (onCancel != null) MAIN.post(onCancel)
        }

        val updateDots = Runnable {
            for (i in 0 until PIN_LEN) {
                val filled = i < entry.length
                dotBgs[i]!!.setColor(if (filled) -0x1 else 0x18FFFFFF)
                dotBgs[i]!!.setStroke(if (filled) 0 else Math.max(1, dp(u, 1.4f)), 0x55FFFFFF)
                if (dotViews[i] != null) dotViews[i]!!.invalidate()
            }
        }

        val flashErrorAndClear = Runnable {
            busy[0] = true
            for (i in 0 until PIN_LEN) {
                dotBgs[i]!!.setColor(-0x94a2)
                dotBgs[i]!!.setStroke(0, Color.TRANSPARENT)
            }
            if (dotsRowRef[0] != null) {
                ObjectAnimator.ofFloat(
                        dotsRowRef[0],
                        "translationX",
                        0f,
                        -dp(u, 8f).toFloat(),
                        dp(u, 8f).toFloat(),
                        -dp(u, 6f).toFloat(),
                        dp(u, 6f).toFloat(),
                        0f,
                    )!!
                    .setDuration(300)
                    .start()
            }
            MAIN.postDelayed(
                {
                    entry.setLength(0)
                    updateDots.run()
                    busy[0] = false
                },
                340,
            )
        }

        val onCompleteFourDigits = Runnable {
            val code = entry.toString()
            busy[0] = true
            MAIN.postDelayed(
                {
                    if (isSetFlow) {
                        if (firstStepPin[0] == null) {
                            firstStepPin[0] = code
                            entry.setLength(0)
                            updateDots.run()
                            if (subRef[0] != null) {
                                subRef[0]!!.setTextColor(-0x4c000001)
                                subRef[0]!!.setText(
                                    I18n.resourceString(hostCtx, R.string.pin_confirm_new_sub)
                                )
                            }
                            busy[0] = false
                        } else if (firstStepPin[0] == code) {
                            if (dismissRunner[0] != null) dismissRunner[0]!!.run()
                            if (onSet != null) onSet.onPin(code)
                        } else {
                            firstStepPin[0] = null
                            if (subRef[0] != null) {
                                subRef[0]!!.setTextColor(-0x94a2)
                                subRef[0]!!.setText(
                                    I18n.resourceString(hostCtx, R.string.pin_mismatch_error)
                                )
                            }
                            flashErrorAndClear.run()
                        }
                    } else {
                        val ok = verifier != null && verifier.verify(code)
                        if (ok) {
                            if (dismissRunner[0] != null) dismissRunner[0]!!.run()
                            if (onUnlocked != null) onUnlocked.run()
                        } else {
                            if (subRef[0] != null) {
                                subRef[0]!!.setTextColor(-0x94a2)
                                subRef[0]!!.setText(
                                    I18n.resourceString(hostCtx, R.string.pin_wrong_error)
                                )
                            }
                            flashErrorAndClear.run()
                        }
                    }
                },
                110,
            )
        }

        val digitActions = android.util.SparseArray<Runnable?>()
        val pushBackspace = Runnable {
            if (busy[0] || entry.length == 0) return@Runnable
            entry.deleteCharAt(entry.length - 1)
            updateDots.run()
        }

        // Root backdrop
        val root =
            object : FrameLayout(hostCtx) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    MainActivity.navSound(hostCtx, ev!!)
                    val k = ev.getKeyCode()
                    if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                        if (ev.getAction() == KeyEvent.ACTION_UP) {
                            cancelAction.run()
                        }
                        return true
                    }
                    if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                        if (k == KeyEvent.KEYCODE_DEL) {
                            pushBackspace.run()
                            return true
                        }
                        val digit = keyCodeToDigit(k)
                        if (digit >= 0) {
                            val actDigit = digitActions.get(digit)
                            if (actDigit != null) actDigit.run()
                            return true
                        }
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        root.setClickable(true)
        root.setClipChildren(false)
        root.setOnClickListener({ v -> cancelAction.run() })
        I18n.keepLtr(hostCtx, root)

        if (blurredBackdrop != null) {
            val blurBg = ImageView(hostCtx)
            blurBg.setScaleType(ImageView.ScaleType.FIT_XY)
            blurBg.setImageBitmap(blurredBackdrop)
            if (!ownsBackdrop[0]) {
                blurBg.setColorFilter(0x6E000000, PorterDuff.Mode.SRC_OVER)
            }
            root.addView(
                blurBg,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            root.setBackgroundColor(Color.TRANSPARENT)
        } else {
            root.setBackgroundColor(-0x64000000)
        }

        // Card (Liquid Glass matching AllAppsOverlay / Other Apps sheet)
        val cardRad = dp(u, 26f).toFloat()
        val card = LinearLayout(hostCtx)
        card.setOrientation(LinearLayout.VERTICAL)
        card.setGravity(Gravity.CENTER_HORIZONTAL)
        card.setClickable(true)
        card.setClipChildren(false)
        card.setClipToPadding(false)
        card.setClipToOutline(true)
        card.setOutlineProvider(
            object : ViewOutlineProvider() {
                public override fun getOutline(v: View?, o: Outline?) {
                    o!!.setRoundRect(0, 0, v!!.getWidth(), v.getHeight(), cardRad)
                }
            }
        )
        card.setPadding(dp(u, 22f), dp(u, 22f), dp(u, 22f), dp(u, 20f))
        card.setElevation(dp(u, 28f).toFloat())
        val cardBg =
            LiquidGlass(cardRad, 0x26FFFFFF, glassBackdrop, screenW, screenH, u)
                .adaptive()
                .darker(0x52)
        cardBg.lens = dp(u, 8f).toFloat()
        cardBg.rimStrength = 1.0f
        card.setBackground(cardBg)

        // Lock badge
        val badge = FrameLayout(hostCtx)
        val badgeBg = GradientDrawable()
        badgeBg.setShape(GradientDrawable.OVAL)
        badgeBg.setColor(0x22FFFFFF)
        badgeBg.setStroke(Math.max(1, dp(u, 1f)), 0x38FFFFFF)
        badge.setBackground(badgeBg)
        val lockIv = ImageView(hostCtx)
        lockIv.setImageBitmap(Glyphs.get("lock", dp(u, 20f), -0xa000001))
        badge.addView(lockIv, FrameLayout.LayoutParams(dp(u, 20f), dp(u, 20f), Gravity.CENTER))
        val blp = LinearLayout.LayoutParams(dp(u, 42f), dp(u, 42f))
        blp.bottomMargin = dp(u, 10f)
        card.addView(badge, blp)

        val titleTv = TextView(hostCtx)
        titleTv.setText(if (titleText != null) titleText else "")
        titleTv.setTextColor(Color.WHITE)
        titleTv.setTypeface(Ui.font(hostCtx, "semibold"))
        Ui.textSize(titleTv, 17f)
        titleTv.setGravity(Gravity.CENTER)
        titleTv.setMaxLines(1)
        card.addView(
            titleTv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val subTv = TextView(hostCtx)
        subTv.setText(if (initialSub != null) initialSub else "")
        subTv.setTextColor(-0x4c000001)
        subTv.setTypeface(Ui.font(hostCtx, "regular"))
        Ui.textSize(subTv, 12f)
        subTv.setGravity(Gravity.CENTER)
        subTv.setMaxLines(2)
        val slp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        slp.topMargin = dp(u, 4f)
        slp.bottomMargin = dp(u, 14f)
        card.addView(subTv, slp)
        subRef[0] = subTv

        // 4 PIN dots
        val dotsRow = LinearLayout(hostCtx)
        dotsRow.setOrientation(LinearLayout.HORIZONTAL)
        dotsRow.setGravity(Gravity.CENTER)
        val dotSz = dp(u, 13f)
        val dotGap = dp(u, 12f)
        for (i in 0 until PIN_LEN) {
            val dot = View(hostCtx)
            val dg = GradientDrawable()
            dg.setShape(GradientDrawable.OVAL)
            dg.setColor(0x18FFFFFF)
            dg.setStroke(Math.max(1, dp(u, 1.4f)), 0x55FFFFFF)
            dot.setBackground(dg)
            val dlp = LinearLayout.LayoutParams(dotSz, dotSz)
            if (i > 0) dlp.leftMargin = dotGap
            dotsRow.addView(dot, dlp)
            dotViews[i] = dot
            dotBgs[i] = dg
        }
        dotsRowRef[0] = dotsRow
        val drlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        drlp.bottomMargin = dp(u, 16f)
        card.addView(dotsRow, drlp)

        // 3x4 TV Number Keypad
        val labels =
            arrayOf<Array<String?>?>(
                arrayOf<String?>("1", "2", "3"),
                arrayOf<String?>("4", "5", "6"),
                arrayOf<String?>("7", "8", "9"),
                arrayOf<String?>("\u2715", "0", "\u232B"),
            )
        val keyW = dp(u, 72f)
        val keyH = dp(u, 48f)
        val colGap = dp(u, 10f)
        val rowGap = dp(u, 8f)
        val btnGrid = Array<Array<View?>?>(4, { arrayOfNulls<View?>(3) })
        val idGrid = Array<IntArray?>(4, { IntArray(3) })

        for (r in 0..3) {
            val row = LinearLayout(hostCtx)
            row.setOrientation(LinearLayout.HORIZONTAL)
            row.setClipChildren(false)
            row.setClipToPadding(false)
            for (col in 0..2) {
                val sym = labels[r]!![col]
                val isCancel = (r == 3 && col == 0)
                val isBack = (r == 3 && col == 2)
                val digitVal = if ((r < 3)) (r * 3 + col + 1) else (if (col == 1) 0 else -1)

                val key = OverlayUi.key(hostCtx, sym!!, isCancel || isBack)
                val id = View.generateViewId()
                key.setId(id)
                idGrid[r]!![col] = id
                btnGrid[r]!![col] = key

                key.setOnFocusChangeListener({ v, has ->
                    v!!.setElevation(if (has) dp(u, 8f).toFloat() else 0f)
                    v.animate()!!
                        .scaleX(if (has) 1.07f else 1f)
                        .scaleY(if (has) 1.07f else 1f)
                        .setDuration(130)
                        .setInterpolator(MainActivity.EASE)
                        .start()
                })

                if (digitVal >= 0) {
                    val pressDigit = Runnable {
                        if (busy[0] || entry.length >= PIN_LEN) return@Runnable
                        entry.append(('0'.toInt() + digitVal).toChar())
                        updateDots.run()
                        if (entry.length == PIN_LEN) {
                            onCompleteFourDigits.run()
                        }
                    }
                    digitActions.put(digitVal, pressDigit)
                    key.setOnClickListener({ v -> pressDigit.run() })
                } else if (isCancel) {
                    if (!cancellable) {
                        key.setVisibility(View.INVISIBLE)
                        key.setFocusable(false)
                        key.setFocusableInTouchMode(false)
                        key.setClickable(false)
                    } else {
                        key.setOnClickListener({ v -> cancelAction.run() })
                    }
                } else {
                    key.setOnClickListener({ v -> pushBackspace.run() })
                }

                val klp = LinearLayout.LayoutParams(keyW, keyH)
                if (col > 0) klp.leftMargin = colGap
                row.addView(key, klp)
            }
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            if (r > 0) rlp.topMargin = rowGap
            card.addView(row, rlp)
        }

        // Strict grid focus links so DPAD stays inside the keypad
        for (r in 0..3) {
            for (col in 0..2) {
                val k = btnGrid[r]!![col]
                k!!.setNextFocusLeftId(idGrid[r]!![Math.max(0, col - 1)])
                k.setNextFocusRightId(idGrid[r]!![Math.min(2, col + 1)])
                k.setNextFocusUpId(idGrid[Math.max(0, r - 1)]!![col])
                k.setNextFocusDownId(idGrid[Math.min(3, r + 1)]!![col])
            }
        }
        if (!cancellable) {
            btnGrid[3]!![1]!!.setNextFocusLeftId(idGrid[3]!![1])
            btnGrid[2]!![0]!!.setNextFocusDownId(idGrid[2]!![0])
        }

        val clp =
            FrameLayout.LayoutParams(
                dp(u, 290f),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        root.addView(card, clp)

        card.setScaleX(0.94f)
        card.setScaleY(0.94f)
        card.setAlpha(0f)
        card
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(190)
            .setInterpolator(MainActivity.EASE)
            .start()

        val cleanedUp = booleanArrayOf(false)
        val cleanupResources = Runnable {
            if (cleanedUp[0]) return@Runnable
            cleanedUp[0] = true
            MainActivity.releaseOverlayTreeResources(root)
            if (ownsBackdrop[0] && blurredBackdrop != null && !blurredBackdrop.isRecycled()) {
                blurredBackdrop.recycle()
            }
        }
        activeCleanup = cleanupResources

        if (act != null) {
            val dlg =
                androidx.activity.ComponentDialog(
                    act,
                    android.R.style.Theme_Translucent_NoTitleBar_Fullscreen,
                )
            dlg.setCancelable(cancellable)
            dlg.setCanceledOnTouchOutside(cancellable)
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
            dlg.setContentView(
                root,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            val w = dlg.getWindow()
            if (w != null) {
                w.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                w.setBackgroundDrawableResource(android.R.color.transparent)
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        w.getAttributes()!!.setBlurBehindRadius(dp(u, 36f))
                    } catch (ignored: Throwable) {}
                }
            }
            dismissRunner[0] = Runnable {
                if (activeDialog === dlg) activeDialog = null
                if (activeCleanup === cleanupResources) activeCleanup = null
                try {
                    if (dlg.isShowing()) dlg.dismiss()
                } catch (ignored: Throwable) {}

                cleanupResources.run()
            }
            dlg.setOnDismissListener({ d ->
                if (activeDialog === dlg) activeDialog = null
                if (activeCleanup === cleanupResources) activeCleanup = null
                cleanupResources.run()
            })
            activeDialog = dlg
            dlg.show()
            btnGrid[0]!![0]!!.post({ btnGrid[0]!![0]!!.requestFocus() })
        } else {
            val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
            if (wm == null) {
                cleanupResources.run()
                return
            }
            var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            if (Build.VERSION.SDK_INT >= 31) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            }
            val wlp =
                WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    flags,
                    PixelFormat.TRANSLUCENT,
                )
            wlp.gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    wlp.setBlurBehindRadius(dp(u, 36f))
                } catch (ignored: Throwable) {}
            }
            dismissRunner[0] = Runnable {
                if (activeOverlayRoot === root) {
                    activeOverlayRoot = null
                    activeWm = null
                }
                if (activeCleanup === cleanupResources) activeCleanup = null
                try {
                    wm.removeViewImmediate(root)
                } catch (ignored: Throwable) {}

                cleanupResources.run()
            }
            OverlayTree.install(root)
            wm.addView(root, wlp)
            activeWm = wm
            activeOverlayRoot = root
            btnGrid[0]!![0]!!.post({ btnGrid[0]!![0]!!.requestFocus() })
        }
    }

    private fun captureBlurredBackdrop(
        hostCtx: Context?,
        act: Activity?,
        screenW: Int,
        screenH: Int,
        outOwnsBitmap: BooleanArray,
    ): Bitmap? {
        outOwnsBitmap[0] = false
        if (act != null && screenW > 0 && screenH > 0) {
            var src: View? = null
            if (
                act is MainActivity &&
                    (act as MainActivity).root != null &&
                    (act as MainActivity).root!!.getWidth() > 0
            ) {
                src = (act as MainActivity).root
            } else if (act.getWindow() != null) {
                val decor = act.getWindow()!!.getDecorView()
                if (decor != null && decor.getWidth() > 0 && decor.getHeight() > 0) src = decor
            }
            if (src != null) {
                try {
                    val w = Math.max(1, screenW / 4)
                    val h = Math.max(1, screenH / 4)
                    val snap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val c = Canvas(snap)
                    c.scale(w / screenW.toFloat(), h / screenH.toFloat())
                    src.draw(c)
                    val blurred = Ui.blur(snap, w / 2, h / 2, 4, 3)
                    snap.recycle()
                    if (blurred != null) {
                        Canvas(blurred).drawColor(0x66000000)
                        outOwnsBitmap[0] = true
                        return blurred
                    }
                } catch (ignored: Throwable) {}
            }
            if (act is MainActivity && (act as MainActivity).glassSource != null) {
                val bg = (act as MainActivity).glassSource!!.get()
                if (bg != null && !bg.isRecycled()) return bg
            }
            return null
        }
        try {
            val overlayBlur = ControlPanelOverlay.getOverlayGlassBitmap(hostCtx, screenW, screenH)
            if (overlayBlur != null && !overlayBlur.isRecycled()) return overlayBlur
        } catch (ignored: Throwable) {}

        if (
            MainActivity.activeInstance != null && MainActivity.activeInstance!!.glassSource != null
        ) {
            val bg = MainActivity.activeInstance!!.glassSource!!.get()
            if (bg != null && !bg.isRecycled()) return bg
        }
        return null
    }

    private fun keyCodeToDigit(keyCode: Int): Int {
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            return keyCode - KeyEvent.KEYCODE_0
        }
        if (keyCode >= KeyEvent.KEYCODE_NUMPAD_0 && keyCode <= KeyEvent.KEYCODE_NUMPAD_9) {
            return keyCode - KeyEvent.KEYCODE_NUMPAD_0
        }
        return -1
    }

    private fun dp(unit: Float, `val`: Float): Int {
        return Math.round(`val` * unit)
    }
}
