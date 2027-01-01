package com.techgenius.tvoslauncher

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.adb.AdbWifi
import com.techgenius.tvoslauncher.adb.dismissPairingOverlayIfReturned
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.setClock24h
import com.techgenius.tvoslauncher.setup.SetupButton
import com.techgenius.tvoslauncher.setup.buttonMapperSetup
import com.techgenius.tvoslauncher.setup.chev
import com.techgenius.tvoslauncher.setup.defaultHomeSetup
import com.techgenius.tvoslauncher.setup.finish_
import com.techgenius.tvoslauncher.setup.hello
import com.techgenius.tvoslauncher.setup.homeAndPermissions
import com.techgenius.tvoslauncher.setup.look
import com.techgenius.tvoslauncher.setup.presentation
import com.techgenius.tvoslauncher.setup.profile
import com.techgenius.tvoslauncher.setup.show
import com.techgenius.tvoslauncher.setup.u
import com.techgenius.tvoslauncher.setup.weather
import com.techgenius.tvoslauncher.ui.Clicks
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList

/**
 * First-time setup, in the style of Apple TV's own setup: one question per page, a large title and
 * a short line of help at the top, choices as a centred list (white when focused), OK moves on and
 * Back goes back. Pages: Welcome (in many languages), your profile, look, top shelf, weather,
 * presentation, home screen & permissions, done. Shown once; Settings \u2192 Home \u2192 Run Setup
 * Again repeats it.
 */
class SetupActivity : androidx.activity.ComponentActivity() {

    var root: FrameLayout? = null

    var backdrop: ImageView? = null
    var page: LinearLayout? = null
    internal var skipBtn: SetupButton? = null
    var index = 0
    var lookSubStep = 0 // 0 = choose appearance, 1 = choose scenes, 2 = choose classic background
    val handler = Handler(Looper.getMainLooper())

    val steps: MutableList<Step?> = ArrayList<Step?>()

    var askedLocation: Boolean = false
    var permMode = 0 // 0 = Choose Usage Mode (3 modes), 1 = Easy ADB Directions, 2 = Manual Setup

    fun interface Step {
        fun build()
    }

    protected override fun attachBaseContext(base: android.content.Context?) {
        super.attachBaseContext(I18n.wrap(base))
    }

    protected override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Clicks.init(this)
        root = FrameLayout(this)
        root!!.setBackgroundColor(-0x1000000)
        backdrop = ImageView(this)
        backdrop!!.setScaleType(ImageView.ScaleType.CENTER_CROP)
        backdrop!!.setAlpha(0f)
        root!!.addView(
            backdrop,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        val dim = View(this)
        dim.setBackground(
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(-0x67000000, 0x66000000, -0x4d000000),
            )
        )
        root!!.addView(
            dim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        page = LinearLayout(this)
        page!!.setOrientation(LinearLayout.VERTICAL)
        page!!.setGravity(Gravity.CENTER_HORIZONTAL)
        page!!.setClipChildren(true)
        page!!.setClipToPadding(true)
        val plp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        page!!.setPaddingRelative(0, u(36f), 0, u(22f))
        root!!.addView(page, plp)

        // Top-right "Skip Setup" pill button on the first setup screen (language selection)
        skipBtn =
            SetupButton(
                this,
                I18n.resourceString(this, R.string.text_skip_setup) + "  " + chev(),
                false,
            )
        skipBtn!!.setId(View.generateViewId())
        skipBtn!!.setOnClickListener({ v ->
            Scenes.setClock24h(this, I18n.isDefault24hForLang(I18n.getLang(this)))
            getSharedPreferences("setup", MODE_PRIVATE)
                .edit()
                .putBoolean(K_DONE, true)
                .putInt("cur_step", 0)
                .apply()
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            finish()
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        })
        val skipLp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            )
        skipLp.topMargin = u(26f)
        skipLp.setMarginEnd(u(36f))
        root!!.addView(skipBtn, skipLp)

        I18n.applyDirection(this, root)
        setContentView(root)

        steps.add(Step({ this.hello() }))
        steps.add(Step({ this.profile() }))
        steps.add(Step({ this.look() }))
        steps.add(Step({ this.weather() }))
        steps.add(Step({ this.presentation() }))
        steps.add(Step({ this.homeAndPermissions() }))
        steps.add(Step({ this.defaultHomeSetup() }))
        steps.add(Step({ this.buttonMapperSetup() }))
        steps.add(Step({ this.finish_() }))
        if (getIntent().getBooleanExtra("skip", false)) { // adb: --ez skip true marks setup as done
            getSharedPreferences("setup", MODE_PRIVATE)
                .edit()
                .putBoolean(K_DONE, true)
                .putInt("cur_step", 0)
                .apply()
            finish()
            return
        }
        val initLang = getIntent().getStringExtra("lang")
        if (initLang != null && !initLang.isEmpty()) {
            I18n.setLang(this, initLang)
        }
        val savedStep = getSharedPreferences("setup", MODE_PRIVATE).getInt("cur_step", 0)
        show(
            getIntent().getIntExtra("step", savedStep),
            0,
        ) // adb: --ei step N opens a page directly
    }

    protected override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val lang = intent.getStringExtra("lang")
        if (lang != null && !lang.isEmpty()) {
            I18n.setLang(this, lang)
        }
        val savedStep = getSharedPreferences("setup", MODE_PRIVATE).getInt("cur_step", index)
        val target = intent.getIntExtra("step", savedStep)
        if (target != index || (lang != null && !lang.isEmpty())) {
            show(target, 0)
        } else if (index == 5 || index == 6 || index == 7) {
            show(index, 0)
        }
    }

    public override fun onBackPressed() {
        if (index == 2 && lookSubStep != 0) {
            lookSubStep = 0
            show(2, -1)
            return
        }
        if (index == 5 && permMode != 0) {
            permMode = 0
            show(5, -1)
            return
        }
        if (index > 0) show(index - 1, -1)
        // The first page has nowhere to go back to: setup stays until it is finished.
    }

    public override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (index == 5 || index == 6) show(index, 0) // refresh the ticks
    }

    protected override fun onResume() {
        super.onResume()
        sIsForeground = true
        AdbWifi.dismissPairingOverlayIfReturned()
        if (index == 5 || index == 6 || index == 7) show(index, 0)
    }

    protected override fun onPause() {
        sIsForeground = false
        super.onPause()
    }

    override fun dispatchKeyEvent(ev: android.view.KeyEvent): Boolean {
        MainActivity.navSound(this, ev!!)
        return super.dispatchKeyEvent(ev)
    }

    protected override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        val K_DONE = "setup_done"
        @Volatile var sIsForeground = false

        fun done(a: Activity): Boolean {
            return a.getSharedPreferences("setup", MODE_PRIVATE)!!.getBoolean(K_DONE, false)
        }
    }
}
