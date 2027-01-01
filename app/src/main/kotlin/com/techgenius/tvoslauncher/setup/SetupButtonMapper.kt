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
import com.techgenius.tvoslauncher.SetupActivity.Step
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList

/**
 * Step right after permissions: let the user add remote buttons and assign 1x, 2x, 3x tap
 * actions.
 */
internal fun SetupActivity.buttonMapperSetup() {
    title(I18n.resourceString(this@buttonMapperSetup, R.string.text_button_mapper_7fa6e3))
    val s =
        subtitle(
            I18n.resourceString(
                this@buttonMapperSetup,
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
                this@buttonMapperSetup,
                R.string.text_enable_button_mapper_in_accessibility,
            ),
            I18n.resourceString(
                this@buttonMapperSetup,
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
        I18n.resourceString(this@buttonMapperSetup, R.string.text_add_new_button_to_remap_7d8e68),
        I18n.resourceString(
            this@buttonMapperSetup,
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
        I18n.resourceString(this@buttonMapperSetup, R.string.text_continue),
        if (mappedKeys.isEmpty())
            I18n.resourceString(
                this@buttonMapperSetup,
                R.string.text_you_can_also_configure_buttons_later_in,
            )
        else null,
        false,
        Runnable({ this.next() }),
    )
    dots()
}
