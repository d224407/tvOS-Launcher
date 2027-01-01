package com.techgenius.tvoslauncher.controlpanel

import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay.MediaControlsHolder
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList

/** True when the screen is likely showing video (media session / audio playback active). */
internal fun ControlPanelOverlay.isMediaPlaying(c: Context?): Boolean {
    try {
        val am = c!!.getSystemService(Context.AUDIO_SERVICE) as AudioManager?
        if (am != null && am.isMusicActive()) return true
    } catch (ignored: Throwable) {}

    return false
}

internal fun ControlPanelOverlay.buildMediaControlBar(
    c: Context?,
    panel: FrameLayout?,
    x: Int,
    y: Int,
    w: Int,
    h: Int,
    unit: Float,
    screenW: Int,
    screenH: Int,
    glassSource: LiquidGlass.Backdrop?,
): MediaControlsHolder {

    val radius = dp(unit, 18f).toFloat()
    val bar = LinearLayout(c)
    bar.setOrientation(LinearLayout.HORIZONTAL)
    bar.setGravity(Gravity.CENTER_VERTICAL)
    bar.setBackground(createControlTileBg(c, radius, unit, glassSource, screenW, screenH))
    bar.setPadding(dp(unit, 8f), dp(unit, 6f), dp(unit, 8f), dp(unit, 6f))
    bar.setClipChildren(false)
    bar.setClipToPadding(false)

    val boundRef = arrayOfNulls<MediaWatchService.ActiveMedia?>(1)
    val isPlayingRef = BooleanArray(1)

    // Left clickable track info area (cover + title + subtitle)
    val infoBtn = LinearLayout(c)
    infoBtn.setOrientation(LinearLayout.HORIZONTAL)
    infoBtn.setGravity(Gravity.CENTER_VERTICAL)
    infoBtn.setFocusable(true)
    infoBtn.setClickable(true)
    infoBtn.setPadding(dp(unit, 4f), dp(unit, 3f), dp(unit, 6f), dp(unit, 3f))

    val infoFocusBg = GradientDrawable()
    infoFocusBg.setCornerRadius(dp(unit, 12f).toFloat())
    infoFocusBg.setColor(-0x8000001)

    val coverIv = ImageView(c)
    val coverSz = dp(unit, 42f)
    infoBtn.addView(coverIv, LinearLayout.LayoutParams(coverSz, coverSz))

    val textCol = LinearLayout(c)
    textCol.setOrientation(LinearLayout.VERTICAL)
    val tclp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    tclp.leftMargin = dp(unit, 8f)

    val titleTv = TextView(c)
    Ui.textSize(titleTv, 12f)
    titleTv.setTypeface(Ui.font(c, "semibold"))
    titleTv.setTextColor(Color.WHITE)
    titleTv.setSingleLine(true)
    titleTv.setEllipsize(TextUtils.TruncateAt.END)
    textCol.addView(titleTv)

    val subTv = TextView(c)
    Ui.textSize(subTv, 10f)
    subTv.setTypeface(Ui.font(c, "regular"))
    subTv.setTextColor(-0x33000001)
    subTv.setSingleLine(true)
    subTv.setEllipsize(TextUtils.TruncateAt.END)
    textCol.addView(subTv)

    infoBtn.addView(textCol, tclp)
    infoBtn.setOnFocusChangeListener({ v, has ->
        infoBtn.setBackground(if (has) infoFocusBg else null)
        titleTv.setTextColor(if (has) -0xeeece8 else Color.WHITE)
        subTv.setTextColor(if (has) -0x4ceeece8 else -0x33000001)
        v!!
            .animate()!!
            .scaleX(if (has) 1.025f else 1f)
            .scaleY(if (has) 1.025f else 1f)
            .setDuration(150)
            .setInterpolator(MainActivity.EASE)
            .start()
    })
    infoBtn.setOnClickListener({ v ->
        dismissAll(c)
        MediaWatchService.openActiveMediaApp(c, boundRef[0])
    })
    bar.addView(infoBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    // 3 Circular transport buttons: Prev, Play/Pause, Next
    val prevBtn = makeMediaRoundButton(c, unit, 30, 0x22FFFFFF, "media_prev", 13, null)
    prevBtn.setOnClickListener({ v -> MediaWatchService.mediaPrevious(c, boundRef[0]) })

    val playPauseBtn =
        makeMediaRoundButton(c, unit, 34, 0x38FFFFFF, "media_pause", 15, isPlayingRef)
    playPauseBtn.setOnClickListener({ v ->
        val cur = boundRef[0]
        if (cur == null) return@setOnClickListener
        MediaWatchService.mediaPlayPause(c, cur)
        val nextPlaying = !isPlayingRef[0]
        isPlayingRef[0] = nextPlaying
        val colFg = if (playPauseBtn.hasFocus()) -0xeeece8 else Color.WHITE
        playPauseBtn.setImageBitmap(
            Glyphs.get(if (nextPlaying) "media_pause" else "media_play", dp(unit, 15f), colFg)
        )
    })

    val nextBtn = makeMediaRoundButton(c, unit, 30, 0x22FFFFFF, "media_next", 13, null)
    nextBtn.setOnClickListener({ v -> MediaWatchService.mediaNext(c, boundRef[0]) })

    val btnSizes = intArrayOf(30, 34, 30)
    val mediaBtns = arrayOf<ImageView?>(prevBtn, playPauseBtn, nextBtn)
    for (i in mediaBtns.indices) {
        val sz = dp(unit, btnSizes[i].toFloat())
        val blp = LinearLayout.LayoutParams(sz, sz)
        blp.leftMargin = dp(unit, 4f)
        bar.addView(mediaBtns[i], blp)
    }

    val barLp = FrameLayout.LayoutParams(w, h)
    barLp.leftMargin = x
    barLp.topMargin = y
    panel!!.addView(bar, barLp)

    val focusables = ArrayList<View?>()
    focusables.add(infoBtn)
    focusables.add(prevBtn)
    focusables.add(playPauseBtn)
    focusables.add(nextBtn)
    val ppRef = java.lang.ref.WeakReference<View?>(playPauseBtn)
    for (fv in focusables) {
        MEDIA_PLAY_PAUSE_MAP.put(fv, ppRef)
    }
    bar.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            public override fun onViewAttachedToWindow(v: View) {
                for (fv in focusables) {
                    MEDIA_PLAY_PAUSE_MAP.put(fv, ppRef)
                }
            }

            public override fun onViewDetachedFromWindow(v: View) {
                for (fv in focusables) {
                    MEDIA_PLAY_PAUSE_MAP.remove(fv)
                }
            }
        }
    )

    return MediaControlsHolder(
        bar,
        focusables,
        coverIv,
        titleTv,
        subTv,
        playPauseBtn,
        isPlayingRef,
        boundRef,
        c,
        unit,
    )
}

