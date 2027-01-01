package com.techgenius.tvoslauncher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.controlpanel.isBlurryBgMode
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.home.closeSearch
import com.techgenius.tvoslauncher.home.noteLaunched
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.home.toast
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.search.SearchPanel
import com.techgenius.tvoslauncher.search.dispatch
import com.techgenius.tvoslauncher.search.firstKey
import com.techgenius.tvoslauncher.search.hideSoftKeyboard
import com.techgenius.tvoslauncher.search.listen
import com.techgenius.tvoslauncher.search.onMicPermission
import com.techgenius.tvoslauncher.search.onVoice
import com.techgenius.tvoslauncher.search.q
import com.techgenius.tvoslauncher.search.release
import com.techgenius.tvoslauncher.search.round
import com.techgenius.tvoslauncher.search.setQuery
import com.techgenius.tvoslauncher.settings.refreshAll
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import java.lang.ref.WeakReference
import java.util.ArrayList
import java.util.LinkedHashMap

/**
 * Translucent fullscreen Search overlay Activity so tvOS Launcher's Search (with native Android TV
 * keyboard, voice dictation, per-app tabs, and Searchable Apps filter) can be opened directly from
 * the Quick Settings Control Panel overlay or Button Mapper over ANY running app, without leaving
 * that app or returning to the Home Screen.
 */
class SearchOverlayActivity : androidx.activity.ComponentActivity() {

    val handler = Handler(Looper.getMainLooper())
    var screenW: Int = 0
    var screenH: Int = 0
    var unit: Float = 0.toFloat()
    var backdropBlur: Bitmap? = null
    var glassSource: LiquidGlass.Backdrop? = null
    var apps: MutableMap<String?, MainActivity.AppEntry?>? =
        LinkedHashMap<String?, MainActivity.AppEntry?>()
    var inputs: List<Inputs.Input?> = ArrayList<Inputs.Input?>()
    var search: SearchPanel? = null
    var closing: Boolean = false

