package com.techgenius.tvoslauncher

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

/**
 * Couch-TV style "Home settings" screen (matching docs/screens/home-settings.jpg):
 * - Blurred scene backdrop with dark glass tint
 * - Left sidebar ("Home settings") with icon pills: Language, Location, Weather, Look and scenes,
 *   Apps, People, Quick buttons, About
 * - Right main pane with section header, rounded glass rows, scene thumbnails, green circular
 *   checkboxes, in-place hold-OK scene reordering, and bottom hint bar.
 */
class SettingsActivity : androidx.activity.ComponentActivity() {

    private var screen: SettingsUi? = null
    private var sideList: LinearLayout? = null
    private var scroller: ScrollView? = null
    private var list: LinearLayout? = null

    private val refreshers = ArrayList<Runnable?>()
    private val sideRowViews = HashMap<String?, SidebarItem?>()
    private var pendingSidebarRebuildScheduled = false
    private val pendingSidebarRebuild = Runnable {
        pendingSidebarRebuildScheduled = false
        if (!isFinishing()) {
            rebuildMainRows()
        }
    }

    private var currentSection: String? = LOOK_SCENES
    private var inRows = false
    private var rebuilding = false
    private var liftedSceneId: String? = null
    private var showingHiddenApps = false
    private var activeSubMenu: String? = null
    private val subMenuStack = ArrayList<String?>()
    private val subMenuParentFocusIdx = ArrayList<Int?>()
    private var cytAutoContinueToDebloat = false
    private var cytModelFilterQuery: String? = ""
    private var cytAllModelsPage = 0
    private var cytScannedMatches: List<CleanYourTv.ModelMatch?>? = null
    private var cytScannedCount = 0
    private var cytScanningApps = false
    private var cytChecklistItems: List<CleanYourTv.DebloatItem?>? = null
    private var cytChecklistSlug: String? = ""
    private var cytChecklistLoading = false
    private var cytChecklistIsGoogleTv = false
    private var cytChecklistWifiOwnedBySetupwraith = false
    private var cytCachedInstalledPkgs: Set<String?> = HashSet<String?>()
    private var cytCachedEnabledPkgs: MutableSet<String?> = HashSet<String?>()
    private var cytLaunchersSyncedAdb = false
    private var cytManualItems: List<CleanYourTv.DebloatItem?>? = null
    private var cytManualLoading = false
    private var cytManualFilterQuery: String? = ""
    private var cytManualPage = 0

    private val focusedRowIndex: Int
        get() {
            var count = 0
            for (i in 0 until list!!.getChildCount()) {
                val child = list!!.getChildAt(i)
                if (child!!.isFocusable()) {
                    if (child.hasFocus() || child.isFocused()) return count
                    count++
                }
            }
            return 0
        }

    @Volatile private var advPermSummary: String? = null
    @Volatile private var advCytDownloadSummary: String? = null
    @Volatile private var advCytModelSummary: String? = null
    @Volatile private var advLaunchersSummary: String? = null
    @Volatile private var advDebloatSummary: String? = null
    @Volatile private var advSavedSummary: String? = null
    @Volatile private var advSummariesLoading: Boolean = false

    private var checkingLatestRelease = false

    private fun resolvePageExtra(pg: String?): String {
        if (pg == null || pg.isEmpty()) return LOOK_SCENES
        if (
            INPUTS == pg ||
                "cp".equals(pg, ignoreCase = true) ||
                "control_panel".equals(pg, ignoreCase = true)
        ) {
            return CONTROL_PANEL
        } else if (LOCATION == pg || WEATHER == pg || "weather".equals(pg, ignoreCase = true)) {
            return WEATHER
        } else if (
            SHELF == pg ||
                PRESENT == pg ||
                WATCHING == pg ||
                HOME == pg ||
                PERMS == pg ||
                "quick".equals(pg, ignoreCase = true)
        ) {
            return QUICK
        } else if ("look".equals(pg, ignoreCase = true) || "scenes".equals(pg, ignoreCase = true)) {
            return LOOK_SCENES
        } else if (
            "bm".equals(pg, ignoreCase = true) || "button_mapper".equals(pg, ignoreCase = true)
        ) {
            return BUTTON_MAPPER
        } else if ("advanced".equals(pg, ignoreCase = true)) {
            return ADVANCED
        } else if ("updates".equals(pg, ignoreCase = true)) {
            return UPDATES
        } else if ("about".equals(pg, ignoreCase = true)) {
            return ABOUT
        } else if ("apps".equals(pg, ignoreCase = true)) {
            return APPS
        } else if (
            "profiles".equals(pg, ignoreCase = true) || "people".equals(pg, ignoreCase = true)
        ) {
            return PROFILES
        } else if ("language".equals(pg, ignoreCase = true)) {
            return LANGUAGE
        }
        return pg
    }

    protected override fun attachBaseContext(base: android.content.Context?) {
        super.attachBaseContext(I18n.wrap(base))
    }