internal fun ControlPanelOverlay.makeMediaRoundButton(
    c: Context?,
    unit: Float,
    sizeDp: Int,
    idleColor: Int,
    fixedGlyph: String?,
    glyphDp: Int,
    isPlayingRef: BooleanArray?,
): ImageView {
    val btn = ImageView(c)
    btn.setScaleType(ImageView.ScaleType.CENTER)
    btn.setFocusable(true)
    btn.setClickable(true)
    val idleBg = GradientDrawable()
    idleBg.setShape(GradientDrawable.OVAL)
    idleBg.setColor(idleColor)
    val focusBg = GradientDrawable()
    focusBg.setShape(GradientDrawable.OVAL)
    focusBg.setColor(-0x8000001)
    btn.setBackground(idleBg)
    btn.setImageBitmap(Glyphs.get(fixedGlyph, dp(unit, glyphDp.toFloat()), Color.WHITE))
    btn.setOnFocusChangeListener({ v, has ->
        btn.setBackground(if (has) focusBg else idleBg)
        val g =
            if (isPlayingRef != null) (if (isPlayingRef[0]) "media_pause" else "media_play")
            else fixedGlyph
        btn.setImageBitmap(
            Glyphs.get(g, dp(unit, glyphDp.toFloat()), if (has) -0xeeece8 else Color.WHITE)
        )
        v!!
            .animate()!!
            .scaleX(if (has) 1.12f else 1f)
            .scaleY(if (has) 1.12f else 1f)
            .setDuration(150)
            .setInterpolator(MainActivity.EASE)
            .start()
    })
    return btn
}

internal fun ControlPanelOverlay.redirectMediaEntry(from: View?, target: View?): View? {
    if (target == null) return null
    val targetRef = MEDIA_PLAY_PAUSE_MAP.get(target)
    val playPause = if (targetRef != null) targetRef.get() else null
    if (playPause == null) return target
    val fromRef = if (from != null) MEDIA_PLAY_PAUSE_MAP.get(from) else null
    if (fromRef != null && fromRef.get() === playPause) return target
    if (playPause.isAttachedToWindow() && playPause.isShown()) return playPause
    return target
}
