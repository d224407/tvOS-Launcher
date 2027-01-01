package com.techgenius.tvoslauncher.controlpanel

import android.animation.ObjectAnimator
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.home.closeProfilePicker
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.home.toast
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.getSquareAppIcon
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.HashMap

/**
 * Notifications column displayed on the left side of Home Screen Quick Settings
 * ([MainActivity.showControlCenter]).
 */
class NotificationsPanel(
    private val host: MainActivity?,
    private val panelWidth: Int,
    private val maxHeight: Int,
    private val blurryBg: Boolean,
    private val rightControlCells: List<View?>?,
    private val sharedPickerCells: MutableList<View?>?,
) {

    private val rootContainer: LinearLayout?
    private val countBadge: TextView?
    private val settingsBtn: FrameLayout?
    private val clearAllBtn: TextView?
    private val bodyHost: FrameLayout?

    private val notifCards = ArrayList<View?>()
    private val boundItems = ArrayList<MediaWatchService.NotifItem?>()
    private val iconCache = HashMap<String?, Bitmap?>()
    private var enableBtn: View? = null
    private var listScroll: ScrollView? = null
    private var detached: Boolean = false

    val rootView: View?
        get() {
            return rootContainer
        }

    init {

        this.rootContainer = LinearLayout(host)
        this.rootContainer.setOrientation(LinearLayout.VERTICAL)
        this.rootContainer.setClipChildren(false)
        this.rootContainer.setClipToPadding(false)
        I18n.keepLtr(host, this.rootContainer)

        // Header row
        val header = LinearLayout(host)
        header.setOrientation(LinearLayout.HORIZONTAL)
        header.setGravity(Gravity.CENTER_VERTICAL)
        header.setClipChildren(false)
        header.setClipToPadding(false)
        val hlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        hlp.bottomMargin = dp(12f)

        val bellIv = ImageView(host)
        bellIv.setImageBitmap(Glyphs.get("bell", dp(18f), -0xd000001))
        val blp = LinearLayout.LayoutParams(dp(18f), dp(18f))
        blp.rightMargin = dp(8f)
        header.addView(bellIv, blp)

        val title = TextView(host)
        title.setText(I18n.resourceString(host, R.string.notifications_title))
        title.setTextColor(-0xd000001)
        title.setTypeface(Ui.font(host, "semibold"))
        Ui.textSize(title, 16f)
        title.setShadowLayer(dp(8f).toFloat(), 0f, dp(2f).toFloat(), -0x67000000)
        header.addView(
            title,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        countBadge = TextView(host)
        countBadge.setTextColor(-0x19000001)
        countBadge.setTypeface(Ui.font(host, "semibold"))
        Ui.textSize(countBadge, 11f)
        countBadge.setGravity(Gravity.CENTER)
        countBadge.setPadding(dp(7f), dp(1f), dp(7f), dp(1f))
        val badgeBg = GradientDrawable()
        badgeBg.setCornerRadius(dp(10f).toFloat())
        badgeBg.setColor(0x28FFFFFF)
        countBadge.setBackground(badgeBg)
        val clp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        clp.leftMargin = dp(8f)
        header.addView(countBadge, clp)

        settingsBtn = FrameLayout(host!!)
        settingsBtn.setFocusable(true)
        settingsBtn.setFocusableInTouchMode(true)
        settingsBtn.setClickable(true)
        settingsBtn.setContentDescription(
            I18n.resourceString(host, R.string.settings_notif_hidden_apps)
        )
        val gearGlass =
            LiquidGlass(
                    dp(14f).toFloat(),
                    0x22FFFFFF,
                    if (blurryBg) host.glassSource
                    else {
                        null
                    },
                    host.screenW,
                    host.screenH,
                    host.unit,
                )
                .adaptive()
                .darker(if (blurryBg) 0x52 else 0x3E)
        gearGlass.lens = dp(5f).toFloat()
        val gearFocusBg = GradientDrawable()
        gearFocusBg.setShape(GradientDrawable.OVAL)
        gearFocusBg.setColor(-0x8000001)
        val gearIconNormal = Glyphs.get("gear", dp(19f), -0x19000001)
        val gearIconFocus = Glyphs.get("gear", dp(19f), -0xeeece8)
        val gearIv = ImageView(host)
        gearIv.setImageBitmap(gearIconNormal)
        settingsBtn.addView(gearIv, FrameLayout.LayoutParams(dp(19f), dp(19f), Gravity.CENTER))
        settingsBtn.setBackground(gearGlass)
        settingsBtn.setOnFocusChangeListener({ v, has ->
            settingsBtn.setBackground(if (has) gearFocusBg else gearGlass)
            gearIv.setImageBitmap(if (has) gearIconFocus else gearIconNormal)
            v!!
                .animate()!!
                .scaleX(if (has) 1.12f else 1f)
                .scaleY(if (has) 1.12f else 1f)
                .setDuration(150)
                .setInterpolator(MainActivity.EASE)
                .start()
        })
        settingsBtn.setOnClickListener({ v ->
            host.closeProfilePicker()
            host.returningFromSettings = true
            val intent =
                Intent(host, SettingsActivity::class.java)
                    .putExtra("page", "control_panel")
                    .putExtra("submenu", "cp_notif_hidden_apps")
            host.startActivity(intent)
        })
        val sblp = LinearLayout.LayoutParams(dp(28f), dp(28f))
        sblp.leftMargin = dp(8f)
        header.addView(settingsBtn, sblp)

        val spacer = View(host)
        header.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))

        clearAllBtn = TextView(host)
        clearAllBtn.setText(I18n.resourceString(host, R.string.notifications_clear_all))
        clearAllBtn.setTextColor(-0x19000001)
        clearAllBtn.setTypeface(Ui.font(host, "semibold"))
        Ui.textSize(clearAllBtn, 12f)
        clearAllBtn.setFocusable(true)
        clearAllBtn.setClickable(true)
        clearAllBtn.setPadding(dp(13f), dp(6f), dp(13f), dp(6f))
        val clearGlass =
            LiquidGlass(
                    dp(15f).toFloat(),
                    0x22FFFFFF,
                    if (blurryBg) host.glassSource
                    else {
                        null
                    },
                    host.screenW,
                    host.screenH,
                    host.unit,
                )
                .adaptive()
                .darker(if (blurryBg) 0x52 else 0x3E)
        clearGlass.lens = dp(5f).toFloat()
        val clearFocusBg = GradientDrawable()
        clearFocusBg.setCornerRadius(dp(15f).toFloat())
        clearFocusBg.setColor(-0x8000001)
        clearAllBtn.setBackground(clearGlass)
        clearAllBtn.setOnFocusChangeListener({ v, has ->
            clearAllBtn.setBackground(if (has) clearFocusBg else clearGlass)
            clearAllBtn.setTextColor(if (has) -0xeeece8 else -0x19000001)
            v!!
                .animate()!!
                .scaleX(if (has) 1.06f else 1f)
                .scaleY(if (has) 1.06f else 1f)
                .setDuration(150)
                .setInterpolator(MainActivity.EASE)
                .start()
        })
        clearAllBtn.setOnClickListener({ v ->
            MediaWatchService.clearAllNotifications()
            refresh(false)
            focusRightFallback()
        })
        header.addView(
            clearAllBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        rootContainer.addView(header, hlp)

        bodyHost = FrameLayout(host)
        bodyHost.setClipChildren(false)
        bodyHost.setClipToPadding(false)
        rootContainer.addView(
            bodyHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        refresh(false)
    }

    fun detach() {
        detached = true
        MediaWatchService.setNotificationsListener(null)
        notifCards.clear()
        boundItems.clear()
        iconCache.clear()
    }

    fun refresh(restoreFocusIfOwned: Boolean) {
        if (detached) return
        val currentFocus = host!!.getCurrentFocus()
        val focusWasOurs = isOwnedFocus(currentFocus)
        var focusedKey: String? = null
        val wasClearAll = (currentFocus === clearAllBtn)
        val wasSettingsBtn = (currentFocus === settingsBtn)
        val focusedIdx = notifCards.indexOf(currentFocus)
        if (focusedIdx >= 0 && focusedIdx < boundItems.size) {
            focusedKey = boundItems.get(focusedIdx)!!.key
        }

        bodyHost!!.removeAllViews()
        notifCards.clear()
        boundItems.clear()
        enableBtn = null
        listScroll = null

        val hasPerm = MediaWatchService.granted(host)
        if (!hasPerm) {
            countBadge!!.setVisibility(View.GONE)
            clearAllBtn!!.setVisibility(View.GONE)
            buildAccessNeededCard()
            syncPickerCells()
            if (restoreFocusIfOwned && focusWasOurs) {
                if (wasSettingsBtn) settingsBtn!!.requestFocus()
                else if (enableBtn != null) enableBtn!!.requestFocus()
            }
            return
        }

        val items = MediaWatchService.getActiveNotificationsList(host)
        if (items.isEmpty() && !MediaWatchService.isListenerConnected) {
            MediaWatchService.ensureSessionTracking(host)
        }

        if (items.isEmpty()) {
            countBadge!!.setVisibility(View.GONE)
            clearAllBtn!!.setVisibility(View.GONE)
            buildEmptyCard()
            syncPickerCells()
            if (restoreFocusIfOwned && focusWasOurs) {
                if (wasSettingsBtn) settingsBtn!!.requestFocus() else focusRightFallback()
            }
            return
        }

        countBadge!!.setVisibility(View.VISIBLE)
        countBadge.setText((items.size).toString())

        var anyClearable = false
        for (i in items.indices) {
            if (items.get(i)!!.clearable) {
                anyClearable = true
                break
            }
        }
        clearAllBtn!!.setVisibility(if (anyClearable) View.VISIBLE else View.GONE)

        val maxListH = Math.max(dp(180f), maxHeight - dp(46f))
        val sv =
            object : ScrollView(host) {
                protected override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val maxSpec =
                        View.MeasureSpec.makeMeasureSpec(maxListH, View.MeasureSpec.AT_MOST)
                    super.onMeasure(widthMeasureSpec, maxSpec)
                }
            }
        sv.setVerticalScrollBarEnabled(false)
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER)
        sv.setFocusable(false)
        listScroll = sv

        val listBox = LinearLayout(host)
        listBox.setOrientation(LinearLayout.VERTICAL)
        listBox.setClipChildren(false)
        listBox.setClipToPadding(false)
        listBox.setPadding(dp(8f), dp(6f), dp(8f), dp(12f))

        for (i in items.indices) {
            val item = items.get(i)
            val card = buildNotificationCard(item!!, sv)
            val lp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            if (i > 0) lp.topMargin = dp(10f)
            listBox.addView(card, lp)
            notifCards.add(card)
            boundItems.add(item)
        }

        sv.addView(
            listBox,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        bodyHost.addView(
            sv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        syncPickerCells()

        if (restoreFocusIfOwned && focusWasOurs) {
            if (wasSettingsBtn) {
                settingsBtn!!.requestFocus()
            } else if (wasClearAll && clearAllBtn.getVisibility() == View.VISIBLE) {
                clearAllBtn.requestFocus()
            } else if (focusedKey != null) {
                var matchIdx = -1
                for (i in boundItems.indices) {
                    if (focusedKey == boundItems.get(i)!!.key) {
                        matchIdx = i
                        break
                    }
                }
                if (matchIdx >= 0) {
                    notifCards.get(matchIdx)!!.requestFocus()
                } else if (!notifCards.isEmpty()) {
                    val clamped = Math.min(Math.max(0, focusedIdx), notifCards.size - 1)
                    notifCards.get(clamped)!!.requestFocus()
                } else {
                    focusRightFallback()
                }
            } else if (!notifCards.isEmpty()) {
                notifCards.get(0)!!.requestFocus()
            } else {
                focusRightFallback()
            }
        }
    }

    private fun buildAccessNeededCard() {
        val card = LinearLayout(host)
        card.setOrientation(LinearLayout.VERTICAL)
        card.setClipChildren(false)
        card.setClipToPadding(false)
        card.setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
        val glass =
            LiquidGlass(
                    dp(22f).toFloat(),
                    0x24FFFFFF,
                    if (blurryBg) host!!.glassSource
                    else {
                        null
                    },
                    host!!.screenW,
                    host.screenH,
                    host.unit,
                )
                .adaptive()
                .darker(if (blurryBg) 0x59 else 0x45)
        glass.lens = dp(7f).toFloat()
        card.setBackground(glass)

        val badge = FrameLayout(host)
        val badgeBg = GradientDrawable()
        badgeBg.setShape(GradientDrawable.OVAL)
        badgeBg.setColor(0x28FFFFFF)
        badge.setBackground(badgeBg)
        val iv = ImageView(host)
        iv.setImageBitmap(Glyphs.get("bell", dp(20f), -0xf000001))
        badge.addView(iv, FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER))
        val blp = LinearLayout.LayoutParams(dp(40f), dp(40f))
        blp.bottomMargin = dp(12f)
        card.addView(badge, blp)

        val title = TextView(host)
        title.setText(I18n.resourceString(host, R.string.notifications_access_needed))
        title.setTextColor(-0xd000001)
        title.setTypeface(Ui.font(host, "semibold"))
        Ui.textSize(title, 14.5f)
        card.addView(
            title,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val desc = TextView(host)
        desc.setText(I18n.resourceString(host, R.string.notifications_access_desc))
        desc.setTextColor(-0x4f000001)
        desc.setTypeface(Ui.font(host, "regular"))
        Ui.textSize(desc, 12f)
        val dlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        dlp.topMargin = dp(5f)
        dlp.bottomMargin = dp(14f)
        card.addView(desc, dlp)

        val btn = TextView(host)
        btn.setText(I18n.resourceString(host, R.string.notifications_enable_btn))
        btn.setTextColor(-0x1)
        btn.setTypeface(Ui.font(host, "semibold"))
        Ui.textSize(btn, 12.5f)
        btn.setGravity(Gravity.CENTER)
        btn.setFocusable(true)
        btn.setClickable(true)
        btn.setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
        val btnGlass =
            LiquidGlass(
                    dp(18f).toFloat(),
                    0x2FFFFFFF,
                    if (blurryBg) host.glassSource
                    else {
                        null
                    },
                    host.screenW,
                    host.screenH,
                    host.unit,
                )
                .adaptive()
                .darker(if (blurryBg) 0x45 else 0x35)
        val btnFocusBg = GradientDrawable()
        btnFocusBg.setCornerRadius(dp(18f).toFloat())
        btnFocusBg.setColor(-0x8000001)
        btn.setBackground(btnGlass)
        btn.setOnFocusChangeListener({ v, has ->
            btn.setBackground(if (has) btnFocusBg else btnGlass)
            btn.setTextColor(if (has) -0xeeece8 else -0x1)
            v!!
                .animate()!!
                .scaleX(if (has) 1.04f else 1f)
                .scaleY(if (has) 1.04f else 1f)
                .setDuration(150)
                .setInterpolator(MainActivity.EASE)
                .start()
        })
        btn.setOnClickListener({ v ->
            host.closeProfilePicker()
            Perms.requestListener(host)
        })
        enableBtn = btn
        card.addView(
            btn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        bodyHost!!.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun buildEmptyCard() {
        val card = LinearLayout(host)
        card.setOrientation(LinearLayout.HORIZONTAL)
        card.setGravity(Gravity.CENTER_VERTICAL)
        card.setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
        val glass =
            LiquidGlass(
                    dp(22f).toFloat(),
                    0x1EFFFFFF,
                    if (blurryBg) host!!.glassSource
                    else {
                        null
                    },
                    host!!.screenW,
                    host.screenH,
                    host.unit,
                )
                .adaptive()
                .darker(if (blurryBg) 0x59 else 0x45)
        glass.lens = dp(7f).toFloat()
        card.setBackground(glass)

        val badge = FrameLayout(host)
        val badgeBg = GradientDrawable()
        badgeBg.setShape(GradientDrawable.OVAL)
        badgeBg.setColor(0x1EFFFFFF)
        badge.setBackground(badgeBg)
        val iv = ImageView(host)
        iv.setImageBitmap(Glyphs.get("bell", dp(18f), -0x7f000001))
        badge.addView(iv, FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER))
        val blp = LinearLayout.LayoutParams(dp(36f), dp(36f))
        blp.rightMargin = dp(12f)
        card.addView(badge, blp)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        val title = TextView(host)
        title.setText(I18n.resourceString(host, R.string.notifications_empty_title))
        title.setTextColor(-0x27000001)
        title.setTypeface(Ui.font(host, "semibold"))
        Ui.textSize(title, 13.5f)
        col.addView(title)

        val sub = TextView(host)
        sub.setText(I18n.resourceString(host, R.string.notifications_empty_desc))
        sub.setTextColor(-0x77000001)
        sub.setTypeface(Ui.font(host, "regular"))
        Ui.textSize(sub, 11.5f)
        val slp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        slp.topMargin = dp(2f)
        col.addView(sub, slp)

        card.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bodyHost!!.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun buildNotificationCard(item: MediaWatchService.NotifItem, sv: ScrollView?): View {
        val card = LinearLayout(host)
        card.setOrientation(LinearLayout.HORIZONTAL)
        card.setGravity(Gravity.TOP)
        card.setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        card.setFocusable(true)
        card.setClickable(true)
        card.setClipChildren(false)
        card.setClipToPadding(false)

        val glass =
            LiquidGlass(
                    dp(20f).toFloat(),
                    0x24FFFFFF,
                    if (blurryBg) host!!.glassSource
                    else {
                        null
                    },
                    host!!.screenW,
                    host.screenH,
                    host.unit,
                )
                .adaptive()
                .darker(if (blurryBg) 0x59 else 0x45)
        glass.lens = dp(7f).toFloat()
        val focusBg = GradientDrawable()
        focusBg.setCornerRadius(dp(20f).toFloat())
        focusBg.setColor(-0x8000001)
        card.setBackground(glass)

        // App icon badge
        val iconIv = ImageView(host)
        val iconSz = dp(34f)
        val appSq = resolvePackageSquareIcon(item.pkg)
        if (appSq != null) {
            iconIv.setScaleType(ImageView.ScaleType.FIT_XY)
            iconIv.setImageDrawable(
                SceneHome.createSmoothSquircleDrawable(appSq, dp(9f).toFloat(), 1.0f, -0xe3e1da)
            )
        } else {
            val fallbackBg = GradientDrawable()
            fallbackBg.setCornerRadius(dp(9f).toFloat())
            fallbackBg.setColor(0x2AFFFFFF)
            iconIv.setBackground(fallbackBg)
            iconIv.setScaleType(ImageView.ScaleType.CENTER)
            iconIv.setImageBitmap(Glyphs.get("bell", dp(18f), -0x14000001))
        }
        val ilp = LinearLayout.LayoutParams(iconSz, iconSz)
        ilp.topMargin = dp(2f)
        card.addView(iconIv, ilp)

        // Text column
        val textCol = LinearLayout(host)
        textCol.setOrientation(LinearLayout.VERTICAL)
        val tlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        tlp.leftMargin = dp(12f)

        // Meta row (App Name + Relative Time)
        val metaRow = LinearLayout(host)
        metaRow.setOrientation(LinearLayout.HORIZONTAL)
        metaRow.setGravity(Gravity.CENTER_VERTICAL)

        val appTv = TextView(host)
        appTv.setText(if (item.appName != null) item.appName else "")
        appTv.setTextColor(-0x61000001)
        appTv.setTypeface(Ui.font(host, "semibold"))
        Ui.textSize(appTv, 11f)
        appTv.setSingleLine(true)
        appTv.setEllipsize(TextUtils.TruncateAt.END)
        metaRow.addView(
            appTv,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val timeTv = TextView(host)
        timeTv.setText(formatRelativeTime(item.postTime))
        timeTv.setTextColor(-0x77000001)
        timeTv.setTypeface(Ui.font(host, "medium"))
        Ui.textSize(timeTv, 10.5f)
        timeTv.setSingleLine(true)
        val timeLp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        timeLp.leftMargin = dp(8f)
        metaRow.addView(timeTv, timeLp)
        textCol.addView(
            metaRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val titleTv: TextView?
        if (item.title != null && !item.title.isEmpty()) {
            titleTv = TextView(host)
            titleTv.setText(item.title)
            titleTv.setTextColor(-0xa000001)
            titleTv.setTypeface(Ui.font(host, "semibold"))
            Ui.textSize(titleTv, 13.5f)
            titleTv.setMaxLines(1)
            titleTv.setEllipsize(TextUtils.TruncateAt.END)
            val ttlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            ttlp.topMargin = dp(2f)
            textCol.addView(titleTv, ttlp)
        } else {
            titleTv = null
        }

        val bodyTv: TextView?
        if (item.text != null && !item.text.isEmpty()) {
            bodyTv = TextView(host)
            bodyTv.setText(item.text)
            bodyTv.setTextColor(-0x3d000001)
            bodyTv.setTypeface(Ui.font(host, "regular"))
            Ui.textSize(bodyTv, 12f)
            bodyTv.setMaxLines(2)
            bodyTv.setEllipsize(TextUtils.TruncateAt.END)
            val bdl =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            bdl.topMargin = dp(2f)
            textCol.addView(bodyTv, bdl)
        } else {
            bodyTv = null
        }

        card.addView(textCol, tlp)

        card.setOnFocusChangeListener({ v, has ->
            card.setBackground(if (has) focusBg else glass)
            appTv.setTextColor(if (has) -0x66eeece8 else -0x61000001)
            timeTv.setTextColor(if (has) -0x7feeece8 else -0x77000001)
            if (titleTv != null) titleTv.setTextColor(if (has) -0xeeece8 else -0xa000001)
            if (bodyTv != null) bodyTv.setTextColor(if (has) -0x33eeece8 else -0x3d000001)
            v!!.setTranslationZ((if (has) dp(6f) else 0).toFloat())
            v.animate()!!
                .scaleX(if (has) 1.03f else 1f)
                .scaleY(if (has) 1.03f else 1f)
                .setDuration(160)
                .setInterpolator(MainActivity.EASE)
                .start()
            if (has) {
                v.post({
                    val yTop = v.getTop() - dp(10f)
                    val yBot = v.getBottom() + dp(14f)
                    val curY = sv!!.getScrollY()
                    val h = sv.getHeight()
                    if (h > 0) {
                        if (yTop < curY) sv.smoothScrollTo(0, Math.max(0, yTop))
                        else if (yBot > curY + h) sv.smoothScrollTo(0, yBot - h)
                    }
                })
            }
        })

        card.setOnClickListener({ v ->
            host.closeProfilePicker()
            MediaWatchService.openNotification(host, item)
        })

        return card
    }

    fun isNotificationCardFocused(v: View?): Boolean {
        return v != null && notifCards.contains(v)
    }

    private fun swipeDismissCard(card: View?, item: MediaWatchService.NotifItem?) {
        if (card == null || item == null) return
        if (!item.clearable) {
            ObjectAnimator.ofFloat(
                    card,
                    "translationX",
                    0f,
                    -dp(8f).toFloat(),
                    dp(6f).toFloat(),
                    -dp(4f).toFloat(),
                    0f,
                )!!
                .setDuration(240)
                .start()
            host!!.toast(I18n.resourceString(host, R.string.notifications_ongoing_toast))
            return
        }
        if (java.lang.Boolean.TRUE == card.getTag()) return
        card.setTag(java.lang.Boolean.TRUE)
        card
            .animate()!!
            .translationX((-dp(84f)).toFloat())
            .alpha(0f)
            .setDuration(150)
            .setInterpolator(MainActivity.EASE)
            .withEndAction({ dismissItem(item) })
            .start()
    }

    private fun dismissItem(item: MediaWatchService.NotifItem?) {
        if (item == null) return
        if (!item.clearable) {
            host!!.toast(I18n.resourceString(host, R.string.notifications_ongoing_toast))
            return
        }
        MediaWatchService.dismissNotification(item.key)
        refresh(true)
    }

    private fun resolvePackageSquareIcon(pkg: String?): Bitmap? {
        if (pkg == null || pkg.isEmpty()) return null
        if (iconCache.containsKey(pkg)) return iconCache.get(pkg)
        var bmp: Bitmap? = null
        for (e in host!!.all.values) {
            if (e != null && pkg == e.pkg) {
                bmp =
                    if (host.sceneHome != null) host.sceneHome!!.getSquareAppIcon(e)
                    else SceneHome.resolveSquareAppIcon(host, e)
                break
            }
        }
        if (bmp == null) {
            bmp = SceneHome.loadSquareAppLogoAsset(host, pkg)
        }
        if (bmp == null) {
            try {
                val pm = host.getPackageManager()
                val raw = pm!!.getApplicationIcon(pkg)
                if (raw != null) {
                    val temp = MainActivity.AppEntry()
                    temp.pkg = pkg
                    temp.key = pkg
                    temp.icon = raw
                    temp.color = MainActivity.tintFrom(raw)
                    bmp = SceneHome.buildFullSquareIcon(temp)
                }
            } catch (ignored: Throwable) {}
        }
        if (bmp != null) iconCache.put(pkg, bmp)
        return bmp
    }

    private fun formatRelativeTime(postTime: Long): String? {
        if (postTime <= 0L) return ""
        val diffMs = Math.max(0L, System.currentTimeMillis() - postTime)
        val mins = diffMs / 60_000L
        if (mins < 1L) return I18n.resourceString(host, R.string.notifications_time_now)
        if (mins < 60L) return mins.toString() + "m"
        val hours = mins / 60L
        if (hours < 24L) return hours.toString() + "h"
        val days = hours / 24L
        return days.toString() + "d"
    }

    private fun isOwnedFocus(v: View?): Boolean {
        if (v == null) return false
        return v === settingsBtn || v === clearAllBtn || v === enableBtn || notifCards.contains(v)
    }

    private fun syncPickerCells() {
        sharedPickerCells!!.clear()
        sharedPickerCells.addAll(rightControlCells!!)
        if (settingsBtn != null) sharedPickerCells.add(settingsBtn)
        if (enableBtn != null) sharedPickerCells.add(enableBtn)
        if (clearAllBtn!!.getVisibility() == View.VISIBLE) sharedPickerCells.add(clearAllBtn)
        sharedPickerCells.addAll(notifCards)
    }

    private fun focusRightFallback() {
        if (!rightControlCells!!.isEmpty()) {
            rightControlCells.get(0)!!.requestFocus()
        }
    }

    private fun focusClosestRightTile(from: View?) {
        if (rightControlCells!!.isEmpty()) return
        val fc = FloatArray(2)
        if (from != null && from.isAttachedToWindow()) {
            visualCenter(from, fc)
        }
        var minLeft = Integer.MAX_VALUE
        val loc = IntArray(2)
        for (v in rightControlCells) {
            if (!v!!.isAttachedToWindow() || !v.isShown()) continue
            v.getLocationOnScreen(loc)
            if (loc[0] < minLeft) minLeft = loc[0]
        }
        var bestEdge: View? = null
        var bestEdgeDy = java.lang.Float.MAX_VALUE
        var bestAny: View? = null
        var bestAnyDy = java.lang.Float.MAX_VALUE
        val vc = FloatArray(2)
        for (v in rightControlCells) {
            if (!v!!.isAttachedToWindow() || !v.isShown()) continue
            v.getLocationOnScreen(loc)
            visualCenter(v, vc)
            val dy = Math.abs(vc[1] - fc[1])
            if (dy < bestAnyDy) {
                bestAnyDy = dy
                bestAny = v
            }
            if (loc[0] <= minLeft + dp(20f) && dy < bestEdgeDy) {
                bestEdgeDy = dy
                bestEdge = v
            }
        }
        var target: View? = if (bestEdge != null) bestEdge else bestAny
        target = ControlPanelOverlay.redirectMediaEntry(from, target)
        if (target != null) target.requestFocus()
    }

    private fun focusClosestLeftItem(from: View?) {
        if (enableBtn != null && enableBtn!!.isAttachedToWindow() && enableBtn!!.isShown()) {
            enableBtn!!.requestFocus()
            return
        }
        if (!notifCards.isEmpty()) {
            val fc = FloatArray(2)
            if (from != null && from.isAttachedToWindow()) {
                visualCenter(from, fc)
            }
            var best: View? = null
            var bestDy = java.lang.Float.MAX_VALUE
            val vc = FloatArray(2)
            for (card in notifCards) {
                if (!isVisibleInScrollViewport(card)) continue
                visualCenter(card!!, vc)
                val dy = Math.abs(vc[1] - fc[1])
                if (dy < bestDy) {
                    bestDy = dy
                    best = card
                }
            }
            if (best == null) best = notifCards.get(0)
            best!!.requestFocus()
            return
        }
        if (clearAllBtn!!.getVisibility() == View.VISIBLE && clearAllBtn.isAttachedToWindow()) {
            clearAllBtn.requestFocus()
            return
        }
        if (settingsBtn!!.isAttachedToWindow() && settingsBtn.isShown()) {
            settingsBtn.requestFocus()
        }
    }

    private fun moveWithinRightPanel(cur: View?, keyCode: Int) {
        val curC = FloatArray(2)
        visualCenter(cur!!, curC)
        val curH = cur.getHeight() * cur.getScaleY()
        val vc = FloatArray(2)

        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            val goLeft = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT)
            var sameRowBest: View? = null
            var bestDx = java.lang.Float.MAX_VALUE
            for (v in rightControlCells!!) {
                if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
                visualCenter(v, vc)
                val vh = v.getHeight() * v.getScaleY()
                if (Math.abs(vc[1] - curC[1]) >= Math.max(curH, vh) * 0.55f) continue
                val dx = if (goLeft) (curC[0] - vc[0]) else (vc[0] - curC[0])
                if (dx > dp(8f) && dx < bestDx) {
                    bestDx = dx
                    sameRowBest = v
                }
            }
            if (sameRowBest != null) {
                sameRowBest = ControlPanelOverlay.redirectMediaEntry(cur, sameRowBest)
                if (sameRowBest != null) sameRowBest.requestFocus()
            } else if (goLeft) {
                focusClosestLeftItem(cur)
            }
            return
        }

        val goUp = (keyCode == KeyEvent.KEYCODE_DPAD_UP)
        var best: View? = null
        var bestScore = java.lang.Float.MAX_VALUE
        for (v in rightControlCells!!) {
            if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
            visualCenter(v, vc)
            val main = if (goUp) (curC[1] - vc[1]) else (vc[1] - curC[1])
            val cross = vc[0] - curC[0]
            if (main <= dp(8f)) continue
            val score = main + Math.abs(cross) * 2.2f
            if (score < bestScore) {
                bestScore = score
                best = v
            }
        }
        if (best == null && goUp) {
            best =
                ControlPanelOverlay.findBottomRowClosest(
                    rightControlCells,
                    cur,
                    curC[0],
                    dp(24f).toFloat(),
                )
        }
        best = ControlPanelOverlay.redirectMediaEntry(cur, best)
        if (best != null) best.requestFocus()
    }

    fun handleDpadKey(focused: View?, keyCode: Int): Boolean {
        if (focused === settingsBtn) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (clearAllBtn!!.getVisibility() == View.VISIBLE) clearAllBtn.requestFocus()
                else focusClosestRightTile(settingsBtn)
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (enableBtn != null) enableBtn!!.requestFocus()
                else if (!notifCards.isEmpty()) notifCards.get(0)!!.requestFocus()
            }
            return true
        }
        if (focused === enableBtn) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                settingsBtn!!.requestFocus()
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                focusClosestRightTile(focused)
            }
            return true
        }
        if (focused === clearAllBtn) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                settingsBtn!!.requestFocus()
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !notifCards.isEmpty()) {
                notifCards.get(0)!!.requestFocus()
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                focusClosestRightTile(focused)
            }
            return true
        }
        val idx = notifCards.indexOf(focused)
        if (idx >= 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (idx > 0) {
                    notifCards.get(idx - 1)!!.requestFocus()
                } else if (clearAllBtn!!.getVisibility() == View.VISIBLE) {
                    clearAllBtn.requestFocus()
                } else {
                    settingsBtn!!.requestFocus()
                }
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (idx + 1 < notifCards.size) {
                    notifCards.get(idx + 1)!!.requestFocus()
                }
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (idx < boundItems.size) {
                    swipeDismissCard(focused, boundItems.get(idx))
                }
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                focusClosestRightTile(focused)
            }
            return true
        }
        if (rightControlCells!!.contains(focused)) {
            moveWithinRightPanel(focused, keyCode)
            return true
        }
        focusRightFallback()
        return true
    }

    fun handleMenuOrDeleteKey(focused: View?, keyCode: Int): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL) {
            val idx = notifCards.indexOf(focused)
            if (idx >= 0 && idx < boundItems.size) {
                dismissItem(boundItems.get(idx))
                return true
            }
        }
        return false
    }

    private fun dp(`val`: Float): Int {
        return Math.round(`val` * host!!.unit)
    }

    companion object {

        private fun visualCenter(v: View, out: FloatArray) {
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            out[0] = loc[0] + v.getWidth() * v.getScaleX() / 2f
            out[1] = loc[1] + v.getHeight() * v.getScaleY() / 2f
        }

        fun isVisibleInScrollViewport(v: View?): Boolean {
            if (v == null || !v.isAttachedToWindow() || !v.isShown()) return false
            var p: android.view.ViewParent? = v.getParent()
            while (p is View) {
                if (p is ScrollView) {
                    val sv = p as ScrollView?
                    val svLoc = IntArray(2)
                    val vLoc = IntArray(2)
                    sv!!.getLocationOnScreen(svLoc)
                    v.getLocationOnScreen(vLoc)
                    val cy = vLoc[1] + v.getHeight() / 2f
                    return cy >= svLoc[1] && cy <= svLoc[1] + sv.getHeight()
                }
                p = p.getParent()
            }
            return true
        }
    }
}
