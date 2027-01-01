package com.techgenius.tvoslauncher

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

/**
 * Shared Notes (checklist + free-text memo) and Calendar (Android/Google Calendar + iCal .ics URL
 * + local household events) widgets for the Liquid Glass Home Dashboard.
 */
object NotesCalendarWidgets {

    val REQ_CALENDAR_PERM = 7305

    internal val PREF = "home_dashboard_prefs"
    internal val KEY_NOTES_TITLE = "notes_title"
    internal val KEY_NOTES_ITEMS = "notes_items_json"
    internal val KEY_NOTES_TEXT = "notes_free_text"

    internal val KEY_CAL_LOCAL_EVENTS = "cal_local_events_json"
    internal val KEY_CAL_ICAL_URL = "cal_ical_url"
    internal val KEY_CAL_ICAL_CACHE = "cal_ical_cache_raw"
    internal val KEY_CAL_ICAL_CACHE_TS = "cal_ical_cache_ts"

    internal val IO = Ui.newIdlePool(1, 15L, "notes-cal-io")
    internal val MAIN = Handler(Looper.getMainLooper())

    internal fun dp(c: Context?, v: Float): Int {
        return Math.max(1, Math.round(v * Ui.unit(c)))
    }

    // =========================================================================
    // SHARED NOTES DATA MODEL
    // =========================================================================

    class NoteItem(text: String?, var done: Boolean) {
        var text: String? = null

        init {
            this.text = if (text != null) text else ""
        }
    }

    // =========================================================================
    // CALENDAR DATA MODEL (Android CalendarContract + iCal .ics + Local Events)
    // =========================================================================

    class CalEvent {
        var id: String? = ""
        var title: String? = ""
        var location: String? = ""
        var source: String? = "local" // "device", "ical", "lunar", "local"
        var startMs: Long = 0
        var allDay: Boolean = false
    }

}
