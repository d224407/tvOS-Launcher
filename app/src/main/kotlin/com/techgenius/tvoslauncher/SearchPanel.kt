package com.techgenius.tvoslauncher

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.techgenius.tvoslauncher.Search.InAppResult
import java.util.ArrayList
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.concurrent.Executors

/**
 * Search, as on tvOS: the Home Screen blurred behind, a clickable native Android keyboard search
 * bar at the top, dynamic per-app tab rows (All, Movies & TV, YouTube/SmartTube, and any enabled
 * app exposing a search API), plus a built-in Search Sources filter to enable/disable searchable
 * apps.
 */
class SearchPanel(val a: Activity?, val host: Host?) {
    val layer: FrameLayout?
    val queryPill: LinearLayout?
    val queryPillBg: GradientDrawable?
    val queryEdit: EditText?
    val tabScroll: HorizontalScrollView?
    val tabRow: LinearLayout?
    val tabDivider: View?
    val results: ScrollView?
    val list: LinearLayout?
    val query = StringBuilder()
    val apps: Search.Apps?
    val net = Executors.newFixedThreadPool(2)
    val img = Executors.newSingleThreadExecutor()

    /** Recent searches' results, so deleting a letter shows the earlier results at once. */
    val cache: MutableMap<String?, List<Search.Title?>?> =
        object : LinkedHashMap<String?, List<Search.Title?>?>(24, 0.75f, true) {
            protected override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String?, List<Search.Title?>?>?
            ): Boolean {
                return size > 20
            }
        }
    val stremioCache: MutableMap<String?, List<Search.Title?>?> =
        object : LinkedHashMap<String?, List<Search.Title?>?>(24, 0.75f, true) {
            protected override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String?, List<Search.Title?>?>?
            ): Boolean {
                return size > 20
            }
        }
    val inAppCache: MutableMap<String?, List<Search.InAppResult?>?> =
        object : LinkedHashMap<String?, List<Search.InAppResult?>?>(24, 0.75f, true) {
            protected override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String?, List<Search.InAppResult?>?>?
            ): Boolean {
                return size > 20
            }
        }
    /** Decoded posters and logos, capped at 1/12 of the heap (the 1 GB TV gets ~16 MB). */
    val bitmaps: LruCache<String, Bitmap> =
        object : LruCache<String, Bitmap>((Runtime.getRuntime()!!.maxMemory() / 12).toInt()) {
            protected override fun sizeOf(k: String, b: Bitmap): Int {
                return b.getByteCount()
            }
        }

    val fetch: Runnable = Runnable({ this.fetchTitles() })
    /**
     * The TV has voice input (a prompt app); live dictates in place when it also has a speech
     * service.
     */
    val voice: Boolean
    val live: Boolean
    var searchableApps: List<Search.AppSearchEntry?>? = null
    var clearBtn: TextView? = null
    var clearBg: GradientDrawable? = null
    var mic: ImageView? = null
    var micBg: GradientDrawable? = null
    var sourcesBtn: ImageView? = null
    var sourcesBg: GradientDrawable? = null
    var recognizer: SpeechRecognizer? = null
    var listening: Boolean = false
    var heard: Boolean = false
    var suppressTextWatch: Boolean = false
    var gen: Int = 0
    var failed: String? = null
    var activeTab: String? = TAB_ALL
    var sheet: FrameLayout? = null
    var sheetReturn: View? = null
    var titleRow: LinearLayout? = null
    var stremioRow: LinearLayout? = null
    var titleStatus: TextView? = null
    var closed: Boolean = false

    private var keywordResources: Array<android.content.res.Resources?>? = null
    private val keywordCache = java.util.HashMap<Int?, String?>()

    /**
     * Allows SearchPanel to run inside MainActivity OR inside SearchOverlayActivity over any app.
     */
    interface Host {
        fun handler(): Handler?

        fun screenW(): Int

        fun screenH(): Int

        fun unit(): Float

        fun glassSource(): MainActivity.LiquidGlass.Backdrop?

        fun addBackdrop(layer: FrameLayout?)

        fun apps(): Map<String?, MainActivity.AppEntry?>?

        fun inputs(): List<Inputs.Input?>?

        fun heroItems(): List<Suggestions.Item?>?

        fun launchApp(from: View?, e: MainActivity.AppEntry?)

        fun noteLaunched(pkg: String?)

        fun onExternalLaunched()

        fun closeSearch()

        fun toast(msg: String?)

        fun openControlCenter()

        fun openWeather()

        fun openProfilePicker()

        fun openHomeSettings()

        fun refreshHome()
    }

    class MainActivityHost(val a: MainActivity?) : Host {
        public override fun handler(): Handler {
            return a!!.handler
        }

        public override fun screenW(): Int {
            return a!!.screenW
        }

        public override fun screenH(): Int {
            return a!!.screenH
        }

        public override fun unit(): Float {
            return a!!.unit
        }

        public override fun glassSource(): MainActivity.LiquidGlass.Backdrop? {
            return a!!.glassSource
        }

        public override fun addBackdrop(layer: FrameLayout?) {
            a!!.addBlurredBackdrop(layer, 0x55000000)
        }

        public override fun apps(): Map<String?, MainActivity.AppEntry?>? {
            return a!!.all
        }

        public override fun inputs(): List<Inputs.Input?>? {
            return a!!.inputs
        }

        public override fun heroItems(): List<Suggestions.Item?>? {
            return a!!.heroItems
        }

        public override fun launchApp(from: View?, e: MainActivity.AppEntry?) {
            a!!.launchAnimated(from, e!!)
        }

        public override fun noteLaunched(pkg: String?) {
            a!!.noteLaunched(pkg)
        }

        public override fun onExternalLaunched() {}

        public override fun closeSearch() {
            a!!.closeSearch()
        }

        public override fun toast(msg: String?) {
            a!!.toast(msg)
        }

        public override fun openControlCenter() {
            a!!.showControlCenter()
        }

        public override fun openWeather() {
            a!!.showWeather()
        }

        public override fun openProfilePicker() {
            a!!.showProfilePicker(false)
        }

        public override fun openHomeSettings() {
            a!!.returningFromSettings = true
            a.startActivity(Intent(a, SettingsActivity::class.java))
        }

        public override fun refreshHome() {
            a!!.refreshAll()
        }
    }

    constructor(a: MainActivity?) : this(a, MainActivityHost(a)) {}

    init {
        apps = Search.apps(a, host!!.apps()!!)
        searchableApps = Search.discoverSearchableApps(a)
        voice =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .resolveActivity(a!!.getPackageManager()) != null
        live = SpeechRecognizer.isRecognitionAvailable(a)

        layer = FrameLayout(a)
        layer.setClickable(true)
        layer.setFocusable(false)
        layer.setClipChildren(false)
        layer.setClipToPadding(false)
        host.addBackdrop(layer)
        layer.setOnClickListener({ v -> if (sheet != null) closeSheet() else host.closeSearch() })
        layer.setFocusable(false)

        val panelW = Math.min(dp(800f), Math.max(dp(540f), host.screenW() - dp(64f)))
        val panelH = Math.min(dp(460f), Math.max(dp(340f), host.screenH() - dp(54f)))
        val card = LinearLayout(a)
        card.setOrientation(LinearLayout.VERTICAL)
        card.setClickable(true)
        card.setFocusable(false)
        card.setClipChildren(true)
        card.setClipToPadding(true)
        val hasGlassBlur = host.glassSource() != null && host.glassSource()!!.get() != null
        val cardGlass =
            MainActivity.LiquidGlass(
                dp(24f).toFloat(),
                if (hasGlassBlur) -0x47e7e5de else -0x1de9e7e0,
                host.glassSource(),
                host.screenW(),
                host.screenH(),
                host.unit(),
            )
        cardGlass.lens = dp(10f).toFloat()
        cardGlass.rimStrength = 0.45f
        card.setBackground(cardGlass)
        card.setOutlineProvider(roundedOutline(floatArrayOf(dp(24f).toFloat())))
        card.setClipToOutline(true)
        card.setElevation(dp(28f).toFloat())

        // Top Header Bar: [Search Icon] Search   [Clickable EditText Pill]   [Clear] [Mic]
        // [Sources]
        val head = LinearLayout(a)
        head.setOrientation(LinearLayout.HORIZONTAL)
        head.setGravity(Gravity.CENTER_VERTICAL)
        head.setClipChildren(false)
        head.setClipToPadding(false)
        head.setPadding(dp(22f), dp(14f), dp(20f), dp(13f))

        val headerGlyph = ImageView(a)
        headerGlyph.setScaleType(ImageView.ScaleType.FIT_CENTER)
        headerGlyph.setImageBitmap(Glyphs.get("search", dp(17f), -0xb0b0a))
        val hglp = LinearLayout.LayoutParams(dp(17f), dp(17f))
        hglp.setMarginEnd(dp(9f))
        head.addView(headerGlyph, hglp)

        val headerTitle = text(15.5f, Ui.font(a, "semibold"), 1f)
        headerTitle.setTextColor(-0xb0b0a)
        headerTitle.setText(I18n.resourceString(a, R.string.text_search_946f53))
        headerTitle.setShadowLayer(0f, 0f, 0f, 0)
        val htlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        htlp.setMarginEnd(dp(14f))
        head.addView(headerTitle, htlp)

        queryPill = LinearLayout(a)
        queryPill.setId(View.generateViewId())
        queryPill.setOrientation(LinearLayout.HORIZONTAL)
        queryPill.setGravity(Gravity.CENTER_VERTICAL)
        queryPill.setClickable(true)
        queryPill.setFocusable(true)
        queryPill.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
        queryPillBg = GradientDrawable()
        queryPillBg.setCornerRadius(dp(14f).toFloat())
        queryPillBg.setColor(0x1CFFFFFF)
        queryPillBg.setStroke(Math.max(1, dp(1.2f)), 0x33FFFFFF)
        queryPill.setBackground(queryPillBg)
        queryPill.setPadding(dp(14f), dp(6f), dp(12f), dp(6f))
        queryPill.setOnClickListener({ v -> openSoftKeyboard() })

        queryEdit =
            object : EditText(a) {
                public override fun onKeyPreIme(keyCode: Int, event: KeyEvent?): Boolean {
                    if (
                        ((keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) &&
                            event != null &&
                            event.getAction() == KeyEvent.ACTION_UP)
                    ) {
                        hideSoftKeyboard()
                        queryPill.requestFocus()
                        return true
                    }
                    return super.onKeyPreIme(keyCode, event)
                }
            }
        queryEdit.setId(View.generateViewId())
        queryPill.setOnFocusChangeListener({ v, has ->
            updateQueryPillStyle(has || queryEdit.isFocused())
        })
        Ui.textSize(queryEdit, 15.5f)
        queryEdit.setTypeface(Ui.font(a, "medium"))
        queryEdit.setTextColor(-0x1)
        queryEdit.setHintTextColor(0x7AFFFFFF)
        queryEdit.setHint(I18n.resourceString(a, R.string.search_hint_click_to_type))
        queryEdit.setBackground(null)
        queryEdit.setSingleLine(true)
        queryEdit.setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        queryEdit.setImeOptions(EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        queryEdit.setPadding(0, dp(2f), 0, dp(2f))
        // Keep EditText non-focusable & non-clickable until user clicks queryPill,
        // avoiding Android API 26+ FOCUSABLE_AUTO re-enabling focus via setClickable(true).
        queryEdit.setClickable(false)
        queryEdit.setFocusable(false)
        queryEdit.setFocusableInTouchMode(false)
        queryEdit.setOnFocusChangeListener({ v, has ->
            updateQueryPillStyle(has || queryPill.isFocused())
            if (!has) {
                queryEdit.setClickable(false)
                queryEdit.setFocusable(false)
                queryEdit.setFocusableInTouchMode(false)
                queryPill.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
            }
        })
        queryEdit.setOnEditorActionListener({ v, actionId, event ->
            if (
                (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    actionId == EditorInfo.IME_ACTION_DONE ||
                    actionId == EditorInfo.IME_ACTION_GO)
            ) {
                hideSoftKeyboard()
                val target = firstTabOrResult()
                if (target != null) target.requestFocus() else queryPill.requestFocus()
                return@setOnEditorActionListener true
            }
            false
        })
        queryEdit.addTextChangedListener(
            object : TextWatcher {
                public override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                public override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {}

                public override fun afterTextChanged(s: Editable?) {
                    if (suppressTextWatch || closed) return
                    query.setLength(0)
                    if (s != null) query.append(s.toString())
                    changed()
                }
            }
        )
        queryPill.addView(
            queryEdit,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        // Clear button inside/next to pill
        clearBtn = text(14f, Ui.font(a, "semibold"), 1f)
        clearBtn!!.setId(View.generateViewId())
        clearBtn!!.setText("\u2715")
        clearBtn!!.setGravity(Gravity.CENTER)
        clearBtn!!.setShadowLayer(0f, 0f, 0f, 0)
        clearBtn!!.setFocusable(true)
        clearBtn!!.setClickable(true)
        clearBg = GradientDrawable()
        clearBg!!.setShape(GradientDrawable.OVAL)
        clearBg!!.setColor(0x1EFFFFFF)
        clearBtn!!.setBackground(clearBg)
        clearBtn!!.setOnFocusChangeListener({ v, has ->
            clearBg!!.setColor(if (has) -0xd000001 else 0x1EFFFFFF)
            clearBtn!!.setTextColor(if (has) -0xeeeeec else -0xb0b0a)
            v!!
                .animate()!!
                .scaleX(if (has) 1.1f else 1f)
                .scaleY(if (has) 1.1f else 1f)
                .setDuration(140)
                .start()
        })
        clearBtn!!.setOnClickListener({ v ->
            clear()
            queryPill.requestFocus()
        })
        clearBtn!!.setVisibility(View.GONE)
        val clpClear = LinearLayout.LayoutParams(dp(26f), dp(26f))
        clpClear.setMarginStart(dp(8f))
        head.addView(
            queryPill,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        head.addView(clearBtn, clpClear)

        if (voice || live) {
            mic = ImageView(a)
            mic!!.setId(View.generateViewId())
            mic!!.setScaleType(ImageView.ScaleType.FIT_CENTER)
            mic!!.setCropToPadding(false)
            val pad = dp(8f)
            mic!!.setPadding(pad, pad, pad, pad)
            mic!!.setFocusable(true)
            mic!!.setClickable(true)
            micBg = GradientDrawable()
            micBg!!.setShape(GradientDrawable.OVAL)
            mic!!.setBackground(micBg)
            mic!!.setOnFocusChangeListener({ v, has ->
                paintMic()
                v!!
                    .animate()!!
                    .scaleX(if (has) 1.1f else 1f)
                    .scaleY(if (has) 1.1f else 1f)
                    .setDuration(150)
                    .setInterpolator(MainActivity.LIFT)
                    .start()
            })
            mic!!.setOnClickListener({ v ->
                hideSoftKeyboard()
                listen()
            })
            paintMic()
            val mlp = LinearLayout.LayoutParams(dp(36f), dp(36f))
            mlp.gravity = Gravity.CENTER_VERTICAL
            mlp.setMarginStart(dp(10f))
            head.addView(mic, mlp)
        }

        // Searchable Apps filter button (lets users toggle MX Player, Play Store, Calendar, App
        // Manager, etc.)
        sourcesBtn = ImageView(a)
        sourcesBtn!!.setId(View.generateViewId())
        sourcesBtn!!.setScaleType(ImageView.ScaleType.FIT_CENTER)
        val sPad = dp(8f)
        sourcesBtn!!.setPadding(sPad, sPad, sPad, sPad)
        sourcesBtn!!.setFocusable(true)
        sourcesBtn!!.setClickable(true)
        sourcesBg = GradientDrawable()
        sourcesBg!!.setShape(GradientDrawable.OVAL)
        sourcesBtn!!.setBackground(sourcesBg)
        sourcesBtn!!.setOnFocusChangeListener({ v, has ->
            paintSourcesBtn()
            v!!
                .animate()!!
                .scaleX(if (has) 1.1f else 1f)
                .scaleY(if (has) 1.1f else 1f)
                .setDuration(150)
                .setInterpolator(MainActivity.LIFT)
                .start()
        })
        sourcesBtn!!.setOnClickListener({ v ->
            hideSoftKeyboard()
            showSourcesSheet(v)
        })
        paintSourcesBtn()
        val slp = LinearLayout.LayoutParams(dp(36f), dp(36f))
        slp.gravity = Gravity.CENTER_VERTICAL
        slp.setMarginStart(dp(8f))
        head.addView(sourcesBtn, slp)

        card.addView(
            head,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Subtle 1dp horizontal divider
        val div1 = View(a)
        div1.setBackgroundColor(0x1FFFFFFF)
        card.addView(
            div1,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.8f))),
        )

        // Per-App Search Tabs Row (shown whenever a query >= 2 chars is active)
        tabScroll = HorizontalScrollView(a)
        tabScroll.setHorizontalScrollBarEnabled(false)
        tabScroll.setOverScrollMode(View.OVER_SCROLL_NEVER)
        tabScroll.setClipToPadding(false)
        tabScroll.setClipChildren(false)
        tabScroll.setBackgroundColor(0x0BFFFFFF)
        tabScroll.setPadding(dp(20f), dp(7f), dp(20f), dp(7f))
        tabRow = LinearLayout(a)
        tabRow.setOrientation(LinearLayout.HORIZONTAL)
        tabRow.setGravity(Gravity.CENTER_VERTICAL)
        tabRow.setClipChildren(false)
        tabRow.setClipToPadding(false)
        tabScroll.addView(tabRow)
        tabScroll.setVisibility(View.GONE)
        card.addView(
            tabScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44f)),
        )

        tabDivider = View(a)
        tabDivider.setBackgroundColor(0x14FFFFFF)
        tabDivider.setVisibility(View.GONE)
        card.addView(
            tabDivider,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.8f))),
        )

        results = ScrollView(a)
        results.setVerticalScrollBarEnabled(false)
        results.setOverScrollMode(View.OVER_SCROLL_NEVER)
        results.setClipChildren(false)
        results.setClipToPadding(false)
        results.setPadding(0, dp(4f), 0, dp(18f))
        list = LinearLayout(a)
        list.setOrientation(LinearLayout.VERTICAL)
        list.setClipChildren(false)
        list.setClipToPadding(false)
        results.addView(
            list,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(results, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val clp = FrameLayout.LayoutParams(panelW, panelH, Gravity.CENTER)
        layer.addView(card, clp)
        card.setScaleX(0.95f)
        card.setScaleY(0.95f)
        card
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(210)
            .setInterpolator(MainActivity.LIFT)
            .start()

        wireHeaderFocus()
        showQuery()
        render()
    }

    // ---------------------------------------------------------------- keyboard & header

    fun dp(v: Float): Int {
        return Math.round(v * host!!.unit())
    }

    fun text(sp: Float, tf: Typeface?, alpha: Float): TextView {
        val t = TextView(a)
        Ui.textSize(t, sp)
        t.setTypeface(tf)
        t.setTextColor(Color.WHITE)
        t.setAlpha(alpha)
        t.setShadowLayer(10f, 0f, 2f, -0x67000000)
        return t
    }

    fun match(): FrameLayout.LayoutParams {
        return FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    fun roundedOutline(r: FloatArray?): ViewOutlineProvider {
        return object : ViewOutlineProvider() {
            public override fun getOutline(v: View?, o: Outline?) {
                o!!.setRoundRect(0, 0, v!!.getWidth(), v.getHeight(), r!![0])
            }
        }
    }

    private fun keywords(resourceId: Int): String? {
        if (keywordResources == null) keywordResources = I18n.languageResources(a!!)
        var value = keywordCache.get(resourceId)
        if (value == null) {
            value = mergeKeywords(keywordResources!!, resourceId)
            keywordCache.put(resourceId, value)
        }
        return value
    }

    fun updateQueryPillStyle(active: Boolean) {
        queryPillBg!!.setColor(if (active) 0x2EFFFFFF else 0x1CFFFFFF)
        queryPillBg.setStroke(
            Math.max(1, dp(if (active) 2f else 1.2f)),
            if (active) -0xd000001 else 0x33FFFFFF,
        )
        queryPill!!
            .animate()!!
            .scaleX(if (active) 1.015f else 1f)
            .scaleY(if (active) 1.015f else 1f)
            .setDuration(150)
            .setInterpolator(MainActivity.LIFT)
            .start()
    }

    fun wireHeaderFocus() {
        val hasClear = clearBtn!!.getVisibility() == View.VISIBLE
        val afterPill = if (hasClear) clearBtn else (if (mic != null) mic else sourcesBtn)
        queryPill!!.setNextFocusLeftId(queryPill.getId())
        queryPill.setNextFocusUpId(queryPill.getId())
        queryPill.setNextFocusRightId(afterPill!!.getId())

        if (hasClear) {
            clearBtn!!.setNextFocusLeftId(queryPill.getId())
            clearBtn!!.setNextFocusUpId(clearBtn!!.getId())
            clearBtn!!.setNextFocusRightId(if (mic != null) mic!!.getId() else sourcesBtn!!.getId())
        }
        if (mic != null) {
            mic!!.setNextFocusLeftId(if (hasClear) clearBtn!!.getId() else queryPill.getId())
            mic!!.setNextFocusUpId(mic!!.getId())
            mic!!.setNextFocusRightId(sourcesBtn!!.getId())
        }
        sourcesBtn!!.setNextFocusLeftId(
            if (mic != null) mic!!.getId()
            else (if (hasClear) clearBtn!!.getId() else queryPill.getId())
        )
        sourcesBtn!!.setNextFocusUpId(sourcesBtn!!.getId())
        sourcesBtn!!.setNextFocusRightId(sourcesBtn!!.getId())
    }

    fun openSoftKeyboard() {
        if (closed) return
        queryPill!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
        queryEdit!!.setClickable(true)
        queryEdit.setFocusable(true)
        queryEdit.setFocusableInTouchMode(true)
        queryEdit.setShowSoftInputOnFocus(true)
        queryEdit.requestFocus()
        queryEdit.setSelection(if (queryEdit.getText() != null) queryEdit.getText()!!.length else 0)
        queryEdit.post({
            if (closed) return@post
            try {
                val imm = a!!.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?
                if (imm != null) {
                    if (!imm.showSoftInput(queryEdit, InputMethodManager.SHOW_IMPLICIT)) {
                        imm.showSoftInput(queryEdit, InputMethodManager.SHOW_FORCED)
                    }
                }
            } catch (ignored: Throwable) {}
        })
    }

    fun hideSoftKeyboard() {
        queryEdit!!.setShowSoftInputOnFocus(false)
        try {
            val imm = a!!.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?
            if (imm != null) {
                imm.hideSoftInputFromWindow(queryEdit.getWindowToken(), 0)
            }
        } catch (ignored: Throwable) {}

        queryEdit.clearFocus()
        queryEdit.setClickable(false)
        queryEdit.setFocusable(false)
        queryEdit.setFocusableInTouchMode(false)
        queryPill!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
    }

    fun paintSourcesBtn() {
        if (sourcesBtn == null) return
        val f = sourcesBtn!!.isFocused()
        sourcesBg!!.setColor(if (f) -0xd000001 else 0x1EFFFFFF)
        sourcesBg!!.setStroke(Math.max(1, dp(0.8f)), if (f) -0x1 else 0x2EFFFFFF)
        sourcesBtn!!.setImageBitmap(Glyphs.get("gear", dp(18f), if (f) -0xeeeeec else -0xb0b0a))
    }

    fun type(s: String?) {
        if (s == null || s.isEmpty()) return
        if (s == " " && (query.length == 0 || query.get(query.length - 1) == ' ')) return
        query.append(s)
        syncEditTextFromQuery()
        changed()
    }

    fun backspace() {
        if (query.length == 0) return
        query.setLength(query.length - 1)
        syncEditTextFromQuery()
        changed()
    }

    fun clear() {
        query.setLength(0)
        activeTab = TAB_ALL
        syncEditTextFromQuery()
        changed()
    }

    fun setQuery(q: String?) {
        query.setLength(0)
        if (q != null) query.append(q)
        activeTab = TAB_ALL
        syncEditTextFromQuery()
        changed()
    }

    fun syncEditTextFromQuery() {
        suppressTextWatch = true
        try {
            val text = query.toString()
            if (text != queryEdit!!.getText()!!.toString()) {
                queryEdit.setText(text)
                queryEdit.setSelection(text.length)
            }
        } finally {
            suppressTextWatch = false
        }
    }

    // ---------------------------------------------------------------- dictation

    /** Focused white; red while listening; glass otherwise. */
    fun paintMic() {
        if (mic == null) return
        val f = mic!!.isFocused()
        micBg!!.setColor(if (listening) -0xc4d0 else if (f) -0xd000001 else 0x1EFFFFFF)
        micBg!!.setStroke(
            Math.max(1, dp(0.8f)),
            if (listening) -0xc4d0 else if (f) -0x1 else 0x2EFFFFFF,
        )
        mic!!.setImageBitmap(
            Glyphs.get("mic", dp(20f), if (listening || !f) -0xb0b0a else -0xeeeeec)
        )
    }

    fun listen() {
        if (listening) {
            if (recognizer != null) recognizer!!.stopListening()
            return
        }
        if (!live) {
            prompt()
            return
        }
        if (
            a!!.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            a.requestPermissions(arrayOf<String?>(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(a)
                recognizer!!.setRecognitionListener(Dictation())
            }
            listening = true
            heard = false
            paintMic()
            showQuery()
            recognizer!!.startListening(speechIntent())
        } catch (e: Exception) {
            stopped()
            prompt()
        }
    }

    fun onMicPermission(granted: Boolean) {
        if (granted) listen() else prompt()
    }

    fun speechIntent(): Intent? {
        val isTr = I18n.isTr(a)
        val langTag = I18n.locale(a).toLanguageTag()
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH,
            )
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            .putExtra(
                "android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
                arrayOf<String?>(if (isTr || I18n.isRtl(a)) "en-US" else "hi-IN"),
            )
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a!!.getPackageName())
            .putExtra(
                RecognizerIntent.EXTRA_PROMPT,
                I18n.resourceString(a, R.string.text_say_a_movie_show_or_app),
            )
    }

    fun prompt() {
        if (!voice) {
            host!!.toast(
                I18n.resourceString(a, R.string.text_voice_input_isn_t_available_on_this_tv)
            )
            return
        }
        try {
            val i = speechIntent()
            i!!.removeExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS)
            a!!.startActivityForResult(i, REQ_VOICE)
        } catch (e: Exception) {
            host!!.toast(
                I18n.resourceString(a, R.string.text_voice_input_isn_t_available_on_this_tv)
            )
        }
    }

    fun stopped() {
        listening = false
        if (mic != null)
            mic!!
                .animate()!!
                .scaleX(if (mic!!.isFocused()) 1.1f else 1f)
                .scaleY(if (mic!!.isFocused()) 1.1f else 1f)
                .setDuration(150)
                .start()
        paintMic()
        showQuery()
    }

    inner class Dictation : RecognitionListener {
        public override fun onReadyForSpeech(b: Bundle?) {}

        public override fun onBeginningOfSpeech() {}

        public override fun onBufferReceived(buf: ByteArray?) {}

        public override fun onEndOfSpeech() {}

        public override fun onEvent(type: Int, b: Bundle?) {}

        public override fun onRmsChanged(db: Float) {
            if (mic == null || !listening) return
            val s = 1f + Math.max(0f, Math.min(1f, (db + 2f) / 12f)) * 0.18f
            mic!!.setScaleX(s)
            mic!!.setScaleY(s)
        }

        public override fun onPartialResults(b: Bundle?) {
            val t = first(b)
            if (!t.isEmpty() && !closed) {
                heard = true
                setQuery(t.toLowerCase())
            }
        }

        public override fun onResults(b: Bundle?) {
            val t = first(b)
            if (closed) return
            stopped()
            if (!t.isEmpty()) setQuery(t.toLowerCase())
        }

        public override fun onError(error: Int) {
            if (closed) return
            val wasHeard = heard
            stopped()
            if (
                (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                    ((!wasHeard &&
                        ((error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_SERVER ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)))))
            ) {
                prompt()
            } else if (!wasHeard) {
                queryEdit!!.setHint(
                    if (
                        error == SpeechRecognizer.ERROR_NETWORK ||
                            error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    )
                        I18n.resourceString(a, R.string.text_voice_needs_the_internet)
                    else
                        I18n.resourceString(
                            a,
                            R.string.text_didn_t_catch_that_press_the_mic_to_try_a,
                        )
                )
            }
        }

        fun first(b: Bundle?): String {
            val r =
                if (b == null) null else b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            return if (r == null || r.isEmpty() || r.get(0) == null) ""
            else r.get(0)!!.trim({ it <= ' ' })
        }
    }

    fun onVoice(data: Intent?) {
        if (data == null) return
        val r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        if (r != null && !r.isEmpty()) setQuery(r.get(0))
    }

    fun showQuery() {
        val empty = query.length == 0
        queryEdit!!.setHint(
            if (listening) I18n.resourceString(a, R.string.text_listening)
            else I18n.resourceString(a, R.string.search_hint_click_to_type)
        )
        clearBtn!!.setVisibility(if (empty) View.GONE else View.VISIBLE)
        wireHeaderFocus()
    }

    /**
     * Every key press: the local rows at once; titles and per-app API results once typing pauses.
     */
    fun changed() {
        showQuery()
        host!!.handler()!!.removeCallbacks(fetch)
        gen++
        Search.cancel()
        if (q().length < 2) activeTab = TAB_ALL
        render()
        val q = q()
        if (
            (q.length >= 2 &&
                (((Search.titlesEnabled(a) && !cache.containsKey(q.toLowerCase())) ||
                    !inAppCache.containsKey(q.toLowerCase()))))
        ) {
            host.handler()!!.postDelayed(fetch, DEBOUNCE_MS)
        }
    }

    fun q(): String {
        return query.toString().trim({ it <= ' ' })
    }

    // ---------------------------------------------------------------- per-app grouping & tabs

    fun groupInAppByPkg(
        items: List<Search.InAppResult?>?
    ): Map<String?, List<Search.InAppResult?>?> {
        val byPkg = LinkedHashMap<String?, MutableList<Search.InAppResult?>?>()
        if (items == null) return byPkg
        for (r in items) {
            if (r == null || r.pkg == null || r.pkg!!.isEmpty()) continue
            if (!Search.isSearchAppEnabled(a, r.pkg)) continue
            var bucket: MutableList<Search.InAppResult?>? = byPkg[r.pkg]
            if (bucket == null) {
                bucket = ArrayList<InAppResult?>()
                byPkg.put(r.pkg, bucket)
            }
            bucket.add(r)
        }
        return byPkg
    }

    fun rebuildTabs(q: String, groupedInApp: Map<String?, List<Search.InAppResult?>?>?) {
        if (q.length < 2) {
            tabScroll!!.setVisibility(View.GONE)
            tabDivider!!.setVisibility(View.GONE)
            tabRow!!.removeAllViews()
            activeTab = TAB_ALL
            return
        }
        // Build ordered tab list: All, Movies & TV (if enabled), plus one tab per API app that
        // returned results
        val tabs = ArrayList<Array<String?>?>()
        tabs.add(arrayOf<String?>(TAB_ALL, I18n.resourceString(a, R.string.search_tab_all)))
        if (Search.titlesEnabled(a)) {
            val tHits = cache.get(q.toLowerCase())
            var tLabel = I18n.resourceString(a, R.string.text_movies_tv)
            if (tHits != null && !tHits.isEmpty()) tLabel += " (" + tHits.size + ")"
            tabs.add(arrayOf<String?>(TAB_TITLES, tLabel))
        }
        for (entry in groupedInApp!!.entries) {
            val bucket = entry.value
            if (bucket!!.isEmpty()) continue
            var appName = bucket.get(0)!!.appName
            if (appName == null || appName.isEmpty()) appName = entry.key
            tabs.add(arrayOf<String?>("app:" + entry.key, appName + " (" + bucket.size + ")"))
        }

        // Validate activeTab still exists
        var valid = false
        for (t in tabs) {
            if (t!![0] == activeTab) {
                valid = true
                break
            }
        }
        if (!valid) activeTab = TAB_ALL

        var prevFocusedTabId: String? = null
        val curFocus = a!!.getCurrentFocus()
        if (curFocus != null && curFocus.getParent() === tabRow && curFocus.getTag() is String) {
            prevFocusedTabId = curFocus.getTag() as String?
        }

        tabRow!!.removeAllViews()
        var restoreTabFocus: View? = null
        val tabViews = ArrayList<View?>()
        for (i in tabs.indices) {
            val tabId = tabs.get(i)!![0]
            val tabLabel = tabs.get(i)!![1]
            val selected = tabId == activeTab

            val tv = SearchUi.chip(a, tabLabel!!, selected)
            tv.setId(View.generateViewId())
            tv.setTag(tabId)
            tv.setOnClickListener({ v ->
                if (tabId != activeTab) {
                    activeTab = tabId
                    render()
                    for (cIdx in 0 until tabRow.getChildCount()) {
                        val child = tabRow.getChildAt(cIdx)
                        if (tabId == child!!.getTag()) {
                            child.requestFocus()
                            break
                        }
                    }
                }
            })
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(29f))
            if (i > 0) lp.setMarginStart(dp(8f))
            tabRow.addView(tv, lp)
            tabViews.add(tv)
            if (tabId == prevFocusedTabId) restoreTabFocus = tv
        }
        if (!tabViews.isEmpty()) {
            tabViews.get(0)!!.setNextFocusLeftId(tabViews.get(0)!!.getId())
            tabViews
                .get(tabViews.size - 1)!!
                .setNextFocusRightId(tabViews.get(tabViews.size - 1)!!.getId())
            for (tv in tabViews) {
                tv!!.setNextFocusUpId(queryPill!!.getId())
            }
        }

        tabScroll!!.setVisibility(View.VISIBLE)
        tabDivider!!.setVisibility(View.VISIBLE)
        if (restoreTabFocus != null) restoreTabFocus.requestFocus()
    }

    // ---------------------------------------------------------------- results

    fun render() {
        val focus = a!!.getCurrentFocus()
        val inResults = focus != null && isInside(focus, list)
        list!!.removeAllViews()
        stremioRow = null
        titleRow = stremioRow
        titleStatus = null
        val q = q()
        val key = q.toLowerCase()
        val groupedInApp =
            if (q.length >= 2) groupInAppByPkg(inAppCache.get(key))
            else LinkedHashMap<String?, List<Search.InAppResult?>?>()

        rebuildTabs(q, groupedInApp)

        if (q.isEmpty()) {
            renderSuggestions()
        } else if (activeTab!!.startsWith("app:")) {
            val targetPkg = activeTab!!.substring(4)
            val appItems = groupedInApp.get(targetPkg)
            renderSingleAppTab(q, targetPkg, appItems)
        } else if (TAB_TITLES == activeTab) {
            renderTitlesTab(q)
        } else {
            // TAB_ALL: local apps/settings + per-app API rows + Movies & TV + quick-open fallback
            // chips
            val local = localResults(q)
            if (!local.isEmpty())
                addRow(I18n.resourceString(a, R.string.text_apps_settings), local, dp(92f))

            if (q.length >= 2) {
                // Dedicated horizontal row per enabled API app (YouTube, SmartTube, Plex, Kodi,
                // etc.)
                for (entry in groupedInApp.entries) {
                    val bucket = entry.value
                    if (bucket!!.isEmpty()) continue
                    val landscape = bucket.get(0)!!.landscape
                    val appName = bucket.get(0)!!.appName
                    val cards = ArrayList<View?>()
                    for (r in bucket) cards.add(inAppCard(r!!))
                    addRow(appName, cards, if (landscape) dp(134f) else dp(162f))
                }
            }

            if (q.length >= 2 && Search.titlesEnabled(a)) {
                titleRow =
                    addRow(
                        I18n.resourceString(a, R.string.text_movies_tv),
                        ArrayList<View?>(),
                        dp(162f),
                    )
                val hit = cache.get(key)
                if (hit != null) fillTitles(hit)
                else
                    titleStatus(
                        if (q == failed)
                            I18n.resourceString(a, R.string.text_can_t_reach_the_internet)
                        else I18n.resourceString(a, R.string.text_searching)
                    )
                if (Search.hasStremioApp(a)) {
                    val sh = stremioCache.get(key)
                    if (sh != null) fillStremio(sh)
                }
            }

            // Quick-open chips ONLY for enabled searchable apps that didn't already produce an API
            // result row
            var hasAppTargets = false
            if (q.length >= 2) {
                val targets = Search.appSearchTargets(searchableApps, q)
                val chips = ArrayList<View?>()
                for (t in targets) {
                    if (groupedInApp.containsKey(t!!.pkg)) continue
                    chips.add(
                        chip(
                            t.label,
                            { if (Search.openAppSearch(a, t)) host!!.onExternalLaunched() },
                        )
                    )
                }
                if (!chips.isEmpty()) {
                    hasAppTargets = true
                    addRow(
                        I18n.resourceString(a, R.string.search_open_in_other_apps),
                        chips,
                        dp(40f),
                    )
                }
            }

            if (
                local.isEmpty() &&
                    groupedInApp.isEmpty() &&
                    !hasAppTargets &&
                    !(q.length >= 2 && Search.titlesEnabled(a))
            ) {
                addNote(
                    if (q.length < 2) I18n.resourceString(a, R.string.search_keep_typing_all)
                    else I18n.resourceString(a, R.string.text_no_results)
                )
            }
        }
        if (inResults) {
            val target = firstTabOrResult()
            if (target != null) target.requestFocus() else queryPill!!.requestFocus()
        }
    }

    fun renderTitlesTab(q: String) {
        val key = q.toLowerCase()
        titleRow =
            addRow(I18n.resourceString(a, R.string.text_movies_tv), ArrayList<View?>(), dp(162f))
        val hit = cache.get(key)
        if (hit != null) fillTitles(hit)
        else
            titleStatus(
                if (q == failed) I18n.resourceString(a, R.string.text_can_t_reach_the_internet)
                else I18n.resourceString(a, R.string.text_searching)
            )
        if (Search.hasStremioApp(a)) {
            val sh = stremioCache.get(key)
            if (sh != null) fillStremio(sh)
        }
    }

    fun renderSingleAppTab(q: String?, pkg: String?, appItems: List<Search.InAppResult?>?) {
        // Optional quick-open chip for full search inside this app
        var matchTarget: Search.AppSearchTarget? = null
        for (t in Search.appSearchTargets(searchableApps, q)) {
            if (pkg == t!!.pkg) {
                matchTarget = t
                break
            }
        }
        if (appItems == null || appItems.isEmpty()) {
            addNote(I18n.resourceString(a, R.string.search_no_results_in_app))
            if (matchTarget != null) {
                val ft = matchTarget
                val chips = ArrayList<View?>()
                chips.add(
                    chip(
                        I18n.resourceString(a, R.string.search_open_search_in_app, ft.label),
                        { if (Search.openAppSearch(a, ft)) host!!.onExternalLaunched() },
                    )
                )
                addRow(ft.label, chips, dp(40f))
            }
            return
        }
        val landscape = appItems.get(0)!!.landscape
        val appName = appItems.get(0)!!.appName
        val perRow = if (landscape) 4 else 6
        val rowH = if (landscape) dp(134f) else dp(162f)
        var start = 0
        while (start < appItems.size) {
            val cards = ArrayList<View?>()
            val end = Math.min(appItems.size, start + perRow)
            for (i in start until end) {
                cards.add(inAppCard(appItems.get(i)!!))
            }
            val header = if (start == 0) appName else ""
            addRow(header, cards, rowH)
            start += perRow
        }
        if (matchTarget != null) {
            val ft = matchTarget
            val chips = ArrayList<View?>()
            chips.add(
                chip(
                    I18n.resourceString(a, R.string.search_open_full_search_in_app, ft.label),
                    { if (Search.openAppSearch(a, ft)) host!!.onExternalLaunched() },
                )
            )
            addRow("", chips, dp(40f))
        }
    }

    fun firstKey(): View? {
        return queryPill
    }

    fun firstTabOrResult(): View? {
        if (tabScroll!!.getVisibility() == View.VISIBLE && tabRow!!.getChildCount() > 0) {
            return tabRow.getChildAt(0)
        }
        return firstResult()
    }

    /** Before typing: recent searches and what is trending in the carousel. */
    fun renderSuggestions() {
        val recent = Search.recent(a)
        if (!recent.isEmpty()) {
            val chips = ArrayList<View?>()
            for (r in recent) chips.add(chip(r, { setQuery(r) }))
            chips.add(
                chip(
                    I18n.resourceString(a, R.string.text_clear_aeec76),
                    {
                        Search.clearRecent(a)
                        render()
                        queryPill!!.requestFocus()
                    },
                )
            )
            addRow(I18n.resourceString(a, R.string.text_recent_searches), chips, dp(44f))
        }
        val trend = ArrayList<View?>()
        val seen = HashSet<String?>()
        var items: List<Suggestions.Item?>? = host!!.heroItems()
        if (items == null || items.isEmpty()) items = Suggestions.cached(a, true)
        if (items != null) {
            for (it in items) {
                if (
                    "news" == it!!.type ||
                        it.title == null ||
                        it.title!!.isEmpty() ||
                        !seen.add(it.title)
                )
                    continue
                if (!it.pkg!!.isEmpty()) continue
                trend.add(chip(it.title, { setQuery(it.title) }))
                if (trend.size >= 10) break
            }
        }
        if (!trend.isEmpty()) addRow(I18n.resourceString(a, R.string.text_trending), trend, dp(44f))
        if (recent.isEmpty() && trend.isEmpty()) {
            addNote(I18n.resourceString(a, R.string.search_empty_hint))
        }
    }

    /**
     * Apps (including hidden ones), TV inputs, tvOS Launcher actions and TV settings matching q,
     * best first.
     */
    fun localResults(q: String?): List<View?> {
        val hits = ArrayList<Array<Any?>?>()
        val allApps = host!!.apps()
        if (allApps != null) {
            for (e in allApps.values) {
                if (e!!.key == MainActivity.FOLDER_KEY || e.key == MainActivity.INPUTS_KEY) continue
                val s = Search.score(e.label!!, null, q!!)
                if (s >= 0) hits.add(arrayOf<Any?>(s, appCard(e)))
            }
        }
        val ins = host.inputs()
        if (ins != null) {
            for (`in` in ins) {
                val s =
                    Search.score(
                        `in`!!.label!!,
                        keywords(R.string.search_keywords_input)!! + " scart",
                        q!!,
                    )
                if (s >= 0)
                    hits.add(
                        arrayOf<Any?>(
                            s,
                            actionCard(
                                `in`.label,
                                Inputs.glyph(`in`),
                                {
                                    Inputs.open(a, `in`)
                                    host.onExternalLaunched()
                                },
                            ),
                        )
                    )
            }
        }
        for (act in actions()) {
            val s = Search.score(act!![0] as String, act[1] as String, q!!)
            if (s >= 0)
                hits.add(
                    arrayOf<Any?>(
                        s + 1,
                        actionCard(act[0] as String, act[2] as String, act[3] as Runnable),
                    )
                )
        }
        java.util.Collections.sort<Array<Any?>?>(
            hits,
            { x, y -> Integer.compare(x!![0] as Int, y!![0] as Int) },
        )
        val out = ArrayList<View?>()
        var i = 0
        while (i < hits.size && i < 14) {
            out.add(hits.get(i)!![1] as View)
            i++
        }
        return out
    }

    fun actions(): List<Array<Any?>?> {
        val l = ArrayList<Array<Any?>?>()
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_control_center),
                keywords(R.string.search_keywords_control_center),
                "controls",
                {
                    close()
                    host!!.openControlCenter()
                }
                    as Runnable,
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_weather_forecast_0d1601),
                keywords(R.string.search_keywords_weather),
                "refresh",
                {
                    close()
                    host!!.openWeather()
                }
                    as Runnable,
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_switch_profile),
                keywords(R.string.search_keywords_profile),
                "controls",
                {
                    close()
                    host!!.openProfilePicker()
                }
                    as Runnable,
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_home_settings_c5e57e),
                keywords(R.string.search_keywords_home_settings),
                "gear",
                { host!!.openHomeSettings() } as Runnable,
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_refresh_carousel),
                keywords(R.string.search_keywords_refresh),
                "refresh",
                {
                    close()
                    host!!.refreshHome()
                }
                    as Runnable,
            )
        )
        l.add(
            arrayOf<Any?>(
                "Wi-Fi",
                keywords(R.string.search_keywords_wifi),
                "wifi",
                settings(Settings.ACTION_WIFI_SETTINGS),
            )
        )
        l.add(
            arrayOf<Any?>(
                "Bluetooth",
                keywords(R.string.search_keywords_bluetooth),
                "gamepad",
                settings(Settings.ACTION_BLUETOOTH_SETTINGS),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_sound),
                keywords(R.string.search_keywords_sound),
                "audio",
                settings("android.settings.SOUND_SETTINGS"),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_display),
                keywords(R.string.search_keywords_display),
                "present",
                settings(Settings.ACTION_DISPLAY_SETTINGS),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_screen_saver),
                keywords(R.string.search_keywords_screen_saver),
                "moon",
                settings("android.settings.DREAM_SETTINGS"),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_date_time),
                keywords(R.string.search_keywords_date_time),
                "timer",
                settings(Settings.ACTION_DATE_SETTINGS),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_accessibility),
                keywords(R.string.search_keywords_accessibility),
                "accessibility",
                settings(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_apps_825c0a),
                keywords(R.string.search_keywords_apps),
                "memory",
                settings(Settings.ACTION_APPLICATION_SETTINGS),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_storage),
                keywords(R.string.search_keywords_storage),
                "memory",
                settings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
            )
        )
        l.add(
            arrayOf<Any?>(
                I18n.resourceString(a, R.string.text_tv_settings_32ce87),
                keywords(R.string.search_keywords_tv_settings),
                "gear",
                settings(Settings.ACTION_SETTINGS),
            )
        )
        return l
    }

    fun settings(action: String?): Runnable {
        return Runnable {
            if (
                Suggestions.start(a!!, Intent(action)) ||
                    Suggestions.start(a, Intent(Settings.ACTION_SETTINGS))
            ) {
                host!!.onExternalLaunched()
            }
        }
    }

    /** A section title and a horizontal row; items keep focus inside the row at its ends. */
    fun addRow(title: String?, items: List<View?>?, height: Int): LinearLayout {
        if (title != null && !title.isEmpty()) {
            val h = text(12.5f, Ui.font(a, "semibold"), 0.72f)
            h.setText(title)
            h.setShadowLayer(0f, 0f, 0f, 0)
            h.setPadding(dp(22f), dp(12f), dp(22f), dp(2f))
            list!!.addView(h)
        }
        val hs = HorizontalScrollView(a)
        hs.setHorizontalScrollBarEnabled(false)
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER)
        hs.setClipToPadding(false)
        hs.setClipChildren(false)
        hs.setPadding(dp(22f), dp(8f), dp(22f), dp(8f))
        val row = LinearLayout(a)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setClipChildren(false)
        row.setClipToPadding(false)
        hs.addView(row)
        list!!.addView(
            hs,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height + dp(16f)),
        )
        setItems(row, items!!)
        return row
    }

    fun setItems(row: LinearLayout, items: List<View?>) {
        row.removeAllViews()
        for (i in items.indices) {
            val v = items.get(i)
            if (v!!.getId() == View.NO_ID) v.setId(View.generateViewId())
            val lp =
                if (v.getLayoutParams() is LinearLayout.LayoutParams)
                    v.getLayoutParams() as LinearLayout.LayoutParams?
                else
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
            lp!!.rightMargin = dp(14f)
            row.addView(v, lp)
        }
        if (!items.isEmpty()) {
            items.get(0)!!.setNextFocusLeftId(items.get(0)!!.getId())
            val last = items.get(items.size - 1)
            last!!.setNextFocusRightId(last.getId())
        }
    }

    fun addNote(s: String?) {
        val t = text(14f, Ui.font(a, "regular"), 0.6f)
        t.setText(s)
        t.setShadowLayer(0f, 0f, 0f, 0)
        t.setPadding(dp(22f), dp(20f), dp(22f), 0)
        list!!.addView(t)
    }

    fun titleStatus(s: String?) {
        if (titleRow == null) return
        titleRow!!.removeAllViews()
        titleStatus = text(14f, Ui.font(a, "regular"), 0.6f)
        titleStatus!!.setText(s)
        titleStatus!!.setShadowLayer(0f, 0f, 0f, 0)
        titleRow!!.addView(
            titleStatus,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(144f)),
        )
        titleStatus!!.setGravity(Gravity.CENTER_VERTICAL)
    }

    // ---------------------------------------------------------------- titles & per-app APIs
    // (network)

    fun fetchTitles() {
        val q = q()
        if (q.length < 2 || closed) return
        val g = gen
        val key = q.toLowerCase()
        if (Search.titlesEnabled(a) && !cache.containsKey(key)) {
            net!!.execute({
                var r: List<Search.Title?>? = null
                try {
                    r = Search.titles(a, q, apps)
                } catch (e: Exception) {
                    android.util.Log.w("TvHome", "search: " + e)
                }

                val res = r
                host!!
                    .handler()!!
                    .post({
                        if (closed) return@post
                        if (res != null) cache.put(key, res) else failed = q
                        if (g != gen) return@post
                        rebuildTabs(q, groupInAppByPkg(inAppCache.get(key)))
                        if (res != null) fillTitles(res)
                        else
                            titleStatus(
                                I18n.resourceString(a, R.string.text_can_t_reach_the_internet)
                            )
                    })
            })
        }
        if (Search.titlesEnabled(a) && Search.hasStremioApp(a) && !stremioCache.containsKey(key)) {
            net!!.execute({
                val r: List<Search.Title?>?
                try {
                    r = Search.stremio(a, q)
                } catch (e: Exception) {
                    return@execute
                }

                host!!
                    .handler()!!
                    .post({
                        if (closed) return@post
                        stremioCache.put(key, r)
                        if (g == gen) fillStremio(r)
                    })
            })
        }
        if (!inAppCache.containsKey(key)) {
            net!!.execute({
                val r = Search.queryAppSearchProviders(a, q, 40)
                host!!
                    .handler()!!
                    .post({
                        if (closed) return@post
                        inAppCache.put(key, r)
                        if (g == gen) render()
                    })
            })
        }
    }

    fun fillTitles(ts: List<Search.Title?>?) {
        if (titleRow == null) return
        if (ts!!.isEmpty()) {
            titleStatus(I18n.resourceString(a, R.string.text_no_movies_or_shows_found))
            return
        }
        val cards = ArrayList<View?>()
        for (t in ts) cards.add(titleCard(t!!))
        setItems(titleRow!!, cards)
        val sh = stremioCache.get(q().toLowerCase())
        if (sh != null) fillStremio(sh)
    }

    fun fillStremio(ts: List<Search.Title?>?) {
        if (TAB_ALL != activeTab && TAB_TITLES != activeTab) return
        val listed = HashSet<String?>()
        val jw = cache.get(q().toLowerCase())
        if (jw != null) for (t in jw) if (!t!!.imdb!!.isEmpty()) listed.add(t.imdb)
        val cards = ArrayList<View?>()
        for (t in ts!!) if (!listed.contains(t!!.imdb)) cards.add(titleCard(t))
        if (cards.isEmpty()) return
        if (stremioRow == null) {
            val names = ArrayList<String?>()
            for (p in Suggestions.stremioApps(a)) names.add(p!!.name)
            if (names.isEmpty()) names.add(Suggestions.stremioApp(a)!!.name)
            stremioRow =
                addRow(
                    I18n.resourceString(
                        a,
                        R.string.search_available_on,
                        android.text.TextUtils.join(" \u00b7 ", names),
                    ),
                    cards,
                    dp(162f),
                )
        } else {
            setItems(stremioRow!!, cards)
        }
    }

    // ---------------------------------------------------------------- cards

    fun inAppCard(r: Search.InAppResult): View {
        val w = if (r.landscape) dp(166f) else dp(86f)
        val h = if (r.landscape) dp(94f) else dp(129f)
        val art = FrameLayout(a!!)
        art.setBackgroundColor(0x22FFFFFF)
        val poster = ImageView(a)
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP)
        art.addView(poster, match())
        val fallback = text(11.5f, Ui.font(a, "semibold"), 0.85f)
        fallback.setText(r.title)
        fallback.setGravity(Gravity.CENTER)
        fallback.setPadding(dp(6f), 0, dp(6f), 0)
        art.addView(fallback, match())
        if (!r.art!!.isEmpty()) load(poster, r.art, w, fallback)
        val label = r.title!! + (if (!r.subtitle!!.isEmpty()) "\n" + r.subtitle!! else "")
        val cell =
            if (r.landscape) twoLineCell(art, w, h, r.title, r.subtitle, dp(10f))
            else cell(art, w, h, label, dp(10f))
        cell.setOnClickListener({ v ->
            Search.remember(a, q())
            if (Search.openInAppResult(a, r)) host!!.onExternalLaunched()
        })
        return cell
    }

    fun twoLineCell(
        art: View?,
        w: Int,
        h: Int,
        title: String?,
        subtitle: String?,
        radius: Int,
    ): View {
        return SearchUi.result(art!!, w, h, radius, title, subtitle, false)
    }

    fun appCard(e: MainActivity.AppEntry): View {
        val sz = dp(60f)
        val rad = dp(14f)
        val art = FrameLayout(a!!)
        art.setBackgroundColor(if (e.color != 0) e.color else -0xe5e3de)
        val iv = ImageView(a)
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP)
        val d = if (e.icon != null) e.icon else e.banner
        iv.setImageDrawable(d)
        art.addView(iv, match())
        val cell = cell(art, sz, sz, e.label, rad, true)
        cell.setOnClickListener({ v ->
            Search.remember(a, q())
            host!!.launchApp(v, e)
        })
        return cell
    }

    fun actionCard(label: String?, glyph: String?, run: Runnable?): View {
        val sz = dp(60f)
        val rad = dp(14f)
        val art = ImageView(a)
        art.setScaleType(ImageView.ScaleType.CENTER)
        art.setImageBitmap(Glyphs.get(glyph, dp(24f), -0xb0b0a))
        val bg =
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x38FFFFFF, 0x18FFFFFF))
        bg.setCornerRadius(rad.toFloat())
        bg.setStroke(Math.max(1, dp(0.8f)), 0x26FFFFFF)
        art.setBackground(bg)
        val cell = cell(art, sz, sz, label, rad, true)
        cell.setOnClickListener({ v ->
            Search.remember(a, q())
            run!!.run()
        })
        return cell
    }

    fun titleCard(t: Search.Title): View {
        val w = dp(86f)
        val h = dp(129f)
        val art = FrameLayout(a!!)
        art.setBackgroundColor(0x22FFFFFF)
        val poster = ImageView(a)
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP)
        art.addView(poster, match())
        val fallback = text(11.5f, Ui.font(a, "semibold"), 0.85f)
        fallback.setText(t.title)
        fallback.setGravity(Gravity.CENTER)
        fallback.setPadding(dp(6f), 0, dp(6f), 0)
        art.addView(fallback, match())
        val logos = LinearLayout(a)
        logos.setOrientation(LinearLayout.HORIZONTAL)
        logos.setPadding(dp(4f), 0, 0, dp(4f))
        var n = 0
        for (o in t.offers) {
            if (o!!.icon!!.isEmpty() || n >= 3) continue
            val li = ImageView(a)
            li.setScaleType(ImageView.ScaleType.FIT_CENTER)
            round(li, dp(4f))
            val llp = LinearLayout.LayoutParams(dp(18f), dp(18f))
            llp.rightMargin = dp(3f)
            logos.addView(li, llp)
            load(li, o.icon, dp(18f), null)
            n++
        }
        art.addView(
            logos,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            ),
        )
        if (!t.poster!!.isEmpty()) load(poster, t.poster, w, fallback)
        val cell =
            cell(
                art,
                w,
                h,
                t.title!! + (if (t.year!!.isEmpty()) "" else "  ·  " + t.year!!),
                dp(10f),
                false,
            )
        cell.setOnClickListener({ v -> showSheet(t, v) })
        return cell
    }

    @JvmOverloads
    fun cell(
        art: View?,
        w: Int,
        h: Int,
        label: String?,
        radius: Int,
        centerLabel: Boolean = false,
    ): View {
        return SearchUi.result(art!!, w, h, radius, label, null, centerLabel)
    }

    fun chip(label: String?, click: Runnable?): View {
        val t = SearchUi.chip(a!!, label!!, false)
        t.setOnClickListener({ v -> click!!.run() })
        t.setLayoutParams(LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28f)))
        return t
    }

    fun round(v: View, r: Int) {
        v.setOutlineProvider(
            object : ViewOutlineProvider() {
                public override fun getOutline(view: View?, o: Outline?) {
                    o!!.setRoundRect(0, 0, view!!.getWidth(), view.getHeight(), r.toFloat())
                }
            }
        )
        v.setClipToOutline(true)
    }

    fun load(iv: ImageView, url: String?, width: Int, hideWhenLoaded: View?) {
        iv.setTag(url)
        val mem = bitmaps.get(url)
        if (mem != null) {
            iv.setImageBitmap(mem)
            if (hideWhenLoaded != null) hideWhenLoaded.setVisibility(View.GONE)
            return
        }
        img!!.execute({
            if (closed || url != iv.getTag()) return@execute
            val b =
                if (url!!.startsWith(Search.APP_ICON))
                    appIcon(url.substring(Search.APP_ICON.length), Math.max(64, width))
                else Suggestions.image(a, url, "", Math.max(64, width))
            if (b == null) return@execute
            host!!
                .handler()!!
                .post({
                    if (closed) return@post
                    bitmaps.put(url, b)
                    if (url == iv.getTag()) {
                        iv.setImageBitmap(b)
                        iv.setAlpha(0f)
                        iv.animate()!!.alpha(1f).setDuration(160).start()
                        if (hideWhenLoaded != null) hideWhenLoaded.setVisibility(View.GONE)
                    }
                })
        })
    }

    fun appIcon(pkg: String?, size: Int): Bitmap? {
        try {
            val d = a!!.getPackageManager()!!.getApplicationIcon(pkg!!)
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, size, size)
            d.draw(android.graphics.Canvas(b))
            return b
        } catch (e: Exception) {
            return null
        }
    }

    // ---------------------------------------------------------------- Searchable Apps filter sheet

    fun showSourcesSheet(from: View?) {
        closeSheet()
        sheetReturn = from
        val s = FrameLayout(a!!)
        s.setClickable(true)
        s.setBackgroundColor(0x70000000)
        s.setElevation(dp(36f).toFloat())
        s.setOnClickListener({ v -> closeSheet() })
        s.setFocusable(false)

        val panelW = Math.min(dp(560f), host!!.screenW() - dp(96f))
        val panelH = Math.min(dp(420f), host.screenH() - dp(72f))
        val card = LinearLayout(a)
        card.setOrientation(LinearLayout.VERTICAL)
        card.setClickable(true)
        card.setFocusable(false)
        card.setBackgroundColor(-0xfe8e6de)
        card.setOutlineProvider(roundedOutline(floatArrayOf(dp(22f).toFloat())))
        card.setClipToOutline(true)
        card.setElevation(dp(30f).toFloat())

        val hdr = LinearLayout(a)
        hdr.setOrientation(LinearLayout.HORIZONTAL)
        hdr.setGravity(Gravity.CENTER_VERTICAL)
        hdr.setPadding(dp(22f), dp(16f), dp(18f), dp(12f))

        val title = text(16f, Ui.font(a, "semibold"), 1f)
        title.setText(I18n.resourceString(a, R.string.search_sources_title))
        title.setTextColor(-0x1)
        title.setShadowLayer(0f, 0f, 0f, 0)
        hdr.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val resetBtn =
            chip(
                I18n.resourceString(a, R.string.search_reset_defaults),
                {
                    Search.resetSearchAppPreferences(a)
                    searchableApps = Search.discoverSearchableApps(a)
                    inAppCache.clear()
                    showSourcesSheet(from)
                    changed()
                },
            )
        hdr.addView(resetBtn)
        card.addView(hdr)

        val sub = text(11.5f, Ui.font(a, "regular"), 0.7f)
        sub.setText(I18n.resourceString(a, R.string.search_sources_subtitle))
        sub.setShadowLayer(0f, 0f, 0f, 0)
        sub.setPadding(dp(22f), 0, dp(22f), dp(10f))
        card.addView(sub)

        val div = View(a)
        div.setBackgroundColor(0x1FFFFFFF)
        card.addView(div, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        val sv = ScrollView(a)
        sv.setVerticalScrollBarEnabled(false)
        val rows = LinearLayout(a)
        rows.setOrientation(LinearLayout.VERTICAL)
        rows.setPadding(dp(16f), dp(10f), dp(16f), dp(16f))

        val allApps = Search.discoverAllSearchableApps(a)
        var firstRowView: View? = null
        for (entry in allApps) {
            val meta =
                (I18n.resourceString(
                    a,
                    if (entry!!.hasApi) R.string.settings_in_app_tab_api
                    else R.string.search_app_shortcut,
                ) + " · " + entry.pkg)
            val row =
                PreferenceItem(
                    a,
                    entry.label!!,
                    meta,
                    Search.isSearchAppEnabled(a, entry.pkg),
                    PreferenceItem.Style.CHOICE,
                )
            row.setOnClickListener({ v ->
                val next = !Search.isSearchAppEnabled(a, entry.pkg)
                Search.setSearchAppEnabled(a, entry.pkg, next)
                searchableApps = Search.discoverSearchableApps(a)
                inAppCache.clear()
                row.update(meta, next)
                if (q().length >= 2) changed()
            })

            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.bottomMargin = dp(6f)
            rows.addView(row, rlp)
            if (firstRowView == null) firstRowView = row
        }
        if (allApps.isEmpty()) {
            val none = text(13f, Ui.font(a, "regular"), 0.65f)
            none.setText(I18n.resourceString(a, R.string.search_no_searchable_apps_tv))
            none.setPadding(dp(8f), dp(16f), dp(8f), dp(16f))
            rows.addView(none)
        }
        sv.addView(rows)
        card.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        s.addView(card, FrameLayout.LayoutParams(panelW, panelH, Gravity.CENTER))
        layer!!.addView(s, match())
        sheet = s
        s.setAlpha(0f)
        card.setScaleX(0.95f)
        card.setScaleY(0.95f)
        s.animate()!!.alpha(1f).setDuration(180).start()
        card
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(200)
            .setInterpolator(MainActivity.LIFT)
            .start()
        if (firstRowView != null) firstRowView.requestFocus() else resetBtn.requestFocus()
    }

    // ---------------------------------------------------------------- How to Watch sheet

    fun showSheet(t: Search.Title, from: View?) {
        Search.remember(a, q())
        sheetReturn = from
        val s = FrameLayout(a!!)
        s.setClickable(true)
        s.setBackgroundColor(0x66000000)
        s.setElevation(dp(36f).toFloat())
        s.setOnClickListener({ v -> closeSheet() })
        s.setFocusable(false)

        val panelW = Math.min(dp(780f), Math.max(dp(520f), host!!.screenW() - dp(72f)))
        val panelH = Math.min(dp(448f), Math.max(dp(340f), host.screenH() - dp(60f)))
        val card = FrameLayout(a)
        card.setClickable(true)
        card.setFocusable(false)
        card.setBackgroundColor(-0xebe9e2)
        card.setOutlineProvider(roundedOutline(floatArrayOf(dp(24f).toFloat())))
        card.setClipToOutline(true)
        card.setElevation(dp(30f).toFloat())

        val back = ImageView(a)
        back.setScaleType(ImageView.ScaleType.CENTER_CROP)
        card.addView(back, match())
        val scrim = View(a)
        scrim.setBackground(
            GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(-0xfedebe4, -0x33edebe4, 0x4412141C),
            )
        )
        card.addView(scrim, match())
        val art = if (!t.backdrop!!.isEmpty()) t.backdrop else t.poster
        if (!art!!.isEmpty()) load(back, art, Math.min(1280, panelW), null)

        val col = LinearLayout(a)
        col.setOrientation(LinearLayout.VERTICAL)
        col.setClipChildren(false)
        col.setPadding(dp(30f), dp(28f), dp(30f), dp(24f))
        val title = text(28f, Ui.font(a, "display"), 1f)
        title.setText(t.title)
        title.setMaxLines(2)
        title.setEllipsize(TextUtils.TruncateAt.END)
        col.addView(title, LinearLayout.LayoutParams(dp(480f), ViewGroup.LayoutParams.WRAP_CONTENT))
        val meta = ArrayList<String?>()
        if (!t.year!!.isEmpty()) meta.add(t.year)
        meta.add(
            if (t.type == "tv") I18n.resourceString(a, R.string.text_series)
            else I18n.resourceString(a, R.string.text_movie)
        )
        if (!t.genres!!.isEmpty()) meta.add(t.genres)
        if (t.rating > 0) meta.add(String.format(java.util.Locale.US, "IMDb %.1f", t.rating))
        val m = text(13f, Ui.font(a, "medium"), 0.78f)
        m.setText(android.text.TextUtils.join("  \u00b7  ", meta))
        val mlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        mlp.topMargin = dp(6f)
        col.addView(m, mlp)
        if (!t.overview!!.isEmpty()) {
            val o = text(13.5f, Ui.font(a, "regular"), 0.85f)
            o.setText(t.overview)
            o.setMaxLines(3)
            o.setEllipsize(TextUtils.TruncateAt.END)
            o.setLineSpacing(0f, 1.15f)
            val olp = LinearLayout.LayoutParams(dp(430f), ViewGroup.LayoutParams.WRAP_CONTENT)
            olp.topMargin = dp(10f)
            col.addView(o, olp)
        }
        val how = text(12f, Ui.font(a, "semibold"), 0.72f)
        how.setText(I18n.resourceString(a, R.string.text_how_to_watch))
        how.setLetterSpacing(0.06f)
        val hlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        hlp.topMargin = dp(18f)
        hlp.bottomMargin = dp(8f)
        col.addView(how, hlp)
        val buttons = ArrayList<View?>()
        for (o in t.offers) {
            if (buttons.size >= 4) break
            val b = offerButton(t, o!!)
            val blp = LinearLayout.LayoutParams(dp(360f), dp(38f))
            blp.bottomMargin = dp(8f)
            col.addView(b, blp)
            buttons.add(b)
        }
        if (buttons.isEmpty()) {
            val none = text(14f, Ui.font(a, "regular"), 0.7f)
            none.setText(I18n.resourceString(a, R.string.text_not_streaming_right_now))
            col.addView(none)
        }
        card.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val border = View(a)
        val bdr = GradientDrawable()
        bdr.setCornerRadius(dp(24f).toFloat())
        bdr.setColor(Color.TRANSPARENT)
        bdr.setStroke(Math.max(1, dp(1f)), 0x33FFFFFF)
        border.setBackground(bdr)
        card.addView(border, match())

        s.addView(card, FrameLayout.LayoutParams(panelW, panelH, Gravity.CENTER))
        layer!!.addView(s, match())
        sheet = s
        s.setAlpha(0f)
        card.setScaleX(0.95f)
        card.setScaleY(0.95f)
        s.animate()!!.alpha(1f).setDuration(200).start()
        card
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(210)
            .setInterpolator(MainActivity.LIFT)
            .start()
        if (!buttons.isEmpty()) buttons.get(0)!!.requestFocus() else s.setFocusable(true)
        if (buttons.isEmpty()) s.requestFocus()
    }

    fun offerButton(t: Search.Title?, o: Search.Offer): View {
        val b = LinearLayout(a)
        b.setOrientation(LinearLayout.HORIZONTAL)
        b.setGravity(Gravity.CENTER_VERTICAL)
        b.setFocusable(true)
        b.setClickable(true)
        b.setPadding(dp(8f), 0, dp(16f), 0)
        val bg = GradientDrawable()
        bg.setCornerRadius(dp(20f).toFloat())
        bg.setColor(0x33FFFFFF)
        b.setBackground(bg)
        val logo = ImageView(a)
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER)
        round(logo, dp(6f))
        val llp = LinearLayout.LayoutParams(dp(26f), dp(26f))
        llp.rightMargin = dp(10f)
        b.addView(logo, llp)
        if (!o.icon!!.isEmpty()) load(logo, o.icon, dp(26f), null)
        else logo.setImageBitmap(Glyphs.get("present", dp(26f), Color.WHITE))
        val name = text(15f, Ui.font(a, "semibold"), 1f)
        name.setShadowLayer(0f, 0f, 0f, 0)
        name.setSingleLine(true)
        name.setEllipsize(TextUtils.TruncateAt.END)
        val have = o.installed()
        name.setText(
            I18n.resourceString(
                a,
                if (have) R.string.search_open_in else R.string.search_get_app,
                o.service,
            )
        )
        b.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val kind = text(12f, Ui.font(a, "medium"), 0.7f)
        kind.setShadowLayer(0f, 0f, 0f, 0)
        val notInstalled = I18n.resourceString(a, R.string.text_not_installed)
        val kindLabel = o.label(a)
        kind.setText(
            if (have) kindLabel
            else if (kindLabel!!.isEmpty()) notInstalled
            else kindLabel + "  \u00b7  " + notInstalled
        )
        b.addView(kind)
        b.setOnFocusChangeListener({ v, has ->
            bg.setColor(if (has) Color.WHITE else 0x33FFFFFF)
            name.setTextColor(if (has) -0xeeeeec else Color.WHITE)
            kind.setTextColor(if (has) -0xeeeeec else Color.WHITE)
            v!!
                .animate()!!
                .scaleX(if (has) 1.05f else 1f)
                .scaleY(if (has) 1.05f else 1f)
                .setDuration(180)
                .setInterpolator(MainActivity.LIFT)
                .start()
        })
        b.setPivotX(0f)
        b.setOnClickListener({ v ->
            if (o.installed()) {
                host!!.noteLaunched(o.pkg)
                Search.open(a, t, o)
                host.onExternalLaunched()
            } else {
                Search.get(a, o)
                host!!.onExternalLaunched()
            }
        })
        return b
    }

    fun closeSheet() {
        val s = sheet
        sheet = null
        if (s == null) return
        s.animate()!!.alpha(0f).setDuration(180).withEndAction({ layer!!.removeView(s) }).start()
        if (sheetReturn != null && sheetReturn!!.isAttachedToWindow()) sheetReturn!!.requestFocus()
        else queryPill!!.requestFocus()
    }

    // ---------------------------------------------------------------- keys and lifecycle

    fun dispatch(ev: KeyEvent): Boolean {
        val k = ev.getKeyCode()
        val down = ev.getAction() == KeyEvent.ACTION_DOWN
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (!down) {
                if (sheet != null) {
                    closeSheet()
                } else if (queryEdit!!.isFocused()) {
                    hideSoftKeyboard()
                    queryPill!!.requestFocus()
                } else {
                    host!!.closeSearch()
                }
            }
            return true
        }
        if (sheet != null) {
            return false
        }
        if (k == KeyEvent.KEYCODE_SEARCH || k == KeyEvent.KEYCODE_VOICE_ASSIST) {
            if (!down && ev.getRepeatCount() == 0) {
                if (mic != null) mic!!.requestFocus()
                hideSoftKeyboard()
                listen()
            }
            return true
        }
        val f = a!!.getCurrentFocus()
        if (f == null || !isInside(f, layer)) {
            if (
                (down &&
                    ((k == KeyEvent.KEYCODE_DPAD_UP ||
                        k == KeyEvent.KEYCODE_DPAD_DOWN ||
                        k == KeyEvent.KEYCODE_DPAD_LEFT ||
                        k == KeyEvent.KEYCODE_DPAD_RIGHT ||
                        k == KeyEvent.KEYCODE_DPAD_CENTER)))
            ) {
                queryPill!!.requestFocus()
                return true
            }
        }

        // While actively editing inside the soft keyboard
        if (f === queryEdit) {
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    hideSoftKeyboard()
                    val target = firstTabOrResult()
                    if (target != null) target.requestFocus() else queryPill!!.requestFocus()
                }
                return true
            }
            return false
        }

        // Focused on the clickable search box pill (keyboard closed)
        if (f === queryPill) {
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                if (!down) openSoftKeyboard()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    val target = firstTabOrResult()
                    if (target != null) target.requestFocus()
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_LEFT) {
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) {
                    val next =
                        if (clearBtn!!.getVisibility() == View.VISIBLE) clearBtn
                        else (if (mic != null) mic else sourcesBtn)
                    next!!.requestFocus()
                }
                return true
            }
        }

        // Hardware keyboard typing while focus is elsewhere appends to queryEdit
        if (k == KeyEvent.KEYCODE_DEL) {
            if (down) backspace()
            return true
        }
        if (down && k != KeyEvent.KEYCODE_DPAD_CENTER && k != KeyEvent.KEYCODE_ENTER) {
            val ch = ev.getUnicodeChar()
            if (ch > 0 && !Character.isISOControl(ch)) {
                type((ch.toChar()).toString())
                return true
            }
        }

        if (f === clearBtn || f === mic || f === sourcesBtn) {
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    val target = firstTabOrResult()
                    if (target != null) target.requestFocus()
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) return true
        }

        if (f != null && f.getParent() === tabRow) {
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) queryPill!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    val first = firstResult()
                    if (first != null) first.requestFocus()
                }
                return true
            }
        }

        if (
            k == KeyEvent.KEYCODE_DPAD_UP &&
                f != null &&
                isInside(f, list) &&
                f.getParent() === firstRow()
        ) {
            if (down) {
                if (tabScroll!!.getVisibility() == View.VISIBLE && tabRow!!.getChildCount() > 0) {
                    tabRow.getChildAt(0)!!.requestFocus()
                } else {
                    queryPill!!.requestFocus()
                }
            }
            return true
        }
        return false
    }

    fun firstRow(): LinearLayout? {
        for (i in 0 until list!!.getChildCount()) {
            val c = list.getChildAt(i)
            if (c is HorizontalScrollView) {
                val row = (c as HorizontalScrollView).getChildAt(0) as LinearLayout?
                if (row!!.getChildCount() > 0 && row.getChildAt(0)!!.isFocusable()) return row
            }
        }
        return null
    }

    fun firstResult(): View? {
        val r = firstRow()
        return if (r == null) null else r.getChildAt(0)
    }

    fun close() {
        hideSoftKeyboard()
        host!!.closeSearch()
    }

    fun release() {
        closed = true
        hideSoftKeyboard()
        if (recognizer != null) {
            recognizer!!.destroy()
            recognizer = null
        }
        host!!.handler()!!.removeCallbacks(fetch)
        Search.cancel()
        net!!.shutdownNow()
        img!!.shutdownNow()
        bitmaps.evictAll()
    }

    companion object {

        val REQ_VOICE = 7301
        val REQ_MIC = 7302
        val DEBOUNCE_MS: Long = 350

        val TAB_ALL = "all"
        val TAB_TITLES = "titles"

        fun mergeKeywords(
            resources: Array<android.content.res.Resources?>,
            resourceId: Int,
        ): String? {
            val values = java.util.LinkedHashSet<String?>()
            for (resource in resources) {
                val value = resource!!.getString(resourceId)
                if (!value.isEmpty()) values.add(value)
            }
            return android.text.TextUtils.join(" ", values)
        }

        fun isInside(v: View?, parent: View?): Boolean {
            var p: Any? = v
            while (p is View) {
                if (p === parent) return true
                p = (p as View).getParent()
            }
            return false
        }
    }
}
