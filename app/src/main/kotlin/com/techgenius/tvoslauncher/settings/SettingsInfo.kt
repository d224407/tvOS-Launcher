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
import com.techgenius.tvoslauncher.SettingsActivity.Companion.ADVANCED
import com.techgenius.tvoslauncher.present.Presenter
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.ui.lift
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.showPresentInfo() {
    if (!com.techgenius.tvoslauncher.present.Presenter.enabled(this)) {
        Toast.makeText(
                this,
                I18n.resourceString(
                    this@showPresentInfo,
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
            this@showPresentInfo,
            R.string.text_open_on_a_phone_or_computer_on_the_same,
        ) +
            com.techgenius.tvoslauncher.present.Presenter.address() +
            "\n\n" +
            I18n.resourceString(this@showPresentInfo, R.string.text_pairing_code_146fc7) +
            pin!!.substring(0, 3) +
            " " +
            pin.substring(3))
    )
    info.setTextColor(Color.WHITE)
    info.setTypeface(Ui.font(this, "medium"))
    Ui.textSize(info, 14f)
    info.setPaddingRelative(u(18f), 0, 0, 0)
    box.addView(info)
    dialog(I18n.resourceString(this@showPresentInfo, R.string.text_send_to_this_tv_535246))!!
        .setView(box)!!
        .setPositiveButton(
            I18n.resourceString(this@showPresentInfo, R.string.text_done),
            null,
        )!!
        .show()
}

internal fun SettingsActivity.focusFirstRow() {
    focusRowAtIndex(if (ADVANCED == currentSection && activeSubMenu == null) 1 else 0)
}

internal fun SettingsActivity.focusRowAtIndex(targetIdx: Int) {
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

internal fun SettingsActivity.bindPreviewFocus(item: PreviewItem, movable: Boolean) {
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

internal fun SettingsActivity.findAdjacentFocusable(container: ViewGroup?, focused: View?, step: Int): View? {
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
