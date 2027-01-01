package com.techgenius.tvoslauncher.setup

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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList

internal fun SetupActivity.profile() {
    title(I18n.resourceString(this@profile, R.string.text_create_your_profile))
    subtitle(
        I18n.resourceString(
            this@profile,
            R.string.text_your_name_and_an_avatar_each_profile_kee,
        )
    )
    val p = Profiles.current(this)
    val l = list()
    val nameRow =
        option(
            l!!,
            I18n.resourceString(this@profile, R.string.text_name),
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
                            I18n.resourceString(this@profile, R.string.text_your_name)
                        )!!
                        .setView(box)!!
                        .setPositiveButton(
                            I18n.resourceString(this@profile, R.string.text_ok),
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
                            I18n.resourceString(this@profile, R.string.text_cancel),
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
            I18n.resourceString(this@profile, R.string.setup_profile_pin_title),
            if (hasPin) I18n.resourceString(this@profile, R.string.setup_profile_pin_set)
            else I18n.resourceString(this@profile, R.string.setup_profile_pin_optional),
            hasPin,
            {
                if (!PinLock.hasProfilePin(this, p.id)) {
                    PinLock.promptSetPin(
                        this,
                        I18n.resourceString(
                            this@profile,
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
                                this@profile,
                                R.string.profile_pin_change,
                            ),
                            I18n.resourceString(this@profile, R.string.profile_pin_remove),
                        )
                    GlassChoices(
                            this,
                            I18n.resourceString(
                                this@profile,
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
                                            this@profile,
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
                            I18n.resourceString(this@profile, R.string.text_cancel),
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
            I18n.resourceString(this@profile, R.string.text_continue),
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
