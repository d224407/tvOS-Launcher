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

    fun u(v: Float): Int {
        return Ui.px(this, v)
    }

    // ---------------------------------------------------------------- navigation

    fun show(i: Int, dir: Int) {
        handler.removeCallbacksAndMessages(null)
        if (i != 2) lookSubStep = 0
        index = Math.max(0, Math.min(i, steps.size - 1))
        getSharedPreferences("setup", MODE_PRIVATE).edit().putInt("cur_step", index).apply()
        if (skipBtn != null) {
            skipBtn!!.caption =
                I18n.resourceString(this@SetupActivity, R.string.text_skip_setup) + "  " + chev()
            skipBtn!!.setVisibility(if (index == 0) View.VISIBLE else View.GONE)
        }
        page!!.animate()!!.cancel()
        page!!.removeAllViews()
        steps.get(index)!!.build()
        // New page: slide and fade. Same page re-drawn after a switch: a quick fade only.
        page!!.setAlpha(if (dir == 0) 0.6f else 0f)
        page!!.setTranslationX((u(30f) * dir * (if (I18n.isRtl(this)) -1 else 1)).toFloat())
        page!!
            .animate()!!
            .alpha(1f)
            .translationX(0f)
            .setDuration((if (dir == 0) 120 else 320).toLong())
            .start()
    }

    fun next() {
        show(index + 1, 1)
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

    // ---------------------------------------------------------------- building blocks

    fun title(s: String?) {
        page!!.addView(
            SetupUi.heading(this, s!!, 34f, true),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    fun subtitle(s: String?): View? {
        val t = SetupUi.heading(this, s!!, if (index == 0) 16f else 14f, false)
        val lp = LinearLayout.LayoutParams(u(520f), ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = u(10f)
        lp.bottomMargin = u(26f)
        page!!.addView(t, lp)
        return t
    }

    fun list(): LinearLayout? {
        val l = LinearLayout(this)
        l.setOrientation(LinearLayout.VERTICAL)
        l.setClipChildren(false)
        l.setClipToPadding(false)
        l.setPaddingRelative(u(22f), u(6f), u(22f), u(6f))
        if (page!!.findViewWithTag<View?>("list") == null) l.setTag("list")
        page!!.addView(l, LinearLayout.LayoutParams(u(484f), ViewGroup.LayoutParams.WRAP_CONTENT))
        return l
    }

    fun scrollableList(): LinearLayout? {
        val sv = android.widget.ScrollView(this)
        sv.setVerticalScrollBarEnabled(false)
        sv.setClipChildren(true)
        sv.setClipToPadding(true)
        sv.setTag("scroll_container")
        val l = LinearLayout(this)
        l.setOrientation(LinearLayout.VERTICAL)
        l.setClipChildren(false)
        l.setClipToPadding(false)
        l.setPaddingRelative(u(22f), u(6f), u(22f), u(6f))
        if (page!!.findViewWithTag<View?>("list") == null) l.setTag("list")
        sv.addView(
            l,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val svLp = LinearLayout.LayoutParams(u(484f), 0, 1f)
        page!!.addView(sv, svLp)
        return l
    }

    /** A choice row: title, optional detail and a tick; white with dark text when focused. */
    fun option(
        list: LinearLayout,
        label: String?,
        detail: String?,
        checked: Boolean,
        action: Runnable?,
    ): View? {
        val r = PreferenceItem(this, label!!, detail, checked, PreferenceItem.Style.SETUP)
        r.setOnFocusChangeListener({ v, has ->
            val zoom = if (has) 1.04f else 1f
            v!!.animate()!!.scaleX(zoom).scaleY(zoom).setDuration(180).start()
        })
        r.setOnClickListener({ v -> action!!.run() })
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.bottomMargin = u(8f)
        list.addView(r, lp)
        if (list.getChildCount() == 1 && "list" == list.getTag()) r.requestFocus()
        return r
    }

    fun dots() {
        val d = SetupUi.steps(this, index, steps.size)
        if (page!!.findViewWithTag<View?>("scroll_container") == null) {
            val spacer = View(this)
            page!!.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))
        }
        val dlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        dlp.topMargin = u(12f)
        page!!.addView(d, dlp)
    }

    fun setBackdrop(style: String?) {
        var b: Bitmap? = null
        if ("scenes" == style) {
            b = Scenes.loadAssetBitmap(this, "backgrounds/scene-night.jpg", 1280, 720)
        } else if (style != null && style.startsWith("scene_asset:")) {
            b = Scenes.loadAssetBitmap(this, style.substring(12), 1280, 720)
        } else if (style != null && style.startsWith("photo:")) {
            b = Scenes.loadAssetBitmap(this, "backgrounds/" + style.substring(6), 1280, 720)
        }
        if (b == null) {
            b = MainActivity.makeWallpaperBase(if (style != null) style else "aurora")
        }
        backdrop!!.setImageDrawable(BitmapDrawable(getResources(), b))
        backdrop!!.animate()!!.alpha(1f).setDuration(300).start()
    }

    // ---------------------------------------------------------------- pages

    /** Forward arrow that points the right way for the reading direction. */
    private fun chev(): String {
        return if (I18n.isRtl(this)) "\u2039" else "\u203a"
    }

    /** Welcome, then Get Started. */
    fun hello() {
        backdrop!!.animate()!!.alpha(0f).setDuration(300).start()
        page!!.addView(
            SetupUi.welcome(this),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val s =
            subtitle(
                I18n.resourceString(this@SetupActivity, R.string.text_let_s_set_up_tvos_launcher)
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
        val l = scrollableList()
        val curLang = I18n.getLang(this)
        val startRow =
            option(
                l!!,
                I18n.resourceString(this@SetupActivity, R.string.text_get_started),
                null,
                false,
                {
                    Scenes.setClock24h(this, I18n.isDefault24hForLang(I18n.getLang(this)))
                    next()
                },
            )
        if (skipBtn != null) {
            startRow!!.setId(View.generateViewId())
            startRow.setNextFocusUpId(skipBtn!!.getId())
            startRow.setNextFocusRightId(skipBtn!!.getId())
            skipBtn!!.setNextFocusDownId(startRow.getId())
            skipBtn!!.setNextFocusLeftId(startRow.getId())
        }
        val languages = I18n.languageOptions(this)
        for (i in languages.indices) {
            val rowIdx = i + 1
            val language = languages[i]
            val code = language!!.code
            val langRow =
                option(
                    l,
                    language.title,
                    language.description,
                    code == curLang,
                    {
                        val wasRtl = I18n.isRtl(this)
                        I18n.setLang(this, code)
                        if (wasRtl != I18n.isRtl(this)) {
                            // Reading direction changed: rebuild the screen so the whole layout
                            // flips.
                            getSharedPreferences("setup", MODE_PRIVATE)
                                .edit()
                                .putInt("cur_step", 0)
                                .apply()
                            recreate()
                            return@option
                        }
                        show(0, 0)
                        focusRow(rowIdx)
                    },
                )
            if (skipBtn != null) {
                langRow!!.setNextFocusRightId(skipBtn!!.getId())
            }
        }
        val by = TextView(this)
        by.setText("by techgenius")
        by.setTextColor(-0x7f000001)
        by.setTypeface(Ui.font(this, "regular"))
        Ui.textSize(by, 13f)
        by.setGravity(Gravity.CENTER)
        val byLp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        byLp.topMargin = u(12f)
        page!!.addView(by, byLp)
    }

    fun profile() {
        title(I18n.resourceString(this@SetupActivity, R.string.text_create_your_profile))
        subtitle(
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_your_name_and_an_avatar_each_profile_kee,
            )
        )
        val p = Profiles.current(this)
        val l = list()
        val nameRow =
            option(
                l!!,
                I18n.resourceString(this@SetupActivity, R.string.text_name),
                I18n.profileName(this, p!!.name),
                false,
                {
                    val `in` = EditText(this)
                    `in`.setSingleLine(true)
                    `in`.setText(p.name)
                    `in`.setSelection(`in`.getText()!!.length)
                    val pad = u(14f)
                    val box = FrameLayout(this)
                    box.setPaddingRelative(pad, pad / 2, pad, 0)
                    box.addView(`in`)
                    val dlg =
                        android.app.AlertDialog.Builder(
                                this,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(this@SetupActivity, R.string.text_your_name)
                            )!!
                            .setView(box)!!
                            .setPositiveButton(
                                I18n.resourceString(this@SetupActivity, R.string.text_ok),
                                { d, w ->
                                    val n = `in`.getText()!!.toString().trim({ it <= ' ' })
                                    if (!n.isEmpty()) {
                                        p.name = n
                                        Profiles.update(this, p)
                                    }
                                    show(index, 0)
                                },
                            )!!
                            .setNegativeButton(
                                I18n.resourceString(this@SetupActivity, R.string.text_cancel),
                                null,
                            )!!
                            .show()
                    Ui.setupDialogEditText(`in`, dlg)
                    `in`.requestFocus()
                },
            )
        val nameId = View.generateViewId()
        nameRow!!.setId(nameId)

        // Avatar: a row of emoji, the current one ringed.
        val row = LinearLayout(this)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER)
        row.setClipChildren(false)
        val choices = ArrayList<String?>(Profiles.freeEmojis(this, p.id))
        if (!choices.contains(p.emoji)) choices.add(0, p.emoji)
        val count = Math.min(8, choices.size)
        val emojiIds = IntArray(count)
        val emojiViews = arrayOfNulls<SetupButton?>(count)
        var activeEmojiId = View.NO_ID
        for (i in 0 until count) {
            val idx = i
            val e = choices.get(i)
            val t = SetupButton(this, e!!, true)
            val eid = View.generateViewId()
            t.setId(eid)
            emojiIds[i] = eid
            emojiViews[i] = t
            if (e == p.emoji || activeEmojiId == View.NO_ID) activeEmojiId = eid
            t.active = e == p.emoji
            t.setOnClickListener({ v ->
                p.emoji = e
                Profiles.update(this, p)
                for (j in 0 until count) {
                    val sel = choices.get(j) == p.emoji
                    emojiViews[j]!!.active = sel
                }
                nameRow.setNextFocusDownId(emojiIds[idx])
            })
            val lp = LinearLayout.LayoutParams(u(46f), u(46f))
            lp.rightMargin = u(5f)
            lp.leftMargin = lp.rightMargin
            row.addView(t, lp)
        }
        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rlp.topMargin = u(6f)
        rlp.bottomMargin = u(14f)
        page!!.addView(row, rlp)
        val l2 = list()
        val hasPin = PinLock.hasProfilePin(this, p.id)
        val pinRow =
            option(
                l2!!,
                I18n.resourceString(this@SetupActivity, R.string.setup_profile_pin_title),
                if (hasPin) I18n.resourceString(this@SetupActivity, R.string.setup_profile_pin_set)
                else I18n.resourceString(this@SetupActivity, R.string.setup_profile_pin_optional),
                hasPin,
                {
                    if (!PinLock.hasProfilePin(this, p.id)) {
                        PinLock.promptSetPin(
                            this,
                            I18n.resourceString(
                                this@SetupActivity,
                                R.string.setup_profile_pin_title,
                            ),
                            { pin ->
                                PinLock.setProfilePin(this, p.id, pin)
                                show(index, 0)
                            },
                        )
                    } else {
                        val opts =
                            arrayOf<String?>(
                                I18n.resourceString(
                                    this@SetupActivity,
                                    R.string.profile_pin_change,
                                ),
                                I18n.resourceString(this@SetupActivity, R.string.profile_pin_remove),
                            )
                        GlassChoices(
                                this,
                                I18n.resourceString(
                                    this@SetupActivity,
                                    R.string.setup_profile_pin_title,
                                ),
                            )
                            .setItems(
                                opts,
                                { d, w ->
                                    if (w == 0) {
                                        PinLock.promptSetPin(
                                            this,
                                            I18n.resourceString(
                                                this@SetupActivity,
                                                R.string.profile_pin_change,
                                            ),
                                            { newPin ->
                                                PinLock.setProfilePin(this, p.id, newPin)
                                                show(index, 0)
                                            },
                                        )
                                    } else {
                                        PinLock.clearProfilePin(this, p.id)
                                        show(index, 0)
                                    }
                                },
                            )
                            .setNegativeButton(
                                I18n.resourceString(this@SetupActivity, R.string.text_cancel),
                                null,
                            )
                            .show()
                    }
                },
            )
        val pinId = View.generateViewId()
        pinRow!!.setId(pinId)

        val contRow =
            option(
                l2,
                I18n.resourceString(this@SetupActivity, R.string.text_continue),
                null,
                false,
                Runnable({ this.next() }),
            )
        val contId = View.generateViewId()
        contRow!!.setId(contId)

        if (activeEmojiId != View.NO_ID) {
            nameRow.setNextFocusDownId(activeEmojiId)
            pinRow.setNextFocusUpId(activeEmojiId)
            pinRow.setNextFocusDownId(contId)
            contRow.setNextFocusUpId(pinId)
            for (i in 0 until count) {
                emojiViews[i]!!.setNextFocusUpId(nameId)
                emojiViews[i]!!.setNextFocusDownId(pinId)
                if (i > 0) emojiViews[i]!!.setNextFocusLeftId(emojiIds[i - 1])
                if (i + 1 < count) emojiViews[i]!!.setNextFocusRightId(emojiIds[i + 1])
            }
        } else {
            pinRow.setNextFocusUpId(nameId)
            pinRow.setNextFocusDownId(contId)
            contRow.setNextFocusUpId(pinId)
        }
        nameRow.requestFocus()
        dots()
    }

    /**
     * Step 1: Choose Appearance (Night scenes vs Classic). Step 2: Choose Scenes or Classic
     * Background.
     */
    fun look() {
        val scenesMode = Scenes.isScenesLook(this)
        val curWall =
            Profiles.homePrefs(this)!!.getString("wallpaper", "photo:tessellated-pavement.jpg")
        if (lookSubStep == 0) {
            title(I18n.resourceString(this@SetupActivity, R.string.text_appearance))
            val s =
                subtitle(
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_choose_how_you_want_your_home_screen_to,
                    )
                )
            (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
            setBackdrop(if (scenesMode) "scenes" else curWall)
            val l = list()
            val scenesRow =
                option(
                    l!!,
                    I18n.resourceString(this@SetupActivity, R.string.text_night_scenes_6b95bc),
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_rotating_nature_scenes_with_a_glass_cloc,
                    ),
                    scenesMode,
                    {
                        Scenes.setLook(this, Scenes.LOOK_SCENES)
                        lookSubStep = 1
                        show(index, 1)
                    },
                )
            val scenesBase = scenesRow!!.getOnFocusChangeListener()
            scenesRow.setOnFocusChangeListener({ v, has ->
                scenesBase!!.onFocusChange(v, has)
                if (has) setBackdrop("scenes")
            })

            val classicRow =
                option(
                    l,
                    I18n.resourceString(this@SetupActivity, R.string.text_classic),
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_top_shelf_6_column_app_grid_and_custom_w,
                    ),
                    !scenesMode,
                    {
                        Scenes.setLook(this, Scenes.LOOK_CLASSIC)
                        lookSubStep = 2
                        show(index, 1)
                    },
                )
            val classicBase = classicRow!!.getOnFocusChangeListener()
            classicRow.setOnFocusChangeListener({ v, has ->
                classicBase!!.onFocusChange(v, has)
                if (has) setBackdrop(curWall)
            })
            if (scenesMode) scenesRow.requestFocus() else classicRow.requestFocus()
            dots()
            return
        }

        if (lookSubStep == 1) {
            title(I18n.resourceString(this@SetupActivity, R.string.text_choose_your_scenes))
            val s =
                subtitle(
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_choose_which_scenes_take_turns_behind_th,
                    )
                )
            (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
            setBackdrop("scene_asset:" + Scenes.ALL[0]!!.bgAsset!!)
            val l = scrollableList()
            for (i in Scenes.ALL.indices) {
                val spec = Scenes.ALL[i]
                val on = Scenes.isSceneEnabled(this, spec!!.id)
                val rowRef = arrayOfNulls<View?>(1)
                val r =
                    option(
                        l!!,
                        spec.title(this),
                        if (on)
                            I18n.resourceString(
                                this@SetupActivity,
                                R.string.text_included_in_rotation,
                            )
                        else I18n.resourceString(this@SetupActivity, R.string.status_off),
                        on,
                        {
                            if (Scenes.toggleScene(this, spec.id)) {
                                val nowOn = Scenes.isSceneEnabled(this, spec.id)
                                (rowRef[0] as PreferenceItem).update(
                                    I18n.resourceString(
                                        this,
                                        if (nowOn) R.string.text_included_in_rotation
                                        else R.string.status_off,
                                    ),
                                    nowOn,
                                )
                            }
                        },
                    )
                rowRef[0] = r
                val base = r!!.getOnFocusChangeListener()
                r.setOnFocusChangeListener({ v, has ->
                    base!!.onFocusChange(v, has)
                    if (has) setBackdrop("scene_asset:" + spec.bgAsset!!)
                })
                if (i == 0) r.requestFocus()
            }
            option(
                l!!,
                I18n.resourceString(this@SetupActivity, R.string.text_continue),
                null,
                false,
                {
                    lookSubStep = 0
                    next()
                },
            )
            dots()
            return
        }

        // lookSubStep == 2: Classic Backgrounds
        title(I18n.resourceString(this@SetupActivity, R.string.text_choose_a_background))
        val s =
            subtitle(
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_choose_a_photo_or_ambient_colour_theme_b,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
        setBackdrop(curWall)
        val l = scrollableList()
        for (i in MainActivity.WALL_KEYS.indices) {
            val key = MainActivity.WALL_KEYS[i]
            val name = MainActivity.wallName(this, i)
            val checked = key == curWall
            val r =
                option(
                    l!!,
                    name,
                    if (key!!.startsWith("photo:"))
                        I18n.resourceString(this@SetupActivity, R.string.text_classic_photo)
                    else I18n.resourceString(this@SetupActivity, R.string.text_classic_look),
                    checked,
                    {
                        Scenes.setLook(this, Scenes.LOOK_CLASSIC)
                        Profiles.homePrefs(this)!!.edit()!!.putString("wallpaper", key)!!.apply()
                        lookSubStep = 0
                        next()
                    },
                )
            val base = r!!.getOnFocusChangeListener()
            r.setOnFocusChangeListener({ v, has ->
                base!!.onFocusChange(v, has)
                if (has) setBackdrop(key)
            })
            if (checked) r.requestFocus()
        }
        dots()
    }

    /**
     * This profile's Home Screen: recommendations and/or news on the top shelf, as two switches.
     */
    fun homeContent() {
        backdrop!!.animate()!!.alpha(0.5f).setDuration(300).start()
        title(I18n.resourceString(this@SetupActivity, R.string.text_your_home_screen))
        subtitle(
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_what_appears_at_the_top_of_home_behind_y,
            )
        )
        val recs = Suggestions.showRecs(this)
        val news = Suggestions.showNews(this)
        val l = list()
        option(
            l!!,
            I18n.resourceString(this@SetupActivity, R.string.text_recommendations),
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_popular_movies_and_series_on_your_stream,
            ),
            recs,
            {
                Suggestions.setShelf(this, !recs, news)
                show(index, 0)
                focusRow(0)
            },
        )
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_news),
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_headlines_from_your_city_and_the_world,
            ),
            news,
            {
                Suggestions.setShelf(this, recs, !news)
                show(index, 0)
                focusRow(1)
            },
        )
        val cw = Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true)
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_continue_watching),
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_what_you_were_watching_mixed_into_the_ca,
            ),
            cw,
            {
                Profiles.homePrefs(this)!!.edit()!!.putBoolean("cw_enabled", !cw)!!.apply()
                show(index, 0)
                focusRow(2)
            },
        )
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_continue),
            if (recs || news || cw) null
            else
                I18n.resourceString(this@SetupActivity, R.string.text_just_your_background_for_now),
            false,
            Runnable({ this.next() }),
        )
        dots()
    }

    /** After re-building a page, put focus back on the row that was pressed. */
    fun focusRow(i: Int) {
        val v = page!!.findViewWithTag<View?>("list")
        if (v is LinearLayout && i < (v as LinearLayout).getChildCount())
            (v as LinearLayout).getChildAt(i)!!.requestFocus()
    }

    fun weather() {
        title(I18n.resourceString(this@SetupActivity, R.string.text_weather))
        subtitle(
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_a_small_weather_display_on_home_with_a_5,
            )
        )
        val l = list()
        val city = Weather.place(this)
        option(
            l!!,
            I18n.resourceString(this@SetupActivity, R.string.text_use_my_location),
            if (city!!.isEmpty())
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_found_from_your_internet_connection,
                )
            else I18n.resourceString(this@SetupActivity, R.string.text_looks_like) + city,
            Weather.enabled(this) && !Weather.manual(this),
            {
                Weather.prefs(this)!!.edit()!!.putBoolean(Weather.K_ENABLED, true)!!.apply()
                HomeDashboard.setPrayerLocationAuto(this)
                Weather.setPlace(this, null)
                next()
            },
        )
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_choose_a_city),
            if (Weather.manual(this)) Weather.place(this)
            else I18n.resourceString(this@SetupActivity, R.string.text_search_by_name),
            Weather.manual(this),
            Runnable({ this.searchCityDialog() }),
        )
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_next_9f81b4),
            null,
            false,
            Runnable({ this.next() }),
        )
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_don_t_show_weather),
            null,
            !Weather.enabled(this),
            {
                Weather.prefs(this)!!.edit()!!.putBoolean(Weather.K_ENABLED, false)!!.apply()
                Weather.changed(this)
                next()
            },
        )
        if (city.isEmpty())
            Weather.refresh(
                this,
                true,
                {
                    if (index == 3) show(3, 0) // show the detected city
                },
            )
        dots()
    }

    private fun searchCityDialog() {
        val `in` = EditText(this)
        `in`.setSingleLine(true)
        `in`.setHint(I18n.resourceString(this@SetupActivity, R.string.text_city_name_e_g_istanbul))
        `in`.setInputType(
            android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        val pad = u(14f)
        val box = FrameLayout(this)
        box.setPaddingRelative(pad, pad / 2, pad, 0)
        box.addView(`in`)
        val dlg =
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(I18n.resourceString(this@SetupActivity, R.string.text_choose_city))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this@SetupActivity, R.string.text_search_946f53),
                    { d, w ->
                        val q = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (q.isEmpty()) return@setPositiveButton
                        Thread({
                                var found: List<Weather.Place?>?
                                try {
                                    found = Weather.search(q)
                                } catch (e: Exception) {
                                    found = null
                                }

                                val res = found
                                runOnUiThread({ showCityMatches(q, res) })
                            })
                            .start()
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@SetupActivity, R.string.text_cancel),
                    null,
                )!!
                .show()
        Ui.setupDialogEditText(`in`, dlg)
        `in`.requestFocus()
    }

    private fun showCityMatches(q: String?, res: List<Weather.Place?>?) {
        if (isFinishing()) return
        if (res == null || res.isEmpty()) {
            android.widget.Toast.makeText(
                    this,
                    if (res == null)
                        I18n.resourceString(
                            this@SetupActivity,
                            R.string.text_couldn_t_search_check_the_internet_conne,
                        )
                    else I18n.resourceString(this, R.string.message_no_place_found, q),
                    android.widget.Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        val names = arrayOfNulls<String?>(res.size)
        for (i in names.indices) {
            val pl = res.get(i)
            names[i] = if (pl!!.detail!!.isEmpty()) pl.name else pl.name + "  \u00b7  " + pl.detail
        }
        GlassChoices(this, I18n.resourceString(this@SetupActivity, R.string.text_matching_places))
            .setItems(
                names,
                { d, w ->
                    val picked = res.get(w)
                    Weather.prefs(this)!!.edit()!!.putBoolean(Weather.K_ENABLED, true)!!.apply()
                    HomeDashboard.setPrayerLocationAuto(this)
                    Weather.setPlace(this, picked)
                    Weather.refresh(this, true, null)
                    show(index, 0)
                    focusRow(2)
                },
            )
            .setNegativeButton(I18n.resourceString(this@SetupActivity, R.string.text_cancel), null)
            .show()
    }

    /** Presentation is for the whole TV: switch it on and choose its options here, once. */
    fun presentation() {
        val icon = ImageView(this)
        icon.setImageBitmap(
            com.techgenius.tvoslauncher.present.PresentIcon.banner(u(90f) * 2, u(54f) * 2)
        )
        icon.setClipToOutline(true)
        val shape = GradientDrawable()
        shape.setCornerRadius(u(9f).toFloat())
        icon.setBackground(shape)
        val ilp = LinearLayout.LayoutParams(u(90f), u(54f))
        ilp.bottomMargin = u(10f)
        page!!.addView(icon, ilp)
        title(I18n.resourceString(this@SetupActivity, R.string.text_presentation))
        subtitle(
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_images_videos_and_webpages_sent_from_any,
            )
        )
        val on = com.techgenius.tvoslauncher.present.Presenter.enabled(this)
        val l = list()
        option(
            l!!,
            I18n.resourceString(this@SetupActivity, R.string.text_use_presentation),
            if (on)
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_adds_a_presentation_card_to_home,
                )
            else I18n.resourceString(this@SetupActivity, R.string.status_off),
            on,
            {
                com.techgenius.tvoslauncher.present.Presenter.set(
                    this,
                    com.techgenius.tvoslauncher.present.Presenter.KEY_ENABLED,
                    !on,
                )
                show(index, 0)
                focusRow(0)
            },
        )
        if (on) {
            val boot = com.techgenius.tvoslauncher.present.Presenter.startOnBoot(this)
            val awake = com.techgenius.tvoslauncher.present.Presenter.keepAwake(this)
            option(
                l,
                I18n.resourceString(this@SetupActivity, R.string.text_start_with_the_tv),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_play_as_soon_as_the_tv_turns_on_signage,
                ),
                boot,
                {
                    com.techgenius.tvoslauncher.present.Presenter.set(
                        this,
                        com.techgenius.tvoslauncher.present.Presenter.KEY_BOOT,
                        !boot,
                    )
                    show(index, 0)
                    focusRow(1)
                },
            )
            option(
                l,
                I18n.resourceString(this@SetupActivity, R.string.text_keep_screen_awake),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_no_screensaver_or_sleep_while_presenting,
                ),
                awake,
                {
                    com.techgenius.tvoslauncher.present.Presenter.set(
                        this,
                        com.techgenius.tvoslauncher.present.Presenter.KEY_AWAKE,
                        !awake,
                    )
                    show(index, 0)
                    focusRow(2)
                },
            )
        }
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_continue),
            null,
            false,
            Runnable({ this.next() }),
        )
        dots()
    }

    fun openDefaultHomeSubMenu() {
        show(6, 1)
    }

    fun homeAndPermissions() {
        if (permMode == 0) {
            title(I18n.resourceString(this@SetupActivity, R.string.text_finish_setting_up))
            val s =
                subtitle(
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_select_a_usage_mode_for_permissions_butt,
                    )
                )
            (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(14f)
            val l = scrollableList()
            option(
                l!!,
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_mode_secure_auto_setup_close_adb_recomme,
                ),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_grants_write_secure_settings_once_to_sel,
                ),
                false,
                {
                    LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_SECURE_CLOSE)
                    proceedToEasyAdbOrDirections()
                },
            )
            option(
                l,
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_mode_persistent_adb_setup_keep_adb_open,
                ),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_keeps_network_adb_enabled_for_cleanyourt,
                ),
                false,
                {
                    LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_PERSISTENT)
                    proceedToEasyAdbOrDirections()
                },
            )
            if (AdbWifi.isSupported) {
                option(
                    l,
                    I18n.resourceString(this@SetupActivity, R.string.setup_adb_mode_wifi_title),
                    I18n.resourceString(this@SetupActivity, R.string.setup_adb_mode_wifi_desc),
                    false,
                    {
                        LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_WIFI)
                        AdbWifi.showPairingDialog(this, { show(5, 0) })
                    },
                )
            }
            option(
                l,
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_mode_manual_setup_without_adb,
                ),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_grant_permissions_one_by_one_manually_th,
                ),
                false,
                {
                    permMode = 2
                    show(5, 1)
                },
            )
            option(
                l,
                I18n.resourceString(this@SetupActivity, R.string.text_continue),
                null,
                false,
                Runnable({ this.next() }),
            )
            dots()
            return
        }

        if (permMode == 1) {
            val secureClose = LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_SECURE_CLOSE
            title(I18n.resourceString(this@SetupActivity, R.string.text_enable_adb_debugging))
            val s =
                subtitle(
                    I18n.resourceString(
                        this,
                        if (secureClose) R.string.setup_adb_close_steps
                        else R.string.setup_adb_keep_steps,
                    )
                )
            (s!!.getLayoutParams() as LinearLayout.LayoutParams).width = u(620f)
            (s.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(14f)
            val l = scrollableList()
            option(
                l!!,
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_open_developer_options_tv_settings,
                ),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_enable_usb_network_debugging_in_develope,
                ),
                LocalAdb.isAdbSettingEnabled(this),
                {
                    val dev =
                        Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                    if (!Suggestions.start(this, dev)) {
                        val about = Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS)
                        if (!Suggestions.start(this, about)) {
                            Suggestions.start(
                                this,
                                Intent(android.provider.Settings.ACTION_SETTINGS),
                            )
                        }
                    }
                },
            )
            option(
                l,
                if (secureClose)
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_grant_permissions_close_adb_now,
                    )
                else
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_grant_permissions_now_keep_adb_open,
                    ),
                if (secureClose)
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_grants_write_secure_settings_closes_port,
                    )
                else
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_uses_local_adb_to_grant_permissions_and,
                    ),
                false,
                Runnable({ this.runEasyAdbGrant() }),
            )
            option(
                l,
                I18n.resourceString(this@SetupActivity, R.string.text_back_to_usage_mode_selection),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_switch_between_secure_auto_setup_persist,
                ),
                false,
                {
                    permMode = 0
                    show(5, -1)
                },
            )
            dots()
            return
        }

        // permMode == 2: Manual Setup
        if (!Perms.hasLocation(this) && !askedLocation) {
            askedLocation = true
            handler.postDelayed({ Perms.requestLocation(this) }, 600)
        }
        title(I18n.resourceString(this@SetupActivity, R.string.text_finish_setting_up))
        val s =
            subtitle(
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_tvos_launcher_works_best_as_the_home_scr,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
        val l = scrollableList()
        val home = Perms.isDefaultHome(this)
        option(
            l!!,
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_make_tvos_launcher_the_home_screen,
            ),
            if (home)
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_the_home_button_opens_tvos_launcher,
                )
            else
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_choose_tvos_launcher_when_asked,
                ),
            home,
            { Perms.requestDefaultHome(this) },
        )
        if (!Perms.hasLocation(this)) {
            option(
                l,
                I18n.resourceString(this@SetupActivity, R.string.text_show_the_wi_fi_name),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_in_control_center_needs_location_access,
                ),
                false,
                { Perms.requestLocation(this) },
            )
        }
        if (Perms.listenerSupported(this) && !Perms.hasListener(this)) {
            option(
                l,
                I18n.resourceString(this@SetupActivity, R.string.text_continue_watching),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_remember_what_you_play_in_each_app,
                ),
                false,
                { Perms.requestListener(this) },
            )
        }
        val accOn = ButtonMapper.isServiceEnabled(this)
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_button_mapper_control_panel),
            if (accOn)
                I18n.resourceString(this@SetupActivity, R.string.text_active_in_accessibility)
            else
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_enable_in_accessibility_so_remapped_butt,
                ),
            accOn,
            {
                val acc = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                if (!Suggestions.start(this, acc)) {
                    Suggestions.start(this, Intent(android.provider.Settings.ACTION_SETTINGS))
                }
            },
        )
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_back_to_usage_mode_selection),
            null,
            false,
            {
                permMode = 0
                show(5, -1)
            },
        )
        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_continue),
            null,
            false,
            Runnable({ this.next() }),
        )
        dots()
    }

    /**
     * Dedicated page right after permissions: Make tvOS Launcher Default Home (with sequential
     * troubleshooting steps).
     */
    fun defaultHomeSetup() {
        title(
            I18n.resourceString(this@SetupActivity, R.string.text_make_tvos_launcher_default_home)
        )
        val s =
            subtitle(
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_on_tcl_philips_and_google_tvs_oem_firmwa,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).width = u(620f)
        (s.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(14f)
        val l = scrollableList()

        val isDef = Perms.isDefaultHome(this)
        option(
            l!!,
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_step_1_set_tvos_launcher_as_default_via,
            ),
            if (isDef)
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_active_set_as_default_home_launcher,
                )
            else
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_run_role_home_set_home_activity_over_loc,
                ),
            isDef,
            { runAdbTroubleshootStep(Runnable({ this.executeStep1SetDefaultLauncherViaAdb() })) },
        )

        option(
            l,
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_step_2_disable_system_launchers_google_t,
            ),
            CleanYourTv.getSystemLaunchersSummary(this),
            !Perms.hasEnabledStockLauncher(this),
            {
                runAdbTroubleshootStep({
                    CleanYourTv.showDisableSystemLaunchersDialog(this, { show(index, 0) })
                })
            },
        )

        val homeFixOn = ButtonMapper.isHomeFixEnabled(this)
        option(
            l,
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_step_3_fix_home_button_via_accessibility,
            ),
            if (homeFixOn)
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_on_pressing_home_launches_tvos_launcher,
                )
            else
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_off_tap_to_enable_home_button_remap,
                ),
            homeFixOn,
            {
                val next = !ButtonMapper.isHomeFixEnabled(this)
                ButtonMapper.setHomeFixEnabled(this, next)
                if (next && !ButtonMapper.isServiceEnabled(this)) {
                    if (
                        !LocalAdb.hasWriteSecureSettings(this) ||
                            !LocalAdb.repairPermissionsViaSecureSettings(this)
                    ) {
                        val acc = Perms.accessibilityScreen(this)
                        if (acc != null) {
                            Suggestions.start(this, acc)
                        }
                    }
                }
                show(index, 0)
            },
        )

        option(
            l,
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_step_4_open_android_system_home_settings,
            ),
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_open_system_selector_if_supported_by_tv,
            ),
            false,
            { Perms.openSystemHomeSettingsUi(this) },
        )

        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_continue),
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_proceed_to_the_next_setup_step_when_you,
            ),
            false,
            Runnable({ this.next() }),
        )
        dots()
    }

    private fun executeStep1SetDefaultLauncherViaAdb() {
        val progress =
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(
                    I18n.resourceString(this@SetupActivity, R.string.text_setting_default_launcher)
                )!!
                .setMessage(
                    I18n.resourceString(
                        this@SetupActivity,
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

                    // Refresh current page without skipping so the user can proceed to the next
                    // step on this page
                    show(index, 0)
                    android.widget.Toast.makeText(
                            this,
                            if (success)
                                I18n.resourceString(
                                    this@SetupActivity,
                                    R.string.text_step_1_complete_default_home_launcher_se,
                                )
                            else
                                I18n.resourceString(
                                    this@SetupActivity,
                                    R.string.text_could_not_connect_to_adb_enable_usb_netw,
                                ),
                            android.widget.Toast.LENGTH_LONG,
                        )
                        .show()
                })
            },
        )
    }

    /**
     * If the user selected Secure ADB Mode on the previous page (or ADB is currently off), prompts
     * them that ADB mode is required for this troubleshooting step and lets them either Enable ADB
     * Now or Skip This Step.
     */
    private fun runAdbTroubleshootStep(stepAction: Runnable?) {
        val secureModeSelected = LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_SECURE_CLOSE
        val adbOff = !LocalAdb.isAdbSettingEnabled(this) && !LocalAdb.portReachable
        if (secureModeSelected || adbOff) {
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(
                    I18n.resourceString(this@SetupActivity, R.string.text_adb_mode_required)
                )!!
                .setMessage(
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_you_need_the_adb_mode_enabled_for_this_t,
                    )
                )!!
                .setPositiveButton(
                    I18n.resourceString(this@SetupActivity, R.string.text_enable_adb_now),
                    { d, w ->
                        LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_PERSISTENT)
                        val progress =
                            android.app.AlertDialog.Builder(
                                    this,
                                    android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                )
                                .setTitle(
                                    I18n.resourceString(
                                        this@SetupActivity,
                                        R.string.text_enabling_adb,
                                    )
                                )!!
                                .setMessage(
                                    I18n.resourceString(
                                        this@SetupActivity,
                                        R.string.text_turning_on_adb_debugging_for_this_troubl,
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

                                    show(index, 0)
                                    if (
                                        success ||
                                            LocalAdb.isAdbSettingEnabled(this) ||
                                            LocalAdb.portReachable
                                    ) {
                                        stepAction!!.run()
                                    } else {
                                        android.app.AlertDialog.Builder(
                                                this,
                                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                            )
                                            .setTitle(
                                                I18n.resourceString(
                                                    this@SetupActivity,
                                                    R.string.text_turn_on_adb_debugging,
                                                )
                                            )!!
                                            .setMessage(
                                                I18n.resourceString(
                                                    this@SetupActivity,
                                                    R.string
                                                        .text_please_enable_usb_debugging_network_debu,
                                                )
                                            )!!
                                            .setPositiveButton(
                                                I18n.resourceString(
                                                    this@SetupActivity,
                                                    R.string.text_open_developer_options,
                                                ),
                                                { d2, w2 ->
                                                    val dev =
                                                        Intent(
                                                            android.provider.Settings
                                                                .ACTION_APPLICATION_DEVELOPMENT_SETTINGS
                                                        )
                                                    if (!Suggestions.start(this, dev)) {
                                                        val about =
                                                            Intent(
                                                                android.provider.Settings
                                                                    .ACTION_DEVICE_INFO_SETTINGS
                                                            )
                                                        if (!Suggestions.start(this, about)) {
                                                            Suggestions.start(
                                                                this,
                                                                Intent(
                                                                    android.provider.Settings
                                                                        .ACTION_SETTINGS
                                                                ),
                                                            )
                                                        }
                                                    }
                                                },
                                            )!!
                                            .setNegativeButton(
                                                I18n.resourceString(
                                                    this@SetupActivity,
                                                    R.string.text_skip_this_step,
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
                    I18n.resourceString(this@SetupActivity, R.string.text_skip_this_step),
                    null,
                )!!
                .show()
            return
        }
        stepAction!!.run()
    }

    private fun proceedToEasyAdbOrDirections() {
        if (!LocalAdb.isAdbSettingEnabled(this)) {
            permMode = 1
            show(5, 1)
        } else {
            runEasyAdbGrant()
        }
    }

    private fun runEasyAdbGrant() {
        val closeAfter = LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_SECURE_CLOSE
        val progress =
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(
                    if (closeAfter)
                        I18n.resourceString(this@SetupActivity, R.string.text_secure_setup_adb)
                    else I18n.resourceString(this@SetupActivity, R.string.text_persistent_adb_setup)
                )!!
                .setMessage(
                    I18n.resourceString(
                        this@SetupActivity,
                        R.string.text_granting_permissions_via_local_adb_if_an,
                    )
                )!!
                .setCancelable(false)!!
                .create()
        progress!!.show()

        LocalAdb.grantAllPermissions(
            this,
            closeAfter,
            { success, msg ->
                runOnUiThread({
                    if (isFinishing()) return@runOnUiThread
                    try {
                        progress.dismiss()
                    } catch (ignored: Exception) {}

                    if (success) {
                        if (closeAfter) {
                            android.app.AlertDialog.Builder(
                                    this,
                                    android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                )
                                .setTitle(
                                    I18n.resourceString(
                                        this@SetupActivity,
                                        R.string.text_permissions_granted_adb_closed,
                                    )
                                )!!
                                .setMessage(
                                    I18n.resourceString(
                                        this@SetupActivity,
                                        R.string
                                            .message_write_secure_settings_and_all_launcher_permissio,
                                    )
                                )!!
                                .setPositiveButton(
                                    I18n.resourceString(this@SetupActivity, R.string.text_continue),
                                    { d, w -> next() },
                                )!!
                                .setOnCancelListener({ d -> next() })!!
                                .show()
                        } else {
                            android.widget.Toast.makeText(
                                    this,
                                    I18n.resourceString(
                                        this@SetupActivity,
                                        R.string.text_all_permissions_granted_automatically,
                                    ),
                                    android.widget.Toast.LENGTH_SHORT,
                                )
                                .show()
                            next()
                        }
                    } else {
                        permMode = 1
                        show(5, 0)
                        android.app.AlertDialog.Builder(
                                this,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(
                                    this@SetupActivity,
                                    R.string.text_adb_debugging_needed,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@SetupActivity,
                                    R.string.text_could_not_connect_to_local_adb_on_port_5_1f7e75,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(this@SetupActivity, R.string.text_ok),
                                null,
                            )!!
                            .setNeutralButton(
                                I18n.resourceString(this@SetupActivity, R.string.text_manual_setup),
                                { d, w ->
                                    permMode = 2
                                    show(5, 1)
                                },
                            )!!
                            .show()
                    }
                })
            },
        )
    }

    /**
     * Step right after permissions: let the user add remote buttons and assign 1x, 2x, 3x tap
     * actions.
     */
    fun buttonMapperSetup() {
        title(I18n.resourceString(this@SetupActivity, R.string.text_button_mapper_7fa6e3))
        val s =
            subtitle(
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_map_any_button_on_your_remote_with_singl,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).width = u(580f)
        (s.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)

        val l = scrollableList()
        if (!ButtonMapper.isServiceEnabled(this)) {
            option(
                l!!,
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_enable_button_mapper_in_accessibility,
                ),
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_required_so_mapped_buttons_work_over_eve,
                ),
                false,
                {
                    val acc = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    if (!Suggestions.start(this, acc)) {
                        Suggestions.start(this, Intent(android.provider.Settings.ACTION_SETTINGS))
                    }
                },
            )
        }

        option(
            l!!,
            I18n.resourceString(this@SetupActivity, R.string.text_add_new_button_to_remap_7d8e68),
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_assign_single_tap_1x_double_tap_2x_tripl,
            ),
            false,
            { ButtonMapper.showCaptureAndConfigureDialog(this, { show(index, 0) }) },
        )

        val mappedKeys = ButtonMapper.getMappedKeys(this)
        for (keyCode in mappedKeys) {
            option(
                l,
                ButtonMapper.keyLabel(this, keyCode!!),
                ButtonMapper.keySummaryLabel(this, keyCode),
                true,
                { ButtonMapper.showConfigureKeyDialog(this, keyCode, { show(index, 0) }) },
            )
        }

        option(
            l,
            I18n.resourceString(this@SetupActivity, R.string.text_continue),
            if (mappedKeys.isEmpty())
                I18n.resourceString(
                    this@SetupActivity,
                    R.string.text_you_can_also_configure_buttons_later_in,
                )
            else null,
            false,
            Runnable({ this.next() }),
        )
        dots()
    }

    fun finish_() {
        backdrop!!.animate()!!.alpha(0f).setDuration(300).start()
        val top = View(this)
        page!!.addView(top, LinearLayout.LayoutParams(1, 0, 1f))
        val check = SetupUi.completed(this)
        val clp = LinearLayout.LayoutParams(u(64f), u(64f))
        clp.bottomMargin = u(18f)
        page!!.addView(check, clp)
        title(I18n.resourceString(this@SetupActivity, R.string.text_you_re_all_set))
        subtitle(
            I18n.resourceString(
                this@SetupActivity,
                R.string.text_change_any_of_this_later_in_settings_fro,
            )
        )
        val l = list()
        option(
            l!!,
            I18n.resourceString(this@SetupActivity, R.string.text_go_to_home_screen),
            null,
            false,
            {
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
            },
        )
        val bottom = View(this)
        page!!.addView(bottom, LinearLayout.LayoutParams(1, 0, 1.4f))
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
