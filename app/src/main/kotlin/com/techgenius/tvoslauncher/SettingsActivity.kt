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
import com.techgenius.tvoslauncher.adb.AdbWifi
import com.techgenius.tvoslauncher.adb.dismissPairingOverlayIfReturned
import com.techgenius.tvoslauncher.adb.prefs
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.prefs
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.byId
import com.techgenius.tvoslauncher.scene.getEnabledSceneIds
import com.techgenius.tvoslauncher.scene.isCustomId
import com.techgenius.tvoslauncher.scene.loadAssetBitmap
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.settings.SettingsUi
import com.techgenius.tvoslauncher.settings.SidebarItem
import com.techgenius.tvoslauncher.settings.buildUi
import com.techgenius.tvoslauncher.settings.closeSubMenu
import com.techgenius.tvoslauncher.settings.findAdjacentFocusable
import com.techgenius.tvoslauncher.settings.focusFirstRow
import com.techgenius.tvoslauncher.settings.focusSceneById
import com.techgenius.tvoslauncher.settings.loadAdvancedSummariesAsync
import com.techgenius.tvoslauncher.settings.moveLiftedScene
import com.techgenius.tvoslauncher.settings.openSubMenu
import com.techgenius.tvoslauncher.settings.rebuildMainRows
import com.techgenius.tvoslauncher.settings.refreshAll
import com.techgenius.tvoslauncher.settings.resolvePageExtra
import com.techgenius.tvoslauncher.settings.row
import com.techgenius.tvoslauncher.settings.selectSection
import com.techgenius.tvoslauncher.settings.u
import com.techgenius.tvoslauncher.settings.updateSidebarTranslations
import com.techgenius.tvoslauncher.ui.Clicks
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getCustomSceneWallpaper
import com.techgenius.tvoslauncher.wallpaper.onActivityResult
import com.techgenius.tvoslauncher.wallpaper.prefs
import com.techgenius.tvoslauncher.weather.Weather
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
    internal var screen: SettingsUi? = null
    internal var sideList: LinearLayout? = null
    internal var scroller: ScrollView? = null
    internal var list: LinearLayout? = null

    internal val refreshers = ArrayList<Runnable?>()
    internal val sideRowViews = HashMap<String?, SidebarItem?>()
    internal var pendingSidebarRebuildScheduled = false
    internal val pendingSidebarRebuild = Runnable {
        pendingSidebarRebuildScheduled = false
        if (!isFinishing()) {
            rebuildMainRows()
        }
    }

    internal var currentSection: String? = LOOK_SCENES
    internal var inRows = false
    internal var rebuilding = false
    internal var liftedSceneId: String? = null
    internal var showingHiddenApps = false
    internal var activeSubMenu: String? = null
    internal val subMenuStack = ArrayList<String?>()
    internal val subMenuParentFocusIdx = ArrayList<Int?>()
    internal var cytAutoContinueToDebloat = false
    internal var cytModelFilterQuery: String? = ""
    internal var cytAllModelsPage = 0
    internal var cytScannedMatches: List<CleanYourTv.ModelMatch?>? = null
    internal var cytScannedCount = 0
    internal var cytScanningApps = false
    internal var cytChecklistItems: List<CleanYourTv.DebloatItem?>? = null
    internal var cytChecklistSlug: String? = ""
    internal var cytChecklistLoading = false
    internal var cytChecklistIsGoogleTv = false
    internal var cytChecklistWifiOwnedBySetupwraith = false
    internal var cytCachedInstalledPkgs: Set<String?> = HashSet<String?>()
    internal var cytCachedEnabledPkgs: MutableSet<String?> = HashSet<String?>()
    internal var cytLaunchersSyncedAdb = false
    internal var cytManualItems: List<CleanYourTv.DebloatItem?>? = null
    internal var cytManualLoading = false
    internal var cytManualFilterQuery: String? = ""
    internal var cytManualPage = 0

    internal val focusedRowIndex: Int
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

    @Volatile internal var advPermSummary: String? = null
    @Volatile internal var advCytDownloadSummary: String? = null
    @Volatile internal var advCytModelSummary: String? = null
    @Volatile internal var advLaunchersSummary: String? = null
    @Volatile internal var advDebloatSummary: String? = null
    @Volatile internal var advSavedSummary: String? = null
    @Volatile internal var advSummariesLoading: Boolean = false

    internal var checkingLatestRelease = false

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

    class HiddenAppItem {
        var key: String? = null
        var pkg: String? = null
        var label: String? = null
        var icon: android.graphics.drawable.Drawable? = null
        var launch: Intent? = null
    }

    fun interface Value {
        fun get(): String?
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

        internal val SIDEBAR_SECTIONS =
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
        internal val SCENE_THUMB_CACHE = java.util.concurrent.ConcurrentHashMap<String?, Bitmap?>()
        internal val THUMB_EXEC = Ui.newIdlePool(2, 15L, "settings-thumb")
        @Volatile internal var sCachedBackdropBmp: Bitmap? = null
        @Volatile internal var sCachedBackdropKey: String? = null
        @Volatile internal var sPlaceholderThumb: Bitmap? = null

        // Cached state for async right-side CleanYourTV sub-menus
        internal val CYT_PAGE_SIZE = 40

        internal fun buildSettingsBackdropStatic(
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