    protected override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Clicks.init(this)
        val lang = getIntent().getStringExtra("lang")
        if (lang != null && !lang.isEmpty()) {
            I18n.setLang(this, lang)
        }
        val token = getIntent().getStringExtra("tmdb_token")
        if (token != null && !token.trim({ it <= ' ' }).isEmpty()) {
            Suggestions.prefs(this)!!.edit()!!.putString(
                    Suggestions.K_TOKEN,
                    token.trim({ it <= ' ' }),
                )!!
                .apply()
            Suggestions.changed(this)
            Toast.makeText(
                    this,
                    I18n.resourceString(this@SettingsActivity, R.string.text_tmdb_connected),
                    Toast.LENGTH_SHORT,
                )
                .show()
        }
        val pg = getIntent().getStringExtra("page")
        if (pg != null && !pg.isEmpty()) {
            currentSection = resolvePageExtra(pg)
        }
        buildUi()
        selectSection(currentSection, false, 0)
        val sub = getIntent().getStringExtra("submenu")
        if (sub != null && !sub.isEmpty()) {
            openSubMenu(sub)
        }
        // AndroidView attaches both panes during the first composition.
        sideList!!.post({
            if (isFinishing() || isDestroyed()) return@post
            if (inRows) {
                if (!list!!.hasFocus()) focusFirstRow()
            } else if (!sideList!!.hasFocus()) {
                val row = sideRowViews.get(currentSection)
                if (row != null) row.requestFocus()
            }
        })
        val scrollY = getIntent().getIntExtra("scroll_y", 0)
        if (scrollY > 0 && scroller != null) {
            scroller!!.postDelayed({ scroller!!.scrollTo(0, u(scrollY.toFloat())) }, 200)
        }
    }

    protected override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val lang = intent.getStringExtra("lang")
        if (lang != null && !lang.isEmpty()) {
            I18n.setLang(this, lang)
            updateSidebarTranslations()
        }
        val pg = intent.getStringExtra("page")
        if (pg != null && !pg.isEmpty()) {
            val resolved = resolvePageExtra(pg)
            val keepIfSame = intent.getBooleanExtra("keep_if_same", false)
            if (keepIfSame && resolved == currentSection && activeSubMenu == null) {
                refreshAll()
                if (ADVANCED == currentSection) {
                    loadAdvancedSummariesAsync()
                }
            } else {
                activeSubMenu = null
                subMenuStack.clear()
                subMenuParentFocusIdx.clear()
                selectSection(resolved, false, 0)
            }
        }
        val sub = intent.getStringExtra("submenu")
        if (sub != null && !sub.isEmpty()) {
            openSubMenu(sub)
        }
        val scrollY = intent.getIntExtra("scroll_y", 0)
        if (scrollY > 0 && scroller != null) {
            scroller!!.postDelayed({ scroller!!.scrollTo(0, u(scrollY.toFloat())) }, 200)
        }
    }

    /** Forward arrow that points the right way for the reading direction. */
    private fun chev(): String {
        return if (I18n.isRtl(this)) "\u2039" else "\u203a"
    }

    private fun u(dp: Float): Int {
        return Ui.px(this, dp)
    }

    private fun sectionTitle(sec: String): String? {
        when (sec) {
            LOOK_SCENES ->
                return I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_appearance_and_scenes,
                )
            LOCATION,
            WEATHER ->
                return I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_weather_and_location,
                )
            APPS -> return I18n.resourceString(this@SettingsActivity, R.string.text_apps_825c0a)
            PROFILES ->
                return I18n.resourceString(this@SettingsActivity, R.string.text_people_3a2eb8)
            CONTROL_PANEL ->
                return I18n.resourceString(this@SettingsActivity, R.string.text_control_panel)
            BUTTON_MAPPER ->
                return I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_button_mapper_bed8af,
                )
            QUICK -> return I18n.resourceString(this@SettingsActivity, R.string.text_quick_settings)
            LANGUAGE -> return I18n.resourceString(this@SettingsActivity, R.string.text_language)
            ADVANCED ->
                return I18n.resourceString(this@SettingsActivity, R.string.text_advanced_e7d42a)
            UPDATES ->
                return I18n.resourceString(this@SettingsActivity, R.string.text_updates_3c957c)
            ABOUT -> return I18n.resourceString(this@SettingsActivity, R.string.text_about)
            else -> return sec
        }
    }

    private fun buildUi() {
        getWindow().setBackgroundDrawable(null)
        screen = SettingsUi(this)
        screen!!.title = I18n.resourceString(this, R.string.text_home_settings_2f49b8)
        val bgView = ImageView(this)
        bgView.setScaleType(ImageView.ScaleType.CENTER_CROP)
        bindSettingsBackdropAsync(bgView)
        sideList = LinearLayout(this)
        sideList!!.setOrientation(LinearLayout.VERTICAL)
        sideList!!.setPaddingRelative(u(8f), u(4f), u(8f), u(8f))
        buildSidebarRows()

        scroller = ScrollView(this)
        scroller!!.setVerticalScrollBarEnabled(false)
        scroller!!.setOverScrollMode(View.OVER_SCROLL_NEVER)
        scroller!!.setClipChildren(true)
        scroller!!.setClipToPadding(true)
        scroller!!.setPaddingRelative(0, 0, 0, 0)

        list = LinearLayout(this)
        list!!.setOrientation(LinearLayout.VERTICAL)
        list!!.setClipChildren(false)
        list!!.setClipToPadding(false)
        list!!.setPaddingRelative(u(18f), u(8f), u(18f), u(28f))
        scroller!!.addView(
            list,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        screen!!.install(bgView, sideList!!, scroller!!)
    }

    private fun bindSettingsBackdropAsync(bgView: ImageView?) {
        val enabled = Scenes.getEnabledSceneIds(this)
        val sceneId = if (enabled.isEmpty()) "night" else enabled.get(0)
        val key = sceneId + ":" + (if (Scenes.isCustomId(sceneId)) "custom" else "asset")
        val cached = sCachedBackdropBmp
        if (cached != null && !cached.isRecycled() && key == sCachedBackdropKey) {
            bgView!!.setImageDrawable(BitmapDrawable(getResources(), cached))
            return
        }
        if (cached != null && !cached.isRecycled()) {
            bgView!!.setImageDrawable(BitmapDrawable(getResources(), cached))
        }
        THUMB_EXEC.execute({
            val blurred = buildSettingsBackdrop(sceneId)
            if (blurred != null) {
                sCachedBackdropBmp = blurred
                sCachedBackdropKey = key
                runOnUiThread({
                    if (!isFinishing()) {
                        bgView!!.setImageDrawable(BitmapDrawable(getResources(), blurred))
                    }
                })
            }
        })
    }

    private fun buildSettingsBackdrop(sceneId: String?): Bitmap? {
        return buildSettingsBackdropStatic(this, sceneId)
    }

    private fun buildSidebarRows() {
        sideList!!.removeAllViews()
        sideRowViews.clear()
        for (i in SIDEBAR_SECTIONS.indices) {
            val secKey = SIDEBAR_SECTIONS[i]!![0]
            val glyphName = SIDEBAR_SECTIONS[i]!![1]

            val row = SidebarItem(this, sectionTitle(secKey!!)!!, glyphName!!)
            row.setOnFocusChangeListener({ v, has ->
                if (rebuilding) return@setOnFocusChangeListener
                if (has) {
                    inRows = false
                    liftedSceneId = null
                    val sectionChanged =
                        secKey != currentSection || showingHiddenApps || activeSubMenu != null
                    if (sectionChanged) {
                        showingHiddenApps = false
                        activeSubMenu = null
                        subMenuStack.clear()
                        subMenuParentFocusIdx.clear()
                        currentSection = secKey
                        screen!!.heading = sectionTitle(currentSection!!)!!
                        scheduleSidebarRebuild()
                    }
                    updateSidebarStyles()
                    updateHintText(false)
                } else {
                    updateSidebarStyles()
                }
            })

            // FORK PATCH (mouse/touch): in touch mode a click never gives the row
            // focus, so the OnFocusChangeListener above doesn't fire and the pane
            // never switches. Select (or reset) the section explicitly here.
            row.setOnClickListener({ v ->
                val sectionChanged =
                    (secKey != currentSection || showingHiddenApps || activeSubMenu != null)
                if (sectionChanged) {
                    showingHiddenApps = false
                    activeSubMenu = null
                    subMenuStack.clear()
                    selectSection(secKey, true, if (ADVANCED == secKey) 1 else 0)
                    updateHintText(false)
                } else {
                    focusFirstRow()
                }
            })

            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.bottomMargin = u(2f)
            sideList!!.addView(row, rlp)

            sideRowViews.put(secKey, row)
        }
    }

    private fun scheduleSidebarRebuild() {
        if (sideList == null) {
            rebuildMainRows()
            return
        }
        sideList!!.removeCallbacks(pendingSidebarRebuild)
        pendingSidebarRebuildScheduled = true
        sideList!!.postDelayed(pendingSidebarRebuild, 140)
    }

    private fun flushPendingSidebarRebuild() {
        if (pendingSidebarRebuildScheduled) {
            if (sideList != null) sideList!!.removeCallbacks(pendingSidebarRebuild)
            pendingSidebarRebuildScheduled = false
            rebuildMainRows()
        }
    }

    private fun updateSidebarStyles() {
        for (entry in sideRowViews.entries) {
            entry.value!!.active = entry.key == currentSection
        }
    }

    private fun updateSidebarTranslations() {
        screen!!.title = I18n.resourceString(this, R.string.text_home_settings_2f49b8)
        for (entry in sideRowViews.entries) {
            val label = sectionTitle(entry.key!!)
            entry.value!!.caption = label!!
            entry.value!!.setContentDescription(label)
        }
    }

    private fun selectSection(sec: String?, focusRightPane: Boolean, rowIdx: Int) {
        if (sideList != null) sideList!!.removeCallbacks(pendingSidebarRebuild)
        pendingSidebarRebuildScheduled = false
        currentSection = sec
        inRows = focusRightPane
        rebuildMainRows()
        updateSidebarStyles()
        if (focusRightPane) {
            focusRowAtIndex(rowIdx)
        } else {
            val sideRow = sideRowViews.get(sec)
            if (sideRow != null) sideRow.requestFocus()
        }
    }

    private fun focusFirstRow() {
        focusRowAtIndex(if (ADVANCED == currentSection && activeSubMenu == null) 1 else 0)
    }

    private fun focusRowAtIndex(targetIdx: Int) {
        flushPendingSidebarRebuild()
        var target: View? = null
        var count = 0
        for (i in 0 until list!!.getChildCount()) {
            val child = list!!.getChildAt(i)
            if (child!!.isFocusable()) {
                if (target == null || count == targetIdx) {
                    target = child
                }
                count++
            }
        }
        if (target != null) {
            inRows = true
            target.requestFocus()
            updateSidebarStyles()
        }
    }

    private fun updateHintText(movableRow: Boolean) {
        if (screen == null) return
        if (liftedSceneId != null) {
            screen!!.hint =
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_up_and_down_to_move_ok_when_done,
                )
        } else if (!inRows) {
            screen!!.hint =
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_up_and_down_to_browse_ok_to_change_back,
                )
        } else if (APPS == currentSection && showingHiddenApps) {
            screen!!.hint =
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_ok_to_open_hold_ok_to_restore_back_to_go,
                )
        } else if (movableRow) {
            screen!!.hint =
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_ok_to_change_hold_ok_to_move_back_to_go,
                )
        } else {
            screen!!.hint =
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_ok_to_change_back_to_go_back,
                )
        }
    }

    private fun showStatusMsg(text: String?) {
        if (screen != null) screen!!.status = text
    }

    fun openSubMenu(id: String?) {
        if (id == null || id.isEmpty()) return
        subMenuStack.add(if (activeSubMenu != null) activeSubMenu else "")
        subMenuParentFocusIdx.add(focusedRowIndex)
        activeSubMenu = id
        inRows = true
        rebuildMainRows()
        focusFirstRow()
    }

    fun closeSubMenu(): Boolean {
        if (showingHiddenApps) {
            showingHiddenApps = false
            rebuildMainRows()
            focusFirstRow()
            return true
        }
        if (activeSubMenu != null) {
            var prev: String? = ""
            var parentIdx = 0
            if (!subMenuStack.isEmpty()) {
                prev = subMenuStack.removeAt(subMenuStack.size - 1)
            }
            if (!subMenuParentFocusIdx.isEmpty()) {
                parentIdx = subMenuParentFocusIdx.removeAt(subMenuParentFocusIdx.size - 1)!!
            }
            activeSubMenu = if ((prev == null || prev.isEmpty())) null else prev
            inRows = true
            rebuildMainRows()
            focusRowAtIndex(parentIdx)
            return true
        }
        return false
    }

    fun openDefaultHomeSubMenu() {
        openSubMenu("default_home")
    }

    fun openSystemLaunchersSubMenu() {
        openSubMenu("cyt_launchers")
    }

    fun openButtonKeySubMenu(keyCode: Int) {
        openSubMenu("bm_key:" + keyCode)
    }

    private fun rebuildMainRows() {
        val wasInRows = inRows
        val prevFocusIdx = focusedRowIndex
        rebuilding = true
        if (sideList != null) {
            sideList!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
        }
        list!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
        list!!.removeAllViews()
        refreshers.clear()
        showStatusMsg(null)
        screen!!.heading = sectionTitle(currentSection!!)!!

        try {
            if (activeSubMenu != null) {
                renderSubMenu(activeSubMenu)
            } else {
                when (currentSection) {
                    LANGUAGE -> pageLanguage()
                    LOCATION,
                    WEATHER -> pageWeather()
                    LOOK_SCENES -> pageLookAndScenes()
                    APPS -> pageApps()
                    PROFILES -> pageProfiles()
                    CONTROL_PANEL -> pageControlPanel()
                    BUTTON_MAPPER -> pageButtonMapper()
                    QUICK -> pageQuickAndHome()
                    ADVANCED -> pageAdvanced()
                    UPDATES -> pageUpdates()
                    ABOUT -> pageAbout()
                    else -> pageAbout()
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w(
                "tvOSLauncher",
                "Settings section build error (" + currentSection + "): " + t,
            )
        }

        list!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
        if (sideList != null) {
            sideList!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
        }
        rebuilding = false
        if (wasInRows) {
            focusRowAtIndex(prevFocusIdx)
        } else {
            scroller!!.scrollTo(0, 0)
        }
        updateHintText(activeSubMenu == null && LOOK_SCENES == currentSection)
    }

    // ================================================================ Section Pages

    fun pageLanguage() {
        val cur = I18n.getLang(this)
        val languages = I18n.languageOptions(this)
        for (i in languages.indices) {
            val idx = i
            val language = languages[i]
            val code = language!!.code
            choiceRow(
                language.title,
                language.description,
                code == cur,
                {
                    val wasRtl = I18n.isRtl(this)
                    I18n.setLang(this, code)
                    if (wasRtl != I18n.isRtl(this)) {
                        // Reading direction changed: rebuild the screen so the whole layout flips.
                        getIntent().putExtra("page", "language")
                        recreate()
                        return@choiceRow
                    }
                    updateSidebarTranslations()
                    selectSection(LANGUAGE, true, idx)
                },
            )
        }
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_changes_the_words_on_the_home_screen_dat,
            )
        )
    }

    fun pageWeather() {
        section(I18n.resourceString(this@SettingsActivity, R.string.text_weather_a5c8c4))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_weather_on_the_home_screen),
            {
                if (Weather.enabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                Weather.prefs(this)!!.edit()!!.putBoolean(
                        Weather.K_ENABLED,
                        !Weather.enabled(this),
                    )!!
                    .apply()
                Weather.changed(this)
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_temperature),
            {
                val u = Weather.units(this)
                if (u == "f") "°F (Fahrenheit)" else "°C (Celsius)"
            },
            {
                val cur = Weather.units(this)
                val next = if ("f" == cur) "c" else "f"
                Weather.prefs(this)!!.edit()!!.putString(Weather.K_UNITS, next)!!.apply()
                Weather.changed(this)
                Weather.refresh(this, true, null)
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_update_every),
            {
                Weather.refreshMinutes(this).toString() +
                    I18n.resourceString(this@SettingsActivity, R.string.text_minutes)
            },
            {
                val cur = Weather.refreshMinutes(this)
                val next = if (cur == 15) 30 else if (cur == 30) 60 else 15
                Weather.prefs(this)!!.edit()!!.putInt(Weather.K_REFRESH, next)!!.apply()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_weather_source),
            { Weather.sourceName(Weather.source(this)!!) },
            { openSubMenu("weather_source") },
        )
        infoRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_weather_from),
            "Open-Meteo",
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_free_forecast_service_no_account_needed,
            ),
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_location_873ca7))
        val city = Weather.place(this)
        val isManual = Weather.manual(this)
        infoRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_current_place),
            if (city!!.isEmpty())
                I18n.resourceString(this@SettingsActivity, R.string.text_automatic_from_internet)
            else city,
            if (isManual) I18n.resourceString(this@SettingsActivity, R.string.text_set_manually)
            else I18n.resourceString(this@SettingsActivity, R.string.text_detected_automatically),
        )

        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_search_for_a_city_or_town),
            { if (isManual) city else chev() },
            Runnable({ this.searchCity() }),
        )

        if (isManual) {
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_use_automatic_location),
                { "" },
                {
                    Weather.setPlace(this, null)
                    Weather.refresh(this, true, Runnable({ this.rebuildMainRows() }))
                    rebuildMainRows()
                    focusRowAtIndex(4)
                },
            )
        }

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_used_for_the_weather_on_the_home_screen,
            )
        )
    }

    /**
     * Exact Couch-TV "Look and scenes" layout (matching docs/screens/home-settings.jpg):
     * - DOCK: Dock resize option (-50% to +50%, default 100%)
     * - LOOK: Night scenes vs Classic
     * - SCENES: Night, Golden hour, Waterline, Fog, Rainforest dawn (with 16:9 thumbnails & green
     *   circular checkmarks)
     * - Each scene stays: 20 seconds
     * - Clock: 12 hour / 24 hour
     * - CLASSIC BACKGROUND: Couch-TV photos & ambient themes
     */
    fun pageLookAndScenes() {
        val scenesLook = Scenes.isScenesLook(this)

        section(I18n.resourceString(this@SettingsActivity, R.string.text_look))
        choiceRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_night_scenes_6b95bc),
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_a_big_glass_clock_scenes_taking_turns,
            ),
            scenesLook,
            {
                Scenes.setLook(this, Scenes.LOOK_SCENES)
                selectSection(LOOK_SCENES, true, 0)
            },
        )
        choiceRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_classic),
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_one_photo_and_a_grid_of_app_banners,
            ),
            !scenesLook,
            {
                Scenes.setLook(this, Scenes.LOOK_CLASSIC)
                selectSection(LOOK_SCENES, true, 1)
            },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_home_screen_widgets))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_home_screen_widget_settings),
            {
                (if (HomeDashboard.isEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)) + "  ›"
            },
            { openSubMenu("home_dashboard") },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_dock))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_dock_size),
            { Scenes.dockScaleLabel(this) },
            { openSubMenu("dock_size") },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_dock_rows),
            { Scenes.dockRowsLabel(this) },
            {
                Scenes.cycleDockRows(this)
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_show_app_names),
            {
                if (Scenes.isDockNamesShown(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                Scenes.setDockNamesShown(this, !Scenes.isDockNamesShown(this))
                refreshAll()
            },
        )

        if (scenesLook) {
            section(I18n.resourceString(this@SettingsActivity, R.string.text_night_scenes_clock))
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_small_clock),
                {
                    if (Scenes.isSmallClockEnabled(this))
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    Scenes.setSmallClockEnabled(this, !Scenes.isSmallClockEnabled(this))
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.settings_show_greeting_line),
                {
                    if (Scenes.isShowGreetingEnabled(this))
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    Scenes.setShowGreetingEnabled(this, !Scenes.isShowGreetingEnabled(this))
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_clock),
                {
                    if (Scenes.isClock24h(this))
                        I18n.resourceString(this@SettingsActivity, R.string.text_24_hour)
                    else I18n.resourceString(this@SettingsActivity, R.string.text_12_hour)
                },
                {
                    Scenes.setClock24h(this, !Scenes.isClock24h(this))
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_clock_font),
                { Scenes.clockStyleLabel(this) },
                {
                    Scenes.cycleClockStyle(this)
                    refreshAll()
                },
            )
            clockColorRow()
            row(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_default_wallpaper_clock_alignment,
                ),
                { Scenes.defaultClockPosLabel(this) },
                {
                    Scenes.cycleDefaultClockPos(this)
                    refreshAll()
                },
            )
            val customSceneOn = CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE)
            if (customSceneOn || Scenes.isAnyCustomSceneEnabled(this)) {
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_custom_wallpaper_clock_alignment,
                    ),
                    { Scenes.customClockPosLabel(this) },
                    {
                        Scenes.cycleCustomClockPos(this)
                        refreshAll()
                    },
                )
            }
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_each_scene_stays),
                { Scenes.getStayIntervalLabel(this) },
                {
                    Scenes.cycleStaySeconds(this)
                    refreshAll()
                },
            )

            section(
                I18n.resourceString(this@SettingsActivity, R.string.text_custom_wallpaper_208136)
            )
            row(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_custom_wallpaper_mode_f2890b,
                ),
                {
                    if (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE))
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    val next = !CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE)
                    CustomMedia.setCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE, next)
                    rebuildMainRows()
                },
            )
            if (customSceneOn) {
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_custom_wallpaper_settings,
                    ),
                    { CustomMedia.getCustomWallpaperModeLabel(this, CustomMedia.SCOPE_SCENE) },
                    { openSubMenu("custom_wall:" + CustomMedia.SCOPE_SCENE) },
                )
            }
            wallpaperQualityRow()
            if (!customSceneOn) {
                section(I18n.resourceString(this@SettingsActivity, R.string.text_scenes))
                val order = Scenes.getSceneOrder(this)
                for (i in order.indices) {
                    val id = order.get(i)
                    if (Scenes.isCustomId(id)) continue
                    val sceneIdx = i
                    val spec = Scenes.byId(id)
                    sceneCheckRow(spec!!, sceneIdx, order)
                }
            }
        } else {
            section(I18n.resourceString(this@SettingsActivity, R.string.text_classic_clock_weather))
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_classic_dock_style),
                {
                    I18n.resourceString(
                        this@SettingsActivity,
                        if (Scenes.isClassicCompactDockEnabled(this))
                            R.string.text_dock_style_compact
                        else R.string.text_dock_style_banners,
                    )
                },
                {
                    Scenes.setClassicCompactDockEnabled(
                        this,
                        !Scenes.isClassicCompactDockEnabled(this),
                    )
                    refreshAll()
                },
            )
            val bigClock = Scenes.isClassicBigClockEnabled(this)
            row(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_big_clock_night_scene_style,
                ),
                {
                    if (bigClock) I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    Scenes.setClassicBigClockEnabled(this, !Scenes.isClassicBigClockEnabled(this))
                    rebuildMainRows()
                },
            )
            if (bigClock) {
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.settings_show_greeting_line,
                    ),
                    {
                        if (Scenes.isShowGreetingEnabled(this))
                            I18n.resourceString(this@SettingsActivity, R.string.status_on)
                        else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                    },
                    {
                        Scenes.setShowGreetingEnabled(this, !Scenes.isShowGreetingEnabled(this))
                        refreshAll()
                    },
                )
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_clock_alignment),
                    { Scenes.classicClockPosLabel(this) },
                    {
                        Scenes.cycleClassicClockPos(this)
                        refreshAll()
                    },
                )
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_clock),
                    {
                        if (Scenes.isClock24h(this))
                            I18n.resourceString(this@SettingsActivity, R.string.text_24_hour)
                        else I18n.resourceString(this@SettingsActivity, R.string.text_12_hour)
                    },
                    {
                        Scenes.setClock24h(this, !Scenes.isClock24h(this))
                        refreshAll()
                    },
                )
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_clock_font),
                    { Scenes.clockStyleLabel(this) },
                    {
                        Scenes.cycleClockStyle(this)
                        refreshAll()
                    },
                )
                clockColorRow()
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_top_right_weather_shortcut,
                    ),
                    {
                        if (SceneHome.isWeatherShortcutEnabled(this))
                            I18n.resourceString(this@SettingsActivity, R.string.status_on)
                        else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                    },
                    {
                        SceneHome.setWeatherShortcutEnabled(
                            this,
                            !SceneHome.isWeatherShortcutEnabled(this),
                        )
                        refreshAll()
                    },
                )
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_top_right_search_shortcut,
                    ),
                    {
                        if (SceneHome.isSearchShortcutEnabled(this))
                            I18n.resourceString(this@SettingsActivity, R.string.status_on)
                        else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                    },
                    {
                        SceneHome.setSearchShortcutEnabled(
                            this,
                            !SceneHome.isSearchShortcutEnabled(this),
                        )
                        refreshAll()
                    },
                )
            } else {
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_clock),
                    {
                        if (Scenes.isClock24h(this))
                            I18n.resourceString(this@SettingsActivity, R.string.text_24_hour)
                        else I18n.resourceString(this@SettingsActivity, R.string.text_12_hour)
                    },
                    {
                        Scenes.setClock24h(this, !Scenes.isClock24h(this))
                        refreshAll()
                    },
                )
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_home_screen_weather_shortcut,
                    ),
                    {
                        if (SceneHome.isWeatherShortcutEnabled(this))
                            I18n.resourceString(this@SettingsActivity, R.string.status_on)
                        else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                    },
                    {
                        SceneHome.setWeatherShortcutEnabled(
                            this,
                            !SceneHome.isWeatherShortcutEnabled(this),
                        )
                        refreshAll()
                    },
                )
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_home_screen_search_shortcut,
                    ),
                    {
                        if (SceneHome.isSearchShortcutEnabled(this))
                            I18n.resourceString(this@SettingsActivity, R.string.status_on)
                        else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                    },
                    {
                        SceneHome.setSearchShortcutEnabled(
                            this,
                            !SceneHome.isSearchShortcutEnabled(this),
                        )
                        refreshAll()
                    },
                )
            }

            section(
                I18n.resourceString(this@SettingsActivity, R.string.text_custom_wallpaper_208136)
            )
            val customClassicOn =
                CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC)
            row(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_custom_wallpaper_mode_f2890b,
                ),
                {
                    if (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC))
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    val next =
                        !CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC)
                    CustomMedia.setCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC, next)
                    rebuildMainRows()
                },
            )
            if (customClassicOn) {
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_custom_wallpaper_settings,
                    ),
                    { CustomMedia.getCustomWallpaperModeLabel(this, CustomMedia.SCOPE_CLASSIC) },
                    { openSubMenu("custom_wall:" + CustomMedia.SCOPE_CLASSIC) },
                )
            }
            wallpaperQualityRow()
            if (!customClassicOn) {
                section(
                    I18n.resourceString(this@SettingsActivity, R.string.text_classic_background)
                )
                val curWall =
                    Profiles.homePrefs(this)!!.getString(
                        "wallpaper",
                        "photo:tessellated-pavement.jpg",
                    )
                for (i in Scenes.CLASSIC_PHOTOS.indices) {
                    val photoFile = Scenes.CLASSIC_PHOTOS[i]!!.id
                    val wallKey = "photo:" + photoFile!!
                    val label = Scenes.CLASSIC_PHOTOS[i]!!.title(this)
                    classicPhotoRow(
                        label,
                        "backgrounds/" + photoFile,
                        wallKey == curWall,
                        {
                            Profiles.homePrefs(this)!!.edit()!!.putString("wallpaper", wallKey)!!
                                .apply()
                            rebuildMainRows()
                        },
                    )
                }
                row(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_ambient_colour_themes_028289,
                    ),
                    {
                        val k =
                            Profiles.homePrefs(this)!!.getString(
                                "wallpaper",
                                "photo:tessellated-pavement.jpg",
                            )
                        val idx = Arrays.asList<String?>(*MainActivity.WALL_KEYS).indexOf(k)
                        MainActivity.wallName(this, Math.max(0, idx))
                    },
                    { openSubMenu("ambient_themes") },
                )
            }
        }
    }

    fun pageApps() {
        if (showingHiddenApps) {
            pageHiddenApps()
            return
        }
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_hidden_apps),
            {
                val hidden =
                    Profiles.homePrefs(this)!!.getStringSet(
                        MainActivity.PREF_HIDDEN,
                        emptySet<String?>(),
                    )
                val count = if (hidden != null) hidden.size else 0
                (if (count > 0) count.toString() + "  " else "") + chev()
            },
            {
                showingHiddenApps = true
                rebuildMainRows()
                focusFirstRow()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.applock_title),
            {
                if (!PinLock.isAppLockPinSet(this)) {
                    return@row I18n.resourceString(
                        this@SettingsActivity,
                        R.string.applock_status_not_set,
                    ) + "  " + chev()
                }
                val count = PinLock.getLockedApps(this).size
                ((if (count > 0)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.applock_status_count,
                        (count).toString(),
                    )
                else I18n.resourceString(this@SettingsActivity, R.string.applock_status_no_apps)) +
                    "  " +
                    chev())
            },
            {
                if (!PinLock.isAppLockPinSet(this)) {
                    PinLock.promptSetPin(
                        this,
                        I18n.resourceString(this@SettingsActivity, R.string.applock_title),
                        { pin ->
                            PinLock.setAppLockPin(this, pin)
                            showStatusMsg(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.applock_pin_saved,
                                )
                            )
                            openSubMenu("applock_mgr")
                        },
                    )
                } else {
                    PinLock.promptVerifyPin(
                        this,
                        I18n.resourceString(this@SettingsActivity, R.string.applock_title),
                        I18n.resourceString(this@SettingsActivity, R.string.pin_enter_current_sub),
                        { pin -> PinLock.verifyAppLockPin(this, pin) },
                        { openSubMenu("applock_mgr") },
                    )
                }
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_reset_app_order_unhide_all),
            { "" },
            {
                Profiles.homePrefs(this)!!.edit()!!.remove(MainActivity.PREF_ORDER)!!.remove(
                        MainActivity.PREF_OTHER
                    )!!
                    .remove(MainActivity.PREF_HIDDEN)!!
                    .apply()
                showStatusMsg(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_app_layout_reset_to_default,
                    )
                )
            },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_show_continue_watching_on_home,
            ),
            {
                if (Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val on = !Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true)
                Profiles.homePrefs(this)!!.edit()!!.putBoolean("cw_enabled", on)!!.apply()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_home_screen_weather_shortcut),
            {
                if (SceneHome.isWeatherShortcutEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next = !SceneHome.isWeatherShortcutEnabled(this)
                SceneHome.setWeatherShortcutEnabled(this, next)
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_home_screen_search_shortcut),
            {
                if (SceneHome.isSearchShortcutEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next = !SceneHome.isSearchShortcutEnabled(this)
                SceneHome.setSearchShortcutEnabled(this, next)
                refreshAll()
            },
        )
        twoLineRow(
            I18n.resourceString(this@SettingsActivity, R.string.settings_searchable_apps_title),
            { I18n.resourceString(this@SettingsActivity, R.string.settings_searchable_apps_sub) },
            { openSubMenu("search_apps") },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_clear_continue_watching_history,
            ),
            { "" },
            {
                MediaWatchService.Store.clear(this)
                showStatusMsg(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_continue_watching_cleared,
                    )
                )
            },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_manage_system_apps_in_tv_settings,
            ),
            { chev() },
            { Suggestions.start(this, Intent(Settings.ACTION_APPLICATION_SETTINGS)) },
        )
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_tip_hold_ok_on_any_app_on_the_home_scree,
            )
        )

        // One section per streaming app with a continue-watching popup on its dock tile.
        for (cloud in arrayOf<WatchCloud?>(NuvioCloud(this), StremioCloud(this))) {
            section(cloud!!.name()!!.toUpperCase(java.util.Locale.ROOT))
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_continue_watching_on_dock),
                {
                    if (cloud.popupEnabled())
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    cloud.setPopupEnabled(!cloud.popupEnabled())
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_account),
                {
                    if (cloud.isSignedIn())
                        I18n.resourceString(this@SettingsActivity, R.string.text_signed_in_sign_out)
                    else I18n.resourceString(this@SettingsActivity, R.string.text_not_signed_in)
                },
                { confirmWatchSignOut(cloud) },
            )
            if (cloud is NuvioCloud) {
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_apps_using_nuvio),
                    {
                        val n = NuvioCloud.linkedApps(this).size
                        (if (n > 0) "+" + n + "  " else "") + "›"
                    },
                    { openSubMenu("nuvio_apps") },
                )
            }
        }
    }

    /**
     * Nuvio forks (other package names, same Nuvio account) the user links to Nuvio's continue
     * watching. The official com.nuvio.* app is built in; nothing else is linked automatically, but
     * apps that look like Nuvio (name or nuvio:// links) are listed first as suggestions.
     */
    private fun subMenuNuvioApps() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_apps_using_nuvio)
        backSubMenuRow()
        val pm = getPackageManager()

        // Launchable apps: package -> label.
        val apps = HashMap<String?, String?>()
        for (cat in arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            var ris: List<ResolveInfo?>?
            try {
                ris = pm!!.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
            } catch (t: Throwable) {
                ris = emptyList<ResolveInfo?>()
            }

            for (ri in ris!!) {
                if (ri!!.activityInfo == null) continue
                val pkg = ri.activityInfo!!.packageName
                if (pkg == null || apps.containsKey(pkg)) continue
                val l =
                    if (ri.activityInfo!!.applicationInfo != null)
                        ri.activityInfo!!.applicationInfo!!.loadLabel(pm)
                    else null
                apps.put(
                    pkg,
                    if (l != null && l.length > 0) l.toString().trim({ it <= ' ' }) else pkg,
                )
            }
        }

        // Apps that open nuvio:// links: forks that kept Nuvio's deep links.
        val nuvioLinks = HashSet<String?>()
        try {
            for (ri in
                pm!!.queryIntentActivities(
                    Intent(
                        Intent.ACTION_VIEW,
                        android.net.Uri.parse("nuvio://detail/movie/tt0111161"),
                    ),
                    0,
                )) {
                if (ri!!.activityInfo != null) nuvioLinks.add(ri.activityInfo!!.packageName)
            }
        } catch (ignored: Throwable) {}

        section(I18n.resourceString(this@SettingsActivity, R.string.text_official_app))
        var anyOfficial = false
        for (e in apps.entries) {
            if (!NuvioCloud.isOfficial(e.key)) continue
            anyOfficial = true
            choiceRow(
                e.value,
                I18n.resourceString(this@SettingsActivity, R.string.text_always_on) + " · " + e.key,
                true,
                {},
            )
        }
        if (!anyOfficial) {
            choiceRow(
                "Nuvio",
                I18n.resourceString(this@SettingsActivity, R.string.text_not_installed) +
                    " · " +
                    NuvioCloud.OFFICIAL_PKG,
                true,
                {},
            )
        }

        // Linked apps that were uninstalled stay listed, so they can be unlinked.
        val linked = NuvioCloud.linkedApps(this)
        val others = HashMap<String?, String?>()
        for (e in apps.entries) {
            val pkg = e.key
            if (
                NuvioCloud.isOfficial(pkg) ||
                    pkg!!.startsWith("com.stremio.") ||
                    pkg == getPackageName()
            )
                continue
            others.put(pkg, e.value)
        }
        for (pkg in linked) if (!others.containsKey(pkg)) others.put(pkg, pkg)

        // Suggestions first, then A-Z. Not sorted by linked state, so rows don't move when toggled.
        val rows = ArrayList<Array<String?>?>() // {pkg, label, "1" = suggested}
        for (e in others.entries) {
            val pkg = e.key
            val label = e.value
            val suggested =
                (nuvioLinks.contains(pkg) ||
                    pkg!!.toLowerCase(java.util.Locale.ROOT).contains("nuvio") ||
                    label!!.toLowerCase(java.util.Locale.ROOT).contains("nuvio"))
            rows.add(arrayOf<String?>(pkg, label, if (suggested) "1" else "2"))
        }
        Collections.sort<Array<String?>?>(
            rows,
            { a, b ->
                var cmp = a!![2]!!.compareTo(b!![2]!!)
                if (cmp == 0) cmp = a[1]!!.compareTo(b[1]!!, ignoreCase = true)
                if (cmp != 0) cmp else a[0]!!.compareTo(b[0]!!)
            },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_other_apps_5ccac2))
        for (r in rows) {
            val pkg = r!![0]
            val on = linked.contains(pkg)
            val sub =
                ((if (!apps.containsKey(pkg))
                    I18n.resourceString(this@SettingsActivity, R.string.text_not_installed) + " · "
                else if (r[2] == "1")
                    I18n.resourceString(this@SettingsActivity, R.string.text_suggested) + " · "
                else "") + pkg!!)
            choiceRow(
                r[1],
                sub,
                on,
                {
                    NuvioCloud.setLinked(this, pkg, !NuvioCloud.linkedApps(this).contains(pkg))
                    rebuildMainRows()
                },
            )
        }
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_link_nuvio_forks_like_nuvio_native_legac,
            )
        )
    }

    class HiddenAppItem {
        var key: String? = null
        var pkg: String? = null
        var label: String? = null
        var icon: android.graphics.drawable.Drawable? = null
        var launch: Intent? = null
    }

    private fun listHiddenAppItems(): List<HiddenAppItem?>? {
        val out = ArrayList<HiddenAppItem?>()
        try {
            val hidden =
                Profiles.homePrefs(this)!!.getStringSet(
                    MainActivity.PREF_HIDDEN,
                    emptySet<String?>(),
                )
            if (hidden == null || hidden.isEmpty()) return out
            val pm = getPackageManager()
            val seenPkgs = HashSet<String?>()
            collectHiddenResolved(
                pm!!,
                Intent.CATEGORY_LEANBACK_LAUNCHER,
                hidden,
                seenPkgs,
                true,
                out,
            )
            collectHiddenResolved(pm, Intent.CATEGORY_LAUNCHER, hidden, seenPkgs, false, out)
            if (hidden.contains(MainActivity.INPUTS_KEY)) {
                val it = HiddenAppItem()
                it.key = MainActivity.INPUTS_KEY
                it.pkg = getPackageName()
                it.label =
                    MainActivity.getCustomAppName(
                        this,
                        it.key,
                        null,
                        I18n.resourceString(this@SettingsActivity, R.string.text_inputs),
                    )
                it.icon = BitmapDrawable(getResources(), Glyphs.get("input", u(22f), Color.WHITE))
                out.add(it)
            }
            if (hidden.contains(MainActivity.PRESENT_KEY)) {
                val it = HiddenAppItem()
                it.key = MainActivity.PRESENT_KEY
                it.pkg = getPackageName()
                it.label =
                    MainActivity.getCustomAppName(
                        this,
                        it.key,
                        null,
                        I18n.resourceString(this@SettingsActivity, R.string.text_presentation),
                    )
                it.icon = BitmapDrawable(getResources(), Glyphs.get("present", u(22f), Color.WHITE))
                it.launch =
                    Intent(
                            this,
                            com.techgenius.tvoslauncher.present.PresentationActivity::class.java,
                        )
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                out.add(it)
            }
            Collections.sort<HiddenAppItem?>(
                out,
                { a, b -> a!!.label!!.compareTo(b!!.label!!, ignoreCase = true) },
            )
        } catch (ignored: Throwable) {}

        return out
    }

    private fun collectHiddenResolved(
        pm: PackageManager,
        category: String?,
        hidden: Set<String?>?,
        seenPkgs: MutableSet<String?>?,
        leanback: Boolean,
        out: MutableList<HiddenAppItem?>?,
    ) {
        val q = Intent(Intent.ACTION_MAIN).addCategory(category)
        for (ri in pm.queryIntentActivities(q, 0)) {
            if (ri == null || ri.activityInfo == null) continue
            val ai = ri.activityInfo
            if (ai!!.packageName == getPackageName() || seenPkgs!!.contains(ai.packageName))
                continue
            seenPkgs.add(ai.packageName)
            val cn = android.content.ComponentName(ai.packageName, ai.name)
            val key = cn.flattenToShortString()
            if (!hidden!!.contains(key) && !hidden.contains(ai.packageName)) continue
            val it = HiddenAppItem()
            it.key = key
            it.pkg = ai.packageName
            val defLabel = ri.loadLabel(pm).toString()
            it.label = MainActivity.getCustomAppName(this, key, ai.packageName, defLabel)
            it.icon = ri.loadIcon(pm)
            val launch =
                Intent(Intent.ACTION_MAIN)
                    .setComponent(cn)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    )
            if (leanback) launch.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            it.launch = launch
            out!!.add(it)
        }
    }

    private fun pageHiddenApps() {
        screen!!.heading = I18n.resourceString(this@SettingsActivity, R.string.text_hidden_apps)
        val hiddenList = listHiddenAppItems()
        if (hiddenList!!.isEmpty()) {
            row(
                (if (I18n.isRtl(this)) "\u2192  " else "\u2190  ") +
                    I18n.resourceString(this@SettingsActivity, R.string.text_back_to_apps),
                { "" },
                {
                    showingHiddenApps = false
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
            infoNote(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_no_hidden_apps_hold_ok_on_any_app_on_the,
                )
            )
            return
        }
        for (i in hiddenList.indices) {
            val item = hiddenList.get(i)
            hiddenAppRow(item!!)
        }
        infoNote(
            I18n.resourceString(this@SettingsActivity, R.string.text_ok_to_open_hold_ok_to_restore)
        )
    }

    private fun bindPreviewFocus(item: PreviewItem, movable: Boolean) {
        item.setOnFocusChangeListener({ view, has ->
            if (has) {
                inRows = true
                updateSidebarStyles()
                updateHintText(movable)
            }
            if (movable) {
                val lift =
                    has && liftedSceneId != null && ("scene:" + liftedSceneId!!) == item.getTag()
                val scale = if (lift) 1.04f else 1f
                view!!
                    .animate()!!
                    .scaleX(scale)
                    .scaleY(scale)
                    .translationX(if (lift) u(6f).toFloat() else 0f)
                    .setDuration(160)
                    .start()
            }
        })
    }

    private fun hiddenAppRow(item: HiddenAppItem) {
        val r =
            PreviewItem(
                this,
                item.label!!,
                item.icon,
                I18n.resourceString(this, R.string.text_open_4f0000),
            )
        bindPreviewFocus(r, false)
        r.setOnClickListener({ view ->
            if (MainActivity.INPUTS_KEY == item.key) {
                ControlPanelOverlay.openInputs(this, null)
                return@setOnClickListener
            }
            if (item.launch != null && Suggestions.start(this, item.launch!!)) {
                overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                return@setOnClickListener
            }
            if (item.pkg != null) {
                var launch = getPackageManager().getLeanbackLaunchIntentForPackage(item.pkg!!)
                if (launch == null)
                    launch = getPackageManager().getLaunchIntentForPackage(item.pkg!!)
                if (launch != null && Suggestions.start(this, launch)) {
                    overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                }
            }
        })

        r.setOnLongClickListener({ view ->
            val hidden =
                HashSet<String?>(
                    Profiles.homePrefs(this)!!.getStringSet(
                        MainActivity.PREF_HIDDEN,
                        emptySet<String?>(),
                    )!!
                )
            val other =
                HashSet<String?>(
                    Profiles.homePrefs(this)!!.getStringSet(
                        MainActivity.PREF_OTHER,
                        emptySet<String?>(),
                    )!!
                )
            if (item.key != null) {
                hidden.remove(item.key)
                other.remove(item.key)
            }
            if (item.pkg != null) {
                hidden.remove(item.pkg)
                other.remove(item.pkg)
            }
            Profiles.homePrefs(this)!!.edit()!!.putStringSet(MainActivity.PREF_HIDDEN, hidden)!!
                .putStringSet(MainActivity.PREF_OTHER, other)!!
                .apply()
            rebuildMainRows()
            showStatusMsg(I18n.resourceString(this, R.string.message_app_restored_home, item.label))
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(42f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    fun pageProfiles() {
        section(I18n.resourceString(this@SettingsActivity, R.string.text_people_c31d4d))
        val ps = Profiles.list(this)
        val curId = Profiles.current(this)!!.id
        for (i in ps.indices) {
            val p = ps.get(i)
            val isActive = p!!.id == curId
            val hasPin = PinLock.hasProfilePin(this, p.id)
            choiceRow(
                (if (hasPin) "\uD83D\uDD12 " else "") + I18n.profileName(this, p.name),
                if (isActive)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_watching_now_ok_to_switch_or_rename,
                    )
                else I18n.resourceString(this@SettingsActivity, R.string.text_ok_to_switch_or_edit),
                isActive,
                { openSubMenu("profile_actions:" + p.id!!) },
            )
        }
        if (Profiles.canAdd(this)) {
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_add_a_person_ef7edb),
                { chev() },
                Runnable({ this.promptAddPerson() }),
            )
        }
        section(I18n.resourceString(this@SettingsActivity, R.string.text_options))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_ask_who_is_watching_on_wake),
            {
                if (Profiles.askOnWake(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            { Profiles.setAskOnWake(this, !Profiles.askOnWake(this)) },
        )
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_each_person_keeps_their_own_keep_watchin,
            )
        )
    }

    private fun promptRenamePerson(p: Profiles.Profile, rowIdx: Int) {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setText(I18n.profileName(this, p.name))
        `in`.setSelection(`in`.getText()!!.length)
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            dialog(I18n.resourceString(this@SettingsActivity, R.string.text_rename_person))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_save),
                    { d, w ->
                        val n = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (!n.isEmpty()) {
                            p.name = n
                            Profiles.update(this, p)
                            rebuildMainRows()
                        }
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    private fun promptAddPerson() {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint(I18n.resourceString(this@SettingsActivity, R.string.text_name))
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            dialog(I18n.resourceString(this@SettingsActivity, R.string.text_add_a_person_f14c89))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_add),
                    { d, w ->
                        val n = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (!n.isEmpty()) {
                            Profiles.add(this, n)
                            selectSection(PROFILES, true, Profiles.list(this).size - 1)
                        }
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    fun pageControlPanel() {
        section(I18n.resourceString(this@SettingsActivity, R.string.text_background_mode))
        row(
            I18n.resourceString(this, R.string.text_cp_bg_mode),
            { ControlPanelOverlay.getBgModeLabel(this) },
            {
                ControlPanelOverlay.cycleBgMode(this)
                refreshAll()
            },
        )
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_tip_blur_can_t_be_shown_while_a_video_is,
            )
        )

        section(
            I18n.resourceString(this@SettingsActivity, R.string.text_universal_shortcut_actions)
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_wi_fi),
            { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_WIFI) },
            { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_WIFI) },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_bluetooth),
            { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_BLUETOOTH) },
            { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_BLUETOOTH) },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_sound),
            { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_SOUND) },
            { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_SOUND) },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_inputs_control_panel_dock),
            { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_INPUTS) },
            { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_INPUTS) },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_ambient_mode),
            { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_AMBIENT) },
            { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_AMBIENT) },
        )
        if (ControlPanelOverlay.isAmbientLockScreenMode(this)) {
            row(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_lock_screen_settings_8b5317,
                ),
                { Scenes.lockClockPosLabel(this) + " · " + Scenes.lockIdleLabel(this) },
                { openSubMenu("lock_screen_settings") },
            )
        }
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_power_off),
            { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_POWER) },
            { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_POWER) },
        )

        section(
            I18n.resourceString(this@SettingsActivity, R.string.text_control_panel_items_show_hide)
        )
        for (item in ControlPanelOverlay.ALL_CP_ITEMS) {
            val itemKey = item!!.key
            row(
                ControlPanelOverlay.getItemTitle(this, itemKey),
                {
                    if (ControlPanelOverlay.isItemEnabled(this, itemKey))
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    val next = !ControlPanelOverlay.isItemEnabled(this, itemKey)
                    ControlPanelOverlay.setItemEnabled(this, itemKey, next)
                    refreshAll()
                },
            )
        }

        row(
            I18n.resourceString(this@SettingsActivity, R.string.settings_notif_hidden_apps),
            {
                val n = ControlPanelOverlay.getHiddenNotificationPackages(this).size
                if (n == 0)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.settings_notif_hidden_apps_all_shown,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.settings_notif_hidden_apps_count,
                        (n).toString(),
                    )
            },
            { openSubMenu("cp_notif_hidden_apps") },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_inputs_app_on_dock))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_show_inputs_app_on_dock),
            {
                if (Inputs.showCard(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next = !Inputs.showCard(this)
                Inputs.prefs(this)!!.edit()!!.putBoolean(Inputs.K_CARD, next)!!.apply()
                refreshAll()
            },
        )
        twoLineRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_inputs),
            {
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_hide_inputs_or_change_name_of_hdmi_tv_in,
                )
            },
            { openSubMenu("cp_inputs_mgr") },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_reset_043c3c))
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_reset_control_panel_actions_to_default,
            ),
            { "" },
            {
                ControlPanelOverlay.clearAllCustomActions(this)
                ControlPanelOverlay.clearHiddenNotificationPackages(this)
                for (item in ControlPanelOverlay.ALL_CP_ITEMS) {
                    ControlPanelOverlay.setItemEnabled(this, item!!.key, true)
                }
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_control_panel_actions_and_items_reset_to,
                    )
                )
            },
        )

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_each_tv_brand_uses_different_package_and,
            )
        )
    }

    fun pageButtonMapper() {
        section(
            I18n.resourceString(this@SettingsActivity, R.string.text_accessibility_service_a268b7)
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_button_mapper_accessibility_service,
            ),
            {
                if (ButtonMapper.isServiceEnabled(this))
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_active_works_in_all_apps,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_enable_in_accessibility,
                    )
            },
            {
                val acc = Perms.accessibilityScreen(this)
                if (acc != null && Suggestions.start(this, acc)) {
                    return@row
                }
                dialog(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_accessibility_service_bb9182,
                        )
                    )!!
                    .setMessage(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_this_tv_does_not_have_a_built_in_accessi,
                        )
                    )!!
                    .setPositiveButton(
                        I18n.resourceString(this@SettingsActivity, R.string.text_enable_via_adb),
                        { d, w -> pairOrRepairAdb() },
                    )!!
                    .setNeutralButton(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_tv_settings_32ce87,
                        ),
                        { d, w -> Suggestions.start(this, Intent(Settings.ACTION_SETTINGS)) },
                    )!!
                    .setNegativeButton(
                        I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                        null,
                    )!!
                    .show()
            },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_fix_home_button_launch_tvos_launcher,
            ),
            {
                if (ButtonMapper.isHomeFixEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next = !ButtonMapper.isHomeFixEnabled(this)
                ButtonMapper.setHomeFixEnabled(this, next)
                refreshAll()
                if (next && !ButtonMapper.isServiceEnabled(this)) {
                    showStatusMsg(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_home_button_fix_enabled_please_also_enab,
                        )
                    )
                } else {
                    showStatusMsg(
                        if (next)
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_home_button_fix_enabled_pressing_home_wi,
                            )
                        else
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_home_button_fix_disabled,
                            )
                    )
                }
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_long_press_volume_button_fix),
            {
                if (ButtonMapper.isVolumeHoldFixEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next = !ButtonMapper.isVolumeHoldFixEnabled(this)
                ButtonMapper.setVolumeHoldFixEnabled(this, next)
                refreshAll()
                showStatusMsg(
                    if (next)
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_long_press_volume_fix_enabled_for_tvs_wh,
                        )
                    else
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_long_press_volume_fix_disabled_using_nat,
                        )
                )
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_volume_button_fix_mode_28c643),
            { ButtonMapper.getVolumeHoldFixModeLabel(this) },
            Runnable({ this.showVolumeFixModeSelectorDialog() }),
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_button_remapping))
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_add_new_button_to_remap_e322f7,
            ),
            { "＋" },
            {
                ButtonMapper.showCaptureAndConfigureDialog(
                    this,
                    Runnable({ this.rebuildMainRows() }),
                )
            },
        )

        val mappedKeys = ButtonMapper.getMappedKeys(this)
        if (!mappedKeys.isEmpty()) {
            section(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_remapped_buttons_1x_2x_3x_tap,
                )
            )
            for (keyCode in mappedKeys) {
                twoLineRow(
                    ButtonMapper.keyLabel(this, keyCode!!),
                    { ButtonMapper.keySummaryLabel(this, keyCode) },
                    { openButtonKeySubMenu(keyCode) },
                )
            }
            row(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_clear_all_remapped_buttons,
                ),
                { "" },
                {
                    ButtonMapper.clearAll(this)
                    rebuildMainRows()
                    showStatusMsg(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_all_button_mappings_cleared,
                        )
                    )
                },
            )
        }

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_assign_single_tap_1x_double_tap_2x_and_t,
            )
        )
    }

    fun pageQuickAndHome() {
        section(I18n.resourceString(this@SettingsActivity, R.string.text_home_permissions))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_default_home_screen_57e442),
            {
                if (Perms.isDefaultHome(this))
                    I18n.resourceString(this@SettingsActivity, R.string.text_active_60b543)
                else I18n.resourceString(this@SettingsActivity, R.string.text_set_as_default)
            },
            { Perms.requestDefaultHome(this) },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_continue_watching_dnd_permission,
            ),
            {
                if (Perms.hasListener(this))
                    I18n.resourceString(this@SettingsActivity, R.string.text_allowed)
                else if (Perms.listenerSupported(this))
                    I18n.resourceString(this@SettingsActivity, R.string.text_allow)
                else I18n.resourceString(this@SettingsActivity, R.string.text_not_on_this_tv)
            },
            { Perms.requestListener(this) },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_navigation_click_sounds),
            {
                if (Clicks.enabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            { Clicks.setEnabled(this, !Clicks.enabled(this)) },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_presentation_system))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_presentation_mode),
            {
                if (com.techgenius.tvoslauncher.present.Presenter.enabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val on = !com.techgenius.tvoslauncher.present.Presenter.enabled(this)
                com.techgenius.tvoslauncher.present.Presenter.set(
                    this,
                    com.techgenius.tvoslauncher.present.Presenter.KEY_ENABLED,
                    on,
                )
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_presentation_address_qr_code),
            {
                if (com.techgenius.tvoslauncher.present.Presenter.enabled(this))
                    com.techgenius.tvoslauncher.present.Presenter.address()!!.replace("http://", "")
                else I18n.resourceString(this@SettingsActivity, R.string.text_turn_on_first)
            },
            Runnable({ this.showPresentInfo() }),
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_run_first_time_setup_again),
            { chev() },
            {
                getSharedPreferences("setup", MODE_PRIVATE).edit().putInt("cur_step", 0).apply()
                startActivity(Intent(this, SetupActivity::class.java).putExtra("step", 0))
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_open_android_tv_settings),
            { chev() },
            { Suggestions.start(this, Intent(Settings.ACTION_SETTINGS)) },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_backup_restore))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_backup_settings_to_download),
            { "Download/" + CustomMedia.SETTINGS_BACKUP_FILENAME },
            { CustomMedia.backupSettingsToDownload(this, Runnable({ this.refreshAll() })) },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_restore_settings_from_folder),
            { I18n.resourceString(this@SettingsActivity, R.string.text_choose_folder_840d4f) },
            { CustomMedia.showRestoreSettingsPicker(this, Runnable({ this.refreshAll() })) },
        )
    }

    fun pageAdvanced() {
        section(I18n.resourceString(this@SettingsActivity, R.string.text_uninstall_f2f89e))
        twoLineRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_uninstall_tvos_launcher),
            {
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_restore_debloated_apps_disabled_launcher,
                )
            },
            Runnable({ this.showUninstallLauncherFlow() }),
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_adb_security_mode))
        twoLineRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_adb_operating_mode_01f44c),
            { LocalAdb.getAdbModeLabel(this) },
            Runnable({ this.showAdbModeSelectorDialog() }),
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_adb_connection_status),
            { LocalAdb.getStatusLabel(this) },
            Runnable({ this.pairOrRepairAdb() }),
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_pair_repair_adb_connection),
            {
                if (LocalAdb.isPaired(this))
                    I18n.resourceString(this@SettingsActivity, R.string.text_repair)
                else I18n.resourceString(this@SettingsActivity, R.string.text_pair_now)
            },
            Runnable({ this.pairOrRepairAdb() }),
        )
        if (AdbWifi.isSupported) {
            twoLineRow(
                I18n.resourceString(this@SettingsActivity, R.string.settings_pair_adb_wifi_title),
                {
                    if (AdbWifi.isWifiPaired(this))
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.settings_pair_adb_wifi_sub_paired,
                        )
                    else
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.settings_pair_adb_wifi_sub_unpaired,
                        )
                },
                { AdbWifi.showPairingDialog(this, Runnable({ this.refreshAll() })) },
            )
        }
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_turn_on_off_adb),
            {
                if ((LocalAdb.isAdbSettingEnabled(this) || LocalAdb.portReachable))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            Runnable({ this.toggleAdbPort() }),
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_check_permissions),
            { if (advPermSummary != null) advPermSummary else "…" },
            { openSubMenu("check_permissions") },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_remove_revoke_all_permissions_c108cc,
            ),
            { I18n.resourceString(this@SettingsActivity, R.string.text_revoke) },
            Runnable({ this.confirmRevokeAllPermissions() }),
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_startup_keep_alive))
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_launch_automatically_on_system_boot,
            ),
            {
                if (com.techgenius.tvoslauncher.present.BootReceiver.isLaunchOnBootEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next =
                    !com.techgenius.tvoslauncher.present.BootReceiver.isLaunchOnBootEnabled(this)
                com.techgenius.tvoslauncher.present.BootReceiver.setLaunchOnBootEnabled(this, next)
                refreshAll()
                showStatusMsg(
                    if (next)
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_tvos_launcher_will_launch_immediately_on,
                        )
                    else
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_automatic_launch_on_boot_disabled,
                        )
                )
            },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_keep_alive_auto_repair_accessibility,
            ),
            {
                if (LocalAdb.isKeepAliveEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.text_on_default)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            Runnable({ this.toggleKeepAliveWithWarning() }),
        )
        row(
            I18n.resourceString(this, R.string.text_caffeine_title),
            {
                if (PowerService.isCaffeineEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next = !PowerService.isCaffeineEnabled(this)
                PowerService.setCaffeineEnabled(this, next)
                refreshAll()
                showStatusMsg(
                    if (next)
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_caffeine_enabled_tv_will_stay_awake_and,
                        )
                    else I18n.resourceString(this@SettingsActivity, R.string.text_caffeine_disabled)
                )
            },
        )
        infoNote(I18n.resourceString(this, R.string.text_caffeine_desc))

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_security_note_keep_alive_is_enabled_by_d,
            )
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_cleanyourtv_beta))
        twoLineRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_download_cleanyourtv),
            { if (advCytDownloadSummary != null) advCytDownloadSummary else "…" },
            {
                CleanYourTv.downloadAndExtractLatestRelease(
                    this,
                    {
                        loadAdvancedSummariesAsync()
                        rebuildMainRows()
                        showStatusMsg(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_cleanyourtv_downloaded_to_download_folde,
                            )
                        )
                    },
                )
            },
        )
        twoLineRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_choose_tv_model_eb4b40),
            { if (advCytModelSummary != null) advCytModelSummary else "…" },
            {
                cytAutoContinueToDebloat = false
                val count = CleanYourTv.getExtractedModelCountOnDisk(this)
                if (
                    count <= 1 ||
                        (!CleanYourTv.getSelectedModelSlug(this)!!.isEmpty() &&
                            !CleanYourTv.hasSelectedModelFileOnDisk(this))
                ) {
                    val wasDeleted =
                        (!CleanYourTv.getSelectedModelSlug(this)!!.isEmpty() &&
                            !CleanYourTv.hasSelectedModelFileOnDisk(this))
                    CleanYourTv.promptDownloadRequired(
                        this,
                        wasDeleted,
                        {
                            loadAdvancedSummariesAsync()
                            openSubMenu("cyt_models")
                        },
                    )
                } else {
                    openSubMenu("cyt_models")
                }
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_debloat_status),
            { if (advDebloatSummary != null) advDebloatSummary else "…" },
            { openSubMenu("cyt_saved") },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_debloat_tv_3ec289),
            { I18n.resourceString(this@SettingsActivity, R.string.text_start) },
            {
                if (!CleanYourTv.hasCleanYourTvFiles(this)) {
                    val wasDeleted = !CleanYourTv.getSelectedModelSlug(this)!!.isEmpty()
                    CleanYourTv.promptDownloadRequired(
                        this,
                        wasDeleted,
                        {
                            loadAdvancedSummariesAsync()
                            if (CleanYourTv.getSelectedModelSlug(this)!!.isEmpty()) {
                                cytAutoContinueToDebloat = true
                                openSubMenu("cyt_models")
                            } else {
                                cytChecklistItems = null
                                openSubMenu("cyt_debloat")
                            }
                        },
                    )
                    return@row
                }
                if (CleanYourTv.getSelectedModelSlug(this)!!.isEmpty()) {
                    cytAutoContinueToDebloat = true
                    if (!CleanYourTv.hasFullExamplesExtracted(this)) {
                        CleanYourTv.promptDownloadRequired(
                            this,
                            false,
                            {
                                loadAdvancedSummariesAsync()
                                openSubMenu("cyt_models")
                            },
                        )
                    } else {
                        openSubMenu("cyt_models")
                    }
                } else {
                    cytChecklistItems = null
                    openSubMenu("cyt_debloat")
                }
            },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_disable_system_launchers_e1810e,
            ),
            { if (advLaunchersSummary != null) advLaunchersSummary else "…" },
            { openSubMenu("cyt_launchers") },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_manual_debloat_all_system_apps_99b35c,
            ),
            { I18n.resourceString(this@SettingsActivity, R.string.text_advanced_981d59) },
            Runnable({ this.promptManualDebloatWarning() }),
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_disabled_apps_backup),
            { if (advSavedSummary != null) advSavedSummary else "…" },
            { openSubMenu("cyt_saved") },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_restore_debloated_apps_3d05c1),
            { I18n.resourceString(this@SettingsActivity, R.string.text_restore) },
            { openSubMenu("cyt_restore") },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_ad_blocking_private_dns_adguard,
            ),
            {
                if (CleanYourTv.isAdguardDnsActive(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            { CleanYourTv.toggleAdguardDns(this, Runnable({ this.refreshAll() })) },
        )

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_cleanyourtv_beta_runs_the_cleanyourtv_de,
            )
        )

        // Expensive PackageManager scans (launchers, debloat status) run off the UI thread so the
        // page's first frames aren't blocked; rows show "…" until the values arrive.
        loadAdvancedSummariesAsync()
        if (
            (LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_PERSISTENT ||
                LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_WIFI)
        ) {
            LocalAdb.probePortAsync(
                getApplicationContext(),
                {
                    runOnUiThread({
                        if (
                            !isFinishing() &&
                                !isDestroyed() &&
                                ADVANCED == currentSection &&
                                activeSubMenu == null
                        ) {
                            refreshAll()
                        }
                    })
                },
            )
        } else {
            LocalAdb.portReachable = false
        }
    }

    private fun loadAdvancedSummariesAsync() {
        if (advSummariesLoading) return
        advSummariesLoading = true
        val app = getApplicationContext()
        Thread(
                {
                    var perm: String?
                    var cytDl: String?
                    var cytModel: String?
                    var launchers: String?
                    var debloat: String?
                    var saved: String?
                    try {
                        perm = permissionsSummaryCount()
                        cytDl = CleanYourTv.getDownloadStatusSummary(app)
                        cytModel = CleanYourTv.getSelectedModelSummary(app)
                        launchers = CleanYourTv.getSystemLaunchersSummary(app)
                        debloat = CleanYourTv.getDebloatStatusSummary(app)
                        saved = CleanYourTv.getSavedDisabledSummary(app)
                    } catch (t: Throwable) {
                        saved = ""
                        debloat = saved
                        launchers = debloat
                        cytModel = launchers
                        cytDl = cytModel
                        perm = cytDl
                    }

                    val p = if (perm != null) perm else ""
                    val dl = if (cytDl != null) cytDl else ""
                    val cm = if (cytModel != null) cytModel else ""
                    val l = if (launchers != null) launchers else ""
                    val d = if (debloat != null) debloat else ""
                    val s = if (saved != null) saved else ""
                    runOnUiThread({
                        advSummariesLoading = false
                        val changed =
                            (p != advPermSummary ||
                                dl != advCytDownloadSummary ||
                                cm != advCytModelSummary ||
                                l != advLaunchersSummary ||
                                d != advDebloatSummary ||
                                s != advSavedSummary)
                        advPermSummary = p
                        advCytDownloadSummary = dl
                        advCytModelSummary = cm
                        advLaunchersSummary = l
                        advDebloatSummary = d
                        advSavedSummary = s
                        if (
                            (changed &&
                                !isFinishing() &&
                                !isDestroyed() &&
                                ADVANCED == currentSection &&
                                activeSubMenu == null)
                        ) {
                            refreshAll()
                        }
                    })
                },
                "adv-summaries",
            )
            .start()
    }

    fun pageUpdates() {
        section(I18n.resourceString(this@SettingsActivity, R.string.text_updates_22906d))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_automatic_updates),
            {
                if (AppUpdater.isAutoUpdateEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                val next = !AppUpdater.isAutoUpdateEnabled(this)
                AppUpdater.setAutoUpdateEnabled(this, next)
                refreshAll()
                showStatusMsg(
                    if (next)
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_automatic_updates_enabled,
                        )
                    else
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_automatic_updates_disabled,
                        )
                )
                if (next) {
                    AppUpdater.checkAutoUpdateIfNeeded(this)
                }
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_check_for_updates),
            { I18n.resourceString(this@SettingsActivity, R.string.text_check_now) },
            { AppUpdater.manualCheckAndPrompt(this, Runnable({ this.refreshAll() })) },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_version_info))
        infoRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_current_version),
            "v" + AppUpdater.getCurrentVersion(this),
            null,
        )
        infoRowDynamic(
            I18n.resourceString(this@SettingsActivity, R.string.text_github_release_latest_version),
            {
                val latest = AppUpdater.getCachedLatestVersion(this)
                if (latest != null && !latest.isEmpty()) {
                    return@infoRowDynamic "v" + latest
                }
                if (checkingLatestRelease)
                    I18n.resourceString(this@SettingsActivity, R.string.text_checking)
                else I18n.resourceString(this@SettingsActivity, R.string.text_tap_check_for_updates)
            },
            null,
        )

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_checks_github_releases_techgenius1_tvos,
            )
        )

        if (!checkingLatestRelease) {
            checkingLatestRelease = true
            refreshAll()
            AppUpdater.checkForUpdates(
                this,
                { success, latestVersion, downloadUrl, updateAvailable, errorMsg ->
                    checkingLatestRelease = false
                    if (!isFinishing()) {
                        refreshAll()
                        if (success && updateAvailable) {
                            AppUpdater.showUpdateAvailableDialog(
                                this,
                                latestVersion,
                                downloadUrl,
                                AppUpdater.getCachedChangelog(this),
                                Runnable({ this.refreshAll() }),
                            )
                        }
                    }
                },
            )
        }
    }

    private fun showVolumeFixModeSelectorDialog() {
        val curMode = ButtonMapper.getVolumeHoldFixMode(this)
        val opts =
            arrayOf<String?>(
                ((if (curMode == ButtonMapper.VOLUME_FIX_MODE_1) "✓ " else "   ") +
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_mode_1_standard_default_for_most_android,
                    )),
                ((if (curMode == ButtonMapper.VOLUME_FIX_MODE_2) "✓ " else "   ") +
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_mode_2_hy320_projector_audioservice_ir_p,
                    )),
                ((if (curMode == ButtonMapper.VOLUME_FIX_MODE_3) "✓ " else "   ") +
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_mode_3_onn_tv_box_fast_release_stop_0_ex,
                    )),
            )
        GlassChoices(
                this,
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_volume_button_fix_mode_87cb31,
                ),
            )
            .setItems(
                opts,
                { d, which ->
                    val nextMode: Int
                    if (which == 2) {
                        nextMode = ButtonMapper.VOLUME_FIX_MODE_3
                    } else if (which == 1) {
                        nextMode = ButtonMapper.VOLUME_FIX_MODE_2
                    } else {
                        nextMode = ButtonMapper.VOLUME_FIX_MODE_1
                    }
                    ButtonMapper.setVolumeHoldFixMode(this, nextMode)
                    refreshAll()
                    if (nextMode == ButtonMapper.VOLUME_FIX_MODE_1) {
                        showStatusMsg(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_volume_fix_mode_1_standard_selected,
                            )
                        )
                    } else if (nextMode == ButtonMapper.VOLUME_FIX_MODE_2) {
                        showStatusMsg(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_volume_fix_mode_2_hy320_projector_select,
                            )
                        )
                    } else {
                        showStatusMsg(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_volume_fix_mode_3_onn_tv_box_selected,
                            )
                        )
                    }
                },
            )
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )
            .show()
    }

    fun pageAbout() {
        section(I18n.resourceString(this@SettingsActivity, R.string.text_application))
        infoRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_home_screen),
            "tvOS Launcher",
            null,
        )
        infoRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_developer),
            "techgenius",
            null,
        )
        infoRow(I18n.resourceString(this@SettingsActivity, R.string.text_version), version(), null)
        infoRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_settings_kept),
            I18n.resourceString(this@SettingsActivity, R.string.text_on_this_tv),
            null,
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_backup_restore))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_backup_settings_to_download),
            { "Download/" + CustomMedia.SETTINGS_BACKUP_FILENAME },
            { CustomMedia.backupSettingsToDownload(this, Runnable({ this.refreshAll() })) },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_restore_settings_from_folder),
            { I18n.resourceString(this@SettingsActivity, R.string.text_choose_folder_840d4f) },
            { CustomMedia.showRestoreSettingsPicker(this, Runnable({ this.refreshAll() })) },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_reset_043c3c))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_reset_settings_to_defaults),
            { "" },
            {
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(
                        I18n.resourceString(this@SettingsActivity, R.string.text_reset_settings)
                    )!!
                    .setMessage(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_this_resets_look_scenes_clock_and_langua,
                        )
                    )!!
                    .setPositiveButton(
                        I18n.resourceString(this@SettingsActivity, R.string.text_reset_a1f27d),
                        { d, w -> resetAllAppDataAndReturnToSetup() },
                    )!!
                    .setNegativeButton(
                        I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                        null,
                    )!!
                    .show()
            },
        )
    }

    /**
     * Signs the dock's continue-watching popup out of Nuvio/Stremio. Only the launcher's session
     * ends; the app itself stays signed in. Signing back in is the QR on the app's dock tile.
     */
    private fun confirmWatchSignOut(cloud: WatchCloud) {
        if (!cloud.isSignedIn()) {
            showStatusMsg(
                I18n.resourceString(this, R.string.message_cloud_sign_in_instructions, cloud.name())
            )
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(
                I18n.resourceString(this, R.string.message_cloud_sign_out_question, cloud.name())
            )!!
            .setMessage(
                I18n.resourceString(this, R.string.message_cloud_sign_out_details, cloud.name())
            )!!
            .setPositiveButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_sign_out),
                { d, w ->
                    Thread(
                            {
                                cloud.signOut() // tells the server too, so it can take a moment
                                runOnUiThread({
                                    if (isFinishing()) return@runOnUiThread
                                    refreshAll()
                                    showStatusMsg(
                                        I18n.resourceString(
                                            this@SettingsActivity,
                                            R.string.message_cloud_signed_out,
                                            cloud.name(),
                                        )
                                    )
                                })
                            },
                            "watch-sign-out",
                        )
                        .start()
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )!!
            .show()
    }

    private fun resetAllAppDataAndReturnToSetup() {
        try {
            val spDir = java.io.File(getApplicationInfo().dataDir, "shared_prefs")
            if (spDir.exists() && spDir.isDirectory()) {
                val files = spDir.listFiles()
                if (files != null) {
                    for (f in files) {
                        val name = f!!.getName()
                        if (name.endsWith(".xml")) {
                            val prefName = name.substring(0, name.length - 4)
                            getSharedPreferences(prefName, MODE_PRIVATE).edit().clear().commit()
                        }
                    }
                }
            }
        } catch (ignored: Throwable) {}

        val knownPrefs =
            arrayOf<String?>(
                "settings",
                "setup",
                "profiles",
                "home",
                "home_default",
                "app_custom_names",
                "button_mapper",
                "control_panel",
                "weather",
                "suggestions",
                "inputs",
                "clicks",
                "media_watch",
                "cleanyourtv_prefs",
                "local_adb",
                "present",
                "custom_media",
                "app_updater",
                "pin_lock",
            )
        for (p in knownPrefs) {
            try {
                getSharedPreferences(p, MODE_PRIVATE).edit().clear().commit()
            } catch (ignored: Throwable) {}
        }
        try {
            MediaWatchService.Store.clear(this)
        } catch (ignored: Throwable) {}

        I18n.resetCache()
        val setup =
            Intent(this, SetupActivity::class.java)
                .putExtra("step", 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(setup)
        finish()
    }

    private fun permissionsSummaryCount(): String {
        var granted = 0
        val total = 4
        if (Perms.isDefaultHome(this)) granted++
        if (ButtonMapper.isServiceEnabled(this)) granted++
        if (Perms.hasListener(this)) granted++
        if (Perms.hasLocation(this)) granted++
        return granted.toString() +
            " / " +
            total +
            " " +
            I18n.resourceString(this@SettingsActivity, R.string.text_active_42209d)
    }

    private fun showAdbModeSelectorDialog() {
        val curMode = LocalAdb.getAdbMode(this)
        val wifiSupported = AdbWifi.isSupported
        val optList = ArrayList<String?>()
        optList.add(
            ((if (curMode == LocalAdb.ADB_MODE_SECURE_CLOSE) "✓ " else "   ") +
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_secure_mode_grant_write_secure_settings,
                ))
        )
        optList.add(
            ((if (curMode == LocalAdb.ADB_MODE_PERSISTENT) "✓ " else "   ") +
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.settings_adb_mode_persistent_port,
                ))
        )
        if (wifiSupported) {
            optList.add(
                ((if (curMode == LocalAdb.ADB_MODE_WIFI) "✓ " else "   ") +
                    I18n.resourceString(this@SettingsActivity, R.string.settings_adb_mode_wifi_opt))
            )
        }
        val opts = optList.toTypedArray<String?>()
        GlassChoices(
                this,
                I18n.resourceString(this@SettingsActivity, R.string.text_adb_operating_mode_1c02d4),
            )
            .setItems(
                opts,
                { d, which ->
                    if (wifiSupported && which == 2) {
                        LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_WIFI)
                        refreshAll()
                        LocalAdb.probePortAsync(
                            this,
                            { runOnUiThread(Runnable({ this.refreshAll() })) },
                        )
                        AdbWifi.showPairingDialog(
                            this,
                            {
                                LocalAdb.probePortAsync(
                                    this,
                                    { runOnUiThread(Runnable({ this.refreshAll() })) },
                                )
                                refreshAll()
                            },
                        )
                        return@setItems
                    }
                    val nextMode =
                        if ((which == 1)) LocalAdb.ADB_MODE_PERSISTENT
                        else LocalAdb.ADB_MODE_SECURE_CLOSE
                    if (
                        (nextMode == LocalAdb.ADB_MODE_PERSISTENT &&
                            !LocalAdb.isUsbAdbSettingEnabled(this))
                    ) {
                        dialog(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_enable_adb_for_persistent_mode,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_adb_debugging_is_currently_turned_off_pe,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_enable_adb_switch,
                                ),
                                { d2, w2 ->
                                    val progress =
                                        dialog(
                                                I18n.resourceString(
                                                    this@SettingsActivity,
                                                    R.string.text_turning_on_adb,
                                                )
                                            )!!
                                            .setMessage(
                                                I18n.resourceString(
                                                    this@SettingsActivity,
                                                    R.string
                                                        .text_enabling_adb_debugging_and_switching_to,
                                                )
                                            )!!
                                            .setCancelable(false)!!
                                            .create()
                                    progress!!.show()
                                    LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_PERSISTENT)
                                    LocalAdb.enableAdbPort(
                                        this,
                                        { success, msg ->
                                            runOnUiThread({
                                                if (isFinishing()) return@runOnUiThread
                                                try {
                                                    progress.dismiss()
                                                } catch (ignored: Throwable) {}

                                                LocalAdb.setAdbMode(
                                                    this,
                                                    LocalAdb.ADB_MODE_PERSISTENT,
                                                )
                                                refreshAll()
                                                LocalAdb.probePortAsync(
                                                    this,
                                                    {
                                                        runOnUiThread(
                                                            Runnable({ this.refreshAll() })
                                                        )
                                                    },
                                                )
                                                if (list != null) {
                                                    list!!.postDelayed(
                                                        Runnable({ this.refreshAll() }),
                                                        500,
                                                    )
                                                }
                                                if (success) {
                                                    showStatusMsg(
                                                        I18n.resourceString(
                                                            this@SettingsActivity,
                                                            R.string
                                                                .text_adb_enabled_and_switched_to_persistent_a,
                                                        )
                                                    )
                                                } else {
                                                    dialog(
                                                            I18n.resourceString(
                                                                this@SettingsActivity,
                                                                R.string.text_turn_on_adb_debugging,
                                                            )
                                                        )!!
                                                        .setMessage(
                                                            I18n.resourceString(
                                                                this@SettingsActivity,
                                                                R.string
                                                                    .text_open_developer_options_and_turn_on_usb_d_c22f55,
                                                            )
                                                        )!!
                                                        .setPositiveButton(
                                                            I18n.resourceString(
                                                                this@SettingsActivity,
                                                                R.string.text_open_developer_options,
                                                            ),
                                                            { d3, w3 ->
                                                                val dev =
                                                                    Intent(
                                                                        Settings
                                                                            .ACTION_APPLICATION_DEVELOPMENT_SETTINGS
                                                                    )
                                                                if (!Suggestions.start(this, dev)) {
                                                                    val about =
                                                                        Intent(
                                                                            Settings
                                                                                .ACTION_DEVICE_INFO_SETTINGS
                                                                        )
                                                                    if (
                                                                        !Suggestions.start(
                                                                            this,
                                                                            about,
                                                                        )
                                                                    ) {
                                                                        Suggestions.start(
                                                                            this,
                                                                            Intent(
                                                                                Settings
                                                                                    .ACTION_SETTINGS
                                                                            ),
                                                                        )
                                                                    }
                                                                }
                                                            },
                                                        )!!
                                                        .setNegativeButton(
                                                            I18n.resourceString(
                                                                this@SettingsActivity,
                                                                R.string.text_cancel,
                                                            ),
                                                            null,
                                                        )!!
                                                        .show()
                                                }
                                            })
                                        },
                                    )
                                },
                            )!!
                            .setNegativeButton(
                                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                                null,
                            )!!
                            .show()
                        return@setItems
                    }
                    LocalAdb.setAdbMode(this, nextMode)
                    refreshAll()
                    if (nextMode == LocalAdb.ADB_MODE_PERSISTENT) {
                        LocalAdb.probePortAsync(
                            this,
                            { runOnUiThread(Runnable({ this.refreshAll() })) },
                        )
                    }
                    if (nextMode == LocalAdb.ADB_MODE_SECURE_CLOSE) {
                        showStatusMsg(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_secure_mode_selected_adb_will_grant_writ,
                            )
                        )
                    } else {
                        showStatusMsg(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_persistent_adb_mode_selected_port_5555_s,
                            )
                        )
                    }
                },
            )
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )
            .show()
    }

    private fun toggleAdbPort() {
        val adbOn = LocalAdb.isAdbSettingEnabled(this) || LocalAdb.portReachable
        if (adbOn) {
            confirmCloseAdbPort()
        } else {
            val progress =
                dialog(I18n.resourceString(this@SettingsActivity, R.string.text_turning_on_adb))!!
                    .setMessage(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_enabling_adb_debugging,
                        )
                    )!!
                    .setCancelable(false)!!
                    .create()
            progress!!.show()
            LocalAdb.enableAdbPort(
                this,
                { success, msg ->
                    runOnUiThread({
                        if (isFinishing()) return@runOnUiThread
                        try {
                            progress.dismiss()
                        } catch (ignored: Throwable) {}

                        refreshAll()
                        if (list != null) {
                            list!!.postDelayed(Runnable({ this.refreshAll() }), 500)
                        }
                        if (success) {
                            showStatusMsg(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_adb_debugging_enabled,
                                )
                            )
                        } else {
                            dialog(
                                    I18n.resourceString(
                                        this@SettingsActivity,
                                        R.string.text_turn_on_adb_debugging,
                                    )
                                )!!
                                .setMessage(
                                    I18n.resourceString(
                                        this@SettingsActivity,
                                        R.string
                                            .text_open_developer_options_and_turn_on_usb_d_9d4f5e,
                                    )
                                )!!
                                .setPositiveButton(
                                    I18n.resourceString(
                                        this@SettingsActivity,
                                        R.string.text_open_developer_options,
                                    ),
                                    { d, w ->
                                        val dev =
                                            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                        if (!Suggestions.start(this, dev)) {
                                            val about = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
                                            if (!Suggestions.start(this, about)) {
                                                Suggestions.start(
                                                    this,
                                                    Intent(Settings.ACTION_SETTINGS),
                                                )
                                            }
                                        }
                                    },
                                )!!
                                .setNegativeButton(
                                    I18n.resourceString(
                                        this@SettingsActivity,
                                        R.string.text_cancel,
                                    ),
                                    null,
                                )!!
                                .show()
                        }
                    })
                },
            )
        }
    }

    private fun confirmCloseAdbPort() {
        dialog(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_close_adb_disable_port_5555,
                )
            )!!
            .setMessage(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.message_this_runs_settings_put_global_adb_enabled_0_over,
                )
            )!!
            .setPositiveButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_close_adb_now),
                { d, w ->
                    if (LocalAdb.getAdbMode(this) != LocalAdb.ADB_MODE_SECURE_CLOSE) {
                        LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_SECURE_CLOSE)
                    }
                    val progress =
                        dialog(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_closing_adb,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_running_settings_put_global_adb_enabled,
                                )
                            )!!
                            .setCancelable(false)!!
                            .create()
                    progress!!.show()
                    LocalAdb.closeAdbPort(
                        this,
                        { success, msg ->
                            runOnUiThread({
                                if (isFinishing()) return@runOnUiThread
                                try {
                                    progress.dismiss()
                                } catch (ignored: Throwable) {}

                                refreshAll()
                                showStatusMsg(msg)
                            })
                        },
                    )
                },
            )!!
            .setNeutralButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_developer_options),
                { d, w ->
                    val dev = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                    if (!Suggestions.start(this, dev)) {
                        Suggestions.start(this, Intent(Settings.ACTION_SETTINGS))
                    }
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )!!
            .show()
    }

    private fun toggleKeepAliveWithWarning() {
        val currentlyOn = LocalAdb.isKeepAliveEnabled(this)
        if (currentlyOn) {
            LocalAdb.setKeepAliveEnabled(this, false)
            refreshAll()
            showStatusMsg(
                I18n.resourceString(this@SettingsActivity, R.string.text_keep_alive_disabled)
            )
            return
        }
        val hasSecure = LocalAdb.hasWriteSecureSettings(this)
        dialog(I18n.resourceString(this@SettingsActivity, R.string.text_enable_keep_alive_5ae818))!!
            .setMessage(
                if (hasSecure)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.message_keep_alive_monitors_the_accessibility_service_an,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.message_security_warning_keep_alive_monitors_and_restore,
                    )
            )!!
            .setPositiveButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_enable_keep_alive_348093),
                { d, w ->
                    LocalAdb.setKeepAliveEnabled(this, true)
                    LocalAdb.checkAndRepairPermissionsIfNeeded(this, true)
                    refreshAll()
                    showStatusMsg(
                        I18n.resourceString(this@SettingsActivity, R.string.text_keep_alive_enabled)
                    )
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )!!
            .show()
    }

    private fun pairOrRepairAdb() {
        if (LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_WIFI) {
            AdbWifi.showPairingDialog(this, Runnable({ this.refreshAll() }))
            return
        }
        val progress =
            dialog(I18n.resourceString(this@SettingsActivity, R.string.text_pair_repair_adb))!!
                .setMessage(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_connecting_to_local_adb_on_port_5555_and,
                    )
                )!!
                .setCancelable(false)!!
                .create()
        progress!!.show()

        LocalAdb.grantAllPermissions(
            this,
            { success, msg ->
                runOnUiThread({
                    if (isFinishing()) return@runOnUiThread
                    try {
                        progress.dismiss()
                    } catch (ignored: Exception) {}

                    refreshAll()
                    if (list != null) {
                        list!!.postDelayed(Runnable({ this.refreshAll() }), 350)
                        list!!.postDelayed(Runnable({ this.refreshAll() }), 900)
                    }
                    if (success) {
                        showStatusMsg(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_adb_paired_and_all_permissions_granted,
                            )
                        )
                    } else {
                        dialog(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_adb_debugging_needed,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_could_not_connect_to_local_adb_on_port_5_2d1be7,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_open_developer_options,
                                ),
                                { d, w ->
                                    val dev =
                                        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                    if (!Suggestions.start(this, dev)) {
                                        val about = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
                                        if (!Suggestions.start(this, about)) {
                                            Suggestions.start(
                                                this,
                                                Intent(Settings.ACTION_SETTINGS),
                                            )
                                        }
                                    }
                                },
                            )!!
                            .setNegativeButton(
                                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                                null,
                            )!!
                            .show()
                    }
                })
            },
        )
    }

    private fun confirmRevokeAllPermissions() {
        dialog(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_remove_revoke_all_permissions_0a9dac,
                )
            )!!
            .setMessage(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_this_will_disable_keep_alive_and_remove,
                )
            )!!
            .setPositiveButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_revoke_all_permissions),
                { d, w ->
                    val progress =
                        dialog(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_revoking_permissions,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_revoking_all_permissions,
                                )
                            )!!
                            .setCancelable(false)!!
                            .create()
                    progress!!.show()
                    LocalAdb.revokeAllPermissions(
                        this,
                        { success, msg ->
                            runOnUiThread({
                                if (isFinishing()) return@runOnUiThread
                                try {
                                    progress.dismiss()
                                } catch (ignored: Throwable) {}

                                refreshAll()
                                if (list != null) {
                                    list!!.postDelayed(Runnable({ this.refreshAll() }), 350)
                                    list!!.postDelayed(Runnable({ this.refreshAll() }), 900)
                                }
                                showStatusMsg(msg)
                            })
                        },
                    )
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )!!
            .show()
    }

    private fun showUninstallLauncherFlow() {
        val savedDebloated = CleanYourTv.getSavedDisabledPackages(this)
        val sysLaunchers = CleanYourTv.getInstalledSystemLaunchers(this, null, null)
        val toRestore = ArrayList<String?>(savedDebloated)
        for (it in sysLaunchers) {
            if (!toRestore.contains(it!!.pkg)) {
                toRestore.add(it.pkg)
            }
        }

        dialog(I18n.resourceString(this@SettingsActivity, R.string.text_uninstall_tvos_launcher))!!
            .setMessage(
                I18n.resourceString(this, R.string.uninstall_restore_permissions_explanation)
            )!!
            .setPositiveButton(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_restore_apps_launchers_first,
                ),
                { d, w ->
                    if (!toRestore.isEmpty()) {
                        CleanYourTv.enablePackagesList(
                            this,
                            toRestore,
                            true,
                            Runnable({ this.revokeAndRedirectToUninstall() }),
                        )
                    } else {
                        revokeAndRedirectToUninstall()
                    }
                },
            )!!
            .setNeutralButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_skip_restore_continue),
                { d, w -> revokeAndRedirectToUninstall() },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )!!
            .show()
    }

    private fun revokeAndRedirectToUninstall() {
        LocalAdb.setKeepAliveEnabled(this, false)
        val progress =
            dialog(I18n.resourceString(this@SettingsActivity, R.string.text_preparing_uninstall))!!
                .setMessage(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_revoking_all_permissions_and_opening_and,
                    )
                )!!
                .setCancelable(false)!!
                .create()
        progress!!.show()
        LocalAdb.revokeAllPermissions(
            this,
            { success, msg ->
                runOnUiThread({
                    if (isFinishing()) return@runOnUiThread
                    try {
                        progress.dismiss()
                    } catch (ignored: Throwable) {}

                    val pkgUri = android.net.Uri.parse("package:" + getPackageName())
                    val uninstall =
                        Intent(Intent.ACTION_DELETE, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (!Suggestions.start(this, uninstall)) {
                        val uninstallAlt =
                            Intent(Intent.ACTION_UNINSTALL_PACKAGE, pkgUri)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (!Suggestions.start(this, uninstallAlt)) {
                            val details =
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            if (!Suggestions.start(this, details)) {
                                Suggestions.start(
                                    this,
                                    Intent(Settings.ACTION_APPLICATION_SETTINGS),
                                )
                            }
                        }
                    }
                })
            },
        )
    }

    private fun promptManualDebloatWarning() {
        dialog(I18n.resourceString(this@SettingsActivity, R.string.text_manual_debloat_warning))!!
            .setMessage(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.message_warning_manual_debloat_lists_all_system_apps_ins,
                )
            )!!
            .setPositiveButton(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_i_understand_open_manual_debloat,
                ),
                { d, w ->
                    cytManualItems = null
                    cytManualFilterQuery = ""
                    openSubMenu("cyt_manual")
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )!!
            .show()
    }

    // ================================================================ Native Right-Side Sub-Menus

    private fun backSubMenuRow() {
        row(
            (if (I18n.isRtl(this)) "\u2192  " else "\u2190  ") +
                I18n.resourceString(this@SettingsActivity, R.string.text_back),
            { "" },
            Runnable({ this.closeSubMenu() }),
        )
    }

    private fun renderSubMenu(subId: String?) {
        if (subId == null) return
        if ("dock_size" == subId) {
            subMenuDockSize()
        } else if ("home_dashboard" == subId) {
            subMenuHomeDashboard()
        } else if ("releases_countries" == subId) {
            subMenuReleasesCountries()
        } else if ("news_country" == subId) {
            subMenuNewsCountry()
        } else if ("prayer_location" == subId) {
            subMenuPrayerLocation()
        } else if ("cp_inputs_mgr" == subId) {
            subMenuControlPanelInputs()
        } else if ("cp_notif_hidden_apps" == subId) {
            subMenuNotificationHiddenApps()
        } else if ("applock_mgr" == subId) {
            subMenuAppLock()
        } else if ("search_apps" == subId) {
            subMenuSearchApps()
        } else if (subId.startsWith("custom_wall:")) {
            subMenuCustomWallpaper(subId.substring("custom_wall:".length))
        } else if ("ambient_themes" == subId) {
            subMenuAmbientThemes()
        } else if ("lock_screen_settings" == subId) {
            subMenuLockScreenSettings()
        } else if ("weather_source" == subId) {
            subMenuWeatherSource()
        } else if ("top_shelf" == subId) {
            subMenuTopShelf()
        } else if ("nuvio_apps" == subId) {
            subMenuNuvioApps()
        } else if (subId.startsWith("profile_actions:")) {
            subMenuProfileActions(subId.substring("profile_actions:".length))
        } else if (subId.startsWith("cp_app:")) {
            subMenuControlPanelApps(subId.substring("cp_app:".length))
        } else if (subId.startsWith("cp_act:")) {
            val rest = subId.substring("cp_act:".length)
            val colon = rest.indexOf(':')
            if (colon > 0) {
                subMenuControlPanelActivities(rest.substring(0, colon), rest.substring(colon + 1))
            }
        } else if (subId.startsWith("bm_key:")) {
            try {
                val code = Integer.parseInt(subId.substring("bm_key:".length))
                subMenuButtonKey(code)
            } catch (ignored: NumberFormatException) {
                closeSubMenu()
            }
        } else if (subId.startsWith("bm_tap:")) {
            val rest = subId.substring("bm_tap:".length)
            val colon = rest.indexOf(':')
            if (colon > 0) {
                try {
                    val code = Integer.parseInt(rest.substring(0, colon))
                    val tap = Integer.parseInt(rest.substring(colon + 1))
                    subMenuButtonTapTarget(code, tap)
                } catch (ignored: NumberFormatException) {
                    closeSubMenu()
                }
            }
        } else if ("default_home" == subId) {
            subMenuDefaultHome()
        } else if ("check_permissions" == subId) {
            subMenuCheckPermissions()
        } else if ("cyt_models" == subId) {
            subMenuCytModels()
        } else if ("cyt_models_all" == subId) {
            subMenuCytAllModels()
        } else if ("cyt_models_scan" == subId) {
            subMenuCytScannedModels()
        } else if ("cyt_debloat" == subId) {
            subMenuCytDebloat()
        } else if ("cyt_launchers" == subId) {
            subMenuCytSystemLaunchers()
        } else if ("cyt_manual" == subId) {
            subMenuCytManualDebloat()
        } else if ("cyt_saved" == subId) {
            subMenuCytSavedDisabled()
        } else if ("cyt_restore" == subId) {
            subMenuCytRestore()
        }
    }

    private fun subMenuControlPanelInputs() {
        screen!!.heading = I18n.resourceString(this@SettingsActivity, R.string.text_inputs)
        backSubMenuRow()
        val allInputs = Inputs.listAllForSettings(this)
        for (`in` in allInputs) {
            val key = Inputs.getInputKey(`in`)
            val origTitle =
                if (`in`!!.origLabel != null && !`in`.origLabel!!.isEmpty()) `in`.origLabel
                else `in`.label
            section(origTitle!!.toUpperCase(I18n.locale(this)))
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_hide_input),
                {
                    if (Inputs.isInputHidden(this, key))
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    val next = !Inputs.isInputHidden(this, key)
                    Inputs.setInputHidden(this, key, next)
                    refreshAll()
                },
            )
            twoLineRow(
                I18n.resourceString(this@SettingsActivity, R.string.text_custom_label),
                {
                    val custom = Inputs.getCustomInputLabel(this, key)
                    if (custom.isEmpty())
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_change_name_of_input,
                        )
                    else
                        custom +
                            "  ·  " +
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_change_name_of_input,
                            )
                },
                { promptCustomInputLabelDialog(`in`) },
            )
        }
    }

    private fun promptCustomInputLabelDialog(`in`: Inputs.Input?) {
        val key = Inputs.getInputKey(`in`)
        val origTitle =
            if (`in`!!.origLabel != null && !`in`.origLabel!!.isEmpty()) `in`.origLabel
            else `in`.label
        val et = android.widget.EditText(this)
        et.setSingleLine(true)
        et.setHint(origTitle)
        val currentCustom = Inputs.getCustomInputLabel(this, key)
        et.setText(currentCustom)
        et.setSelection(et.getText()!!.length)
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(et)
        val dlg =
            dialog(
                    origTitle +
                        " — " +
                        I18n.resourceString(this@SettingsActivity, R.string.text_custom_label)
                )!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_save),
                    { d, w ->
                        Inputs.setCustomInputLabel(
                            this,
                            key,
                            et.getText()!!.toString().trim({ it <= ' ' }),
                        )
                        rebuildMainRows()
                    },
                )!!
                .setNeutralButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_reset_to_default),
                    { d, w ->
                        Inputs.setCustomInputLabel(this, key, "")
                        rebuildMainRows()
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(et, dlg)
        et.requestFocus()
    }

    private fun subMenuDockSize() {
        screen!!.heading = I18n.resourceString(this@SettingsActivity, R.string.text_dock_size)
        backSubMenuRow()
        section(I18n.resourceString(this@SettingsActivity, R.string.text_dock_scale_50_to_50))
        val curPct = Scenes.getDockScalePercent(this)
        val curRows = Scenes.getDockRows(this)
        val steps = intArrayOf(50, 60, 70, 80, 90, 100, 110, 120, 130, 140, 150)
        for (i in steps.indices) {
            val pct = steps[i]
            val diff = pct - 100
            val maxApps = SceneHome.computeDockMaxApps(this, pct, curRows, true)
            val label: String?
            if (diff == 0) {
                label =
                    "100% (" +
                        I18n.resourceString(this@SettingsActivity, R.string.text_default) +
                        ")"
            } else if (diff > 0) {
                label = pct.toString() + "% (+" + diff + "%)"
            } else {
                label = pct.toString() + "% (" + diff + "%)"
            }
            val capNote = I18n.resourceString(this, R.string.settings_dock_max_apps, maxApps)
            val sub =
                (capNote +
                    " · " +
                    (if (diff > 0)
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.settings_dock_larger_sub,
                        )
                    else
                        (if (diff < 0)
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_smaller_more_compact_dock,
                            )
                        else
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_standard_apple_tvos_dock_size,
                            ))))
            choiceRow(
                label,
                sub,
                curPct == pct,
                {
                    Scenes.setDockScalePercent(this, pct)
                    rebuildMainRows()
                    showStatusMsg(
                        I18n.resourceString(this, R.string.settings_dock_size_set_max, pct, maxApps)
                    )
                },
            )
        }
    }

    private fun subMenuAppLock() {
        screen!!.heading = I18n.resourceString(this@SettingsActivity, R.string.applock_title)
        backSubMenuRow()
        infoNote(I18n.resourceString(this@SettingsActivity, R.string.applock_info))

        section(I18n.resourceString(this@SettingsActivity, R.string.applock_security_section))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.applock_change_pin),
            { chev() },
            {
                PinLock.promptSetPin(
                    this,
                    I18n.resourceString(this@SettingsActivity, R.string.applock_change_pin),
                    { pin ->
                        PinLock.setAppLockPin(this, pin)
                        showStatusMsg(
                            I18n.resourceString(this@SettingsActivity, R.string.applock_pin_changed)
                        )
                    },
                )
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.applock_remove_pin),
            { "" },
            {
                dialog(I18n.resourceString(this@SettingsActivity, R.string.applock_remove_pin))!!
                    .setMessage(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.applock_remove_pin_confirm,
                        )
                    )!!
                    .setPositiveButton(
                        I18n.resourceString(this@SettingsActivity, R.string.text_delete),
                        { d, w ->
                            PinLock.clearAppLockPin(this)
                            closeSubMenu()
                            showStatusMsg(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.applock_pin_removed,
                                )
                            )
                        },
                    )!!
                    .setNegativeButton(
                        I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                        null,
                    )!!
                    .show()
            },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.applock_manage_apps))
        val pm = getPackageManager()
        val appsMap = java.util.LinkedHashMap<String?, String?>()
        val selfPkg = getPackageName()
        val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        for (cat in cats) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm!!.queryIntentActivities(q, 0)) {
                if (ri == null || ri.activityInfo == null) continue
                val pkg = ri.activityInfo!!.packageName
                if (pkg == null || selfPkg == pkg || appsMap.containsKey(pkg)) continue
                val cn = android.content.ComponentName(pkg, ri.activityInfo!!.name)
                val defLbl = ri.loadLabel(pm).toString()
                val lbl =
                    MainActivity.getCustomAppName(this, cn.flattenToShortString(), pkg, defLbl)
                appsMap.put(pkg, if ((lbl != null && !lbl.isEmpty())) lbl else pkg)
            }
        }
        val appList = ArrayList<MutableMap.MutableEntry<String?, String?>?>(appsMap.entries)
        Collections.sort<MutableMap.MutableEntry<String?, String?>?>(
            appList,
            { a, b -> a?.value.orEmpty().compareTo(b?.value.orEmpty(), ignoreCase = true) },
        )
        for (ent in appList) {
            val pkg = ent!!.key
            row(
                ent.value,
                {
                    if (PinLock.isAppLocked(this, pkg))
                        I18n.resourceString(this@SettingsActivity, R.string.applock_status_locked)
                    else
                        I18n.resourceString(this@SettingsActivity, R.string.applock_status_unlocked)
                },
                {
                    val next = !PinLock.isAppLocked(this, pkg)
                    PinLock.setAppLocked(this, pkg, next)
                    refreshAll()
                },
            )
        }
    }

    private fun subMenuNotificationHiddenApps() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.settings_notif_hidden_apps)
        backSubMenuRow()
        infoNote(
            I18n.resourceString(this@SettingsActivity, R.string.settings_notif_hidden_apps_info)
        )

        val pm = getPackageManager()
        val activeOrHidden = java.util.LinkedHashMap<String?, String?>()
        activeOrHidden.putAll(MediaWatchService.getActiveNotificationSourceApps(this)!!)
        val hiddenSet = ControlPanelOverlay.getHiddenNotificationPackages(this)
        for (hPkg in hiddenSet) {
            if (hPkg == null || hPkg.isEmpty() || activeOrHidden.containsKey(hPkg)) continue
            var lbl = hPkg
            try {
                val ai = pm!!.getApplicationInfo(hPkg, 0)
                val cs = pm.getApplicationLabel(ai)
                if (cs != null && cs.length > 0) lbl = cs.toString()
            } catch (ignored: Throwable) {}

            activeOrHidden.put(hPkg, lbl)
        }

        if (!activeOrHidden.isEmpty()) {
            val topList =
                ArrayList<MutableMap.MutableEntry<String?, String?>?>(activeOrHidden.entries)
            Collections.sort<MutableMap.MutableEntry<String?, String?>?>(
                topList,
                { a, b -> a?.value.orEmpty().compareTo(b?.value.orEmpty(), ignoreCase = true) },
            )
            section(I18n.resourceString(this@SettingsActivity, R.string.settings_notif_active_apps))
            for (ent in topList) {
                val pkg = ent!!.key
                row(
                    ent.value,
                    {
                        if (ControlPanelOverlay.isNotificationAppHidden(this, pkg))
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.settings_notif_status_hidden,
                            )
                        else
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.settings_notif_status_shown,
                            )
                    },
                    {
                        val nextHidden = !ControlPanelOverlay.isNotificationAppHidden(this, pkg)
                        ControlPanelOverlay.setNotificationAppHidden(this, pkg, nextHidden)
                        refreshAll()
                    },
                )
            }
        }

        val installed = java.util.LinkedHashMap<String?, String?>()
        val selfPkg = getPackageName()
        val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        for (cat in cats) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm!!.queryIntentActivities(q, 0)) {
                if (ri == null || ri.activityInfo == null) continue
                val pkg = ri.activityInfo!!.packageName
                if (
                    (pkg == null ||
                        selfPkg == pkg ||
                        activeOrHidden.containsKey(pkg) ||
                        installed.containsKey(pkg))
                ) {
                    continue
                }
                val cn = android.content.ComponentName(pkg, ri.activityInfo!!.name)
                val defLbl = ri.loadLabel(pm).toString()
                val lbl =
                    MainActivity.getCustomAppName(this, cn.flattenToShortString(), pkg, defLbl)
                installed.put(pkg, if ((lbl != null && !lbl.isEmpty())) lbl else pkg)
            }
        }

        if (!installed.isEmpty()) {
            val appList = ArrayList<MutableMap.MutableEntry<String?, String?>?>(installed.entries)
            Collections.sort<MutableMap.MutableEntry<String?, String?>?>(
                appList,
                { a, b -> a?.value.orEmpty().compareTo(b?.value.orEmpty(), ignoreCase = true) },
            )
            section(
                I18n.resourceString(this@SettingsActivity, R.string.settings_notif_installed_apps)
            )
            for (ent in appList) {
                val pkg = ent!!.key
                row(
                    ent.value,
                    {
                        if (ControlPanelOverlay.isNotificationAppHidden(this, pkg))
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.settings_notif_status_hidden,
                            )
                        else
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.settings_notif_status_shown,
                            )
                    },
                    {
                        val nextHidden = !ControlPanelOverlay.isNotificationAppHidden(this, pkg)
                        ControlPanelOverlay.setNotificationAppHidden(this, pkg, nextHidden)
                        refreshAll()
                    },
                )
            }
        }

        section(I18n.resourceString(this@SettingsActivity, R.string.text_reset_043c3c))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.settings_notif_reset_hidden),
            { "" },
            {
                ControlPanelOverlay.clearHiddenNotificationPackages(this)
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.settings_notif_reset_hidden_done,
                    )
                )
            },
        )
    }

    private fun subMenuSearchApps() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.settings_searchable_apps_heading)
        backSubMenuRow()
        infoNote(I18n.resourceString(this@SettingsActivity, R.string.settings_searchable_apps_info))
        section(
            I18n.resourceString(this@SettingsActivity, R.string.settings_installed_searchable_apps)
        )
        val apps = Search.discoverAllSearchableApps(this)
        if (apps.isEmpty()) {
            infoNote(
                I18n.resourceString(this@SettingsActivity, R.string.settings_no_searchable_apps)
            )
        } else {
            for (entry in apps) {
                val tag =
                    if (entry!!.hasApi)
                        I18n.resourceString(this@SettingsActivity, R.string.settings_in_app_tab_api)
                    else I18n.resourceString(this@SettingsActivity, R.string.settings_app_search)
                row(
                    entry.label + "  (" + tag + ")",
                    {
                        if (Search.isSearchAppEnabled(this, entry.pkg))
                            I18n.resourceString(this@SettingsActivity, R.string.status_on)
                        else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                    },
                    {
                        val next = !Search.isSearchAppEnabled(this, entry.pkg)
                        Search.setSearchAppEnabled(this, entry.pkg, next)
                        refreshAll()
                    },
                )
            }
        }
        section(I18n.resourceString(this@SettingsActivity, R.string.text_reset_043c3c))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.settings_reset_searchable_apps),
            { "" },
            {
                Search.resetSearchAppPreferences(this)
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.settings_reset_searchable_apps_done,
                    )
                )
            },
        )
    }

    private fun subMenuHomeDashboard() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_home_screen_widget_settings)
        backSubMenuRow()
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_tip_press_and_hold_ok_on_any_widget_on_t,
            )
        )
        section(I18n.resourceString(this@SettingsActivity, R.string.text_home_screen_widgets))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_enable_home_dashboard),
            {
                if (HomeDashboard.isEnabled(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                HomeDashboard.setEnabled(this, !HomeDashboard.isEnabled(this))
                rebuildMainRows()
            },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_show_widgets_when_selected_app_has_no_co,
            ),
            {
                if (HomeDashboard.isShowWhenNoCw(this))
                    I18n.resourceString(this@SettingsActivity, R.string.status_on)
                else I18n.resourceString(this@SettingsActivity, R.string.status_off)
            },
            {
                HomeDashboard.setShowWhenNoCw(this, !HomeDashboard.isShowWhenNoCw(this))
                refreshAll()
            },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_dashboard_widgets))
        val order = HomeDashboard.getWidgetOrder(this)
        for (i in order.indices) {
            val wid = order.get(i)
            row(
                HomeDashboard.getWidgetEmojiById(wid) +
                    HomeDashboard.getWidgetTitleById(this, wid)!!,
                {
                    if (HomeDashboard.isWidgetEnabledById(this, wid))
                        I18n.resourceString(this@SettingsActivity, R.string.status_on)
                    else I18n.resourceString(this@SettingsActivity, R.string.status_off)
                },
                {
                    HomeDashboard.setWidgetEnabledById(
                        this,
                        wid,
                        !HomeDashboard.isWidgetEnabledById(this, wid),
                    )
                    refreshAll()
                },
            )
        }

        section(I18n.resourceString(this@SettingsActivity, R.string.text_widget_settings))
        row(
            "🌍  " + I18n.resourceString(this, R.string.text_releases_country_setting) + "…",
            { HomeDashboard.getReleasesCountriesSummary(this) },
            { openSubMenu("releases_countries") },
        )
        row(
            "📰  " + I18n.resourceString(this, R.string.text_news_country_setting) + "…",
            { HomeDashboard.getNewsCountrySummary(this) },
            { openSubMenu("news_country") },
        )
        row(
            "🕌  " +
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_prayer_times_location_3a3188,
                ) +
                "…",
            { HomeDashboard.getPrayerLocationSummary(this) },
            { openSubMenu("prayer_location") },
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_prayer_calculation_method_92d541,
            ),
            { HomeDashboard.getPrayerMethodName(this) },
            Runnable({ this.promptPrayerMethodDialog() }),
        )
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_add_favorite_football_team_0ba5b6,
            ),
            { "＋" },
            Runnable({ this.promptAddFavoriteTeamDialog() }),
        )
        row(
            "📅  " +
                I18n.resourceString(this@SettingsActivity, R.string.settings_calendar_ical_url),
            {
                if (NotesCalendarWidgets.getIcalUrl(this).isEmpty())
                    I18n.resourceString(this@SettingsActivity, R.string.text_not_set)
                else I18n.resourceString(this@SettingsActivity, R.string.settings_configured_check)
            },
            { NotesCalendarWidgets.promptIcalUrlDialog(this, Runnable({ this.refreshAll() })) },
        )
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_displayed_when_no_app_is_focused_when_fo,
            )
        )
    }

    private fun subMenuReleasesCountries() {
        screen!!.heading = I18n.resourceString(this, R.string.text_releases_country_setting)
        backSubMenuRow()

        val autoMode = HomeDashboard.isReleasesCountryAuto(this)
        val autoCode = HomeDashboard.defaultCountryForUiLang(this)
        var autoCountryLabel: String? = autoCode
        for (i in HomeDashboard.RELEASES_COUNTRIES.indices) {
            if (autoCode == HomeDashboard.RELEASES_COUNTRIES[i]!![0]) {
                autoCountryLabel =
                    HomeDashboard.RELEASES_COUNTRIES[i]!![1] +
                        " " +
                        HomeDashboard.RELEASES_COUNTRIES[i]!![2]
                break
            }
        }

        section(I18n.resourceString(this@SettingsActivity, R.string.text_region_mode))
        choiceRow(
            I18n.resourceString(this, R.string.text_releases_country_auto),
            I18n.resourceString(this@SettingsActivity, R.string.text_currently_synced_to_d6cd7b) +
                autoCountryLabel!!,
            autoMode,
            {
                HomeDashboard.setReleasesCountryAuto(
                    this,
                    !HomeDashboard.isReleasesCountryAuto(this),
                )
                HomeDashboard.fetchLatestReleases(this, true, null)
                rebuildMainRows()
            },
        )

        section(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_countries_select_one_or_multiple,
            )
        )
        for (i in HomeDashboard.RELEASES_COUNTRIES.indices) {
            val code = HomeDashboard.RELEASES_COUNTRIES[i]!![0]
            val flag = HomeDashboard.RELEASES_COUNTRIES[i]!![1]
            val name = HomeDashboard.RELEASES_COUNTRIES[i]!![2]
            val selected = HomeDashboard.isReleasesCountrySelected(this, code)
            choiceRow(
                flag + "  " + name + " (" + code + ")",
                if (selected)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_selected_press_ok_to_toggle,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_press_ok_to_include_releases_from_this_c,
                    ),
                selected,
                {
                    HomeDashboard.toggleReleasesCountry(this, code)
                    HomeDashboard.fetchLatestReleases(this, true, null)
                    rebuildMainRows()
                },
            )
        }
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_by_default_most_watched_automatically_sy,
            )
        )
    }

    private fun subMenuNewsCountry() {
        screen!!.heading = I18n.resourceString(this, R.string.text_news_country_setting)
        backSubMenuRow()

        val autoMode = HomeDashboard.isNewsCountryAuto(this)
        val autoCode = HomeDashboard.defaultCountryForUiLang(this)
        val autoLabel = HomeDashboard.getNewsCountryDisplayName(autoCode) + " (" + autoCode + ")"

        section(I18n.resourceString(this@SettingsActivity, R.string.text_region_mode))
        choiceRow(
            I18n.resourceString(this, R.string.text_news_country_auto),
            I18n.resourceString(this@SettingsActivity, R.string.text_currently_synced_to_d6cd7b) +
                autoLabel,
            autoMode,
            {
                HomeDashboard.setNewsCountry(this, null)
                HomeDashboard.fetchLiveNews(this, true, null)
                rebuildMainRows()
            },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_country))
        val activeCode = HomeDashboard.getEffectiveNewsCountry(this)
        for (i in HomeDashboard.NEWS_COUNTRIES.indices) {
            val code = HomeDashboard.NEWS_COUNTRIES[i]!![0]
            val name = HomeDashboard.NEWS_COUNTRIES[i]!![1]
            val selected = !autoMode && code!!.equals(activeCode, ignoreCase = true)
            choiceRow(
                name + " (" + code + ")",
                if (selected) I18n.resourceString(this@SettingsActivity, R.string.text_selected)
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_press_ok_to_select_this_country,
                    ),
                selected,
                {
                    HomeDashboard.setNewsCountry(this, code)
                    HomeDashboard.fetchLiveNews(this, true, null)
                    rebuildMainRows()
                },
            )
        }
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_by_default_live_news_automatically_syncs,
            )
        )
    }

    private fun subMenuPrayerLocation() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_prayer_times_location_3a3188)
        backSubMenuRow()

        val autoMode = HomeDashboard.isPrayerLocationAuto(this)
        val wxCity = Weather.place(this)

        section(I18n.resourceString(this@SettingsActivity, R.string.text_location_mode))
        choiceRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_sync_with_weather_location),
            if ((wxCity != null && !wxCity.isEmpty()))
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_currently_synced_to_e6a065,
                ) + wxCity
            else
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_automatically_follows_your_weather_locat,
                ),
            autoMode,
            {
                HomeDashboard.setPrayerLocationAuto(this)
                HomeDashboard.fetchPrayerTimes(this, true, null)
                rebuildMainRows()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_search_city_or_country_96234e),
            { chev() },
            Runnable({ this.promptPrayerCitySearchDialog() }),
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_popular_cities))
        val curCustom = HomeDashboard.getEffectivePrayerCity(this)
        for (i in HomeDashboard.PRAYER_POPULAR_CITIES.indices) {
            val label = HomeDashboard.PRAYER_POPULAR_CITIES[i][0]
            val lat = java.lang.Double.parseDouble(HomeDashboard.PRAYER_POPULAR_CITIES[i][1])
            val lon = java.lang.Double.parseDouble(HomeDashboard.PRAYER_POPULAR_CITIES[i][2])
            val selected = !autoMode && label.equals(curCustom, ignoreCase = true)
            choiceRow(
                label,
                if (selected) I18n.resourceString(this@SettingsActivity, R.string.text_selected)
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_press_ok_to_select_this_city,
                    ),
                selected,
                {
                    HomeDashboard.setPrayerLocation(this, label, lat, lon)
                    HomeDashboard.fetchPrayerTimes(this, true, null)
                    rebuildMainRows()
                },
            )
        }
        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_by_default_prayer_times_syncs_with_the_w,
            )
        )
    }

    private fun promptPrayerCitySearchDialog() {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_city_or_country_e_g_istanbul_london,
            )
        )
        `in`.setInputType(
            android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            dialog(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_search_city_or_country_65bcc6,
                    )
                )!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_search_946f53),
                    { d, w ->
                        val q = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (q.isEmpty()) return@setPositiveButton
                        showStatusMsg(
                            I18n.resourceString(this@SettingsActivity, R.string.text_searching)
                        )
                        Thread({
                                var found: List<Weather.Place?>?
                                try {
                                    found = Weather.search(q)
                                } catch (e: Exception) {
                                    found = null
                                }

                                val res = found
                                runOnUiThread({ showPrayerCityMatches(q, res) })
                            })
                            .start()
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    private fun showPrayerCityMatches(q: String?, res: List<Weather.Place?>?) {
        if (isFinishing()) return
        showStatusMsg(null)
        if (res == null) {
            showStatusMsg(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_couldn_t_search_check_the_internet_conne,
                )
            )
            return
        }
        if (res.isEmpty()) {
            showStatusMsg(I18n.resourceString(this, R.string.message_no_place_found, q))
            return
        }
        val names = arrayOfNulls<String?>(res.size)
        for (i in res.indices) {
            val pl = res.get(i)
            names[i] =
                if (pl!!.detail!!.isEmpty()) pl.name else (pl.name + "  \u00b7  " + pl.detail)
        }
        GlassChoices(
                this,
                I18n.resourceString(this@SettingsActivity, R.string.text_matching_places),
            )
            .setItems(
                names,
                { d, which ->
                    val picked = res.get(which)
                    val label =
                        if (picked!!.detail!!.isEmpty()) picked.name
                        else (picked.name + ", " + picked.detail)
                    HomeDashboard.setPrayerLocation(this, label, picked.lat, picked.lon)
                    HomeDashboard.fetchPrayerTimes(this, true, null)
                    rebuildMainRows()
                },
            )
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )
            .show()
    }

    private fun promptPrayerMethodDialog() {
        val cur = HomeDashboard.getPrayerMethod(this)
        val opts = arrayOfNulls<String?>(HomeDashboard.PRAYER_METHOD_IDS.size)
        for (i in opts.indices) {
            opts[i] =
                ((if (HomeDashboard.PRAYER_METHOD_IDS[i] == cur) "✓ " else "   ") +
                    HomeDashboard.PRAYER_METHOD_NAMES[i])
        }
        GlassChoices(
                this,
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_prayer_calculation_method_f4f921,
                ),
            )
            .setItems(
                opts,
                { d, which ->
                    if (which >= 0 && which < HomeDashboard.PRAYER_METHOD_IDS.size) {
                        HomeDashboard.setPrayerMethod(this, HomeDashboard.PRAYER_METHOD_IDS[which])
                        refreshAll()
                    }
                },
            )
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )
            .show()
    }

    private fun promptAddFavoriteTeamDialog() {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint("e.g. Qarabağ, Galatasaray, Real Madrid")
        val dlg =
            dialog(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_add_favorite_football_team_56b172,
                    )
                )!!
                .setView(`in`)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_add),
                    { d, w ->
                        val name = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (!name.isEmpty()) {
                            HomeDashboard.addCustomFavoriteTeam(this, name)
                            showStatusMsg(
                                I18n.resourceString(
                                    this,
                                    R.string.football_favorite_team_added,
                                    name,
                                )
                            )
                        }
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    private fun wallpaperQualityRow() {
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_wallpaper_quality),
            { CustomMedia.getWallpaperQualityLabel(this) },
            {
                val next = !CustomMedia.isMaxResolutionWallpaperEnabled(this)
                CustomMedia.setMaxResolutionWallpaperEnabled(this, next)
                SCENE_THUMB_CACHE.clear()
                sCachedBackdropKey = null
                if (next) {
                    if (
                        (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE) &&
                            CustomMedia.getCustomWallpaperSubMode(this, CustomMedia.SCOPE_SCENE) ==
                                CustomMedia.CUSTOM_MODE_REDDIT)
                    ) {
                        CustomMedia.fetchNextRedditWallpaperAsync(
                            this,
                            CustomMedia.SCOPE_SCENE,
                            null,
                        )
                    }
                    if (
                        (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC) &&
                            CustomMedia.getCustomWallpaperSubMode(
                                this,
                                CustomMedia.SCOPE_CLASSIC,
                            ) == CustomMedia.CUSTOM_MODE_REDDIT)
                    ) {
                        CustomMedia.fetchNextRedditWallpaperAsync(
                            this,
                            CustomMedia.SCOPE_CLASSIC,
                            null,
                        )
                    }
                }
                refreshAll()
            },
        )
    }

    private fun subMenuCustomWallpaper(scope: String?) {
        val isScene = CustomMedia.SCOPE_SCENE == scope
        screen!!.heading =
            if (isScene)
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_night_scenes_custom_wallpaper,
                )
            else I18n.resourceString(this@SettingsActivity, R.string.text_classic_custom_wallpaper)
        backSubMenuRow()

        val subMode = CustomMedia.getCustomWallpaperSubMode(this, scope)
        section(
            I18n.resourceString(this@SettingsActivity, R.string.text_custom_wallpaper_mode_9acb13)
        )
        choiceRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_single_multi_wallpapers),
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_add_as_many_custom_wallpapers_as_you_wan,
            ),
            subMode == CustomMedia.CUSTOM_MODE_SINGLE_MULTI,
            {
                CustomMedia.setCustomWallpaperSubMode(
                    this,
                    scope,
                    CustomMedia.CUSTOM_MODE_SINGLE_MULTI,
                )
                rebuildMainRows()
            },
        )
        choiceRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_shuffle_folder_dc8ec3),
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_select_a_folder_and_enable_or_disable_in,
            ),
            subMode == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE,
            {
                CustomMedia.setCustomWallpaperSubMode(
                    this,
                    scope,
                    CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE,
                )
                rebuildMainRows()
            },
        )
        choiceRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_reddit_wallpapers),
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_auto_changing_1080p_4k_wallpapers_from_y,
            ),
            subMode == CustomMedia.CUSTOM_MODE_REDDIT,
            {
                CustomMedia.setCustomWallpaperSubMode(this, scope, CustomMedia.CUSTOM_MODE_REDDIT)
                CustomMedia.fetchNextRedditWallpaperAsync(this, scope, null)
                rebuildMainRows()
            },
        )

        wallpaperQualityRow()
        infoNote(I18n.resourceString(this@SettingsActivity, R.string.text_wallpaper_quality_hint))

        if (subMode == CustomMedia.CUSTOM_MODE_SINGLE_MULTI) {
            section(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_custom_wallpapers_unlimited,
                )
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_auto_change_interval),
                { Scenes.getStayIntervalLabel(this) },
                {
                    Scenes.cycleStaySeconds(this)
                    refreshAll()
                },
            )
            row(
                "＋  " + I18n.resourceString(this@SettingsActivity, R.string.text_add_new_wallpaper),
                { I18n.resourceString(this@SettingsActivity, R.string.text_choose_image_d3f17f) },
                {
                    val wb = CustomMedia.getPreferredWallpaperBounds(this)
                    CustomMedia.showImageFilePicker(
                        this,
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_select_wallpaper_image,
                        ),
                        false,
                        wb[0],
                        wb[1],
                        null,
                        null,
                        { bmp ->
                            val slot = CustomMedia.addCustomWallpaperSlot(this, scope, bmp)
                            if (isScene) {
                                Scenes.enableCustomScene(this, slot, true)
                            }
                            rebuildMainRows()
                            showStatusMsg(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_added_custom_wallpaper_s,
                                    slot,
                                )
                            )
                        },
                    )
                },
            )

            val totalSlots = CustomMedia.getCustomSlotCount(this, scope)
            val activeSlot = CustomMedia.getActiveCustomSlot(this, scope)
            for (s in 1..totalSlots) {
                val slot = s
                val exists =
                    if (isScene) CustomMedia.hasCustomSceneWallpaper(this, slot)
                    else CustomMedia.hasCustomClassicWallpaper(this, slot)
                if (!exists) continue
                val slotTitle =
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_custom_wallpaper_1e4315,
                    ) + slot
                val isSelected =
                    if (isScene) Scenes.isSceneEnabled(this, Scenes.customSlotToId(slot))
                    else (activeSlot == slot)
                choiceRow(
                    slotTitle,
                    if (isScene)
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_tap_to_toggle_in_scene_rotation_long_pre,
                        )
                    else
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_tap_to_set_as_active_wallpaper,
                        ),
                    isSelected,
                    {
                        CustomMedia.setActiveCustomSlot(this, scope, slot)
                        if (isScene) {
                            val cid = Scenes.customSlotToId(slot)
                            Scenes.enableCustomScene(this, slot, !Scenes.isSceneEnabled(this, cid))
                        }
                        rebuildMainRows()
                    },
                )
                row(
                    "   ↻  " +
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_replace_wallpaper,
                        ) +
                        slot,
                    {
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_image_d3f17f,
                        )
                    },
                    {
                        val wb = CustomMedia.getPreferredWallpaperBounds(this)
                        CustomMedia.showImageFilePicker(
                            this,
                            slotTitle,
                            false,
                            wb[0],
                            wb[1],
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_remove_this_wallpaper,
                            ),
                            {
                                CustomMedia.removeCustomWallpaperSlot(this, scope, slot)
                                rebuildMainRows()
                            },
                            { bmp ->
                                if (isScene) {
                                    CustomMedia.setCustomSceneWallpaper(this, slot, bmp)
                                } else {
                                    CustomMedia.setCustomClassicWallpaper(this, slot, bmp)
                                }
                                CustomMedia.setActiveCustomSlot(this, scope, slot)
                                rebuildMainRows()
                            },
                        )
                    },
                )
                if (isScene) {
                    val hasFg = CustomMedia.hasCustomSceneForeground(this, slot)
                    row(
                        "   ✦  " +
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_depth_effect_foreground_png,
                            ) +
                            slot,
                        {
                            if (hasFg)
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_set_png_cutout,
                                )
                            else
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_none_choose_png,
                                )
                        },
                        {
                            CustomMedia.showImageFilePicker(
                                this,
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_select_transparent_png_foreground,
                                ) + " (#" + slot + ")",
                                false,
                                1920,
                                1080,
                                if (hasFg)
                                    I18n.resourceString(
                                        this@SettingsActivity,
                                        R.string.text_remove_foreground_cutout,
                                    )
                                else null,
                                if (hasFg)
                                    Runnable {
                                        CustomMedia.clearCustomSceneForeground(this, slot)
                                        rebuildMainRows()
                                        showStatusMsg(
                                            I18n.resourceString(
                                                this@SettingsActivity,
                                                R.string.text_depth_effect_foreground_removed,
                                            )
                                        )
                                    }
                                else null,
                                { bmp ->
                                    CustomMedia.setCustomSceneForeground(this, slot, bmp)
                                    CustomMedia.setActiveCustomSlot(this, scope, slot)
                                    rebuildMainRows()
                                    showStatusMsg(
                                        I18n.resourceString(
                                            this@SettingsActivity,
                                            R.string.text_depth_effect_foreground_updated,
                                        )
                                    )
                                },
                            )
                        },
                    )
                }
                row(
                    "   🗑  " +
                        I18n.resourceString(this@SettingsActivity, R.string.text_remove_wallpaper) +
                        slot,
                    { "" },
                    {
                        CustomMedia.removeCustomWallpaperSlot(this, scope, slot)
                        rebuildMainRows()
                    },
                )
            }
        } else if (subMode == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE) {
            section(I18n.resourceString(this@SettingsActivity, R.string.text_shuffle_folder_86fcb0))
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_auto_change_interval),
                { Scenes.getStayIntervalLabel(this) },
                {
                    Scenes.cycleStaySeconds(this)
                    refreshAll()
                },
            )
            row(
                "📁  " +
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_select_wallpaper_folder_9bea6b,
                    ),
                { CustomMedia.getWallpaperShuffleFolderSummary(this, scope) },
                {
                    CustomMedia.showFolderPicker(
                        this,
                        scope,
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_select_wallpaper_folder_0c14ac,
                        ),
                        { folder -> rebuildMainRows() },
                    )
                },
            )

            val folderPath = CustomMedia.getWallpaperShuffleFolder(this, scope)
            if (!folderPath.isEmpty()) {
                val dir = java.io.File(folderPath)
                val files = CustomMedia.listFolderImages(dir)
                if (!files.isEmpty()) {
                    section(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_wallpapers_in_folder_tap_to_enable_disab,
                        )
                    )
                    for (imgFile in files) {
                        val abs = imgFile!!.getAbsolutePath()
                        val enabled = !CustomMedia.isFolderImageDisabled(this, scope, abs)
                        choiceRow(
                            "🖼️  " + imgFile.getName(),
                            if (enabled)
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_enabled_in_shuffle,
                                )
                            else
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_disabled_ae652f,
                                ),
                            enabled,
                            {
                                val nowDisabled =
                                    !CustomMedia.isFolderImageDisabled(this, scope, abs)
                                CustomMedia.setFolderImageDisabled(this, scope, abs, nowDisabled)
                                rebuildMainRows()
                            },
                        )
                    }
                }
            }
        } else if (subMode == CustomMedia.CUSTOM_MODE_REDDIT) {
            section(
                I18n.resourceString(this@SettingsActivity, R.string.text_reddit_wallpaper_options)
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_auto_change_interval),
                { CustomMedia.getRedditIntervalLabel(this, scope) },
                {
                    CustomMedia.cycleRedditIntervalMinutes(this, scope)
                    refreshAll()
                },
            )
            row(
                "⏭  " + I18n.resourceString(this, R.string.text_next_wallpaper_f38b4f),
                { I18n.resourceString(this@SettingsActivity, R.string.text_skip_now) },
                {
                    showStatusMsg(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_fetching_next_reddit_wallpaper,
                        )
                    )
                    CustomMedia.fetchNextRedditWallpaperAsync(
                        this,
                        scope,
                        {
                            showStatusMsg(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_reddit_wallpaper_updated,
                                )
                            )
                        },
                    )
                },
            )
            row(
                "＋  " +
                    I18n.resourceString(this@SettingsActivity, R.string.text_add_custom_subreddit),
                { "r/…" },
                { promptAddCustomSubredditDialog(scope) },
            )

            section(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_subreddits_select_single_or_multiple,
                )
            )
            val activeSubs = CustomMedia.getRedditSubreddits(this, scope)
            val allSubs = CustomMedia.getAllKnownRedditSubreddits(this, scope)
            for (sub in allSubs) {
                var on = false
                for (a in activeSubs) {
                    if (a!!.equals(sub!!, ignoreCase = true)) {
                        on = true
                        break
                    }
                }
                choiceRow(
                    "r/" + sub!!,
                    if (on) I18n.resourceString(this@SettingsActivity, R.string.text_selected)
                    else I18n.resourceString(this@SettingsActivity, R.string.text_tap_to_include),
                    on,
                    {
                        CustomMedia.toggleRedditSubreddit(this, scope, sub)
                        CustomMedia.fetchNextRedditWallpaperAsync(this, scope, null)
                        rebuildMainRows()
                    },
                )
            }
        }
    }

    private fun promptAddCustomSubredditDialog(scope: String?) {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint("e.g. WallpaperDump, ImaginaryLandscapes")
        val dlg =
            dialog(I18n.resourceString(this@SettingsActivity, R.string.text_add_subreddit))!!
                .setView(`in`)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_add),
                    { d, w ->
                        val sub = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (!sub.isEmpty()) {
                            CustomMedia.addCustomRedditSubreddit(this, scope, sub)
                            CustomMedia.fetchNextRedditWallpaperAsync(this, scope, null)
                            rebuildMainRows()
                        }
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    private fun subMenuAmbientThemes() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_ambient_colour_themes_930057)
        backSubMenuRow()
        section(I18n.resourceString(this@SettingsActivity, R.string.text_ambient_themes))
        val cur =
            Profiles.homePrefs(this)!!.getString("wallpaper", "photo:tessellated-pavement.jpg")
        for (i in MainActivity.WALL_KEYS.indices) {
            val key = MainActivity.WALL_KEYS[i]
            val name = MainActivity.wallName(this, i)
            choiceRow(
                name,
                null,
                key == cur,
                {
                    Profiles.homePrefs(this)!!.edit()!!.putString("wallpaper", key)!!.apply()
                    rebuildMainRows()
                },
            )
        }
    }

    private fun subMenuWeatherSource() {
        screen!!.heading = I18n.resourceString(this@SettingsActivity, R.string.text_weather_source)
        backSubMenuRow()
        section(I18n.resourceString(this@SettingsActivity, R.string.text_forecast_provider))
        val cur = Weather.source(this)
        val keys = Weather.SOURCES
        val names =
            arrayOf<String?>(
                "Open-Meteo",
                "MET Norway (Yr)",
                "wttr.in  (" +
                    I18n.resourceString(this@SettingsActivity, R.string.text_3_days) +
                    ")",
            )
        for (i in keys.indices) {
            val k = keys[i]
            val n = names[i]
            choiceRow(
                n,
                null,
                k == cur,
                {
                    Weather.prefs(this)!!.edit()!!.putString(Weather.K_SOURCE, k)!!.apply()
                    Weather.changed(this)
                    rebuildMainRows()
                },
            )
        }
    }

    private fun subMenuTopShelf() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_classic_top_shelf)
        backSubMenuRow()
        section(I18n.resourceString(this@SettingsActivity, R.string.text_top_shelf_content))
        val cur = Suggestions.shelf(this)
        val opts =
            arrayOf<Array<String?>?>(
                arrayOf<String?>(
                    Suggestions.SHELF_BOTH,
                    I18n.resourceString(this@SettingsActivity, R.string.text_recommendations_news),
                ),
                arrayOf<String?>(
                    Suggestions.SHELF_RECS,
                    I18n.resourceString(this@SettingsActivity, R.string.text_recommendations),
                ),
                arrayOf<String?>(
                    Suggestions.SHELF_NEWS,
                    I18n.resourceString(this@SettingsActivity, R.string.text_news),
                ),
                arrayOf<String?>(
                    Suggestions.SHELF_NONE,
                    I18n.resourceString(this@SettingsActivity, R.string.status_off),
                ),
            )
        for (pair in opts) {
            val k = pair!![0]
            val n = pair[1]
            choiceRow(
                n,
                null,
                k == cur,
                {
                    Suggestions.setShelf(this, k)
                    rebuildMainRows()
                },
            )
        }
    }

    private fun subMenuProfileActions(profileId: String?) {
        var found: Profiles.Profile? = null
        var idx = 0
        val all = Profiles.list(this)
        for (i in all.indices) {
            if (all.get(i)!!.id == profileId) {
                found = all.get(i)
                idx = i
                break
            }
        }
        if (found == null) {
            closeSubMenu()
            return
        }
        val p = found
        val rowIdx = idx
        val dispName = I18n.profileName(this, p.name)
        screen!!.heading = dispName
        backSubMenuRow()
        section(dispName)
        row(
            Profiles.switchLabel(this, dispName),
            {
                if (Profiles.current(this)!!.id == p.id)
                    I18n.resourceString(this@SettingsActivity, R.string.text_active_60b543)
                else chev()
            },
            {
                PinLock.guardProfileSwitch(
                    this,
                    p,
                    false,
                    {
                        Profiles.setCurrent(this, p.id)
                        closeSubMenu()
                    },
                )
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_rename_e8372b),
            { chev() },
            { promptRenamePerson(p, rowIdx) },
        )
        if (!PinLock.hasProfilePin(this, p.id)) {
            row(
                I18n.resourceString(this@SettingsActivity, R.string.profile_pin_set),
                { I18n.resourceString(this@SettingsActivity, R.string.status_off) },
                {
                    PinLock.promptSetPin(
                        this,
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.profile_pin_set_title,
                            dispName,
                        ),
                        { pin ->
                            PinLock.setProfilePin(this, p.id, pin)
                            rebuildMainRows()
                            showStatusMsg(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.profile_pin_saved,
                                )
                            )
                        },
                    )
                },
            )
        } else {
            row(
                I18n.resourceString(this@SettingsActivity, R.string.profile_pin_change),
                { I18n.resourceString(this@SettingsActivity, R.string.status_on) },
                {
                    PinLock.promptVerifyPin(
                        this,
                        dispName,
                        I18n.resourceString(this@SettingsActivity, R.string.pin_enter_current_sub),
                        { pin -> PinLock.verifyProfilePin(this, p.id, pin) },
                        {
                            PinLock.promptSetPin(
                                this,
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.profile_pin_change,
                                ),
                                { newPin ->
                                    PinLock.setProfilePin(this, p.id, newPin)
                                    showStatusMsg(
                                        I18n.resourceString(
                                            this@SettingsActivity,
                                            R.string.profile_pin_saved,
                                        )
                                    )
                                },
                            )
                        },
                    )
                },
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.profile_pin_remove),
                { "" },
                {
                    PinLock.promptVerifyPin(
                        this,
                        dispName,
                        I18n.resourceString(this@SettingsActivity, R.string.pin_enter_current_sub),
                        { pin -> PinLock.verifyProfilePin(this, p.id, pin) },
                        {
                            PinLock.clearProfilePin(this, p.id)
                            rebuildMainRows()
                            showStatusMsg(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.profile_pin_removed,
                                )
                            )
                        },
                    )
                },
            )
        }
        if (all.size > 1) {
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_remove_person),
                { "" },
                {
                    val doDel = Runnable {
                        Profiles.delete(this, p.id)
                        closeSubMenu()
                    }
                    if (PinLock.hasProfilePin(this, p.id)) {
                        PinLock.promptVerifyPin(
                            this,
                            dispName,
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.pin_enter_current_sub,
                            ),
                            { pin -> PinLock.verifyProfilePin(this, p.id, pin) },
                            doDel,
                        )
                    } else {
                        doDel.run()
                    }
                },
            )
        }
    }

    private fun controlPanelActionTitle(actionKey: String?): String? {
        if (ControlPanelOverlay.ACTION_WIFI == actionKey)
            return I18n.resourceString(this@SettingsActivity, R.string.text_wi_fi)
        if (ControlPanelOverlay.ACTION_BLUETOOTH == actionKey)
            return I18n.resourceString(this@SettingsActivity, R.string.text_bluetooth)
        if (ControlPanelOverlay.ACTION_SOUND == actionKey)
            return I18n.resourceString(this@SettingsActivity, R.string.text_sound)
        if (ControlPanelOverlay.ACTION_INPUTS == actionKey)
            return I18n.resourceString(this@SettingsActivity, R.string.text_inputs)
        if (ControlPanelOverlay.ACTION_AMBIENT == actionKey)
            return I18n.resourceString(this@SettingsActivity, R.string.text_ambient_mode)
        if (ControlPanelOverlay.ACTION_POWER == actionKey)
            return I18n.resourceString(this@SettingsActivity, R.string.text_power_off)
        return actionKey
    }

    private fun subMenuControlPanelApps(actionKey: String?) {
        val actionTitle = controlPanelActionTitle(actionKey)
        screen!!.heading =
            actionTitle +
                " — " +
                I18n.resourceString(this@SettingsActivity, R.string.text_choose_action)
        backSubMenuRow()
        section(I18n.resourceString(this@SettingsActivity, R.string.text_target_action_application))

        val curPkg = ControlPanelOverlay.getCustomPkg(this, actionKey)
        val isAmbient = ControlPanelOverlay.ACTION_AMBIENT == actionKey
        val isLockMode = isAmbient && ControlPanelOverlay.isAmbientLockScreenMode(this)
        val isPower = ControlPanelOverlay.ACTION_POWER == actionKey
        val powerMode =
            if (isPower) ControlPanelOverlay.getPowerModeType(this)
            else ControlPanelOverlay.POWER_MODE_DEFAULT
        val isPowerNative = isPower && ControlPanelOverlay.POWER_MODE_NATIVE_MENU == powerMode
        val isPowerReboot = isPower && ControlPanelOverlay.POWER_MODE_REBOOT == powerMode
        val isPowerShutdown = isPower && ControlPanelOverlay.POWER_MODE_SHUTDOWN == powerMode

        val defaultTitle =
            if (isAmbient)
                I18n.resourceString(this@SettingsActivity, R.string.text_default_ambient_mode)
            else
                (if (isPower)
                    I18n.resourceString(this@SettingsActivity, R.string.text_default_screen_off)
                else I18n.resourceString(this@SettingsActivity, R.string.text_default_automatic))
        val defaultSubtitle =
            if (isAmbient)
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_open_tv_ambient_mode_screensaver_or_buil,
                )
            else
                (if (isPower)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_turn_off_screen_put_tv_to_sleep,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_use_built_in_android_tv_shortcut,
                    ))

        choiceRow(
            "↺  " + defaultTitle,
            defaultSubtitle,
            curPkg!!.isEmpty() &&
                !isLockMode &&
                !isPowerNative &&
                !isPowerReboot &&
                !isPowerShutdown,
            {
                ControlPanelOverlay.clearCustomAction(this, actionKey)
                closeSubMenu()
                showStatusMsg(
                    (actionTitle +
                        ": " +
                        (if (isPower)
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_default_screen_off,
                            )
                        else
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_default_automatic,
                            )))
                )
            },
        )

        if (isAmbient) {
            choiceRow(
                "🔒  " + I18n.resourceString(this@SettingsActivity, R.string.text_lock_screen),
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_show_clock_date_greeting_over_your_chose,
                ),
                isLockMode,
                {
                    ControlPanelOverlay.setAmbientLockScreenMode(this, true)
                    closeSubMenu()
                    showStatusMsg(
                        actionTitle +
                            ": " +
                            I18n.resourceString(this@SettingsActivity, R.string.text_lock_screen)
                    )
                },
            )
        }

        if (isPower) {
            choiceRow(
                "↻  " + I18n.resourceString(this@SettingsActivity, R.string.cp_power_mode_reboot),
                I18n.resourceString(this@SettingsActivity, R.string.cp_power_mode_reboot_sub),
                isPowerReboot,
                {
                    ControlPanelOverlay.setPowerModeType(
                        this,
                        ControlPanelOverlay.POWER_MODE_REBOOT,
                    )
                    closeSubMenu()
                    showStatusMsg(
                        actionTitle +
                            ": " +
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.cp_power_mode_reboot,
                            )
                    )
                },
            )
            choiceRow(
                "⏻  " + I18n.resourceString(this@SettingsActivity, R.string.cp_power_mode_shutdown),
                I18n.resourceString(this@SettingsActivity, R.string.cp_power_mode_shutdown_sub),
                isPowerShutdown,
                {
                    ControlPanelOverlay.setPowerModeType(
                        this,
                        ControlPanelOverlay.POWER_MODE_SHUTDOWN,
                    )
                    closeSubMenu()
                    showStatusMsg(
                        actionTitle +
                            ": " +
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.cp_power_mode_shutdown,
                            )
                    )
                },
            )
            choiceRow(
                "⏻  " +
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_android_power_menu_shutdown_reboot_stand,
                    ),
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_show_native_android_shutdown_reboot_and,
                ),
                isPowerNative,
                {
                    ControlPanelOverlay.setPowerNativeMenuMode(this, true)
                    closeSubMenu()
                    showStatusMsg(
                        actionTitle +
                            ": " +
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_android_power_menu,
                            )
                    )
                },
            )
        }

        val pm = getPackageManager()
        var rawPkgs: List<PackageInfo?>?
        try {
            rawPkgs = pm!!.getInstalledPackages(PackageManager.GET_ACTIVITIES)
        } catch (t: Throwable) {
            rawPkgs = emptyList<PackageInfo?>()
        }

        val entries = ArrayList<Array<String?>?>()
        for (pi in rawPkgs!!) {
            if (pi == null || pi.packageName == null) continue
            var count = if ((pi.activities != null)) pi.activities!!.size else 0
            if (count == 0) {
                val q = Intent().setPackage(pi.packageName)
                val ris = pm!!.queryIntentActivities(q, 0)
                count = if ((ris != null)) ris.size else 0
            }
            if (count == 0) continue
            var label = pi.packageName
            if (pi.applicationInfo != null) {
                val cs = pi.applicationInfo!!.loadLabel(pm)
                if (cs != null && cs.length > 0) label = cs.toString().trim({ it <= ' ' })
            }
            entries.add(arrayOf<String?>(pi.packageName, label))
        }
        Collections.sort<Array<String?>?>(
            entries,
            { a, b ->
                val cmp = a!![1]!!.compareTo(b!![1]!!, ignoreCase = true)
                if (cmp != 0) cmp else a[0]!!.compareTo(b[0]!!, ignoreCase = true)
            },
        )

        for (entry in entries) {
            val pkg = entry!![0]
            val label = entry[1]
            choiceRow(label, pkg, pkg == curPkg, { openSubMenu("cp_act:" + actionKey + ":" + pkg) })
        }
    }

    private fun subMenuControlPanelActivities(actionKey: String?, pkg: String?) {
        val actionTitle = controlPanelActionTitle(actionKey)
        val appLabel = CleanYourTv.resolvePackageLabel(this, pkg)
        screen!!.heading =
            appLabel +
                " — " +
                I18n.resourceString(this@SettingsActivity, R.string.text_choose_activity)
        backSubMenuRow()
        section(
            I18n.resourceString(this@SettingsActivity, R.string.text_activities_in) + appLabel!!
        )

        val pm = getPackageManager()
        val actList = ArrayList<ActivityInfo?>()
        val seenNames = HashSet<String?>()
        try {
            val pi = pm!!.getPackageInfo(pkg!!, PackageManager.GET_ACTIVITIES)
            if (pi != null && pi.activities != null) {
                for (ai in pi.activities!!) {
                    if (ai != null && ai.name != null && seenNames.add(ai.name)) actList.add(ai)
                }
            }
        } catch (ignored: Throwable) {}

        try {
            val q = Intent().setPackage(pkg)
            val ris = pm!!.queryIntentActivities(q, 0)
            if (ris != null) {
                for (ri in ris) {
                    if (
                        ri!!.activityInfo != null &&
                            ri.activityInfo!!.name != null &&
                            seenNames.add(ri.activityInfo!!.name)
                    ) {
                        actList.add(ri.activityInfo)
                    }
                }
            }
        } catch (ignored: Throwable) {}

        val curPkg = ControlPanelOverlay.getCustomPkg(this, actionKey)
        val curCls = ControlPanelOverlay.getCustomCls(this, actionKey)

        choiceRow(
            "★  " +
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_default_app_launch_main_activity,
                ),
            pkg,
            pkg == curPkg && curCls!!.isEmpty(),
            {
                ControlPanelOverlay.setCustomAction(this, actionKey, pkg, "", appLabel)
                if (ControlPanelOverlay.ACTION_INPUTS == actionKey) {
                    Inputs.prefs(this)!!.edit()!!.putBoolean(Inputs.K_CARD, true)!!.apply()
                }
                closeSubMenu()
                closeSubMenu()
                showStatusMsg(actionTitle + " → " + appLabel)
            },
        )

        for (ai in actList) {
            val fullCls = ai!!.name
            val shortCls =
                if (fullCls!!.startsWith(pkg!! + ".")) fullCls.substring(pkg.length) else fullCls
            val actCs = ai.loadLabel(pm)
            val actTitle =
                if ((actCs != null && actCs.length > 0)) actCs.toString().trim({ it <= ' ' })
                else ""
            val title =
                if (
                    (!actTitle.isEmpty() &&
                        !actTitle.equals(appLabel, ignoreCase = true) &&
                        actTitle != fullCls)
                )
                    actTitle
                else shortCls
            val summary = appLabel + " · " + shortCls
            choiceRow(
                title,
                fullCls,
                pkg == curPkg && fullCls == curCls,
                {
                    ControlPanelOverlay.setCustomAction(this, actionKey, pkg, fullCls, summary)
                    if (ControlPanelOverlay.ACTION_INPUTS == actionKey) {
                        Inputs.prefs(this)!!.edit()!!.putBoolean(Inputs.K_CARD, true)!!.apply()
                    }
                    closeSubMenu()
                    closeSubMenu()
                    showStatusMsg(actionTitle + " → " + summary)
                },
            )
        }
    }

    private fun subMenuButtonKey(keyCode: Int) {
        val keyName = ButtonMapper.keyLabel(this, keyCode)
        screen!!.heading = keyName!!
        backSubMenuRow()
        section(
            keyName + " — " + I18n.resourceString(this@SettingsActivity, R.string.text_tap_actions)
        )

        val taps =
            intArrayOf(ButtonMapper.TAP_SINGLE, ButtonMapper.TAP_DOUBLE, ButtonMapper.TAP_TRIPLE)
        for (tap in taps) {
            val t = tap
            row(
                ButtonMapper.tapTypeLabel(this, t),
                { ButtonMapper.targetLabel(this, ButtonMapper.getTarget(this, keyCode, t)) },
                { openSubMenu("bm_tap:" + keyCode + ":" + t) },
            )
        }

        if (ButtonMapper.hasAnyMapping(this, keyCode)) {
            section(I18n.resourceString(this@SettingsActivity, R.string.text_remove_7e2800))
            row(
                "🗑  " +
                    I18n.resourceString(this@SettingsActivity, R.string.text_remove_button_remap),
                { "" },
                {
                    ButtonMapper.removeMapping(this, keyCode)
                    closeSubMenu()
                    showStatusMsg(ButtonMapper.removedMappingMessage(this, keyName))
                },
            )
        }
    }

    private fun subMenuButtonTapTarget(keyCode: Int, tapCount: Int) {
        val keyName = ButtonMapper.keyLabel(this, keyCode)
        val tapName = ButtonMapper.tapTypeLabel(this, tapCount)
        val current = ButtonMapper.getTarget(this, keyCode, tapCount)
        screen!!.heading = keyName + " · " + tapName
        backSubMenuRow()

        section(I18n.resourceString(this@SettingsActivity, R.string.text_built_in_actions))
        choiceRow(
            "🚫  " + I18n.resourceString(this@SettingsActivity, R.string.text_none_no_action),
            null,
            current.isEmpty(),
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, "")
                closeSubMenu()
            },
        )
        choiceRow(
            "🎛  " +
                I18n.resourceString(this@SettingsActivity, R.string.text_control_panel_overlay),
            null,
            ButtonMapper.TARGET_CONTROL_PANEL == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_CONTROL_PANEL)
                closeSubMenu()
            },
        )
        choiceRow(
            "🗂  " +
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_recent_apps_switcher_overlay,
                ),
            null,
            ButtonMapper.TARGET_RECENT_APPS == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_RECENT_APPS)
                closeSubMenu()
            },
        )
        choiceRow(
            "📺  " + I18n.resourceString(this, R.string.text_bm_inputs_overlay),
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_switch_tv_hdmi_inputs_on_screen_even_if,
            ),
            ButtonMapper.TARGET_INPUTS_OVERLAY == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_INPUTS_OVERLAY)
                closeSubMenu()
            },
        )
        choiceRow(
            "⊞  " + I18n.resourceString(this@SettingsActivity, R.string.bm_open_all_apps),
            null,
            ButtonMapper.TARGET_ALL_APPS == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_ALL_APPS)
                closeSubMenu()
            },
        )
        choiceRow(
            "🌙  " + I18n.resourceString(this@SettingsActivity, R.string.text_ambient_mode_standby),
            null,
            ButtonMapper.TARGET_AMBIENT == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_AMBIENT)
                closeSubMenu()
            },
        )
        choiceRow(
            "🔒  " + I18n.resourceString(this@SettingsActivity, R.string.text_lock_screen),
            null,
            ButtonMapper.TARGET_LOCK_SCREEN == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_LOCK_SCREEN)
                closeSubMenu()
            },
        )
        choiceRow(
            "⏻  " + I18n.resourceString(this@SettingsActivity, R.string.text_power_off_screen_off),
            null,
            ButtonMapper.TARGET_POWER_OFF == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_POWER_OFF)
                closeSubMenu()
            },
        )
        choiceRow(
            "↻  " + I18n.resourceString(this@SettingsActivity, R.string.bm_reboot_device),
            null,
            ButtonMapper.TARGET_REBOOT == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_REBOOT)
                closeSubMenu()
            },
        )
        choiceRow(
            "⏻  " + I18n.resourceString(this@SettingsActivity, R.string.bm_power_off_shutdown),
            null,
            ButtonMapper.TARGET_SHUTDOWN == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_SHUTDOWN)
                closeSubMenu()
            },
        )
        choiceRow(
            "⌨  " +
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_send_key_code_remote_media_system,
                ),
            if (current.startsWith(ButtonMapper.TARGET_KEYCODE_PREFIX))
                ButtonMapper.targetLabel(this, current)
            else
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_send_any_android_keyevent_keycode_withou,
                ),
            current.startsWith(ButtonMapper.TARGET_KEYCODE_PREFIX),
            {
                ButtonMapper.showSendKeyCodePickerDialog(
                    this,
                    keyCode,
                    tapCount,
                    Runnable({ this.closeSubMenu() }),
                )
            },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_installed_apps))
        val pm = getPackageManager()
        val seenPkgs = HashSet<String?>()
        val appPairs = ArrayList<Array<String?>?>()
        val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        for (cat in cats) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm!!.queryIntentActivities(q, 0)) {
                if (ri!!.activityInfo == null) continue
                val pkg = ri.activityInfo!!.packageName
                if (pkg == getPackageName() || seenPkgs.contains(pkg)) continue
                seenPkgs.add(pkg)
                val appLabel = ri.loadLabel(pm).toString()
                appPairs.add(
                    arrayOf<String?>(appLabel, ButtonMapper.TARGET_APP_PREFIX + pkg!!, pkg)
                )
            }
        }
        Collections.sort<Array<String?>?>(
            appPairs,
            { x, y -> x!![0]!!.compareTo(y!![0]!!, ignoreCase = true) },
        )
        for (pair in appPairs) {
            val appLabel = pair!![0]
            val targetVal = pair[1]
            val pkg = pair[2]
            choiceRow(
                appLabel,
                pkg,
                targetVal == current,
                {
                    ButtonMapper.setTarget(this, keyCode, tapCount, targetVal)
                    closeSubMenu()
                },
            )
        }
    }

    private fun subMenuDefaultHome() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_default_home_screen_57e442)
        backSubMenuRow()
        section(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_default_launcher_setup_tcl_philips_googl,
            )
        )

        twoLineRow(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_1_set_tvos_launcher_as_default_via_local,
            ),
            {
                if (Perms.isDefaultHome(this))
                    I18n.resourceString(this@SettingsActivity, R.string.text_active_60b543)
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_run_role_home_set_home_activity,
                    )
            },
            {
                val progress =
                    dialog(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_setting_default_launcher,
                            )
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_setting_role_home_and_default_home_activ,
                            )
                        )!!
                        .setCancelable(false)!!
                        .create()
                progress!!.show()
                LocalAdb.setDefaultLauncherViaAdb(
                    this,
                    { success, msg ->
                        runOnUiThread({
                            if (isFinishing()) return@runOnUiThread
                            try {
                                progress.dismiss()
                            } catch (ignored: Throwable) {}

                            refreshAll()
                            showStatusMsg(msg)
                        })
                    },
                )
            },
        )

        twoLineRow(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_2_disable_system_launchers_google_tv_and,
            ),
            { CleanYourTv.getSystemLaunchersSummary(this) },
            { openSubMenu("cyt_launchers") },
        )

        twoLineRow(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_3_fix_home_button_via_accessibility_butt,
            ),
            {
                if (ButtonMapper.isHomeFixEnabled(this))
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_on_pressing_home_launches_tvos_launcher,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_off_tap_to_enable_home_button_remap,
                    )
            },
            {
                val next = !ButtonMapper.isHomeFixEnabled(this)
                ButtonMapper.setHomeFixEnabled(this, next)
                rebuildMainRows()
                showStatusMsg(
                    if (next)
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_home_button_fix_enabled_5232e5,
                        )
                    else
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_home_button_fix_disabled,
                        )
                )
            },
        )

        twoLineRow(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_4_open_android_system_home_settings,
            ),
            {
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_open_system_selector_if_supported_by_tv,
                )
            },
            { Perms.openSystemHomeSettingsUi(this) },
        )

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_on_tcl_and_philips_android_11_12_tvs_the,
            )
        )
    }

    private fun subMenuCheckPermissions() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_check_permissions)
        backSubMenuRow()
        section(I18n.resourceString(this@SettingsActivity, R.string.text_permission_status))

        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_grant_all_permissions_via_local_adb,
            ),
            { I18n.resourceString(this@SettingsActivity, R.string.text_grant_all) },
            Runnable({ this.pairOrRepairAdb() }),
        )

        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_default_home_screen_3e8523),
            {
                if (Perms.isDefaultHome(this))
                    "✓  " + I18n.resourceString(this@SettingsActivity, R.string.text_active_60b543)
                else "✗  " + I18n.resourceString(this@SettingsActivity, R.string.text_not_set)
            },
            { openSubMenu("default_home") },
        )

        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_button_mapper_control_panel_accessibilit,
            ),
            {
                if (ButtonMapper.isServiceEnabled(this))
                    "✓  " + I18n.resourceString(this@SettingsActivity, R.string.text_active_60b543)
                else
                    "✗  " +
                        I18n.resourceString(this@SettingsActivity, R.string.text_disabled_62ff42)
            },
            {
                val acc = Perms.accessibilityScreen(this)
                if (acc == null || !Suggestions.start(this, acc)) {
                    pairOrRepairAdb()
                }
            },
        )

        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_continue_watching_dnd_notification_acces,
            ),
            {
                if (Perms.hasListener(this))
                    "✓  " + I18n.resourceString(this@SettingsActivity, R.string.text_allowed)
                else "✗  " + I18n.resourceString(this@SettingsActivity, R.string.text_not_allowed)
            },
            { Perms.requestListener(this) },
        )

        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_wi_fi_name_location),
            {
                if (Perms.hasLocation(this))
                    "✓  " + I18n.resourceString(this@SettingsActivity, R.string.text_allowed)
                else "✗  " + I18n.resourceString(this@SettingsActivity, R.string.text_not_allowed)
            },
            { Perms.requestLocation(this) },
        )
    }

    // ---------------- CleanYourTV Native Right-Side Sub-Menus ----------------

    private fun subMenuCytModels() {
        val modelCount = CleanYourTv.loadIndex(this).size
        val hw = CleanYourTv.findHardwareMatches(this)
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_choose_tv_model_eb4b40)
        backSubMenuRow()

        section(I18n.resourceString(this@SettingsActivity, R.string.text_actions))
        twoLineRow(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_scan_installed_system_apps_via_adb,
            ),
            {
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_pull_full_app_list_from_adb_and_match_mo_795599,
                )
            },
            {
                cytScannedMatches = null
                openSubMenu("cyt_models_scan")
            },
        )
        twoLineRow(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.message_browse_search_all_1_s_tv_models,
                modelCount,
            ),
            {
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_view_or_filter_the_complete_list_of_supp,
                )
            },
            {
                cytModelFilterQuery = ""
                openSubMenu("cyt_models_all")
            },
        )

        val currentSlug = CleanYourTv.getSelectedModelSlug(this)
        section(
            I18n.resourceString(this@SettingsActivity, R.string.text_matching_models_for) +
                hw.deviceDescription!!
        )
        if (hw.candidates!!.isEmpty()) {
            infoNote(
                I18n.resourceString(
                    this,
                    if (hw.deviceDescription.isEmpty()) R.string.cyt_no_direct_model_empty
                    else R.string.cyt_no_direct_model,
                    hw.deviceDescription,
                )
            )
        } else {
            for (m in hw.candidates) {
                val entry = m!!.entry
                val isCurrent = entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
                choiceRow(
                    entry.title,
                    "[" + entry.slug + "]  •  " + m.reason,
                    isCurrent,
                    { selectCytModelAndProceed(entry) },
                )
            }
        }
    }

    private fun selectCytModelAndProceed(entry: CleanYourTv.ModelEntry?) {
        CleanYourTv.setSelectedModel(this, entry)
        cytChecklistItems = null
        loadAdvancedSummariesAsync()
        val autoDebloat = cytAutoContinueToDebloat
        cytAutoContinueToDebloat = false
        CleanYourTv.promptCleanUpUnnecessaryFiles(
            this,
            entry,
            {
                loadAdvancedSummariesAsync()
                if (autoDebloat) {
                    subMenuStack.clear()
                    subMenuParentFocusIdx.clear()
                    subMenuStack.add("")
                    subMenuParentFocusIdx.add(1)
                    activeSubMenu = "cyt_debloat"
                    rebuildMainRows()
                    focusFirstRow()
                } else {
                    subMenuStack.clear()
                    subMenuParentFocusIdx.clear()
                    activeSubMenu = null
                    rebuildMainRows()
                    focusFirstRow()
                    showStatusMsg(
                        I18n.resourceString(
                            this,
                            if (entry!!.title!!.isEmpty()) R.string.cyt_selected_model_empty
                            else R.string.cyt_selected_model,
                            entry.title,
                        )
                    )
                }
            },
        )
    }

    private fun subMenuCytScannedModels() {
        val modelCount = CleanYourTv.loadIndex(this).size
        screen!!.heading =
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_models_by_system_app_similarity,
            )
        backSubMenuRow()

        if (cytScannedMatches == null) {
            if (!cytScanningApps) {
                cytScanningApps = true
                Thread(
                        {
                            val installed = CleanYourTv.fetchInstalledPackages(this, null, null)
                            val matches = CleanYourTv.findPackageSimilarityMatches(this, installed)
                            runOnUiThread({
                                cytScanningApps = false
                                cytScannedCount = installed.size
                                cytScannedMatches = matches
                                if (!isFinishing() && "cyt_models_scan" == activeSubMenu) {
                                    rebuildMainRows()
                                }
                            })
                        },
                        "cyt-submenu-scan",
                    )
                    .start()
            }
            infoNote(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.message_scanning_installed_system_packages_over_adb_and,
                    modelCount,
                )
            )
            return
        }

        section(I18n.resourceString(this, R.string.cyt_closest_matches_scanned, cytScannedCount))
        val currentSlug = CleanYourTv.getSelectedModelSlug(this)
        for (m in cytScannedMatches!!) {
            val entry = m!!.entry
            val isCurrent = entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
            choiceRow(
                entry.title,
                "[" + entry.slug + "]  •  " + m.reason,
                isCurrent,
                { selectCytModelAndProceed(entry) },
            )
        }
    }

    private fun subMenuCytAllModels() {
        val modelCount = CleanYourTv.loadIndex(this).size
        screen!!.heading =
            I18n.resourceString(
                this@SettingsActivity,
                R.string.message_all_1_s_tv_models,
                modelCount,
            )
        backSubMenuRow()

        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_search_filter_by_brand_or_model,
            ),
            {
                if (cytModelFilterQuery!!.isEmpty())
                    I18n.resourceString(this, R.string.cyt_all_count, modelCount)
                else "\"" + cytModelFilterQuery + "\""
            },
            Runnable({ this.promptCytModelFilter() }),
        )
        if (!cytModelFilterQuery!!.isEmpty()) {
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_clear_filter_show_all),
                { "" },
                {
                    cytModelFilterQuery = ""
                    cytAllModelsPage = 0
                    rebuildMainRows()
                },
            )
        } else {
            section(I18n.resourceString(this@SettingsActivity, R.string.text_quick_brand_filters))
            val brands =
                arrayOf<Array<String?>?>(
                    arrayOf<String?>("TCL / FFALCON / Thomson", "tcl"),
                    arrayOf<String?>("Philips / TPVision", "philips"),
                    arrayOf<String?>("Sony Bravia", "sony"),
                    arrayOf<String?>("Xiaomi / Mi TV / Redmi", "xiaomi"),
                    arrayOf<String?>("Hisense / Toshiba", "hisense"),
                    arrayOf<String?>("Skyworth / Coocaa / Strong", "skyworth"),
                )
            for (b in brands) {
                val bLabel = b!![0]
                val bQuery = b[1]
                row(
                    "🏷  " + bLabel!!,
                    { I18n.resourceString(this@SettingsActivity, R.string.text_filter_bf262c) },
                    {
                        cytModelFilterQuery = bQuery
                        cytAllModelsPage = 0
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
        }

        val all = CleanYourTv.loadIndex(this)
        val q = cytModelFilterQuery!!.trim({ it <= ' ' }).toLowerCase(java.util.Locale.US)
        val filtered = ArrayList<CleanYourTv.ModelEntry?>()
        for (m in all) {
            if (
                (q.isEmpty() ||
                    m!!.slug!!.toLowerCase(java.util.Locale.US).contains(q) ||
                    m.title!!.toLowerCase(java.util.Locale.US).contains(q) ||
                    m.headerMeta!!.toLowerCase(java.util.Locale.US).contains(q))
            ) {
                filtered.add(m)
            }
        }

        val total = filtered.size
        val totalPages = Math.max(1, (total + CYT_PAGE_SIZE - 1) / CYT_PAGE_SIZE)
        if (cytAllModelsPage >= totalPages) cytAllModelsPage = totalPages - 1
        if (cytAllModelsPage < 0) cytAllModelsPage = 0
        val start = cytAllModelsPage * CYT_PAGE_SIZE
        val end = Math.min(total, start + CYT_PAGE_SIZE)

        if (totalPages > 1) {
            section(
                I18n.resourceString(
                    this,
                    R.string.cyt_page_range,
                    cytAllModelsPage + 1,
                    totalPages,
                    start + 1,
                    end,
                    total,
                )
            )
            if (cytAllModelsPage > 0) {
                row(
                    "⬅  " + I18n.resourceString(this@SettingsActivity, R.string.text_previous_page),
                    { (cytAllModelsPage).toString() + " / " + totalPages },
                    {
                        cytAllModelsPage--
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
            if (cytAllModelsPage + 1 < totalPages) {
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_next_page) + "  ➡",
                    { (cytAllModelsPage + 2).toString() + " / " + totalPages },
                    {
                        cytAllModelsPage++
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
        }

        val currentSlug = CleanYourTv.getSelectedModelSlug(this)
        section(I18n.resourceString(this, R.string.cyt_models_count, total))
        for (i in start until end) {
            val entry = filtered.get(i)
            val isCurrent = entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
            choiceRow(
                entry.title,
                "[" +
                    entry.slug +
                    "]  •  " +
                    entry.packages!!.size +
                    " " +
                    I18n.resourceString(this@SettingsActivity, R.string.text_packages),
                isCurrent,
                { selectCytModelAndProceed(entry) },
            )
        }

        if (totalPages > 1) {
            section(I18n.resourceString(this@SettingsActivity, R.string.text_page_navigation))
            if (cytAllModelsPage + 1 < totalPages) {
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_next_page) + "  ➡",
                    {
                        I18n.resourceString(
                            this,
                            R.string.cyt_page_number,
                            cytAllModelsPage + 2,
                            totalPages,
                        )
                    },
                    {
                        cytAllModelsPage++
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
            if (cytAllModelsPage > 0) {
                row(
                    "⬅  " + I18n.resourceString(this@SettingsActivity, R.string.text_previous_page),
                    {
                        I18n.resourceString(
                            this,
                            R.string.cyt_page_number,
                            cytAllModelsPage,
                            totalPages,
                        )
                    },
                    {
                        cytAllModelsPage--
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
        }
    }

    private fun promptCytModelFilter() {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_e_g_tcl_philips_sony_hisense_xiaomi,
            )
        )
        `in`.setText(cytModelFilterQuery)
        `in`.setSelection(`in`.getText()!!.length)
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            dialog(I18n.resourceString(this@SettingsActivity, R.string.text_filter_tv_models))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_filter_b3bfd1),
                    { d, w ->
                        cytModelFilterQuery = `in`.getText()!!.toString().trim({ it <= ' ' })
                        cytAllModelsPage = 0
                        rebuildMainRows()
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    private fun subMenuCytDebloat() {
        val slug = CleanYourTv.getSelectedModelSlug(this)
        val model = CleanYourTv.findModelBySlug(this, slug)
        if (model == null) {
            cytAutoContinueToDebloat = true
            activeSubMenu = "cyt_models"
            subMenuCytModels()
            return
        }

        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_debloat_tv_af7d50) +
                model.title!!
        backSubMenuRow()

        if (cytChecklistItems == null || slug != cytChecklistSlug) {
            if (!cytChecklistLoading) {
                cytChecklistLoading = true
                Thread(
                        {
                            val enabled = HashSet<String?>()
                            val disabled = HashSet<String?>()
                            val installed =
                                CleanYourTv.fetchInstalledPackages(this, enabled, disabled)
                            val hasSetupwraith =
                                installed.contains("com.google.android.tungsten.setupwraith")
                            val isGoogleTv =
                                hasSetupwraith ||
                                    installed.contains("com.google.android.apps.tv.launcherx")
                            var wifiOwned = false
                            if (isGoogleTv) {
                                try {
                                    val wifiDump =
                                        LocalAdb.execShellOutput(
                                            this,
                                            "dumpsys wifi | grep -o 'cname=[^ ]*'",
                                        )
                                    if (
                                        wifiDump != null &&
                                            wifiDump.contains(
                                                "com.google.android.tungsten.setupwraith"
                                            )
                                    ) {
                                        wifiOwned = true
                                    }
                                } catch (ignored: Throwable) {}
                            }
                            val built =
                                CleanYourTv.buildChecklistForModel(this, slug, installed, false)
                            val fGoogle = isGoogleTv
                            val fWifi = wifiOwned
                            runOnUiThread({
                                cytChecklistLoading = false
                                cytChecklistSlug = slug
                                cytCachedEnabledPkgs = enabled
                                cytChecklistIsGoogleTv = fGoogle
                                cytChecklistWifiOwnedBySetupwraith = fWifi
                                cytChecklistItems = built
                                if (!isFinishing() && "cyt_debloat" == activeSubMenu) {
                                    rebuildMainRows()
                                }
                            })
                        },
                        "cyt-submenu-debloat",
                    )
                    .start()
            }
            infoNote(
                I18n.resourceString(
                    this,
                    if (model.title.isEmpty()) R.string.cyt_checking_model_empty
                    else R.string.cyt_checking_model,
                    model.title,
                )
            )
            return
        }

        if (cytChecklistItems!!.isEmpty()) {
            infoNote(
                I18n.resourceString(
                    this,
                    if (model.title.isEmpty()) R.string.cyt_no_model_packages_empty
                    else R.string.cyt_no_model_packages,
                    model.title,
                )
            )
            row(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_scan_installed_system_apps_to_find_match,
                ),
                { chev() },
                {
                    cytScannedMatches = null
                    openSubMenu("cyt_models_scan")
                },
            )
            return
        }

        if (cytChecklistIsGoogleTv) {
            section(
                I18n.resourceString(this@SettingsActivity, R.string.text_google_tv_wi_fi_notice)
            )
            infoNote(
                if (cytChecklistWifiOwnedBySetupwraith)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_your_wi_fi_network_is_currently_owned_by,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_on_google_tv_if_you_disable_setupwraith,
                    )
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_open_wi_fi_settings),
                { chev() },
                {
                    val wifi = Intent(Settings.ACTION_WIFI_SETTINGS)
                    if (!Suggestions.start(this, wifi)) {
                        Suggestions.start(this, Intent(Settings.ACTION_SETTINGS))
                    }
                },
            )
        }

        var selectedCount = 0
        for (it in cytChecklistItems!!) {
            if (it!!.checked) selectedCount++
        }
        val finalSelectedCount = selectedCount

        section(I18n.resourceString(this@SettingsActivity, R.string.text_actions))
        row(
            I18n.resourceString(this, R.string.cyt_disable_selected_packages, finalSelectedCount),
            { I18n.resourceString(this@SettingsActivity, R.string.text_run_via_adb) },
            {
                val toDisable = ArrayList<String?>()
                for (it in cytChecklistItems!!) {
                    if (it!!.checked) toDisable.add(it.pkg)
                }
                if (toDisable.isEmpty()) {
                    showStatusMsg(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_select_at_least_one_package_first,
                        )
                    )
                    return@row
                }
                CleanYourTv.executeDebloatPackages(
                    this,
                    model.title,
                    toDisable,
                    {
                        cytChecklistItems = null
                        rebuildMainRows()
                    },
                )
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_select_all_select_none),
            { finalSelectedCount.toString() + " / " + cytChecklistItems!!.size },
            {
                var anyUnchecked = false
                for (it in cytChecklistItems!!) {
                    if (!it!!.checked) {
                        anyUnchecked = true
                        break
                    }
                }
                for (it in cytChecklistItems!!) {
                    it!!.checked = anyUnchecked
                }
                rebuildMainRows()
            },
        )

        section(I18n.resourceString(this, R.string.cyt_packages_on_tv, cytChecklistItems!!.size))
        for (it in cytChecklistItems!!) {
            val item = it
            val alreadyDisabled =
                !cytCachedEnabledPkgs.isEmpty() && !cytCachedEnabledPkgs.contains(item!!.pkg)
            val tag =
                if (alreadyDisabled)
                    I18n.resourceString(this@SettingsActivity, R.string.text_already_disabled)
                else
                    (if (item!!.optionalChoice)
                        I18n.resourceString(this@SettingsActivity, R.string.text_optional)
                    else "")
            val sub =
                item!!.pkg!! +
                    (if (item.description!!.isEmpty()) "" else "  •  " + item.description)
            choiceRow(
                item.appLabel!! + tag,
                sub,
                item.checked,
                {
                    item.checked = !item.checked
                    rebuildMainRows()
                },
            )
        }
    }

    private fun subMenuCytSystemLaunchers() {
        screen!!.heading =
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_disable_system_launchers_13dcb9,
            )
        backSubMenuRow()

        if (!cytLaunchersSyncedAdb) {
            cytLaunchersSyncedAdb = true
            Thread(
                    {
                        val enabled = HashSet<String?>()
                        val disabled = HashSet<String?>()
                        val installed = CleanYourTv.fetchInstalledPackages(this, enabled, disabled)
                        runOnUiThread({
                            cytCachedInstalledPkgs = installed
                            cytCachedEnabledPkgs = enabled
                            if (!isFinishing() && "cyt_launchers" == activeSubMenu) {
                                rebuildMainRows()
                            }
                        })
                    },
                    "cyt-sync-launchers",
                )
                .start()
        }

        val launchers =
            CleanYourTv.getInstalledSystemLaunchers(
                this,
                if (cytCachedInstalledPkgs.isEmpty()) null else cytCachedInstalledPkgs,
                if (cytCachedEnabledPkgs.isEmpty()) null else cytCachedEnabledPkgs,
            )
        if (launchers.isEmpty()) {
            infoNote(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_no_stock_android_tv_google_tv_oem_launch,
                )
            )
            return
        }

        section(I18n.resourceString(this@SettingsActivity, R.string.text_one_tap_actions))
        twoLineRow(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_disable_all_stock_launchers_set_tvos_lau,
            ),
            { I18n.resourceString(this@SettingsActivity, R.string.text_disable_all) },
            {
                val toDisable = ArrayList<String?>()
                for (it in launchers) {
                    toDisable.add(it!!.pkg)
                }
                CleanYourTv.executeDebloatPackages(
                    this,
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_system_launchers_d659b5,
                    ),
                    toDisable,
                    {
                        cytLaunchersSyncedAdb = false
                        rebuildMainRows()
                    },
                )
            },
        )
        twoLineRow(
            I18n.resourceString(this@SettingsActivity, R.string.text_re_enable_all_stock_launchers),
            { I18n.resourceString(this@SettingsActivity, R.string.text_enable_all) },
            {
                val toEnable = ArrayList<String?>()
                for (it in launchers) {
                    toEnable.add(it!!.pkg)
                }
                CleanYourTv.enablePackagesList(
                    this,
                    toEnable,
                    false,
                    {
                        cytLaunchersSyncedAdb = false
                        rebuildMainRows()
                    },
                )
            },
        )

        section(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_installed_system_launchers_on_this_tv_s,
                launchers.size,
            )
        )
        for (it in launchers) {
            val item = it
            val isEnabled = item!!.checked
            val badge =
                if (isEnabled)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_enabled_tap_to_disable_fff589,
                    )
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_disabled_tap_to_enable_85233e,
                    )
            choiceRow(
                item.appLabel!! + badge,
                item.pkg + "  •  " + item.description,
                !isEnabled,
                {
                    CleanYourTv.toggleSinglePackage(
                        this,
                        item.pkg,
                        isEnabled,
                        false,
                        {
                            cytLaunchersSyncedAdb = false
                            rebuildMainRows()
                        },
                    )
                },
            )
        }

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_checked_items_are_currently_disabled_dis,
            )
        )
    }

    private fun subMenuCytManualDebloat() {
        screen!!.heading =
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_manual_debloat_all_system_apps_22aced,
            )
        backSubMenuRow()

        // Populate immediately from PackageManager (instant with QUERY_ALL_PACKAGES + cached
        // labels)
        if (cytManualItems == null) {
            cytManualItems =
                CleanYourTv.getAllSystemAppsForManualDebloat(
                    this,
                    if (cytCachedInstalledPkgs.isEmpty()) null else cytCachedInstalledPkgs,
                    if (cytCachedEnabledPkgs.isEmpty()) null else cytCachedEnabledPkgs,
                )
            if (!cytManualLoading) {
                cytManualLoading = true
                Thread(
                        {
                            val enabled = HashSet<String?>()
                            val disabled = HashSet<String?>()
                            val installed =
                                CleanYourTv.fetchInstalledPackages(this, enabled, disabled)
                            val allSys =
                                CleanYourTv.getAllSystemAppsForManualDebloat(
                                    this,
                                    installed,
                                    enabled,
                                )
                            runOnUiThread({
                                cytManualLoading = false
                                cytCachedInstalledPkgs = installed
                                cytCachedEnabledPkgs = enabled
                                cytManualItems = allSys
                                if (!isFinishing() && "cyt_manual" == activeSubMenu) {
                                    rebuildMainRows()
                                }
                            })
                        },
                        "cyt-submenu-manual",
                    )
                    .start()
            }
        }

        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_filter_system_apps_b26cf2),
            {
                if (cytManualFilterQuery!!.isEmpty())
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_all_s,
                        cytManualItems!!.size,
                    )
                else "\"" + cytManualFilterQuery + "\""
            },
            Runnable({ this.promptCytManualFilter() }),
        )
        if (!cytManualFilterQuery!!.isEmpty()) {
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_clear_filter),
                { "" },
                {
                    cytManualFilterQuery = ""
                    cytManualPage = 0
                    rebuildMainRows()
                },
            )
        }

        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_refresh_system_app_list),
            { "" },
            {
                cytManualItems = null
                cytManualPage = 0
                rebuildMainRows()
            },
        )

        val q = cytManualFilterQuery!!.trim({ it <= ' ' }).toLowerCase(java.util.Locale.US)
        val filtered = ArrayList<CleanYourTv.DebloatItem?>()
        for (it in cytManualItems!!) {
            if (
                (q.isEmpty() ||
                    it!!.appLabel!!.toLowerCase(java.util.Locale.US).contains(q) ||
                    it.pkg!!.toLowerCase(java.util.Locale.US).contains(q))
            ) {
                filtered.add(it)
            }
        }

        val total = filtered.size
        val totalPages = Math.max(1, (total + CYT_PAGE_SIZE - 1) / CYT_PAGE_SIZE)
        if (cytManualPage >= totalPages) cytManualPage = totalPages - 1
        if (cytManualPage < 0) cytManualPage = 0
        val start = cytManualPage * CYT_PAGE_SIZE
        val end = Math.min(total, start + CYT_PAGE_SIZE)

        if (totalPages > 1) {
            section(
                I18n.resourceString(
                    this,
                    R.string.cyt_page_range,
                    cytManualPage + 1,
                    totalPages,
                    start + 1,
                    end,
                    total,
                )
            )
            if (cytManualPage > 0) {
                row(
                    "⬅  " + I18n.resourceString(this@SettingsActivity, R.string.text_previous_page),
                    { (cytManualPage).toString() + " / " + totalPages },
                    {
                        cytManualPage--
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
            if (cytManualPage + 1 < totalPages) {
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_next_page) + "  ➡",
                    { (cytManualPage + 2).toString() + " / " + totalPages },
                    {
                        cytManualPage++
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
        }

        section(I18n.resourceString(this, R.string.cyt_all_system_apps, total))
        for (i in start until end) {
            val item = filtered.get(i)
            val isCurrentlyEnabled = item!!.checked
            val isCritical = CleanYourTv.isCriticalProtectedService(item.pkg, item.appLabel)
            val statusTag =
                if (isCritical && isCurrentlyEnabled)
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_critical_system_service_protected,
                    )
                else
                    (if (isCurrentlyEnabled)
                        I18n.resourceString(this@SettingsActivity, R.string.text_enabled)
                    else I18n.resourceString(this@SettingsActivity, R.string.text_disabled_31f3e7))
            val sub = item.pkg + "  •  " + item.description
            choiceRow(
                item.appLabel!! + statusTag,
                sub,
                !isCurrentlyEnabled,
                {
                    if (isCurrentlyEnabled && isCritical) {
                        dialog(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_critical_system_service,
                                )
                            )!!
                            .setMessage(
                                CleanYourTv.labelAndPackageMessage(
                                    this,
                                    R.string.cyt_critical_service_warning,
                                    R.string.cyt_critical_service_warning_hebrew_fallback,
                                    item.appLabel,
                                    item.pkg,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(this@SettingsActivity, R.string.text_ok),
                                null,
                            )!!
                            .show()
                    } else if (isCurrentlyEnabled && item.optionalChoice) {
                        dialog(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_core_system_package,
                                )
                            )!!
                            .setMessage(
                                CleanYourTv.labelAndPackageMessage(
                                    this,
                                    R.string.cyt_core_package_warning,
                                    R.string.cyt_core_package_warning_hebrew_fallback,
                                    item.appLabel,
                                    item.pkg,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(
                                    this@SettingsActivity,
                                    R.string.text_disable_anyway,
                                ),
                                { d, w ->
                                    CleanYourTv.toggleSinglePackage(
                                        this,
                                        item.pkg,
                                        true,
                                        true,
                                        {
                                            item.checked = false
                                            cytCachedEnabledPkgs.remove(item.pkg)
                                            rebuildMainRows()
                                        },
                                    )
                                },
                            )!!
                            .setNegativeButton(
                                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                                null,
                            )!!
                            .show()
                    } else {
                        CleanYourTv.toggleSinglePackage(
                            this,
                            item.pkg,
                            isCurrentlyEnabled,
                            true,
                            {
                                item.checked = !isCurrentlyEnabled
                                if (item.checked) {
                                    cytCachedEnabledPkgs.add(item.pkg)
                                } else {
                                    cytCachedEnabledPkgs.remove(item.pkg)
                                }
                                rebuildMainRows()
                            },
                        )
                    }
                },
            )
        }

        if (totalPages > 1) {
            section(I18n.resourceString(this@SettingsActivity, R.string.text_page_navigation))
            if (cytManualPage + 1 < totalPages) {
                row(
                    I18n.resourceString(this@SettingsActivity, R.string.text_next_page) + "  ➡",
                    {
                        I18n.resourceString(
                            this,
                            R.string.cyt_page_number,
                            cytManualPage + 2,
                            totalPages,
                        )
                    },
                    {
                        cytManualPage++
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
            if (cytManualPage > 0) {
                row(
                    "⬅  " + I18n.resourceString(this@SettingsActivity, R.string.text_previous_page),
                    {
                        I18n.resourceString(
                            this,
                            R.string.cyt_page_number,
                            cytManualPage,
                            totalPages,
                        )
                    },
                    {
                        cytManualPage--
                        rebuildMainRows()
                        focusFirstRow()
                    },
                )
            }
        }
    }

    private fun promptCytManualFilter() {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint(
            I18n.resourceString(this@SettingsActivity, R.string.text_app_name_or_package_name)
        )
        `in`.setText(cytManualFilterQuery)
        `in`.setSelection(`in`.getText()!!.length)
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            dialog(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_filter_system_apps_f2c530,
                    )
                )!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_filter_b3bfd1),
                    { d, w ->
                        cytManualFilterQuery = `in`.getText()!!.toString().trim({ it <= ' ' })
                        cytManualPage = 0
                        rebuildMainRows()
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    private fun subMenuCytSavedDisabled() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_disabled_apps_backup)
        backSubMenuRow()

        val saved = CleanYourTv.getSavedDisabledPackages(this)
        if (saved.isEmpty()) {
            infoNote(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_no_disabled_packages_have_been_recorded,
                )
            )
            return
        }

        section(I18n.resourceString(this@SettingsActivity, R.string.text_actions))
        row(
            I18n.resourceString(this, R.string.cyt_restore_all_saved_packages, saved.size),
            { I18n.resourceString(this@SettingsActivity, R.string.text_restore_all_0aeae4) },
            {
                CleanYourTv.enablePackagesList(
                    this,
                    saved,
                    true,
                    Runnable({ this.rebuildMainRows() }),
                )
            },
        )

        section(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_saved_disabled_packages_tap_to_re_enable,
            )
        )
        val pm = getPackageManager()
        for (pkg in saved) {
            val p = pkg
            val label = CleanYourTv.resolvePackageLabel(this, p)
            var enabledNow = false
            try {
                val ai = pm!!.getApplicationInfo(p!!, 0)
                enabledNow = (ai != null && ai.enabled)
            } catch (ignored: Throwable) {}

            val st =
                if (enabledNow) I18n.resourceString(this@SettingsActivity, R.string.text_enabled)
                else
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_disabled_tap_to_enable_ad587c,
                    )
            choiceRow(
                label!! + st,
                p,
                !enabledNow,
                {
                    CleanYourTv.enablePackagesList(
                        this,
                        listOf<String?>(p),
                        false,
                        Runnable({ this.rebuildMainRows() }),
                    )
                },
            )
        }
    }

    private fun subMenuCytRestore() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_restore_debloated_apps_2f2301)
        backSubMenuRow()

        val saved = CleanYourTv.getSavedDisabledPackages(this)
        val slug = CleanYourTv.getSelectedModelSlug(this)
        val model = CleanYourTv.findModelBySlug(this, slug)

        section(I18n.resourceString(this@SettingsActivity, R.string.text_restore_options))
        if (!saved.isEmpty()) {
            twoLineRow(
                I18n.resourceString(this, R.string.cyt_restore_saved_disabled_apps, saved.size),
                {
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_re_enable_all_packages_disabled_by_clean,
                    )
                },
                {
                    CleanYourTv.enablePackagesList(
                        this,
                        saved,
                        true,
                        Runnable({ this.rebuildMainRows() }),
                    )
                },
            )
        }
        if (model != null && !model.packages!!.isEmpty()) {
            twoLineRow(
                I18n.resourceString(
                    this,
                    if (model.title!!.isEmpty()) R.string.cyt_restore_selected_model_empty
                    else R.string.cyt_restore_selected_model,
                    model.title,
                    model.packages.size,
                ),
                {
                    I18n.resourceString(
                        this,
                        if (model.slug!!.isEmpty()) R.string.cyt_reenable_model_packages_empty
                        else R.string.cyt_reenable_model_packages,
                        model.slug,
                    )
                },
                {
                    CleanYourTv.enablePackagesList(
                        this,
                        model.packages,
                        true,
                        Runnable({ this.rebuildMainRows() }),
                    )
                },
            )
        }
        if (saved.isEmpty() && model == null) {
            infoNote(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_no_saved_disabled_app_backup_was_found_a,
                )
            )
            row(
                I18n.resourceString(this@SettingsActivity, R.string.text_choose_tv_model_6fead7),
                { chev() },
                {
                    cytAutoContinueToDebloat = false
                    openSubMenu("cyt_models")
                },
            )
        }
    }

    // ================================================================ Row Builders (.shead, .srow)

    private fun getSceneThumb(assetPath: String?, reqW: Int, reqH: Int): Bitmap? {
        val key = assetPath + ":" + reqW + "x" + reqH
        val cached = SCENE_THUMB_CACHE.get(key)
        if (cached != null && !cached.isRecycled()) return cached
        val raw = Scenes.loadAssetBitmap(this, assetPath, reqW, reqH)
        if (raw != null) {
            val scaled = Bitmap.createScaledBitmap(raw, reqW, reqH, true)
            if (scaled != raw) raw.recycle()
            SCENE_THUMB_CACHE.put(key, scaled)
            return scaled
        }
        return null
    }

    private fun bindAssetThumbAsync(thumb: PreviewItem?, assetPath: String?, reqW: Int, reqH: Int) {
        if (assetPath == null || assetPath.isEmpty()) return
        val key = assetPath + ":" + reqW + "x" + reqH
        val cached = SCENE_THUMB_CACHE.get(key)
        if (cached != null && !cached.isRecycled()) {
            thumb!!.artwork = cached
            return
        }
        thumb!!.artwork = buildPlaceholderThumb(reqW, reqH)
        THUMB_EXEC.execute({
            val loaded = getSceneThumb(assetPath, reqW, reqH)
            if (loaded != null) {
                runOnUiThread({ if (!isFinishing()) thumb.artwork = loaded })
            }
        })
    }

    private fun bindCustomThumbAsync(
        thumb: PreviewItem?,
        cacheKey: String?,
        reqW: Int,
        reqH: Int,
        loader: java.util.concurrent.Callable<Bitmap?>?,
    ) {
        val cached = SCENE_THUMB_CACHE.get(cacheKey)
        if (cached != null && !cached.isRecycled()) {
            thumb!!.artwork = cached
            return
        }
        thumb!!.artwork = buildPlaceholderThumb(reqW, reqH)
        THUMB_EXEC.execute({
            try {
                val loaded = loader!!.call()
                if (loaded != null) {
                    SCENE_THUMB_CACHE.put(cacheKey!!, loaded)
                    runOnUiThread({ if (!isFinishing()) thumb.artwork = loaded })
                }
            } catch (ignored: Throwable) {}
        })
    }

    /** Sub-heading (.shead in couch-tv). */
    fun section(name: String) {
        val t = SettingsText.section(this, name.toUpperCase(I18n.locale(this)))
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.setMarginStart(u(14f))
        lp.topMargin = if (list!!.getChildCount() == 0) u(2f) else u(12f)
        lp.bottomMargin = u(4f)
        list!!.addView(t, lp)
    }

    /**
     * Choice row (.srow.k-choice in couch-tv): bold title, optional subtitle, and stroke checkmark
     * on the right.
     */
    private fun choiceRow(
        titleText: String?,
        subText: String?,
        checked: Boolean,
        onClick: Runnable?,
    ) {
        val item = PreferenceItem(this, titleText!!, subText, checked, PreferenceItem.Style.CHOICE)
        addPreference(item, onClick)
    }

    /**
     * Scene row (.srow.k-check in couch-tv): 16:9 rounded thumbnail (.sthumb) + scene name + green
     * circular check badge (.sbox.on). Long-pressing OK lifts the row in-place so Up/Down reorders
     * scenes directly.
     */
    private fun sceneCheckRow(spec: Scenes.Spec, sceneIdx: Int, order: List<String?>?) {

        val r = PreviewItem(this, spec.title(this)!!, null, null)
        r.setTag("scene:" + spec.id!!)
        val tw = u(46f)
        val th = u(26f)
        bindAssetThumbAsync(r, spec.bgAsset, tw * 2, th * 2)
        val updateCheck = Runnable {
            r.showSelection(Scenes.isSceneEnabled(this, spec.id), spec.id == liftedSceneId)
        }
        updateCheck.run()
        refreshers.add(updateCheck)
        bindPreviewFocus(r, true)

        r.setOnClickListener({ view ->
            if (liftedSceneId != null) {
                liftedSceneId = null
                updateHintText(true)
                refreshAll()
                view!!.animate()!!.scaleX(1f).scaleY(1f).translationX(0f).setDuration(150).start()
                return@setOnClickListener
            }
            if (!Scenes.toggleScene(this, spec.id)) {
                showStatusMsg(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_one_scene_has_to_stay_on,
                    )
                )
            } else {
                showStatusMsg(null)
            }
            refreshAll()
        })

        r.setOnLongClickListener({ view ->
            if (liftedSceneId != null) {
                liftedSceneId = null
            } else {
                liftedSceneId = spec.id
            }
            updateHintText(true)
            updateCheck.run()
            val nowLifted = spec.id == liftedSceneId
            view!!
                .animate()!!
                .scaleX(if (nowLifted) 1.04f else 1f)
                .scaleY(if (nowLifted) 1.04f else 1f)
                .translationX(if (nowLifted) u(6f).toFloat() else 0f)
                .setDuration(160)
                .start()
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun buildPlaceholderThumb(w: Int, h: Int): Bitmap? {
        val cached = sPlaceholderThumb
        if (
            cached != null &&
                !cached.isRecycled() &&
                cached.getWidth() == w &&
                cached.getHeight() == h
        ) {
            return cached
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setShader(
            android.graphics.LinearGradient(
                0f,
                0f,
                w.toFloat(),
                h.toFloat(),
                -0xd7d4c6,
                -0xeae8de,
                android.graphics.Shader.TileMode.CLAMP,
            )
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val gsz = Math.min(w, h) * 3 / 5
        val glyph = Glyphs.get("image", gsz, -0x33000001)
        if (glyph != null) {
            c.drawBitmap(glyph, (w - gsz) / 2f, (h - gsz) / 2f, null)
        }
        sPlaceholderThumb = bmp
        return bmp
    }

    private fun customSceneTitle(slot: Int): String? {
        if (slot <= 1) return I18n.resourceString(this@SettingsActivity, R.string.text_custom)
        return Scenes.byId(Scenes.customId(slot))!!.title(this)
    }

    private fun pickCustomSceneWallpaper(slot: Int) {
        val wb = CustomMedia.getPreferredWallpaperBounds(this)
        CustomMedia.showImageFilePicker(
            this,
            I18n.resourceString(this@SettingsActivity, R.string.text_choose_custom_scene_image) +
                (if (slot > 1) " (" + slot + ")" else ""),
            false,
            wb[0],
            wb[1],
            null,
            null,
            { bmp ->
                if (CustomMedia.setCustomSceneWallpaper(this, slot, bmp)) {
                    SCENE_THUMB_CACHE.remove("custom_scene:" + slot)
                    sCachedBackdropKey = null
                    Scenes.enableCustomScene(this, slot, true)
                    rebuildMainRows()
                    showStatusMsg(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_custom_scene_wallpaper_updated,
                        )
                    )
                } else {
                    Toast.makeText(
                            this,
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_could_not_load_selected_image,
                            ),
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            },
        )
    }

    private fun customSceneRow(slot: Int) {
        val cid = Scenes.customId(slot)
        val labelText = customSceneTitle(slot)

        val r = PreviewItem(this, labelText!!, null, null)
        r.setTag("scene:" + cid)
        val tw = u(46f)
        val th = u(26f)
        if (CustomMedia.hasCustomSceneWallpaper(this, slot)) {
            bindCustomThumbAsync(
                r,
                "custom_scene:" + slot,
                tw * 2,
                th * 2,
                { CustomMedia.getCustomSceneWallpaper(this, slot, tw * 2, th * 2) },
            )
        } else {
            r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
        }
        val updateCheck = Runnable { r.showSelection(Scenes.isSceneEnabled(this, cid), false) }
        updateCheck.run()
        refreshers.add(updateCheck)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view ->
            if (!CustomMedia.hasCustomSceneWallpaper(this, slot)) {
                pickCustomSceneWallpaper(slot)
                return@setOnClickListener
            }
            val enabled = Scenes.isSceneEnabled(this, cid)
            if (!enabled) {
                val opts =
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_on_custom_scene,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_image_44c803,
                        ),
                    )
                GlassChoices(this, labelText)
                    .setItems(
                        opts,
                        { d, which ->
                            if (which == 0) {
                                Scenes.enableCustomScene(this, slot, true)
                                rebuildMainRows()
                            } else {
                                pickCustomSceneWallpaper(slot)
                            }
                        },
                    )
                    .show()
            } else {
                val opts =
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_image_44c803,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_off_custom_scene,
                        ),
                    )
                GlassChoices(this, labelText)
                    .setItems(
                        opts,
                        { d, which ->
                            if (which == 0) {
                                pickCustomSceneWallpaper(slot)
                            } else {
                                if (!Scenes.toggleScene(this, cid)) {
                                    showStatusMsg(
                                        I18n.resourceString(
                                            this@SettingsActivity,
                                            R.string.text_one_scene_has_to_stay_on,
                                        )
                                    )
                                } else {
                                    rebuildMainRows()
                                }
                            }
                        },
                    )
                    .show()
            }
        })

        r.setOnLongClickListener({ view ->
            pickCustomSceneWallpaper(slot)
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun pickCustomClassicWallpaper() {
        val wb = CustomMedia.getPreferredWallpaperBounds(this)
        CustomMedia.showImageFilePicker(
            this,
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_choose_custom_background_image,
            ),
            false,
            wb[0],
            wb[1],
            null,
            null,
            { bmp ->
                if (CustomMedia.setCustomClassicWallpaper(this, bmp)) {
                    SCENE_THUMB_CACHE.remove("custom_classic")
                    Profiles.homePrefs(this)!!.edit()!!.putString(
                            "wallpaper",
                            MainActivity.CUSTOM_WALL_KEY,
                        )!!
                        .apply()
                    rebuildMainRows()
                    showStatusMsg(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_custom_background_updated,
                        )
                    )
                } else {
                    Toast.makeText(
                            this,
                            I18n.resourceString(
                                this@SettingsActivity,
                                R.string.text_could_not_load_selected_image,
                            ),
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            },
        )
    }

    private fun customClassicPhotoRow(checked: Boolean) {
        val r =
            PreviewItem(
                this,
                I18n.resourceString(this@SettingsActivity, R.string.text_custom),
                null,
                null,
            )
        val tw = u(46f)
        val th = u(26f)
        if (CustomMedia.hasCustomClassicWallpaper(this)) {
            bindCustomThumbAsync(
                r,
                "custom_classic",
                tw * 2,
                th * 2,
                {
                    val full = CustomMedia.getCustomClassicWallpaper(this)
                    if (full == null) return@bindCustomThumbAsync null
                    val scaled = Bitmap.createScaledBitmap(full, tw * 2, th * 2, true)
                    if (scaled != full) full.recycle()
                    scaled
                },
            )
        } else {
            r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
        }
        r.showSelection(checked, false)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view ->
            if (!CustomMedia.hasCustomClassicWallpaper(this)) {
                pickCustomClassicWallpaper()
                return@setOnClickListener
            }
            if (!checked) {
                val opts =
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_use_custom_background,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_image_44c803,
                        ),
                    )
                GlassChoices(this, I18n.resourceString(this@SettingsActivity, R.string.text_custom))
                    .setItems(
                        opts,
                        { d, which ->
                            if (which == 0) {
                                Profiles.homePrefs(this)!!.edit()!!.putString(
                                        "wallpaper",
                                        MainActivity.CUSTOM_WALL_KEY,
                                    )!!
                                    .apply()
                                rebuildMainRows()
                            } else {
                                pickCustomClassicWallpaper()
                            }
                        },
                    )
                    .show()
            } else {
                pickCustomClassicWallpaper()
            }
        })

        r.setOnLongClickListener({ view ->
            pickCustomClassicWallpaper()
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun pickFolderForSceneShuffle() {
        CustomMedia.showFolderPicker(
            this,
            CustomMedia.SCOPE_SCENE,
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_choose_wallpaper_folder_to_shuffle,
            ),
            { dir ->
                SCENE_THUMB_CACHE.remove("folder_scene")
                Scenes.enableFolderShuffleScene(this, true)
                rebuildMainRows()
                val name = dir!!.getName()
                showStatusMsg(
                    I18n.resourceString(
                        this,
                        if (name.isEmpty()) R.string.folder_shuffle_enabled_empty
                        else R.string.folder_shuffle_enabled,
                        name,
                    )
                )
            },
        )
    }

    private fun folderShuffleSceneRow() {
        val fid = Scenes.FOLDER_SHUFFLE_ID
        val hasFolder = CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_SCENE)
        val baseTitle = I18n.resourceString(this@SettingsActivity, R.string.text_folder_shuffle)

        val r = PreviewItem(this, baseTitle, null, null)
        r.setTag("scene:" + fid)
        val tw = u(46f)
        val th = u(26f)
        if (hasFolder) {
            bindCustomThumbAsync(
                r,
                "folder_scene",
                tw * 2,
                th * 2,
                {
                    CustomMedia.getNextShuffledFolderBitmap(
                        this,
                        CustomMedia.SCOPE_SCENE,
                        tw * 2,
                        th * 2,
                        false,
                    )
                },
            )
        } else {
            r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
        }
        if (hasFolder) {
            THUMB_EXEC.execute({
                val summary =
                    CustomMedia.getWallpaperShuffleFolderSummary(this, CustomMedia.SCOPE_SCENE)
                if (!summary!!.isEmpty()) {
                    runOnUiThread({ if (!isFinishing()) r.caption = baseTitle + "  ·  " + summary })
                }
            })
        }

        val updateCheck = Runnable { r.showSelection(Scenes.isSceneEnabled(this, fid), false) }
        updateCheck.run()
        refreshers.add(updateCheck)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view ->
            if (!CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_SCENE)) {
                pickFolderForSceneShuffle()
                return@setOnClickListener
            }
            val enabled = Scenes.isSceneEnabled(this, fid)
            if (!enabled) {
                val opts =
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_on_folder_shuffle,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_folder_768e16,
                        ),
                    )
                GlassChoices(
                        this,
                        I18n.resourceString(this@SettingsActivity, R.string.text_folder_shuffle),
                    )
                    .setItems(
                        opts,
                        { d, which ->
                            if (which == 0) {
                                Scenes.enableFolderShuffleScene(this, true)
                                rebuildMainRows()
                            } else {
                                pickFolderForSceneShuffle()
                            }
                        },
                    )
                    .show()
            } else {
                val opts =
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_folder_768e16,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_off_folder_shuffle,
                        ),
                    )
                GlassChoices(
                        this,
                        I18n.resourceString(this@SettingsActivity, R.string.text_folder_shuffle),
                    )
                    .setItems(
                        opts,
                        { d, which ->
                            if (which == 0) {
                                pickFolderForSceneShuffle()
                            } else {
                                if (!Scenes.toggleScene(this, fid)) {
                                    showStatusMsg(
                                        I18n.resourceString(
                                            this@SettingsActivity,
                                            R.string.text_one_scene_has_to_stay_on,
                                        )
                                    )
                                } else {
                                    rebuildMainRows()
                                }
                            }
                        },
                    )
                    .show()
            }
        })

        r.setOnLongClickListener({ view ->
            pickFolderForSceneShuffle()
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun pickFolderForClassicShuffle() {
        CustomMedia.showFolderPicker(
            this,
            CustomMedia.SCOPE_CLASSIC,
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_choose_background_folder_to_shuffle,
            ),
            { dir ->
                SCENE_THUMB_CACHE.remove("folder_classic")
                Profiles.homePrefs(this)!!.edit()!!.putString(
                        "wallpaper",
                        MainActivity.FOLDER_SHUFFLE_WALL_KEY,
                    )!!
                    .apply()
                rebuildMainRows()
                val name = dir!!.getName()
                showStatusMsg(
                    I18n.resourceString(
                        this,
                        if (name.isEmpty()) R.string.folder_shuffle_enabled_empty
                        else R.string.folder_shuffle_enabled,
                        name,
                    )
                )
            },
        )
    }

    private fun folderShuffleClassicRow(checked: Boolean) {
        val hasFolder = CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_CLASSIC)
        val baseTitle = I18n.resourceString(this@SettingsActivity, R.string.text_folder_shuffle)

        val r = PreviewItem(this, baseTitle, null, null)
        val tw = u(46f)
        val th = u(26f)
        if (hasFolder) {
            bindCustomThumbAsync(
                r,
                "folder_classic",
                tw * 2,
                th * 2,
                {
                    CustomMedia.getNextShuffledFolderBitmap(
                        this,
                        CustomMedia.SCOPE_CLASSIC,
                        tw * 2,
                        th * 2,
                        false,
                    )
                },
            )
        } else {
            r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
        }
        if (hasFolder) {
            THUMB_EXEC.execute({
                val summary =
                    CustomMedia.getWallpaperShuffleFolderSummary(this, CustomMedia.SCOPE_CLASSIC)
                if (!summary!!.isEmpty()) {
                    runOnUiThread({ if (!isFinishing()) r.caption = baseTitle + "  ·  " + summary })
                }
            })
        }

        r.showSelection(checked, false)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view ->
            if (!CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_CLASSIC)) {
                pickFolderForClassicShuffle()
                return@setOnClickListener
            }
            if (!checked) {
                val opts =
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_use_folder_shuffle_background,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_folder_768e16,
                        ),
                    )
                GlassChoices(
                        this,
                        I18n.resourceString(this@SettingsActivity, R.string.text_folder_shuffle),
                    )
                    .setItems(
                        opts,
                        { d, which ->
                            if (which == 0) {
                                Profiles.homePrefs(this)!!.edit()!!.putString(
                                        "wallpaper",
                                        MainActivity.FOLDER_SHUFFLE_WALL_KEY,
                                    )!!
                                    .apply()
                                rebuildMainRows()
                            } else {
                                pickFolderForClassicShuffle()
                            }
                        },
                    )
                    .show()
            } else {
                pickFolderForClassicShuffle()
            }
        })

        r.setOnLongClickListener({ view ->
            pickFolderForClassicShuffle()
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun clockColorRow() {
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_clock_color),
            { Scenes.clockColorLabel(this) },
            {
                Scenes.cycleClockColor(this)
                refreshAll()
            },
        )
    }

    private fun subMenuLockScreenSettings() {
        screen!!.heading =
            I18n.resourceString(this@SettingsActivity, R.string.text_lock_screen_settings_d4db1f)
        backSubMenuRow()

        section(I18n.resourceString(this@SettingsActivity, R.string.text_lock_screen_options))
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_clock_position),
            { Scenes.lockClockPosLabel(this) },
            {
                Scenes.cycleLockClockPos(this)
                refreshAll()
            },
        )
        clockColorRow()
        row(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_auto_launch_lock_screen_when_idle,
            ),
            { Scenes.lockIdleLabel(this) },
            {
                Scenes.cycleLockIdleMinutes(this)
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_each_wallpaper_stays),
            {
                Scenes.getStaySeconds(this).toString() +
                    I18n.resourceString(this@SettingsActivity, R.string.text_seconds_ee379b)
            },
            {
                Scenes.cycleStaySeconds(this)
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@SettingsActivity, R.string.text_preview_lock_screen_now),
            { chev() },
            { MainActivity.triggerLockScreen(this) },
        )

        section(I18n.resourceString(this@SettingsActivity, R.string.text_night_scenes_b6104d))
        for (spec in Scenes.ALL) {
            lockSceneCheckRow(spec!!.id, spec.title(this), spec.bgAsset)
        }

        section(I18n.resourceString(this@SettingsActivity, R.string.text_classic_wallpapers))
        for (i in Scenes.CLASSIC_PHOTOS.indices) {
            val photoFile = Scenes.CLASSIC_PHOTOS[i]!!.id
            val id = "photo:" + photoFile!!
            val label = Scenes.CLASSIC_PHOTOS[i]!!.title(this)
            lockSceneCheckRow(id, label, "backgrounds/" + photoFile)
        }
        val gradIds = arrayOf<String?>("aurora", "midnight", "sunset", "ocean", "graphite")
        for (gid in gradIds) {
            val gspec = Scenes.byId(gid)
            lockSceneCheckRow(gid, gspec!!.title(this), null)
        }

        section(I18n.resourceString(this@SettingsActivity, R.string.text_custom_folder_shuffle))
        wallpaperQualityRow()
        lockCustomImageRow()
        lockFolderShuffleRow()

        infoNote(
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_on_the_lock_screen_only_clock_date_and_g,
            )
        )
    }

    private fun lockSceneCheckRow(id: String?, titleText: String?, assetPath: String?) {
        val r = PreviewItem(this, titleText!!, null, null)
        val tw = u(46f)
        val th = u(26f)
        if (assetPath != null && !assetPath.isEmpty()) {
            bindAssetThumbAsync(r, assetPath, tw * 2, th * 2)
        } else {
            val tbmp = MainActivity.makeWallpaperBase(id!!)
            if (tbmp != null) r.artwork = tbmp
        }
        val updateCheck = Runnable { r.showSelection(Scenes.isLockSceneEnabled(this, id), false) }
        updateCheck.run()
        refreshers.add(updateCheck)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view ->
            if (!Scenes.toggleLockScene(this, id)) {
                showStatusMsg(
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_one_wallpaper_has_to_stay_on,
                    )
                )
            } else {
                showStatusMsg(null)
            }
            refreshAll()
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun pickCustomLockWallpaper() {
        val wb = CustomMedia.getPreferredWallpaperBounds(this)
        CustomMedia.showImageFilePicker(
            this,
            I18n.resourceString(this@SettingsActivity, R.string.text_choose_lock_screen_image),
            false,
            wb[0],
            wb[1],
            null,
            null,
            { bmp ->
                if (CustomMedia.setCustomLockWallpaper(this, bmp)) {
                    SCENE_THUMB_CACHE.remove("custom_lock")
                    Scenes.enableLockScene(this, Scenes.LOCK_CUSTOM_ID, true)
                    rebuildMainRows()
                    showStatusMsg(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_custom_lock_screen_image_updated,
                        )
                    )
                }
            },
        )
    }

    private fun lockCustomImageRow() {
        val cid = Scenes.LOCK_CUSTOM_ID
        val hasCustom = CustomMedia.hasCustomLockWallpaper(this)
        val r =
            PreviewItem(
                this,
                I18n.resourceString(this@SettingsActivity, R.string.text_custom_image),
                null,
                null,
            )
        val tw = u(46f)
        val th = u(26f)
        if (hasCustom) {
            bindCustomThumbAsync(
                r,
                "custom_lock",
                tw * 2,
                th * 2,
                { CustomMedia.getCustomLockWallpaper(this, tw * 2, th * 2) },
            )
        } else {
            r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
        }
        val updateCheck = Runnable { r.showSelection(Scenes.isLockSceneEnabled(this, cid), false) }
        updateCheck.run()
        refreshers.add(updateCheck)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view ->
            if (!CustomMedia.hasCustomLockWallpaper(this)) {
                pickCustomLockWallpaper()
                return@setOnClickListener
            }
            val enabled = Scenes.isLockSceneEnabled(this, cid)
            val opts =
                if (enabled)
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_image_44c803,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_off_custom_image,
                        ),
                    )
                else
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_on_custom_image,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_image_44c803,
                        ),
                    )
            GlassChoices(
                    this,
                    I18n.resourceString(this@SettingsActivity, R.string.text_custom_image),
                )
                .setItems(
                    opts,
                    { d, which ->
                        if (enabled) {
                            if (which == 0) pickCustomLockWallpaper()
                            else {
                                Scenes.toggleLockScene(this, cid)
                                rebuildMainRows()
                            }
                        } else {
                            if (which == 0) {
                                Scenes.enableLockScene(this, cid, true)
                                rebuildMainRows()
                            } else {
                                pickCustomLockWallpaper()
                            }
                        }
                    },
                )
                .show()
        })
        r.setOnLongClickListener({ view ->
            pickCustomLockWallpaper()
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun pickLockFolderShuffle() {
        CustomMedia.showFolderPicker(
            this,
            CustomMedia.SCOPE_LOCK,
            I18n.resourceString(
                this@SettingsActivity,
                R.string.text_choose_lock_screen_folder_to_shuffle,
            ),
            { dir ->
                SCENE_THUMB_CACHE.remove("folder_lock")
                Scenes.enableLockScene(this, Scenes.LOCK_FOLDER_SHUFFLE_ID, true)
                rebuildMainRows()
                val name = dir!!.getName()
                showStatusMsg(
                    I18n.resourceString(
                        this,
                        if (name.isEmpty()) R.string.lock_folder_shuffle_enabled_empty
                        else R.string.lock_folder_shuffle_enabled,
                        name,
                    )
                )
            },
        )
    }

    private fun lockFolderShuffleRow() {
        val fid = Scenes.LOCK_FOLDER_SHUFFLE_ID
        val hasFolder = CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_LOCK)
        val baseTitle = I18n.resourceString(this@SettingsActivity, R.string.text_folder_shuffle)

        val r = PreviewItem(this, baseTitle, null, null)
        val tw = u(46f)
        val th = u(26f)
        if (hasFolder) {
            bindCustomThumbAsync(
                r,
                "folder_lock",
                tw * 2,
                th * 2,
                {
                    CustomMedia.getNextShuffledFolderBitmap(
                        this,
                        CustomMedia.SCOPE_LOCK,
                        tw * 2,
                        th * 2,
                        false,
                    )
                },
            )
        } else {
            r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
        }
        if (hasFolder) {
            THUMB_EXEC.execute({
                val summary =
                    CustomMedia.getWallpaperShuffleFolderSummary(this, CustomMedia.SCOPE_LOCK)
                if (!summary!!.isEmpty()) {
                    runOnUiThread({ if (!isFinishing()) r.caption = baseTitle + "  ·  " + summary })
                }
            })
        }

        val updateCheck = Runnable { r.showSelection(Scenes.isLockSceneEnabled(this, fid), false) }
        updateCheck.run()
        refreshers.add(updateCheck)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view ->
            if (!CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_LOCK)) {
                pickLockFolderShuffle()
                return@setOnClickListener
            }
            val enabled = Scenes.isLockSceneEnabled(this, fid)
            val opts =
                if (enabled)
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_folder_768e16,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_off_folder_shuffle,
                        ),
                    )
                else
                    arrayOf<String?>(
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_turn_on_folder_shuffle,
                        ),
                        I18n.resourceString(
                            this@SettingsActivity,
                            R.string.text_choose_folder_768e16,
                        ),
                    )
            GlassChoices(
                    this,
                    I18n.resourceString(this@SettingsActivity, R.string.text_folder_shuffle),
                )
                .setItems(
                    opts,
                    { d, which ->
                        if (enabled) {
                            if (which == 0) pickLockFolderShuffle()
                            else {
                                Scenes.toggleLockScene(this, fid)
                                rebuildMainRows()
                            }
                        } else {
                            if (which == 0) {
                                Scenes.enableLockScene(this, fid, true)
                                rebuildMainRows()
                            } else {
                                pickLockFolderShuffle()
                            }
                        }
                    },
                )
                .show()
        })
        r.setOnLongClickListener({ view ->
            pickLockFolderShuffle()
            true
        })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    private fun classicPhotoRow(
        label: String?,
        assetPath: String?,
        checked: Boolean,
        onClick: Runnable?,
    ) {
        val r = PreviewItem(this, label!!, null, null)
        val tw = u(46f)
        val th = u(26f)
        bindAssetThumbAsync(r, assetPath, tw * 2, th * 2)
        r.showSelection(checked, false)
        bindPreviewFocus(r, false)

        r.setOnClickListener({ view -> onClick!!.run() })

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
        lp.bottomMargin = u(5f)
        list!!.addView(r, lp)
    }

    fun interface Value {
        fun get(): String?
    }

    fun row(label: String?, value: Value?, action: Runnable?): View {
        return valueRow(label, value, action, PreferenceItem.Style.VALUE)
    }

    fun twoLineRow(label: String?, value: Value?, action: Runnable?): View {
        return valueRow(label, value, action, PreferenceItem.Style.DETAIL)
    }

    private fun valueRow(
        label: String?,
        value: Value?,
        action: Runnable?,
        style: PreferenceItem.Style?,
    ): View {
        val item = PreferenceItem(this, label!!, null, false, style!!)
        val refresh = Runnable { item.bindValue(value!!) }
        refresh.run()
        refreshers.add(refresh)
        addPreference(
            item,
            {
                action!!.run()
                refreshAll()
            },
        )
        return item
    }

    private fun addPreference(item: PreferenceItem, action: Runnable?) {
        item.setOnFocusChangeListener({ view, has ->
            if (has) {
                inRows = true
                updateSidebarStyles()
                updateHintText(false)
            }
        })
        item.setOnClickListener({ v -> action!!.run() })
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.bottomMargin = u(5f)
        list!!.addView(item, lp)
    }

    private fun infoRow(label: String?, `val`: String?, subText: String?) {
        infoRowDynamic(label, { `val` }, subText)
    }

    private fun infoRowDynamic(label: String?, `val`: Value?, subText: String?) {
        val info = InfoItem(this, label!!, subText)
        val refresh = Runnable {
            try {
                val value = `val`!!.get()
                info.value = if (value == null) "" else value
            } catch (ignored: RuntimeException) {
                info.value = ""
            }
        }
        refresh.run()
        refreshers.add(refresh)
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.bottomMargin = u(3f)
        list!!.addView(info.view, lp)
    }

    private fun infoNote(note: String?) {
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.setMarginStart(u(14f))
        lp.setMarginEnd(u(14f))
        lp.topMargin = u(6f)
        lp.bottomMargin = u(4f)
        list!!.addView(SettingsText.note(this, note!!), lp)
    }

    // ================================================================ Key Navigation

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        MainActivity.navSound(this, ev!!)
        var k = ev.getKeyCode()
        if (I18n.isRtl(this)) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) k = KeyEvent.KEYCODE_DPAD_RIGHT
            else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) k = KeyEvent.KEYCODE_DPAD_LEFT
        }
        val down = ev.getAction() == KeyEvent.ACTION_DOWN

        // If a scene row is picked up for moving, Up/Down moves it in the scene list
        if (liftedSceneId != null) {
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    moveLiftedScene(if (k == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (!down) {
                    liftedSceneId = null
                    rebuildMainRows()
                    focusSceneById(currentSection)
                }
                return true
            }
        }

        // Left / Back from the right pane returns focus to the active left sidebar item
        if (inRows) {
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    val dir = if ((k == KeyEvent.KEYCODE_DPAD_UP)) -1 else 1
                    val cur = getCurrentFocus()
                    val next = findAdjacentFocusable(list, cur, dir)
                    if (next != null) {
                        next.requestFocus()
                    } else if (dir > 0 && scroller != null && list != null) {
                        scroller!!.smoothScrollTo(0, list!!.getBottom())
                    } else if (dir < 0 && scroller != null) {
                        scroller!!.smoothScrollTo(0, 0)
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down) {
                    if (!closeSubMenu()) {
                        val sideRow = sideRowViews.get(currentSection)
                        if (sideRow != null) sideRow.requestFocus()
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (!down) {
                    if (!closeSubMenu()) {
                        val sideRow = sideRowViews.get(currentSection)
                        if (sideRow != null) sideRow.requestFocus()
                    }
                }
                return true
            }
        } else {
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    val dir = if ((k == KeyEvent.KEYCODE_DPAD_UP)) -1 else 1
                    val cur = getCurrentFocus()
                    val next = findAdjacentFocusable(sideList, cur, dir)
                    if (next != null) {
                        next.requestFocus()
                    }
                }
                return true
            }
            // In left sidebar: Right moves focus to the first focusable row on the right
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) focusFirstRow()
                return true
            }
        }

        return super.dispatchKeyEvent(ev)
    }

    private fun findAdjacentFocusable(container: ViewGroup?, focused: View?, step: Int): View? {
        if (container == null || focused == null) return null
        var curIdx = -1
        for (i in 0 until container.getChildCount()) {
            val child = container.getChildAt(i)
            if (child === focused || isDescendantOf(focused, child)) {
                curIdx = i
                break
            }
        }
        if (curIdx < 0) return null
        var i = curIdx + step
        while (i >= 0 && i < container.getChildCount()) {
            val v = container.getChildAt(i)
            if (v!!.getVisibility() == View.VISIBLE && v.isFocusable()) {
                return v
            }
            i += step
        }
        return null
    }

    private fun isDescendantOf(target: View?, potentialParent: View?): Boolean {
        if (!(potentialParent is ViewGroup)) return false
        var p: android.view.ViewParent? = target!!.getParent()
        while (p != null) {
            if (p === potentialParent) return true
            p = p.getParent()
        }
        return false
    }

    private fun moveLiftedScene(delta: Int) {
        if (liftedSceneId == null || Scenes.CUSTOM_ID == liftedSceneId) return
        val order = ArrayList<String?>()
        for (id in Scenes.getSceneOrder(this)) {
            if (Scenes.CUSTOM_ID != id) order.add(id)
        }
        val idx = order.indexOf(liftedSceneId)
        val target = idx + delta
        if (idx < 0 || target < 0 || target >= order.size) return
        val moved = order.removeAt(idx)
        order.add(target, moved)
        order.add(Scenes.CUSTOM_ID)
        Scenes.setSceneOrder(this, order)
        val keepLifted = liftedSceneId
        rebuildMainRows()
        liftedSceneId = keepLifted
        focusSceneById(keepLifted)
    }

    private fun focusSceneById(sceneId: String?) {
        val tag = "scene:" + sceneId!!
        for (i in 0 until list!!.getChildCount()) {
            val v = list!!.getChildAt(i)
            if (tag == v!!.getTag()) {
                inRows = true
                v.requestFocus()
                updateSidebarStyles()
                return
            }
        }
        focusFirstRow()
    }

    protected override fun onResume() {
        super.onResume()
        sIsForeground = true
        AdbWifi.dismissPairingOverlayIfReturned()
        if (BUTTON_MAPPER == currentSection) {
            rebuildMainRows()
        } else {
            refreshAll()
            if (ADVANCED == currentSection && activeSubMenu == null) {
                loadAdvancedSummariesAsync()
            }
        }
    }

    protected override fun onPause() {
        sIsForeground = false
        super.onPause()
    }

    protected override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        CustomMedia.onActivityResult(requestCode, resultCode, data)
    }

    protected override fun onDestroy() {
        ButtonMapper.captureListener = null
        if (sideList != null) sideList!!.removeCallbacks(pendingSidebarRebuild)
        super.onDestroy()
    }

    public override fun onRequestPermissionsResult(
        code: Int,
        perms: Array<String>,
        results: IntArray,
    ) {
        super.onRequestPermissionsResult(code, perms, results)
        refreshAll()
    }

    fun refreshAll() {
        for (x in refreshers) x!!.run()
    }

    fun dialog(title: String?): AlertDialog.Builder? {
        return AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
    }

    fun version(): String? {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName
        } catch (e: Exception) {
            return "2.3.0"
        }
    }

    // ================================================================ Dialog Helpers

    fun searchCity() {
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint(
            I18n.resourceString(this@SettingsActivity, R.string.text_city_name_e_g_istanbul)
        )
        `in`.setInputType(
            android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            dialog(I18n.resourceString(this@SettingsActivity, R.string.text_choose_city))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_search_946f53),
                    { d, w ->
                        val q = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (q.isEmpty()) return@setPositiveButton
                        showStatusMsg(
                            I18n.resourceString(this@SettingsActivity, R.string.text_searching)
                        )
                        Thread({
                                var found: List<Weather.Place?>?
                                try {
                                    found = Weather.search(q)
                                } catch (e: Exception) {
                                    found = null
                                }

                                val res = found
                                runOnUiThread({ showCities(q, res) })
                            })
                            .start()
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    fun showCities(q: String?, res: List<Weather.Place?>?) {
        if (isFinishing()) return
        showStatusMsg(null)
        if (res == null) {
            showStatusMsg(
                I18n.resourceString(
                    this@SettingsActivity,
                    R.string.text_couldn_t_search_check_the_internet_conne,
                )
            )
            return
        }
        if (res.isEmpty()) {
            showStatusMsg(I18n.resourceString(this, R.string.message_no_place_found, q))
            return
        }
        val names = arrayOfNulls<String?>(res.size)
        for (i in names.indices) {
            val pl = res.get(i)
            names[i] = if (pl!!.detail!!.isEmpty()) pl.name else pl.name + "  ·  " + pl.detail
        }
        GlassChoices(
                this,
                I18n.resourceString(this@SettingsActivity, R.string.text_matching_places),
            )
            .setItems(
                names,
                { d, w ->
                    val picked = res.get(w)
                    Weather.setPlace(this, picked)
                    rebuildMainRows()
                    focusFirstRow()
                    showStatusMsg(
                        I18n.resourceString(this, R.string.message_location_set, picked!!.name)
                    )
                },
            )
            .setNegativeButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_cancel),
                null,
            )
            .show()
    }

    fun showPresentInfo() {
        if (!com.techgenius.tvoslauncher.present.Presenter.enabled(this)) {
            Toast.makeText(
                    this,
                    I18n.resourceString(
                        this@SettingsActivity,
                        R.string.text_turn_on_presentation_mode_first,
                    ),
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        com.techgenius.tvoslauncher.present.Presenter.ensureRunning(this)
        val box = LinearLayout(this)
        box.setOrientation(LinearLayout.HORIZONTAL)
        box.setGravity(Gravity.CENTER_VERTICAL)
        val pad = u(16f)
        box.setPaddingRelative(pad, pad, pad, pad / 2)
        val qr = ImageView(this)
        qr.setImageBitmap(com.techgenius.tvoslauncher.present.Presenter.qr(u(110f)))
        qr.setBackgroundColor(Color.WHITE)
        qr.setPaddingRelative(u(6f), u(6f), u(6f), u(6f))
        box.addView(qr, LinearLayout.LayoutParams(u(122f), u(122f)))
        val info = TextView(this)
        val pin = com.techgenius.tvoslauncher.present.Presenter.pin(this)
        info.setText(
            (I18n.resourceString(
                this@SettingsActivity,
                R.string.text_open_on_a_phone_or_computer_on_the_same,
            ) +
                com.techgenius.tvoslauncher.present.Presenter.address() +
                "\n\n" +
                I18n.resourceString(this@SettingsActivity, R.string.text_pairing_code_146fc7) +
                pin!!.substring(0, 3) +
                " " +
                pin.substring(3))
        )
        info.setTextColor(Color.WHITE)
        info.setTypeface(Ui.font(this, "medium"))
        Ui.textSize(info, 14f)
        info.setPaddingRelative(u(18f), 0, 0, 0)
        box.addView(info)
        dialog(I18n.resourceString(this@SettingsActivity, R.string.text_send_to_this_tv_535246))!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@SettingsActivity, R.string.text_done),
                null,
            )!!
            .show()
    }

    companion object {

        @Volatile var sIsForeground = false

        val ROOT = "root"
        val LANGUAGE = "Language"
        val LOCATION = "Location"
        val WEATHER = "Weather"
        val LOOK_SCENES = "Look and scenes"
        val APPS = "Apps"
        val PROFILES = "Profiles"
        val CONTROL_PANEL = "Control Panel"
        val BUTTON_MAPPER = "Button mapper"
        val QUICK = "Quick buttons"
        val ADVANCED = "Advanced"
        val UPDATES = "Updates"
        val ABOUT = "About"
        val SHELF = "Top Shelf"
        val PRESENT = "Presentation"
        val INPUTS = "Inputs"
        val WATCHING = "Continue Watching"
        val HOME = "Home"
        val PERMS = "Permissions"

        private val SIDEBAR_SECTIONS =
            arrayOf<Array<String?>?>(
                arrayOf<String?>(LOOK_SCENES, "scene"),
                arrayOf<String?>(WEATHER, "cloud"),
                arrayOf<String?>(APPS, "apps"),
                arrayOf<String?>(PROFILES, "person"),
                arrayOf<String?>(CONTROL_PANEL, "sliders"),
                arrayOf<String?>(BUTTON_MAPPER, "remote"),
                arrayOf<String?>(QUICK, "bolt"),
                arrayOf<String?>(LANGUAGE, "globe"),
                arrayOf<String?>(ADVANCED, "shield"),
                arrayOf<String?>(UPDATES, "update"),
                arrayOf<String?>(ABOUT, "info"),
            )
        private val SCENE_THUMB_CACHE = java.util.concurrent.ConcurrentHashMap<String?, Bitmap?>()
        private val THUMB_EXEC = Ui.newIdlePool(2, 15L, "settings-thumb")
        @Volatile private var sCachedBackdropBmp: Bitmap? = null
        @Volatile private var sCachedBackdropKey: String? = null
        @Volatile private var sPlaceholderThumb: Bitmap? = null

        // Cached state for async right-side CleanYourTV sub-menus
        private val CYT_PAGE_SIZE = 40

        private fun buildSettingsBackdropStatic(
            ctx: android.content.Context?,
            sceneId: String?,
        ): Bitmap? {
            try {
                val spec = Scenes.byId(sceneId)
                val src =
                    if (Scenes.CUSTOM_ID == sceneId)
                        CustomMedia.getCustomSceneWallpaper(ctx, 480, 270)
                    else Scenes.loadAssetBitmap(ctx, spec!!.bgAsset, 480, 270)
                if (src == null) return null
                val w = 240
                val h = 135
                val base = Bitmap.createScaledBitmap(src, w, h, true)
                if (base != src) src.recycle()
                val c = Canvas(base)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                // Subtle dock-like color dots along the bottom before blurring, as seen in
                // home-settings.jpg
                val dockCols =
                    intArrayOf(-0x1af6ec, -0xff3d48, -0xff991b, -0x71c309, -0xff571f, -0xa3ae8)
                for (i in dockCols.indices) {
                    p.setColor(dockCols[i])
                    p.setAlpha(110)
                    val cx = w * (0.20f + i * 0.11f)
                    c.drawCircle(cx, h * 0.88f, w * 0.035f, p)
                }
                val blurred = Ui.blur(base, w, h, 8, 3)
                if (blurred != base) base.recycle()
                if (blurred != null) {
                    Canvas(blurred).drawColor(-0x33f5f7f4)
                }
                return blurred
            } catch (e: Exception) {
                return null
            }
        }

        /**
         * Pre-warms the Settings backdrop and scene/background thumbnails in the background so
         * Settings opens in <16ms.
         */
        fun prewarmCache(ctx: android.content.Context?) {
            if (ctx == null) return
            THUMB_EXEC.execute({
                try {
                    val enabled = Scenes.getEnabledSceneIds(ctx)
                    val sceneId = if (enabled.isEmpty()) "night" else enabled.get(0)
                    val key =
                        sceneId + ":" + (if (Scenes.isCustomId(sceneId)) "custom" else "asset")
                    if (
                        sCachedBackdropBmp == null ||
                            sCachedBackdropBmp!!.isRecycled() ||
                            key != sCachedBackdropKey
                    ) {
                        val blurred = buildSettingsBackdropStatic(ctx, sceneId)
                        if (blurred != null) {
                            sCachedBackdropBmp = blurred
                            sCachedBackdropKey = key
                        }
                    }
                    val reqW = Ui.px(ctx, 46f) * 2
                    val reqH = Ui.px(ctx, 26f) * 2
                    for (spec in Scenes.ALL) {
                        if (spec!!.bgAsset == null || spec.bgAsset!!.isEmpty()) continue
                        val tk = spec.bgAsset + ":" + reqW + "x" + reqH
                        if (!SCENE_THUMB_CACHE.containsKey(tk)) {
                            val raw = Scenes.loadAssetBitmap(ctx, spec.bgAsset, reqW, reqH)
                            if (raw != null) {
                                val scaled = Bitmap.createScaledBitmap(raw, reqW, reqH, true)
                                if (scaled != raw) raw.recycle()
                                SCENE_THUMB_CACHE.put(tk, scaled)
                            }
                        }
                    }
                    for (i in Scenes.CLASSIC_PHOTOS.indices) {
                        val assetPath = "backgrounds/" + Scenes.CLASSIC_PHOTOS[i]!!.id!!
                        val tk = assetPath + ":" + reqW + "x" + reqH
                        if (!SCENE_THUMB_CACHE.containsKey(tk)) {
                            val raw = Scenes.loadAssetBitmap(ctx, assetPath, reqW, reqH)
                            if (raw != null) {
                                val scaled = Bitmap.createScaledBitmap(raw, reqW, reqH, true)
                                if (scaled != raw) raw.recycle()
                                SCENE_THUMB_CACHE.put(tk, scaled)
                            }
                        }
                    }
                } catch (ignored: Throwable) {}
            })
        }

        fun clearPrewarmCache() {
            val backdrop = sCachedBackdropBmp
            sCachedBackdropBmp = null
            sCachedBackdropKey = null
            if (backdrop != null && !backdrop.isRecycled()) {
                backdrop.recycle()
            }
            for (b in SCENE_THUMB_CACHE.values) {
                if (b != null && !b.isRecycled()) b.recycle()
            }
            SCENE_THUMB_CACHE.clear()
        }
    }
}
