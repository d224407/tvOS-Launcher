package com.techgenius.tvoslauncher.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.appLabel
import com.techgenius.tvoslauncher.home.invalidateGlass
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.media.WatchCloud.Profile
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.WatchTile
import com.techgenius.tvoslauncher.scene.clearTransientMemory
import com.techgenius.tvoslauncher.scene.cwAnimSuppressed
import com.techgenius.tvoslauncher.scene.ghostWatchCard
import com.techgenius.tvoslauncher.scene.isOtherPopupShowing
import com.techgenius.tvoslauncher.scene.release
import com.techgenius.tvoslauncher.scene.updateShelfDim
import com.techgenius.tvoslauncher.scene.watchCard
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import io.nayuki.qrcodegen.QrCode
import java.util.ArrayList
import java.util.HashMap

/**
 * Continue-watching popup for a streaming app's dock tile (Nuvio, Stremio; see WatchCloud), drawn
 * in the same style and spot as the Keep Watching shelf. One popup per app.
 * - Launcher opened/resumed: if signed in to the app's account, continue-watching data refreshes in
 *   the background. If not signed in, nothing happens (no network, no prompt).
 * - Focus on the app's tile: shows the cached continue-watching row instantly. When not signed in,
 *   it shows a one-time QR login instead; once approved on the phone, the row loads right away.
 * - DPAD Up from the tile moves into the row; OK opens the title in the app; Down returns to the
 *   dock.
 * - While the popup is open, the Keep Watching shelf behind it fades out.
 * - Accounts with several profiles (Nuvio) get profile buttons next to the header (Up from a card
 *   reaches them). Moving onto a profile shows its row as soon as the highlight lands there.
 */
class WatchPopup(private val home: SceneHome?, private val cloud: WatchCloud?) {
    private val host: MainActivity?
    private val overlay: FrameLayout?
    /**
     * Own thread: QR polling must never queue behind the launcher's wallpaper/blur work on host.io.
     */
    private val exec = Ui.newIdlePool(1, 20L, "watch-popup")
    /** contentId -> 16:9 thumbnail. */
    private val thumbs = LruCache<String?, Bitmap?>(16)

    private val panel: LinearLayout?
    private val cards = ArrayList<View?>()
    private val thumbViews = HashMap<String?, WatchTile?>()
    /** Glass box for the sign-in / status message, when shown instead of cards. */
    private var statusBox: View? = null
    /** Placeholder cards shown while a row loads. */
    private val ghosts = ArrayList<View?>()
    /** How far the cards sit inside the popup's left edge (room for the focus lift). */
    private var rowInset: Int = 0
    /** Height of the plain header text; the shelf's "Keep watching" header is the same size. */
    private var headerTextH: Int = 0
    /** "Scroll for more" at the header's right end, while a card is cut off on the right. */
    private var moreHint: TextView? = null
    private var moreHintShown: Boolean = false
    /** The card row's scroller, and the hint's numbers in its content coordinates. */
    private var moreScroll: HorizontalScrollView? = null
    private var lastCardRight: Int = 0
    private var visibleRowW: Int = 0

    /** Profiles of the signed-in account; buttons show when there are 2 or more. */
    private var profiles: List<WatchCloud.Profile?>? = null
    private val profileButtons = ArrayList<View?>()
    private var profileBar: View? = null
    private var slider: Slider? = null
    /** Profiles the current bar was built for; a different list builds a new bar. */
    private var profileBarSig: String? = null
    /**
     * Bumped by every load; a result from an older load (e.g. before a profile switch) is dropped.
     */
    private var loadGen: Int = 0

    private var anchor: View? = null
    private var anchorPkg: String? = null
    /** Whether the popup is on screen (the Keep Watching shelf hides while any popup is). */
    var isShowing: Boolean = false
        private set

    private var items: List<WatchCloud.Item?>? = null // null = never loaded
    private var loading: Boolean = false
    private var loadFailed: Boolean = false
    private var lastLoad: Long = 0
    /**
     * When the last load started (elapsedRealtime), successful or not; throttles focus refreshes.
     */
    private var lastLoadStartedAt: Long = 0

    private var qr: WatchCloud.QrLogin? = null
    private var qrBitmap: Bitmap? = null
    private var startingQr: Boolean = false
    private var qrFailed: Boolean = false
    private var pollGeneration: Int = 0

    private val followUpLoad = Runnable({ this.followUpLoad() })

    private val applyFocusedProfile = Runnable({ this.applyFocusedProfile() })

