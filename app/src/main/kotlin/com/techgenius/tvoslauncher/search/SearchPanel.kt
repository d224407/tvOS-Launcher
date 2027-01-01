package com.techgenius.tvoslauncher.search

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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.home.addBlurredBackdrop
import com.techgenius.tvoslauncher.home.closeSearch
import com.techgenius.tvoslauncher.home.launchAnimated
import com.techgenius.tvoslauncher.home.noteLaunched
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.home.roundedOutline
import com.techgenius.tvoslauncher.home.showControlCenter
import com.techgenius.tvoslauncher.home.showProfilePicker
import com.techgenius.tvoslauncher.home.showWeather
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.home.toast
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.scene.SearchUi
import com.techgenius.tvoslauncher.search.Search.InAppResult
import com.techgenius.tvoslauncher.settings.refreshAll
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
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

    internal var keywordResources: Array<android.content.res.Resources?>? = null
    internal val keywordCache = java.util.HashMap<Int?, String?>()

    /**
     * Allows SearchPanel to run inside MainActivity OR inside SearchOverlayActivity over any app.
     */
    interface Host {
        fun handler(): Handler?

        fun screenW(): Int

        fun screenH(): Int

        fun unit(): Float

        fun glassSource(): LiquidGlass.Backdrop?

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

        public override fun glassSource(): LiquidGlass.Backdrop? {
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
            LiquidGlass(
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
                setQuery(t.lowercase())
            }
        }

        public override fun onResults(b: Bundle?) {
            val t = first(b)
            if (closed) return
            stopped()
            if (!t.isEmpty()) setQuery(t.lowercase())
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
