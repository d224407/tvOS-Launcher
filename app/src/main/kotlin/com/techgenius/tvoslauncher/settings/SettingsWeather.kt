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
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.pageWeather() {
    section(I18n.resourceString(this@pageWeather, R.string.text_weather_a5c8c4))
    row(
        I18n.resourceString(this@pageWeather, R.string.text_weather_on_the_home_screen),
        {
            if (Weather.enabled(this))
                I18n.resourceString(this@pageWeather, R.string.status_on)
            else I18n.resourceString(this@pageWeather, R.string.status_off)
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
        I18n.resourceString(this@pageWeather, R.string.text_temperature),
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
        I18n.resourceString(this@pageWeather, R.string.text_update_every),
        {
            Weather.refreshMinutes(this).toString() +
                I18n.resourceString(this@pageWeather, R.string.text_minutes)
        },
        {
            val cur = Weather.refreshMinutes(this)
            val next = if (cur == 15) 30 else if (cur == 30) 60 else 15
            Weather.prefs(this)!!.edit()!!.putInt(Weather.K_REFRESH, next)!!.apply()
        },
    )
    row(
        I18n.resourceString(this@pageWeather, R.string.text_weather_source),
        { Weather.sourceName(Weather.source(this)!!) },
        { openSubMenu("weather_source") },
    )
    infoRow(
        I18n.resourceString(this@pageWeather, R.string.text_weather_from),
        "Open-Meteo",
        I18n.resourceString(
            this@pageWeather,
            R.string.text_free_forecast_service_no_account_needed,
        ),
    )

    section(I18n.resourceString(this@pageWeather, R.string.text_location_873ca7))
    val city = Weather.place(this)
    val isManual = Weather.manual(this)
    infoRow(
        I18n.resourceString(this@pageWeather, R.string.text_current_place),
        if (city!!.isEmpty())
            I18n.resourceString(this@pageWeather, R.string.text_automatic_from_internet)
        else city,
        if (isManual) I18n.resourceString(this@pageWeather, R.string.text_set_manually)
        else I18n.resourceString(this@pageWeather, R.string.text_detected_automatically),
    )

    row(
        I18n.resourceString(this@pageWeather, R.string.text_search_for_a_city_or_town),
        { if (isManual) city else chev() },
        Runnable({ this.searchCity() }),
    )

    if (isManual) {
        row(
            I18n.resourceString(this@pageWeather, R.string.text_use_automatic_location),
            { "" },
            {
                Weather.setPlace(this, null)
                Weather.refresh(this, true, Runnable({ this.rebuildMainRows() }))
                rebuildMainRows()
                focusRowAtIndex(4)
            },
        )
    }

}

// ================================================================ Dialog Helpers

internal fun SettingsActivity.searchCity() {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint(
        I18n.resourceString(this@searchCity, R.string.text_city_name_e_g_istanbul)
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
        dialog(I18n.resourceString(this@searchCity, R.string.text_choose_city))!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@searchCity, R.string.text_search_946f53),
                { d, w ->
                    val q = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (q.isEmpty()) return@setPositiveButton
                    showStatusMsg(
                        I18n.resourceString(this@searchCity, R.string.text_searching)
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
                I18n.resourceString(this@searchCity, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}
