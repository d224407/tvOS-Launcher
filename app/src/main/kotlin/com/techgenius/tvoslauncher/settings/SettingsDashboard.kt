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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.NotesCalendarWidgets
import com.techgenius.tvoslauncher.dashboard.fetchPrayerTimes
import com.techgenius.tvoslauncher.dashboard.getEffectivePrayerCity
import com.techgenius.tvoslauncher.dashboard.getIcalUrl
import com.techgenius.tvoslauncher.dashboard.getNewsCountrySummary
import com.techgenius.tvoslauncher.dashboard.getPrayerLocationSummary
import com.techgenius.tvoslauncher.dashboard.getPrayerMethod
import com.techgenius.tvoslauncher.dashboard.getPrayerMethodName
import com.techgenius.tvoslauncher.dashboard.getReleasesCountriesSummary
import com.techgenius.tvoslauncher.dashboard.getWidgetEmojiById
import com.techgenius.tvoslauncher.dashboard.getWidgetOrder
import com.techgenius.tvoslauncher.dashboard.getWidgetTitleById
import com.techgenius.tvoslauncher.dashboard.isEnabled
import com.techgenius.tvoslauncher.dashboard.isPrayerLocationAuto
import com.techgenius.tvoslauncher.dashboard.isShowWhenNoCw
import com.techgenius.tvoslauncher.dashboard.isWidgetEnabledById
import com.techgenius.tvoslauncher.dashboard.promptIcalUrlDialog
import com.techgenius.tvoslauncher.dashboard.setEnabled
import com.techgenius.tvoslauncher.dashboard.setPrayerLocation
import com.techgenius.tvoslauncher.dashboard.setPrayerLocationAuto
import com.techgenius.tvoslauncher.dashboard.setPrayerMethod
import com.techgenius.tvoslauncher.dashboard.setShowWhenNoCw
import com.techgenius.tvoslauncher.dashboard.setWidgetEnabledById
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.subMenuHomeDashboard() {
    screen!!.heading =
        I18n.resourceString(this@subMenuHomeDashboard, R.string.text_home_screen_widget_settings)
    backSubMenuRow()
    infoNote(
        I18n.resourceString(
            this@subMenuHomeDashboard,
            R.string.text_tip_press_and_hold_ok_on_any_widget_on_t,
        )
    )
    section(I18n.resourceString(this@subMenuHomeDashboard, R.string.text_home_screen_widgets))
    row(
        I18n.resourceString(this@subMenuHomeDashboard, R.string.text_enable_home_dashboard),
        {
            if (HomeDashboard.isEnabled(this))
                I18n.resourceString(this@subMenuHomeDashboard, R.string.status_on)
            else I18n.resourceString(this@subMenuHomeDashboard, R.string.status_off)
        },
        {
            HomeDashboard.setEnabled(this, !HomeDashboard.isEnabled(this))
            rebuildMainRows()
        },
    )
    row(
        I18n.resourceString(
            this@subMenuHomeDashboard,
            R.string.text_show_widgets_when_selected_app_has_no_co,
        ),
        {
            if (HomeDashboard.isShowWhenNoCw(this))
                I18n.resourceString(this@subMenuHomeDashboard, R.string.status_on)
            else I18n.resourceString(this@subMenuHomeDashboard, R.string.status_off)
        },
        {
            HomeDashboard.setShowWhenNoCw(this, !HomeDashboard.isShowWhenNoCw(this))
            refreshAll()
        },
    )

    section(I18n.resourceString(this@subMenuHomeDashboard, R.string.text_dashboard_widgets))
    val order = HomeDashboard.getWidgetOrder(this)
    for (i in order.indices) {
        val wid = order.get(i)
        row(
            HomeDashboard.getWidgetEmojiById(wid) +
                HomeDashboard.getWidgetTitleById(this, wid)!!,
            {
                if (HomeDashboard.isWidgetEnabledById(this, wid))
                    I18n.resourceString(this@subMenuHomeDashboard, R.string.status_on)
                else I18n.resourceString(this@subMenuHomeDashboard, R.string.status_off)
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

    section(I18n.resourceString(this@subMenuHomeDashboard, R.string.text_widget_settings))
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
                this@subMenuHomeDashboard,
                R.string.text_prayer_times_location_3a3188,
            ) +
            "…",
        { HomeDashboard.getPrayerLocationSummary(this) },
        { openSubMenu("prayer_location") },
    )
    row(
        I18n.resourceString(
            this@subMenuHomeDashboard,
            R.string.text_prayer_calculation_method_92d541,
        ),
        { HomeDashboard.getPrayerMethodName(this) },
        Runnable({ this.promptPrayerMethodDialog() }),
    )
    row(
        I18n.resourceString(
            this@subMenuHomeDashboard,
            R.string.text_add_favorite_football_team_0ba5b6,
        ),
        { "＋" },
        Runnable({ this.promptAddFavoriteTeamDialog() }),
    )
    row(
        "📅  " +
            I18n.resourceString(this@subMenuHomeDashboard, R.string.settings_calendar_ical_url),
        {
            if (NotesCalendarWidgets.getIcalUrl(this).isEmpty())
                I18n.resourceString(this@subMenuHomeDashboard, R.string.text_not_set)
            else I18n.resourceString(this@subMenuHomeDashboard, R.string.settings_configured_check)
        },
        { NotesCalendarWidgets.promptIcalUrlDialog(this, Runnable({ this.refreshAll() })) },
    )
    infoNote(
        I18n.resourceString(
            this@subMenuHomeDashboard,
            R.string.text_displayed_when_no_app_is_focused_when_fo,
        )
    )
}

internal fun SettingsActivity.subMenuPrayerLocation() {
    screen!!.heading =
        I18n.resourceString(this@subMenuPrayerLocation, R.string.text_prayer_times_location_3a3188)
    backSubMenuRow()

    val autoMode = HomeDashboard.isPrayerLocationAuto(this)
    val wxCity = Weather.place(this)

    section(I18n.resourceString(this@subMenuPrayerLocation, R.string.text_location_mode))
    choiceRow(
        I18n.resourceString(this@subMenuPrayerLocation, R.string.text_sync_with_weather_location),
        if ((wxCity != null && !wxCity.isEmpty()))
            I18n.resourceString(
                this@subMenuPrayerLocation,
                R.string.text_currently_synced_to_e6a065,
            ) + wxCity
        else
            I18n.resourceString(
                this@subMenuPrayerLocation,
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
        I18n.resourceString(this@subMenuPrayerLocation, R.string.text_search_city_or_country_96234e),
        { chev() },
        Runnable({ this.promptPrayerCitySearchDialog() }),
    )

    section(I18n.resourceString(this@subMenuPrayerLocation, R.string.text_popular_cities))
    val curCustom = HomeDashboard.getEffectivePrayerCity(this)
    for (i in HomeDashboard.PRAYER_POPULAR_CITIES.indices) {
        val label = HomeDashboard.PRAYER_POPULAR_CITIES[i][0]
        val lat = java.lang.Double.parseDouble(HomeDashboard.PRAYER_POPULAR_CITIES[i][1])
        val lon = java.lang.Double.parseDouble(HomeDashboard.PRAYER_POPULAR_CITIES[i][2])
        val selected = !autoMode && label.equals(curCustom, ignoreCase = true)
        choiceRow(
            label,
            if (selected) I18n.resourceString(this@subMenuPrayerLocation, R.string.text_selected)
            else
                I18n.resourceString(
                    this@subMenuPrayerLocation,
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
}

internal fun SettingsActivity.promptPrayerCitySearchDialog() {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint(
        I18n.resourceString(
            this@promptPrayerCitySearchDialog,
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
                    this@promptPrayerCitySearchDialog,
                    R.string.text_search_city_or_country_65bcc6,
                )
            )!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@promptPrayerCitySearchDialog, R.string.text_search_946f53),
                { d, w ->
                    val q = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (q.isEmpty()) return@setPositiveButton
                    showStatusMsg(
                        I18n.resourceString(this@promptPrayerCitySearchDialog, R.string.text_searching)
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
                I18n.resourceString(this@promptPrayerCitySearchDialog, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun SettingsActivity.showPrayerCityMatches(q: String?, res: List<Weather.Place?>?) {
    if (isFinishing()) return
    showStatusMsg(null)
    if (res == null) {
        showStatusMsg(
            I18n.resourceString(
                this@showPrayerCityMatches,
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
            I18n.resourceString(this@showPrayerCityMatches, R.string.text_matching_places),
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
            I18n.resourceString(this@showPrayerCityMatches, R.string.text_cancel),
            null,
        )
        .show()
}

internal fun SettingsActivity.promptPrayerMethodDialog() {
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
                this@promptPrayerMethodDialog,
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
            I18n.resourceString(this@promptPrayerMethodDialog, R.string.text_cancel),
            null,
        )
        .show()
}

internal fun SettingsActivity.infoNote(note: String?) {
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