    init {
        this.host = home!!.host
        this.overlay = home.overlay
        val signedIn = cloud!!.isSignedIn()
        this.items = if (signedIn) cloud.loadCache(cloud.profile()) else null
        this.profiles = if (signedIn) cloud.loadProfilesCache() else ArrayList<Profile?>()

        // No panel background: like the shelf, the header floats over the wallpaper and the
        // cards themselves are liquid glass.
        panel =
            object : LinearLayout(host) {
                public override fun hasOverlappingRendering(): Boolean {
                    return false
                }
            }
        panel.setOrientation(LinearLayout.VERTICAL)
        panel.setClipChildren(false)
        panel.setClipToPadding(false)
        panel.setVisibility(View.GONE)
        overlay!!.addView(
            panel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ),
        )
    }

    /** Whether this popup belongs to the dock tile of that package. */
    fun owns(pkg: String?): Boolean {
        return cloud!!.ownsPackage(pkg)
    }

    // ------------------------------------------------------------------ lifecycle hooks

    /**
     * Launcher opened or came back to the front. Signed out: do nothing at all.
     *
     * @param returnedFromApp the user just left this popup's app (Nuvio / Stremio): reload now,
     *   skipping the usual refresh throttle, so the row shows what was just watched.
     */
    fun onLauncherResume(returnedFromApp: Boolean) {
        if (!cloud!!.isSignedIn() && (items != null || !profiles!!.isEmpty())) {
            // Signed out in Settings while away: forget the old account's row and profiles,
            // and drop the result of any load still on its way.
            loadGen++
            loading = false
            loadFailed = false
            items = null
            profiles = ArrayList<Profile?>()
            lastLoad = 0
        }
        if (isShowing) {
            if (!cloud.popupEnabled()) {
                hideImmediate()
            } else {
                if (!cloud.isSignedIn()) ensureQrLogin() // polling was stopped on pause
                render()
            }
        }
        if (!cloud.popupEnabled() || !cloud.isSignedIn()) return
        if (returnedFromApp) {
            load()
            // The app may still be uploading its last position when we come back; check once more.
            host!!.handler.removeCallbacks(followUpLoad)
            host.handler.postDelayed(followUpLoad, FOLLOW_UP_LOAD_MS)
        } else if (!loading && System.currentTimeMillis() - lastLoad > REFRESH_AFTER_MS) {
            load()
        }
    }

    private fun followUpLoad() {
        if (cloud!!.popupEnabled() && cloud.isSignedIn()) load()
    }

    fun onLauncherPause() {
        host!!.handler.removeCallbacks(applyFocusedProfile)
        host.handler.removeCallbacks(followUpLoad)
        stopPolling()
        // Stay on screen (no hide/show cycle on Home); just settle any running animation.
        panel!!.animate()!!.cancel()
        if (isShowing) {
            panel.setAlpha(1f)
            panel.setTranslationY(0f)
        } else {
            panel.setVisibility(View.GONE)
        }
    }

    fun clearTransientMemory() {
        thumbs.evictAll()
        if (!isShowing) {
            qrBitmap = null
        }
    }

    fun release() {
        host!!.handler.removeCallbacks(applyFocusedProfile)
        host.handler.removeCallbacks(followUpLoad)
        stopPolling()
        thumbs.evictAll()
        qrBitmap = null
        exec.shutdownNow()
    }

    /** Called from the focus listener of this app's dock tile. */
    fun onTileFocus(tile: View?, pkg: String?, has: Boolean) {
        if (has) {
            show(tile, pkg)
        } else {
            overlay!!.post(Runnable({ this.hideIfFocusLeft() }))
        }
    }

    /**
     * DPAD Up on the app's tile. The dock handles its own keys (so nextFocusUpId is never used); it
     * calls this first. Returns false when there's no row to move into.
     */
    fun focusRow(tile: View?): Boolean {
        if (!isShowing || tile !== anchor) return false
        val target = if (!cards.isEmpty()) cards.get(0) else selectedProfileButton()
        if (target == null) return false
        target.requestFocus()
        return true
    }

    /** True when focus is at the topmost navigable row of this popup (so DPAD_UP exits upwards). */
    fun isTopRowFocus(f: View?): Boolean {
        if (!isShowing || f == null) return false
        if (profileButtons.contains(f)) return true
        return cards.contains(f) && profileButtons.isEmpty()
    }

    /** The wallpaper behind the glass changed. */
    fun invalidateGlass() {
        for (c in cards) c!!.invalidate()
        for (g in ghosts) g!!.invalidate()
        if (statusBox != null) statusBox!!.invalidate()
        if (profileBar != null) profileBar!!.invalidate()
    }

    // ------------------------------------------------------------------ show / hide

    private fun show(tile: View?, pkg: String?) {
        if (!cloud!!.popupEnabled()) {
            stopPolling()
            hide()
            return
        }
        anchor = tile
        anchorPkg = pkg
        if (tile!!.getId() == View.NO_ID) tile.setId(View.generateViewId())
        val wasVisible = isShowing
        isShowing = true

        if (!cloud.isSignedIn()) {
            ensureQrLogin()
        } else if (items == null && !loading) {
            load() // signed in, but nothing loaded yet (e.g. resume refresh failed)
        } else if (
            !loading &&
                android.os.SystemClock.elapsedRealtime() - lastLoadStartedAt >= FOCUS_REFRESH_MS
        ) {
            // Tile focused again: refresh in the background, so something watched elsewhere
            // (another device, a phone) shows up without leaving the launcher. Moving back and
            // forth across the tile loads at most once per FOCUS_REFRESH_MS.
            load()
        }
        render()
        if (!wasVisible) {
            // Coming from another app that already shows a continue-watching row: swap instantly.
            val instant =
                home!!.isShelfShowing || home.isOtherPopupShowing(this) || home.cwAnimSuppressed()
            home.updateShelfDim()
            panel!!.animate()!!.cancel()
            if (instant) {
                panel.setAlpha(1f)
                panel.setTranslationY(0f)
                panel.setVisibility(View.VISIBLE)
            } else {
                if (panel.getVisibility() != View.VISIBLE) {
                    panel.setAlpha(0f)
                    panel.setTranslationY(dp(10f).toFloat())
                    panel.setVisibility(View.VISIBLE)
                }
                panel
                    .animate()!!
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(180)
                    .setInterpolator(MainActivity.LIFT)
                    .withEndAction(null)
                    .start()
            }
        }
    }

    private fun hideIfFocusLeft() {
        val f = host!!.getCurrentFocus()
        if (
            f != null &&
                (f === anchor || f === panel || cards.contains(f) || profileButtons.contains(f))
        )
            return
        hide()
    }

    private fun hide() {
        if (!isShowing) return
        // Another continue-watching row already took over: disappear without a fade.
        if (home!!.isShelfShowing || home.isOtherPopupShowing(this) || home.cwAnimSuppressed()) {
            hideImmediate()
            return
        }
        isShowing = false
        home.updateShelfDim()
        if (anchor != null) anchor!!.setNextFocusUpId(View.NO_ID)
        panel!!.animate()!!.cancel()
        panel
            .animate()!!
            .alpha(0f)
            .translationY(dp(8f).toFloat())
            .setDuration(140)
            .withEndAction({
                if (!isShowing) {
                    panel.setVisibility(View.GONE)
                    panel.setTranslationY(0f)
                }
            })
            .start()
        // QR polling keeps running until the code is approved or expires, so you can
        // scan, look away from the tile, and still come back signed in.
    }

    private fun hideImmediate() {
        isShowing = false
        panel!!.animate()!!.cancel()
        panel.setAlpha(1f)
        panel.setTranslationY(0f)
        panel.setVisibility(View.GONE)
        home!!.updateShelfDim()
        if (anchor != null) anchor!!.setNextFocusUpId(View.NO_ID)
    }

    // ------------------------------------------------------------------ data

    private fun load() {
        val gen = ++loadGen
        val wanted = cloud!!.profile()
        loading = true
        lastLoadStartedAt = android.os.SystemClock.elapsedRealtime()
        if (isShowing) render()
        exec.execute({
            var ps: List<WatchCloud.Profile?>? = null
            var result: List<WatchCloud.Item?>? = null
            var signedOut = false
            var failed = false
            try {
                try {
                    ps = cloud.profiles()
                } catch (e: WatchCloud.NotSignedInException) {
                    throw e
                } catch (e: Exception) {
                    // Keep the cached profile list; continue watching can still load.
                    android.util.Log.w(
                        "WatchPopup",
                        "Couldn't load " + cloud.name() + " profiles",
                        e,
                    )
                }

                var profile = wanted
                if (ps != null && !ps.isEmpty() && find(ps, profile) == null) {
                    // The saved profile was deleted in the app: fall back to the first one.
                    profile = ps.get(0)!!.index
                    cloud.setProfile(profile)
                }
                result = cloud.continueWatching(profile, MAX_ITEMS)
            } catch (e: WatchCloud.NotSignedInException) {
                signedOut = true
            } catch (e: Exception) {
                failed = true
            }

            val p = ps
            val r = result
            val so = signedOut
            val fl = failed
            host!!
                .handler
                .post({
                    val oldProfiles = profilesSig(profiles)
                    if (p != null) profiles = p
                    if (gen != loadGen)
                        return@post // a newer load (another profile) is already on its way
                    loading = false
                    var redraw = true
                    if (so) {
                        items = null
                        if (isShowing) ensureQrLogin()
                    } else if (fl) {
                        redraw = !loadFailed
                        loadFailed = true // keep showing the cached row, if any
                    } else {
                        // Nothing new (the usual focus refresh): leave the row alone, so cards the
                        // user is moving through aren't rebuilt under them.
                        redraw =
                            loadFailed ||
                                !sameItems(items, r) ||
                                oldProfiles != profilesSig(profiles)
                        items = r
                        loadFailed = false
                        lastLoad = System.currentTimeMillis()
                    }
                    if (isShowing && redraw) render()
                })
        })
    }

    /**
     * Shows the focused profile's row once focus has stopped on it; passing over one does nothing.
     */
    private fun applyFocusedProfile() {
        val f = host!!.getCurrentFocus()
        if (isShowing && profileButtons.contains(f)) selectProfile((f!!.getTag() as Int?)!!)
    }

    /** Show that profile's row (cached instantly, then refreshed). */
    private fun selectProfile(index: Int) {
        if (index == cloud!!.profile()) return
        cloud.setProfile(index)
        items = cloud.loadCache(index)
        loadFailed = false
        load()
    }

    private fun showProfiles(): Boolean {
        return cloud!!.isSignedIn() && profiles != null && profiles!!.size > 1
    }

    private fun profileButton(index: Int): View? {
        for (b in profileButtons) if ((b!!.getTag() as Int?) == index) return b
        return null
    }

    private fun selectedProfileButton(): View? {
        val b = profileButton(cloud!!.profile())
        return if (b != null) b else (if (profileButtons.isEmpty()) null else profileButtons.get(0))
    }

    // ------------------------------------------------------------------ QR login

    private fun ensureQrLogin() {
        if (startingQr || (qr != null && !qr!!.expired())) return
        startingQr = true
        qrFailed = false
        exec.execute({
            var l: WatchCloud.QrLogin? = null
            try {
                l = cloud!!.startQrLogin("tvOS Launcher")
            } catch (ignored: Exception) {}

            val login = l
            val bmp = if (login != null) qrBitmap(login.qrUrl, dp(QR_DP)) else null
            host!!
                .handler
                .post({
                    startingQr = false
                    qr = login
                    qrBitmap = bmp
                    qrFailed = login == null
                    if (login != null) startPolling(login)
                    if (isShowing) render()
                })
        })
    }

    private fun startPolling(login: WatchCloud.QrLogin) {
        val gen = ++pollGeneration
        val tick = arrayOfNulls<Runnable?>(1)
        tick[0] = Runnable {
            if (gen != pollGeneration) return@Runnable
            exec.execute({
                var approved = false
                var expired = false
                try {
                    approved = cloud!!.pollQrLogin(login)
                } catch (e: WatchCloud.QrExpiredException) {
                    expired = true
                } catch (ignored: Exception) {
                    // Network blip: try again on the next tick.
                }

                val ok = approved
                val exp = expired
                host!!
                    .handler
                    .post({
                        if (gen != pollGeneration) return@post
                        if (ok) {
                            qr = null
                            qrBitmap = null
                            pollGeneration++
                            load() // load continue watching right now, while the popup is open
                        } else if (exp) {
                            qr = null
                            qrBitmap = null
                            pollGeneration++
                            if (isShowing)
                                ensureQrLogin() // fresh code while someone is looking at it
                        } else {
                            host.handler.postDelayed(tick[0]!!, login.intervalMs)
                        }
                        if (isShowing) render()
                    })
            })
        }
        host!!.handler.postDelayed(tick[0]!!, login.intervalMs)
    }

    private fun stopPolling() {
        pollGeneration++
        qr = null
        qrBitmap = null
    }

    // ------------------------------------------------------------------ rendering

    private fun render() {
        // If the user is inside the popup when it redraws, keep focus on the same card or profile.
        val f = host!!.getCurrentFocus()
        val focusedSlot = cards.indexOf(f)
        val focusedProfile = if (profileButtons.contains(f)) (f?.tag as? Int ?: -1) else -1
        val keepFocus = focusedSlot >= 0 || focusedProfile >= 0 || f === panel
        if (keepFocus && f !== panel) {
            // Park focus on the panel while its children are replaced; otherwise Android would
            // hand it to some other view (e.g. a dock tile) for a moment.
            panel!!.setFocusable(true)
            panel.requestFocus()
        }
        panel!!.removeAllViews()
        cards.clear()
        thumbViews.clear()
        // The profile bar is kept across redraws (see profileBarView) so its slide isn't cut short.
        statusBox = null
        ghosts.clear()
        rowInset = 0
        moreHint = null
        moreScroll = null

        val cw = I18n.resourceString(host, R.string.text_continue_watching_5df929)
        if (!cloud!!.isSignedIn()) {
            // Turkish: both "Nuvio" and "Stremio" end in a back vowel, so "'ya" fits each.
            addHeader(I18n.resourceString(host, R.string.message_cloud_sign_in, cloud.name()), 0)
            renderLogin()
        } else if (items != null && !items!!.isEmpty()) {
            renderItems(cw)
        } else if (items == null && !loadFailed) {
            renderGhosts(cw) // this profile's row hasn't loaded yet
        } else {
            addHeader(cw, 0)
            val msg =
                if (items == null)
                    I18n.resourceString(host, R.string.message_cloud_unreachable, cloud.name())
                else I18n.resourceString(host, R.string.text_nothing_to_continue_yet)
            val box = glassBox()
            box.addView(label(msg, 11.5f, -0x470b0b0a, "regular"))
            // As tall as a show card, so the header and profile buttons stay put when moving
            // between a profile with shows and one without.
            box.setGravity(Gravity.CENTER_VERTICAL)
            box.setMinimumHeight(dp(SceneHome.SHELF_CARD_H_DP))
            addStatusBox(box)
        }

        wireFocus()
        if (slider != null) tintProfileNames() // the selected profile's name may have changed
        if (keepFocus) {
            var target: View? = if (focusedProfile >= 0) profileButton(focusedProfile) else null
            if (target == null && !cards.isEmpty()) {
                target = cards.get(Math.min(Math.max(0, focusedSlot), cards.size - 1))
            }
            if (target == null) target = selectedProfileButton()
            if (target == null) target = anchor
            if (target != null) target.requestFocus()
            panel.setFocusable(false)
        }
        updateMoreHint(false)
        position()
    }

    /**
     * Shows "Scroll for more" while at least one card is cut off or hidden on the right, and fades
     * it out once the last card is fully on screen.
     */
    private fun updateMoreHint(animate: Boolean) {
        if (moreHint == null || moreScroll == null) return
        val show = lastCardRight > moreScroll!!.getScrollX() + visibleRowW + 1
        if (!animate) {
            moreHint!!.animate()!!.cancel()
            moreHint!!.setAlpha(if (show) 1f else 0f)
        } else if (show != moreHintShown) {
            moreHint!!.animate()!!.cancel()
            moreHint!!
                .animate()!!
                .alpha(if (show) 1f else 0f)
                .setDuration((if (show) 200 else 140).toLong())
                .start()
        }
        moreHintShown = show
    }

    /**
     * Remote navigation: Up from a card goes to the selected profile button, Down from a profile
     * button goes to the first card (or the app's tile when the row is empty). Both rows stop at
     * their ends instead of jumping out to the dock.
     */
    private fun wireFocus() {
        val selected = selectedProfileButton()
        val belowProfiles =
            if (!cards.isEmpty()) cards.get(0)!!.getId()
            else if (anchor != null) anchor!!.getId() else View.NO_ID
        for (i in cards.indices) {
            val c = cards.get(i)
            if (i == 0) c!!.setNextFocusLeftId(c.getId())
            if (i == cards.size - 1) c!!.setNextFocusRightId(c.getId())
            if (anchor != null) c!!.setNextFocusDownId(anchor!!.getId())
            c!!.setNextFocusUpId(if (selected != null) selected.getId() else c.getId())
        }
        for (i in profileButtons.indices) {
            val b = profileButtons.get(i)
            if (i == 0) b!!.setNextFocusLeftId(b.getId())
            if (i == profileButtons.size - 1) b!!.setNextFocusRightId(b.getId())
            b!!.setNextFocusUpId(b.getId())
            b.setNextFocusDownId(belowProfiles)
        }
        if (anchor != null) {
            val up = if (!cards.isEmpty()) cards.get(0) else selected
            anchor!!.setNextFocusUpId(if (up != null) up.getId() else View.NO_ID)
        }
    }

    private fun renderLogin() {
        val box = glassBox()
        if (qr == null || qrBitmap == null) {
            box.addView(
                label(
                    if (qrFailed)
                        I18n.resourceString(
                            host,
                            R.string.message_cloud_unreachable_retry,
                            cloud!!.name(),
                        )
                    else I18n.resourceString(host, R.string.text_preparing_qr_code),
                    11.5f,
                    -0x470b0b0a,
                    "regular",
                )
            )
            addStatusBox(box)
            return
        }
        box.setOrientation(LinearLayout.HORIZONTAL)
        box.setGravity(Gravity.CENTER_VERTICAL)

        val qrSize = dp(QR_DP)
        val code = ImageView(host)
        code.setImageBitmap(qrBitmap)
        val white = GradientDrawable()
        white.setCornerRadius(dp(8.5f).toFloat())
        white.setColor(Color.WHITE)
        code.setBackground(white)
        code.setPadding(dp(5f), dp(5f), dp(5f), dp(5f))
        box.addView(code, LinearLayout.LayoutParams(qrSize + dp(10f), qrSize + dp(10f)))

        val text = LinearLayout(host)
        text.setOrientation(LinearLayout.VERTICAL)
        text.addView(
            label(
                I18n.resourceString(host, R.string.text_scan_with_your_phone_and_approve),
                11.5f,
                -0xb0b0a,
                "semibold",
            )
        )
        val how =
            label(
                (I18n.resourceString(host, R.string.text_or_open) +
                    qr!!.verificationUrl!!.replace("https://", "") +
                    I18n.resourceString(host, R.string.text_and_enter)),
                9.2f,
                -0x470b0b0a,
                "regular",
            )
        how.setPadding(0, dp(2f), 0, 0)
        text.addView(how)
        val userCode = label(qr!!.userCode, 18f, -0xb0b0a, "semibold")
        userCode.setLetterSpacing(0.15f)
        userCode.setPadding(0, dp(4f), 0, dp(4f))
        text.addView(userCode)
        text.addView(
            label(
                I18n.resourceString(host, R.string.text_waiting_for_approval),
                9.2f,
                -0x730b0b0a,
                "regular",
            )
        )
        val tlp = LinearLayout.LayoutParams(dp(200f), ViewGroup.LayoutParams.WRAP_CONTENT)
        tlp.leftMargin = dp(12f)
        box.addView(text, tlp)

        addStatusBox(box)
    }

    /** Placeholder cards in exactly the spot real cards will take, while the row loads. */
    private fun renderGhosts(header: String?) {
        val cardW = dp(SceneHome.SHELF_CARD_W_DP)
        val cardH = dp(SceneHome.SHELF_CARD_H_DP)
        val gap = dp(SceneHome.SHELF_CARD_GAP_DP)
        val pad = dp(SceneHome.SHELF_HEADER_GAP_DP) // same inset as the real card row
        rowInset = pad
        addHeader(header, pad)

        val row = LinearLayout(host)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setClipChildren(false)
        row.setClipToPadding(false)
        row.setPadding(pad, pad, pad, pad)
        for (i in 0 until GHOST_CARDS) {
            val lp = LinearLayout.LayoutParams(cardW, cardH)
            if (i > 0) lp.leftMargin = gap
            val ghost = home!!.ghostWatchCard(i)
            row.addView(ghost, lp)
            ghosts.add(ghost)
        }
        panel!!.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun renderItems(header: String?) {
        // Same card size and spacing as the Keep Watching shelf.
        val cardW = dp(SceneHome.SHELF_CARD_W_DP)
        val cardH = dp(SceneHome.SHELF_CARD_H_DP)
        val gap = dp(SceneHome.SHELF_CARD_GAP_DP)
        // Room around the cards so the focus lift/scale isn't clipped by the scroller. Equal to
        // the shelf's header-to-cards gap, so header and cards land exactly where the shelf's do.
        val pad = dp(SceneHome.SHELF_HEADER_GAP_DP)
        rowInset = pad

        val headerRow = addHeader(header, pad)

        val row = LinearLayout(host)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setClipChildren(false)
        row.setClipToPadding(false)
        // The scroller clips the row to the row's own bounds, so the room must be inside the row.
        row.setPadding(pad, pad, pad, pad)

        val pkg = if (anchorPkg != null) anchorPkg else cloud!!.defaultPackage()
        val appName = host!!.appLabel(pkg)
        for (i in items!!.indices) {
            val it = items!!.get(i)
            val card =
                home!!.watchCard(
                    cardData(it!!, pkg, appName),
                    cardW,
                    cardH,
                    { v, has -> if (!has) overlay!!.post(Runnable({ this.hideIfFocusLeft() })) },
                )
            card.setId(View.generateViewId())
            card.setOnClickListener({ v -> open(it) })
            val lp = LinearLayout.LayoutParams(cardW, cardH)
            if (i > 0) lp.leftMargin = gap
            row.addView(card, lp)
            cards.add(card)

            thumbViews.put(it.contentId, card)
            if (thumbs.get(it.contentId) == null) loadThumb(it)
        }
        // Three cards fit across the screen like the shelf; more scroll sideways as you move.
        val scroll = HorizontalScrollView(host)
        scroll.setHorizontalScrollBarEnabled(false)
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER)
        scroll.setFocusable(false)
        scroll.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val n = items!!.size
        val contentW = n * cardW + (n - 1) * gap + 2 * pad
        val maxW = host.screenW - 2 * dp(SceneHome.SHELF_LEFT_DP) + 2 * pad
        val scrollW = Math.min(contentW, maxW)
        panel!!.addView(
            scroll,
            LinearLayout.LayoutParams(scrollW, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        if (contentW > maxW) {
            addMoreHint(headerRow, scrollW - pad)
            moreScroll = scroll
            lastCardRight = contentW - pad // the row has `pad` of room after its last card
            // The part of the scroller that is on screen (it may run past the screen's right edge).
            val scrollLeftOnScreen = dp(SceneHome.SHELF_LEFT_DP) - pad
            visibleRowW = Math.min(scrollW, host.screenW - scrollLeftOnScreen)
            scroll.setOnScrollChangeListener({ v, x, y, ox, oy -> updateMoreHint(true) })
        }
    }

    /**
     * Stretches the header row to the right edge of the visible cards and puts "Scroll for more" at
     * its end, on the same line as the header.
     *
     * @param cardsRight x of the last visible card's right edge, in panel coordinates
     */
    private fun addMoreHint(headerRow: LinearLayout, cardsRight: Int) {
        val hlp = headerRow.getLayoutParams() as LinearLayout.LayoutParams?
        // Inset from the cards' right edge by as much as the header text is from their left edge.
        hlp!!.width = cardsRight - hlp.leftMargin - dp(2f)
        headerRow.setLayoutParams(hlp)

        headerRow.addView(View(host), LinearLayout.LayoutParams(0, 0, 1f))
        val hint =
            label(
                I18n.resourceString(host, R.string.text_scroll_for_more),
                10f,
                -0x660b0b0a,
                "regular",
            )
        hint.setSingleLine(true)
        hint.setShadowLayer(dp(6f).toFloat(), 0f, dp(1f).toFloat(), -0x80000000)
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.leftMargin = dp(12f)
        headerRow.addView(hint, lp)
        moreHint = hint
    }

    private fun cardData(
        it: WatchCloud.Item,
        pkg: String?,
        appName: String?,
    ): SceneHome.WatchCardData {
        val d = SceneHome.WatchCardData()
        d.key = cloud!!.name()!!.lowercase(java.util.Locale.ROOT) + ":" + it.contentId
        d.pkg = pkg
        d.appName = appName
        d.title =
            if (it.title == null || it.title!!.isEmpty())
                (if (it.isSeries) I18n.resourceString(host, R.string.text_series)
                else I18n.resourceString(host, R.string.text_movie))
            else it.title
        d.subtitle = subtitle(it)
        d.progress = Math.max(0.0, Math.min(1.0, it.fraction())).toFloat()
        d.thumb = thumbs.get(it.contentId)
        return d
    }

    /** "S2 · E4 · 23 min left" for shows, "23 min left" for movies, "S2 · E5 · Up next". */
    private fun subtitle(it: WatchCloud.Item): String {
        val sb = StringBuilder()
        if (it.season >= 0 && it.episode >= 0) {
            sb.append('S').append(it.season).append(" · E").append(it.episode)
        } else if (it.episode >= 0) {
            sb.append('E').append(it.episode)
        }
        val leftMin = Math.max(0, it.duration - it.position) / 60_000L
        if (it.upNext) {
            if (sb.length > 0) sb.append(" · ")
            sb.append(I18n.resourceString(host, R.string.text_up_next))
        } else if (leftMin > 0) {
            if (sb.length > 0) sb.append(" · ")
            sb.append(leftMin).append(I18n.resourceString(host, R.string.text_min_left))
        }
        if (sb.length == 0) sb.append(I18n.resourceString(host, R.string.text_resume_playback))
        return sb.toString()
    }

    /** 16:9 art like the shelf: the title's backdrop when it has an IMDb id, else its poster. */
    private fun loadThumb(it: WatchCloud.Item) {
        val base = it.baseId()
        val backdrop =
            if (base!!.startsWith("tt"))
                "https://images.metahub.space/background/medium/" + base + "/img"
            else null
        val poster = it.poster
        val id = it.contentId
        exec.execute({
            var b: Bitmap? =
                if (backdrop != null) Suggestions.image(host, backdrop, "w300", 240) else null
            if (b == null && poster != null && !poster.isEmpty())
                b = Suggestions.image(host, poster, "w300", 240)
            if (b == null) return@execute
            val bmp = b
            host!!
                .handler
                .post({
                    thumbs.put(id, bmp)
                    val v = thumbViews.get(id)
                    if (v != null) v.artwork = bmp
                })
        })
    }

    private fun open(it: WatchCloud.Item?) {
        val pkg = if (anchorPkg != null) anchorPkg else cloud!!.defaultPackage()
        val started = Suggestions.openLinks(host!!, pkg, cloud!!.deepLinks(it!!)!!)
        if (started) host.lastLaunchedPkg = pkg // reload the row when the user comes back
    }

    /**
     * Puts the popup where the Keep Watching shelf sits, so it reads as the shelf switching to the
     * app while its tile is focused. The popup's bottom lines up with the bottom of the shelf's
     * cards: cards land exactly on the shelf's row, and anything taller (the sign-in QR, profile
     * buttons) grows upward instead of covering the dock.
     */
    private fun position() {
        val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        panel!!.measure(any, any)
        val shelfCardsBottom =
            (home!!.shelfTopPx +
                headerTextH +
                dp(SceneHome.SHELF_HEADER_GAP_DP) +
                dp(SceneHome.SHELF_CARD_H_DP))
        val contentBottom =
            panel.getMeasuredHeight() - rowInset // the card row has rowInset below it
        // Placed with layout margins (not translation) so translationY stays free for the
        // show/hide slide animation and can never push the popup to the top of the screen.
        val left = dp(SceneHome.SHELF_LEFT_DP) - rowInset
        val top = shelfCardsBottom - contentBottom
        val raw = panel.getLayoutParams()
        if (raw is FrameLayout.LayoutParams) {
            val lp = raw as FrameLayout.LayoutParams?
            if (lp!!.leftMargin != left || lp.topMargin != top) {
                lp.leftMargin = left
                lp.topMargin = top
                panel.setLayoutParams(lp)
            }
        }
        panel.setTranslationX(0f)
        // Liquid glass samples the wallpaper at its on-screen spot, which may have moved.
        panel.post(Runnable({ this.invalidateGlass() }))
    }

    // ------------------------------------------------------------------ small helpers

    /**
     * Header in the same look as the shelf's "Keep watching" header, followed by the account's
     * profile buttons when the account has more than one profile.
     */
    private fun addHeader(s: String?, indent: Int): LinearLayout {
        val row = LinearLayout(host)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setClipChildren(false)
        row.setClipToPadding(false)

        val h = label(s, 11.5f, -0x380b0b0a, "semibold")
        h.setShadowLayer(dp(6f).toFloat(), 0f, dp(1f).toFloat(), -0x80000000)
        row.addView(h)
        if (showProfiles()) {
            val blp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            blp.leftMargin = dp(12f)
            row.addView(profileBarView(), blp)
        } else {
            profileButtons.clear()
            profileBar = null
            slider = null
            profileBarSig = null
        }

        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.leftMargin = indent + dp(2f)
        lp.bottomMargin = if (indent > 0) 0 else dp(SceneHome.SHELF_HEADER_GAP_DP)
        panel!!.addView(row, lp)

        val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        row.measure(any, any)
        headerTextH = h.getMeasuredHeight() // same text style as the shelf's header
        return row
    }

    /**
     * The profile bar for the current header. Reuses the existing bar when the profiles haven't
     * changed, so new data arriving mid-slide doesn't restart or snap the highlight.
     */
    private fun profileBarView(): View? {
        val sig = StringBuilder()
        for (p in profiles!!) sig.append(p!!.index).append(':').append(p.name).append(';')
        if (profileBar != null && sig.toString() == profileBarSig) {
            val old = profileBar!!.getParent() as ViewGroup?
            if (old != null) old.removeView(profileBar)
            return profileBar
        }
        profileButtons.clear()
        profileBarSig = sig.toString()
        return buildProfileBar()
    }

    /**
     * Segmented glass pill like the launcher's own profile switcher. One highlight slides behind
     * the names: solid white under the focused name, a soft highlight under the selected profile
     * when focus is elsewhere.
     */
    private fun buildProfileBar(): View {
        val bar = FrameLayout(host!!)
        bar.setClipChildren(false)
        bar.setClipToPadding(false)
        val pad = dp(3f)
        bar.setPadding(pad, pad, pad, pad)
        val glass =
            LiquidGlass(
                dp(16f).toFloat(),
                0x6614161C,
                host.glassSource,
                host.screenW,
                host.screenH,
                host.unit,
            )
        glass.lens = dp(5f).toFloat()
        glass.rimStrength = 0.45f
        bar.setBackground(glass)

        // Slider and name row share the bar's padding box, so button bounds are slider coordinates.
        slider = Slider(host, dp(14f).toFloat(), Runnable({ this.tintProfileNames() }))
        bar.addView(
            slider,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        val row = LinearLayout(host)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER_VERTICAL)
        bar.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        // First layout (and any re-layout): place the highlight without animating.
        row.addOnLayoutChangeListener({ v, l, t, r, b, ol, ot, or, ob -> moveHighlight(false) })

        for (i in profiles!!.indices) {
            val p = profiles!!.get(i)
            val b = TextView(host)
            Ui.textSize(b, 10.5f)
            b.setTypeface(Ui.font(host, "semibold"))
            b.setText(
                if (p!!.name == null || p.name!!.isEmpty())
                    I18n.resourceString(host, R.string.text_profile) + p.index
                else p.name
            )
            b.setSingleLine(true)
            b.setEllipsize(android.text.TextUtils.TruncateAt.END)
            b.setMaxWidth(dp(130f))
            b.setPadding(dp(11f), dp(4f), dp(11f), dp(4f))
            b.setTextColor(NAME_DIM)

            b.setId(View.generateViewId())
            b.setTag(p.index)
            b.setFocusable(true)
            b.setClickable(true)
            b.setOnFocusChangeListener({ v, has ->
                // Wait until focus has settled on its new view, then slide there.
                v!!.post({ moveHighlight(true) })
                if (has) {
                    // Switch to this profile once the highlight has landed (not while passing by).
                    host.handler.removeCallbacks(applyFocusedProfile)
                    host.handler.postDelayed(applyFocusedProfile, PROFILE_APPLY_DELAY_MS)
                } else {
                    overlay!!.post(Runnable({ this.hideIfFocusLeft() }))
                }
            })
            val index = p.index
            b.setOnClickListener({ v -> selectProfile(index) })

            val lp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            if (i > 0) lp.leftMargin = dp(2f)
            row.addView(b, lp)
            profileButtons.add(b)
        }
        profileBar = bar
        return bar
    }

    /**
     * Slides the highlight to the focused name, or back to the selected profile when focus left.
     */
    private fun moveHighlight(animate: Boolean) {
        if (slider == null || profileButtons.isEmpty()) return
        val f = host!!.getCurrentFocus()
        val focused = profileButtons.contains(f)
        val target = if (focused) f else selectedProfileButton()
        if (target == null || target.getWidth() == 0) return // not laid out yet; layout calls back
        slider!!.moveTo(
            target.getLeft().toFloat(),
            target.getTop().toFloat(),
            target.getRight().toFloat(),
            target.getBottom().toFloat(),
            if (focused) 1f else 0f,
            animate,
        )
    }

    /**
     * Name colours follow the highlight as it moves: a name turns dark exactly as much as the white
     * highlight covers it, so text never flips colour before the slider arrives.
     */
    private fun tintProfileNames() {
        val selected = cloud!!.profile()
        for (v in profileButtons) {
            val base = if ((v!!.getTag() as Int?) == selected) NAME_SELECTED else NAME_DIM
            val overlap =
                Math.max(
                    0f,
                    Math.min(slider!!.right, v.getRight().toFloat()) -
                        Math.max(slider!!.left, v.getLeft().toFloat()),
                )
            val cover = if (v.getWidth() > 0) Math.min(1f, overlap / v.getWidth()) else 0f
            (v as TextView).setTextColor(
                ARGB.evaluate(cover * slider!!.white, base, NAME_ON_WHITE) as Int
            )
        }
    }

    /**
     * The highlight pill behind the profile names; position, size and whiteness animate together.
     */
    private class Slider(
        c: android.content.Context?,
        private val radius: Float,
        private val onFrame: Runnable?,
    ) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = android.graphics.RectF()
        private var anim: android.animation.ValueAnimator? = null
        var left = -1f
        var top: Float = 0.toFloat()
        var right: Float = 0.toFloat()
        var bottom: Float = 0.toFloat()
        var white: Float = 0.toFloat()
        private var toL: Float = 0.toFloat()
        private var toT: Float = 0.toFloat()
        private var toR: Float = 0.toFloat()
        private var toB: Float = 0.toFloat()
        private var toWhite: Float = 0.toFloat()

        fun moveTo(l: Float, t: Float, r: Float, b: Float, w: Float, animate: Boolean) {
            if (left >= 0 && l == toL && t == toT && r == toR && b == toB && w == toWhite) {
                return // already there or on the way
            }
            toL = l
            toT = t
            toR = r
            toB = b
            toWhite = w
            if (anim != null) anim!!.cancel()
            if (!animate || left < 0) {
                set(l, t, r, b, w)
                return
            }
            val l0 = left
            val t0 = top
            val r0 = right
            val b0 = bottom
            val w0 = white
            // The leading edge runs ahead and the trailing edge catches up, so the pill
            // stretches toward the new name and settles there instead of jumping.
            val toRight = l > l0
            anim = android.animation.ValueAnimator.ofFloat(0f, 1f)
            anim!!.setDuration(320)
            anim!!.setInterpolator(android.view.animation.LinearInterpolator())
            anim!!.addUpdateListener({ a ->
                val p = a.getAnimatedValue() as Float
                val lead = ease(Math.min(1f, p / 0.75f))
                val trail = ease(Math.max(0f, (p - 0.2f) / 0.8f))
                val pl = if (toRight) trail else lead
                val pr = if (toRight) lead else trail
                set(
                    l0 + (l - l0) * pl,
                    t0 + (t - t0) * p,
                    r0 + (r - r0) * pr,
                    b0 + (b - b0) * p,
                    w0 + (w - w0) * ease(p),
                )
            })
            anim!!.start()
        }

        /**
         * Takes no space of its own: the bar sizes itself to the names, then stretches this view
         * over the same box. (A plain View would grab all the width it is offered.)
         */
        protected override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            setMeasuredDimension(
                if (View.MeasureSpec.getMode(widthSpec) == View.MeasureSpec.EXACTLY)
                    View.MeasureSpec.getSize(widthSpec)
                else 0,
                if (View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.EXACTLY)
                    View.MeasureSpec.getSize(heightSpec)
                else 0,
            )
        }

        private fun set(l: Float, t: Float, r: Float, b: Float, w: Float) {
            left = l
            top = t
            right = r
            bottom = b
            white = w
            invalidate()
            onFrame!!.run()
        }

        protected override fun onDraw(c: Canvas) {
            if (left < 0) return
            paint.setColor(ARGB.evaluate(white, SOFT, WHITE) as Int)
            box.set(left, top, right, bottom)
            c.drawRoundRect(box, radius, radius, paint)
        }

        companion object {
            private val SOFT = 0x40FFFFFF
            private val WHITE = -0xd000001

            private fun ease(x: Float): Float { // cubic ease-out
                val i = 1f - x
                return 1f - i * i * i
            }
        }
    }

    /** A liquid-glass box matching the watch cards, for the sign-in and status messages. */
    private fun glassBox(): LinearLayout {
        val box = LinearLayout(host)
        box.setOrientation(LinearLayout.VERTICAL)
        box.setPadding(dp(12f), dp(10f), dp(14f), dp(10f))
        val r = dp(15f).toFloat()
        val glass =
            LiquidGlass(
                r,
                0x5C1E141C,
                host!!.glassSource,
                host.screenW,
                host.screenH,
                host.unit,
            )
        glass.lens = dp(6f).toFloat()
        glass.rimStrength = 0.42f
        box.setBackground(glass)
        box.setElevation(dp(5f).toFloat())
        return box
    }

    private fun addStatusBox(box: LinearLayout?) {
        statusBox = box
        panel!!.addView(
            box,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun label(s: String?, size: Float, color: Int, weight: String?): TextView {
        val t = TextView(host)
        t.setText(s)
        Ui.textSize(t, size)
        t.setTypeface(Ui.font(host, weight))
        t.setTextColor(color)
        t.setMaxWidth(dp(320f))
        return t
    }

    private fun dp(v: Float): Int {
        return host!!.dp(v)
    }

    companion object {

        private val MAX_ITEMS = 5
        private val REFRESH_AFTER_MS = 60_000L // don't re-pull on every quick resume
        /** QR size: small enough that the sign-in box stays between the clock and the dock. */
        private val QR_DP = 96f
        /** Placeholder cards while a row loads; three fill the row like the Keep Watching shelf. */
        private val GHOST_CARDS = 3
        /**
         * Focusing the tile again reloads the row at most this often (e.g. something watched on a
         * phone).
         */
        private val FOCUS_REFRESH_MS = 30_000L

        /** Second reload after returning from the app, for progress its cloud sync saved late. */
        private val FOLLOW_UP_LOAD_MS = 5_000L

        /**
         * How long focus must rest on a profile before its row loads (about the slide's length).
         */
        private val PROFILE_APPLY_DELAY_MS: Long = 350

        /** Whether two rows would draw the same cards. */
        private fun sameItems(a: List<WatchCloud.Item?>?, b: List<WatchCloud.Item?>?): Boolean {
            if (a == null || b == null || a.size != b.size) return a === b
            for (i in a.indices) {
                val x = a.get(i)
                val y = b.get(i)
                if (
                    (x!!.contentId != y!!.contentId ||
                        x.videoId != y.videoId ||
                        x.title != y.title ||
                        x.poster != y.poster ||
                        x.season != y.season ||
                        x.episode != y.episode ||
                        x.position != y.position ||
                        x.duration != y.duration ||
                        x.upNext != y.upNext)
                ) {
                    return false
                }
            }
            return true
        }

        private fun profilesSig(ps: List<WatchCloud.Profile?>?): String {
            if (ps == null) return ""
            val sb = StringBuilder()
            for (p in ps) sb.append(p!!.index).append(':').append(p.name).append(';')
            return sb.toString()
        }

        private fun find(ps: List<WatchCloud.Profile?>, index: Int): WatchCloud.Profile? {
            for (p in ps) if (p!!.index == index) return p
            return null
        }

        private val NAME_DIM = -0x470b0b0a
        private val NAME_SELECTED = -0xb0b0a
        private val NAME_ON_WHITE = -0xeeeeec
        private val ARGB = android.animation.ArgbEvaluator()

        private fun qrBitmap(text: String?, size: Int): Bitmap? {
            val code = QrCode.encodeText(text, QrCode.Ecc.MEDIUM)
            val n = code.size
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.drawColor(Color.WHITE)
            val p = Paint()
            p.setColor(Color.BLACK)
            val cell = size / n.toFloat()
            for (y in 0 until n) {
                for (x in 0 until n) {
                    if (code.getModule(x, y)) {
                        c.drawRect(
                            x * cell,
                            y * cell,
                            (x + 1) * cell + 0.5f,
                            (y + 1) * cell + 0.5f,
                            p,
                        )
                    }
                }
            }
            return b
        }
    }
}