    protected override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(I18n.wrap(base))
    }

    protected override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        activeRef = WeakReference<SearchOverlayActivity?>(this)

        if (getWindow() != null) {
            getWindow().setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            getWindow()
                .setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            getWindow()
                .setSoftInputMode(
                    (WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
                )
        }

        val sz = Ui.screen(this)
        screenW = sz.x
        screenH = sz.y
        unit = Ui.unit(this)

        val passed = pendingBackdropBlur
        pendingBackdropBlur = null
        if (passed != null && !passed.isRecycled()) {
            backdropBlur = passed
        } else if (
            (MainActivity.activeInstance != null &&
                MainActivity.activeInstance!!.resumed &&
                MainActivity.activeInstance!!.glassSource != null)
        ) {
            val homeBlur = MainActivity.activeInstance!!.glassSource!!.get()
            if (homeBlur != null && !homeBlur.isRecycled()) backdropBlur = homeBlur
        }

        val blurryMode = ControlPanelOverlay.isBlurryBgMode(this)
        if (
            blurryMode && backdropBlur == null && Build.VERSION.SDK_INT >= 31 && getWindow() != null
        ) {
            try {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val wlp = getWindow().getAttributes()
                wlp!!.setBlurBehindRadius(Math.round(42 * unit))
                getWindow().setAttributes(wlp)
            } catch (ignored: Throwable) {}
        }

        glassSource =
            LiquidGlass.Backdrop {
                if ((backdropBlur != null && !backdropBlur!!.isRecycled())) backdropBlur else null
            }

        loadAppsAndInputs()

        search = SearchPanel(this, OverlayHost())
        I18n.keepLtr(this, search!!.layer)
        setContentView(search!!.layer)

        search!!.layer!!.setAlpha(0f)
        search!!.layer!!.animate()!!.alpha(1f).setDuration(190).start()
        search!!
            .layer!!
            .post({
                if (search != null && !closing) {
                    search!!.firstKey()!!.requestFocus()
                    handleIntentExtras(getIntent())
                }
            })
    }

    protected override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (search != null && !closing) {
            handleIntentExtras(intent)
        }
    }

    private fun handleIntentExtras(intent: Intent?) {
        if (intent == null || search == null) return
        val q = intent.getStringExtra("q")
        if (q != null && !q.isEmpty()) {
            search!!.setQuery(q)
        }
        if (intent.getBooleanExtra("voice", false)) {
            if (search!!.mic != null) search!!.mic!!.requestFocus()
            search!!.listen()
        }
    }

    private fun loadAppsAndInputs() {
        val main = MainActivity.activeInstance
        if (main != null && main.all != null && !main.all.isEmpty()) {
            apps = LinkedHashMap<String?, MainActivity.AppEntry?>(main.all)
            inputs =
                if (main.inputs != null) ArrayList<Inputs.Input?>(main.inputs)
                else Inputs.list(this)
            return
        }
        apps = LinkedHashMap<String?, MainActivity.AppEntry?>()
        try {
            val pm = getPackageManager()
            val selfPkg = getPackageName()
            val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
            for (cat in cats) {
                val probe = Intent(Intent.ACTION_MAIN).addCategory(cat)
                val list = pm!!.queryIntentActivities(probe, 0)
                if (list == null) continue
                for (ri in list) {
                    if (ri!!.activityInfo == null) continue
                    val pkg = ri.activityInfo!!.packageName
                    if (pkg == null || pkg == selfPkg || apps!!.containsKey(pkg)) continue
                    var launch = pm.getLeanbackLaunchIntentForPackage(pkg)
                    if (launch == null) launch = pm.getLaunchIntentForPackage(pkg)
                    if (launch == null) continue
                    val e = MainActivity.AppEntry()
                    e.key = pkg
                    e.pkg = pkg
                    val raw = ri.loadLabel(pm)
                    e.defaultLabel = if (raw != null && raw.length > 0) raw.toString() else pkg
                    e.label = MainActivity.getCustomAppName(this, e.key, e.pkg, e.defaultLabel)
                    try {
                        e.icon = ri.activityInfo!!.loadIcon(pm)
                    } catch (ignored: Throwable) {}

                    try {
                        e.banner = ri.activityInfo!!.loadBanner(pm)
                    } catch (ignored: Throwable) {}

                    e.launch = launch
                    apps!!.put(pkg, e)
                }
            }
        } catch (ignored: Throwable) {}

        try {
            inputs = Inputs.list(this)
        } catch (ignored: Throwable) {
            inputs = ArrayList<Inputs.Input?>()
        }
    }

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        MainActivity.navSound(this, ev!!)
        if (search != null && search!!.dispatch(ev)) return true
        return super.dispatchKeyEvent(ev)
    }

    public override fun onBackPressed() {
        finishOverlay()
    }

    protected override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == SearchPanel.REQ_VOICE && res == RESULT_OK && search != null) {
            search!!.onVoice(data)
        }
    }

    public override fun onRequestPermissionsResult(
        req: Int,
        perms: Array<String>,
        grants: IntArray,
    ) {
        super.onRequestPermissionsResult(req, perms, grants)
        if (req == SearchPanel.REQ_MIC && search != null) {
            val granted = grants.size > 0 && grants[0] == PackageManager.PERMISSION_GRANTED
            search!!.onMicPermission(granted)
        }
    }

    fun finishOverlay() {
        if (closing) return
        closing = true
        val sp = search
        if (sp != null) {
            sp.hideSoftKeyboard()
            sp.layer!!
                .animate()!!
                .alpha(0f)
                .setDuration(150)
                .withEndAction({
                    sp.release()
                    search = null
                    finish()
                    overridePendingTransition(0, 0)
                })
                .start()
        } else {
            finish()
            overridePendingTransition(0, 0)
        }
    }

    fun finishImmediate() {
        if (closing) return
        closing = true
        if (search != null) {
            search!!.release()
            search = null
        }
        finish()
        overridePendingTransition(0, 0)
    }

    protected override fun onDestroy() {
        if (search != null) {
            search!!.release()
            search = null
        }
        val cur = if (activeRef != null) activeRef!!.get() else null
        if (cur === this) activeRef = null
        super.onDestroy()
    }

    private inner class OverlayHost : SearchPanel.Host {
        public override fun handler(): Handler {
            return handler
        }

        public override fun screenW(): Int {
            return screenW
        }

        public override fun screenH(): Int {
            return screenH
        }

        public override fun unit(): Float {
            return unit
        }

        public override fun glassSource(): LiquidGlass.Backdrop? {
            return glassSource
        }

        public override fun addBackdrop(layer: FrameLayout?) {
            if (backdropBlur != null && !backdropBlur!!.isRecycled()) {
                val bg = ImageView(this@SearchOverlayActivity)
                bg.setScaleType(ImageView.ScaleType.FIT_XY)
                bg.setImageBitmap(backdropBlur)
                bg.setColorFilter(0x55000000, android.graphics.PorterDuff.Mode.SRC_OVER)
                layer!!.addView(
                    bg,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            } else {
                val shade = View(this@SearchOverlayActivity)
                shade.setBackgroundColor(-0x78000000)
                layer!!.addView(
                    shade,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        }

        public override fun apps(): Map<String?, MainActivity.AppEntry?>? {
            return apps
        }

        public override fun inputs(): List<Inputs.Input?>? {
            return inputs
        }

        public override fun heroItems(): List<Suggestions.Item?>? {
            val main = MainActivity.activeInstance
            return if (main != null) main.heroItems else null
        }

        public override fun launchApp(from: View?, e: MainActivity.AppEntry?) {
            if (e == null || e.launch == null) return
            PinLock.guardAppLaunch(
                this@SearchOverlayActivity,
                e.pkg,
                e.label,
                {
                    noteLaunched(e.pkg)
                    val i = Intent(e.launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (Suggestions.start(this@SearchOverlayActivity, i)) {
                        finishImmediate()
                    } else {
                        toast(
                            I18n.resourceString(
                                this@SearchOverlayActivity,
                                R.string.message_cannot_open_app,
                                if (e.label != null) e.label else "",
                            )
                        )
                    }
                },
            )
        }

        public override fun noteLaunched(pkg: String?) {
            if (pkg != null && MainActivity.activeInstance != null) {
                try {
                    MainActivity.activeInstance!!.noteLaunched(pkg)
                } catch (ignored: Throwable) {}
            }
        }

        public override fun onExternalLaunched() {
            finishImmediate()
        }

        public override fun closeSearch() {
            finishOverlay()
        }

        public override fun toast(msg: String?) {
            Toast.makeText(this@SearchOverlayActivity, msg, Toast.LENGTH_SHORT).show()
        }

        public override fun openControlCenter() {
            val appCtx = getApplicationContext()
            finishImmediate()
            handler.postDelayed({ ControlPanelOverlay.show(appCtx) }, 180)
        }

        public override fun openWeather() {
            finishImmediate()
            val i =
                Intent(this@SearchOverlayActivity, MainActivity::class.java)
                    .putExtra("panel", "weather")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            Suggestions.start(this@SearchOverlayActivity, i)
        }

        public override fun openProfilePicker() {
            finishImmediate()
            val i =
                Intent(this@SearchOverlayActivity, MainActivity::class.java)
                    .putExtra("panel", "profiles")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            Suggestions.start(this@SearchOverlayActivity, i)
        }

        public override fun openHomeSettings() {
            finishImmediate()
            val i =
                Intent(this@SearchOverlayActivity, SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            Suggestions.start(this@SearchOverlayActivity, i)
        }

        public override fun refreshHome() {
            finishImmediate()
            if (MainActivity.activeInstance != null) {
                MainActivity.activeInstance!!.runOnUiThread({
                    MainActivity.activeInstance!!.refreshAll()
                })
            }
        }
    }

    companion object {

        @Volatile var pendingBackdropBlur: Bitmap? = null
        private var activeRef: WeakReference<SearchOverlayActivity?>? = null

        val isShowing: Boolean
            get() {
                val inst = if (activeRef != null) activeRef!!.get() else null
                return inst != null && !inst.isFinishing() && !inst.isDestroyed()
            }

        fun dismissActive() {
            val inst = if (activeRef != null) activeRef!!.get() else null
            if (inst != null && !inst.isFinishing() && !inst.isDestroyed()) {
                inst.runOnUiThread(Runnable({ inst.finishImmediate() }))
            }
        }
    }
}
