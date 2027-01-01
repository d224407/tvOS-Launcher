package com.techgenius.tvoslauncher.dashboard

import android.Manifest
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Calendar
import java.util.Collections
import java.util.Comparator
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

internal fun NotesCalendarWidgets.promptIcalUrlDialog(c: Context?, onSaved: Runnable?) {
    val et = EditText(c)
    et.setHint("https://calendar.google.com/calendar/ical/.../basic.ics")
    et.setText(getIcalUrl(c))
    et.setSingleLine(true)
    val ad =
        AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.resourceString(c, R.string.cal_ical_dialog_title))!!
            .setMessage(I18n.resourceString(c, R.string.cal_ical_dialog_msg))!!
            .setView(et)!!
            .setPositiveButton(
                I18n.resourceString(c, R.string.text_save),
                { dlg, w ->
                    setIcalUrl(c, if (et.getText() != null) et.getText()!!.toString() else "")
                    if (onSaved != null) onSaved.run()
                },
            )!!
            .setNegativeButton(I18n.resourceString(c, R.string.text_cancel), null)!!
            .show()
    Ui.setupDialogEditText(et, ad)
}
