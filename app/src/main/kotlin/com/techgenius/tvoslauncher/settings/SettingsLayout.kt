package com.techgenius.tvoslauncher.settings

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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SettingsActivity.Companion.ABOUT
import com.techgenius.tvoslauncher.SettingsActivity.Companion.ADVANCED
import com.techgenius.tvoslauncher.SettingsActivity.Companion.APPS
import com.techgenius.tvoslauncher.SettingsActivity.Companion.BUTTON_MAPPER
import com.techgenius.tvoslauncher.SettingsActivity.Companion.CONTROL_PANEL
import com.techgenius.tvoslauncher.SettingsActivity.Companion.LANGUAGE
import com.techgenius.tvoslauncher.SettingsActivity.Companion.LOCATION
import com.techgenius.tvoslauncher.SettingsActivity.Companion.LOOK_SCENES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.PROFILES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.QUICK
import com.techgenius.tvoslauncher.SettingsActivity.Companion.SIDEBAR_SECTIONS
import com.techgenius.tvoslauncher.SettingsActivity.Companion.UPDATES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.WEATHER
import com.techgenius.tvoslauncher.SettingsActivity.Companion.buildSettingsBackdropStatic
import com.techgenius.tvoslauncher.SettingsActivity.Companion.sPlaceholderThumb
import com.techgenius.tvoslauncher.SettingsActivity.Value
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.buildUi() {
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

internal fun SettingsActivity.buildSettingsBackdrop(sceneId: String?): Bitmap? {
    return buildSettingsBackdropStatic(this, sceneId)
}

internal fun SettingsActivity.buildSidebarRows() {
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

internal fun SettingsActivity.scheduleSidebarRebuild() {
    if (sideList == null) {
        rebuildMainRows()
        return
    }
    sideList!!.removeCallbacks(pendingSidebarRebuild)
    pendingSidebarRebuildScheduled = true
    sideList!!.postDelayed(pendingSidebarRebuild, 140)
}

internal fun SettingsActivity.flushPendingSidebarRebuild() {
    if (pendingSidebarRebuildScheduled) {
        if (sideList != null) sideList!!.removeCallbacks(pendingSidebarRebuild)
        pendingSidebarRebuildScheduled = false
        rebuildMainRows()
    }
}

internal fun SettingsActivity.rebuildMainRows() {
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

/**
 * Choice row (.srow.k-choice in couch-tv): bold title, optional subtitle, and stroke checkmark
 * on the right.
 */
internal fun SettingsActivity.choiceRow(
    titleText: String?,
    subText: String?,
    checked: Boolean,
    onClick: Runnable?,
) {
    val item = PreferenceItem(this, titleText!!, subText, checked, PreferenceItem.Style.CHOICE)
    addPreference(item, onClick)
}

internal fun SettingsActivity.buildPlaceholderThumb(w: Int, h: Int): Bitmap? {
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

internal fun SettingsActivity.row(label: String?, value: Value?, action: Runnable?): View {
    return valueRow(label, value, action, PreferenceItem.Style.VALUE)
}

internal fun SettingsActivity.twoLineRow(label: String?, value: Value?, action: Runnable?): View {
    return valueRow(label, value, action, PreferenceItem.Style.DETAIL)
}

internal fun SettingsActivity.valueRow(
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

internal fun SettingsActivity.infoRow(label: String?, `val`: String?, subText: String?) {
    infoRowDynamic(label, { `val` }, subText)
}

internal fun SettingsActivity.infoRowDynamic(label: String?, `val`: Value?, subText: String?) {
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
