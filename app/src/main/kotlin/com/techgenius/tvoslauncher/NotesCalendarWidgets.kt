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

    private val PREF = "home_dashboard_prefs"
    private val KEY_NOTES_TITLE = "notes_title"
    private val KEY_NOTES_ITEMS = "notes_items_json"
    private val KEY_NOTES_TEXT = "notes_free_text"

    private val KEY_CAL_LOCAL_EVENTS = "cal_local_events_json"
    private val KEY_CAL_ICAL_URL = "cal_ical_url"
    private val KEY_CAL_ICAL_CACHE = "cal_ical_cache_raw"
    private val KEY_CAL_ICAL_CACHE_TS = "cal_ical_cache_ts"

    private val IO = Ui.newIdlePool(1, 15L, "notes-cal-io")
    private val MAIN = Handler(Looper.getMainLooper())

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    }

    private fun dp(c: Context?, v: Float): Int {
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

    fun getNotesTitle(c: Context?): String? {
        val s = prefs(c!!)!!.getString(KEY_NOTES_TITLE, "")!!.trim({ it <= ' ' })
        return if (s.isEmpty()) I18n.resourceString(c, R.string.text_dash_notes) else s
    }

    fun setNotesTitle(c: Context?, title: String?) {
        prefs(c!!)!!
            .edit()!!
            .putString(KEY_NOTES_TITLE, if (title == null) "" else title.trim({ it <= ' ' }))!!
            .apply()
    }

    fun getNotesFreeText(c: Context?): String? {
        return prefs(c!!)!!.getString(KEY_NOTES_TEXT, "")
    }

    fun setNotesFreeText(c: Context?, text: String?) {
        prefs(c!!)!!.edit()!!.putString(KEY_NOTES_TEXT, if (text == null) "" else text)!!.apply()
    }

    fun getNoteItems(c: Context?): MutableList<NoteItem?> {
        val out = ArrayList<NoteItem?>()
        val raw = prefs(c!!)!!.getString(KEY_NOTES_ITEMS, "")
        if (raw == null || raw.isEmpty()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                if (o == null) continue
                val t = o.optString("t", "").trim({ it <= ' ' })
                if (!t.isEmpty()) out.add(NoteItem(t, o.optBoolean("d", false)))
            }
        } catch (ignored: Throwable) {}

        return out
    }

    fun saveNoteItems(c: Context?, items: List<NoteItem?>?) {
        val arr = JSONArray()
        if (items != null) {
            for (it in items) {
                if (it == null || it.text == null || it.text!!.trim({ it <= ' ' }).isEmpty())
                    continue
                try {
                    val o = JSONObject()
                    o.put("t", it.text!!.trim({ it <= ' ' }))
                    o.put("d", it.done)
                    arr.put(o)
                } catch (ignored: Throwable) {}
            }
        }
        prefs(c!!)!!.edit()!!.putString(KEY_NOTES_ITEMS, arr.toString())!!.apply()
    }

    // =========================================================================
    // SHARED NOTES WIDGET CARD & MODAL
    // =========================================================================

    fun createNotesWidgetCard(host: MainActivity?): View {
        val card = HomeDashboard.createBaseGlassCard(host, -0x533eb)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        val head = LinearLayout(host)
        head.setOrientation(LinearLayout.HORIZONTAL)
        head.setGravity(Gravity.CENTER_VERTICAL)
        val dot = View(host)
        head.addView(dot, LinearLayout.LayoutParams(dp(host, 6f), dp(host, 6f)))
        dot.setVisibility(View.GONE)
        val headerTitle = WidgetUi.heading(host!!, getNotesTitle(host)!!)
        head.addView(
            headerTitle,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val countTv = TextView(host)
        countTv.setTextColor(-0x57021fb9)
        countTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.8f)
        countTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        countTv.setSingleLine(true)
        head.addView(countTv)

        col.addView(
            head,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val items = getNoteItems(host)
        val freeText = getNotesFreeText(host)!!.trim({ it <= ' ' })

        var remaining = 0
        val previewLines = ArrayList<String?>()
        for (it in items) {
            if (!it!!.done) {
                remaining++
                if (previewLines.size < 3) previewLines.add("\u25CB  " + it.text!!)
            }
        }
        if (previewLines.size < 3) {
            for (it in items) {
                if (it!!.done && previewLines.size < 3) {
                    previewLines.add("\u2713  " + it.text!!)
                }
            }
        }
        if (previewLines.size < 3 && !freeText.isEmpty()) {
            for (ln in
                freeText
                    .split(("\\r?\\n").toRegex())
                    .dropLastWhile({ it.isEmpty() })
                    .toTypedArray()) {
                val tr = ln.trim({ it <= ' ' })
                if (!tr.isEmpty() && previewLines.size < 3) {
                    previewLines.add(tr)
                }
            }
        }

        if (remaining > 0) {
            countTv.setText(I18n.resourceString(host, R.string.notes_remaining_count, remaining))
        } else if (!items.isEmpty()) {
            countTv.setText(I18n.resourceString(host, R.string.notes_all_done))
        } else {
            countTv.setText("📝")
        }

        if (previewLines.isEmpty()) {
            val emptyTv = TextView(host)
            emptyTv.setText(I18n.resourceString(host, R.string.notes_empty_card))
            emptyTv.setTextColor(-0x61000001)
            emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            emptyTv.setMaxLines(3)
            emptyTv.setEllipsize(TextUtils.TruncateAt.END)
            val elp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            elp.topMargin = dp(host, 6f)
            col.addView(emptyTv, elp)
        } else {
            for (i in previewLines.indices) {
                val line = previewLines.get(i)
                val isDone = line!!.startsWith("\u2713")
                val rowTv = TextView(host)
                rowTv.setText(line)
                rowTv.setTextColor(if (isDone) 0x7AFFFFFF else -0xd000001)
                rowTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                rowTv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL))
                rowTv.setSingleLine(true)
                rowTv.setEllipsize(TextUtils.TruncateAt.END)
                if (isDone)
                    rowTv.setPaintFlags(rowTv.getPaintFlags() or Paint.STRIKE_THRU_TEXT_FLAG)
                val rlp =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                rlp.topMargin = if (i == 0) dp(host, 5f) else dp(host, 2f)
                col.addView(rowTv, rlp)
            }
        }

        card.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        card.setOnClickListener({ v -> showNotesModal(host) })
        return card
    }

    fun showNotesModal(host: MainActivity?) {
        val d = HomeDashboard.createNativeGlassDialog(host)
        val panel = HomeDashboard.createModalContainer(host, dp(host, 610f))

        // Header: Title + Edit Title + Clear Done
        val hdr = LinearLayout(host)
        hdr.setOrientation(LinearLayout.HORIZONTAL)
        hdr.setGravity(Gravity.CENTER_VERTICAL)
        hdr.setClipChildren(false)
        hdr.setClipToPadding(false)

        val titleTv = TextView(host)
        titleTv.setText("📝  " + getNotesTitle(host)!!)
        titleTv.setTextColor(Color.WHITE)
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        titleTv.setTypeface(Ui.font(host, "semibold"))
        titleTv.setSingleLine(true)
        titleTv.setEllipsize(TextUtils.TruncateAt.END)
        hdr.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val renameBtn =
            HomeDashboard.createActionPill(
                host,
                I18n.resourceString(host, R.string.text_rename_f9a6a6),
            )
        val rblp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rblp.setMarginEnd(dp(host, 8f))
        hdr.addView(renameBtn, rblp)

        val clearDoneBtn =
            HomeDashboard.createActionPill(
                host,
                I18n.resourceString(host, R.string.notes_clear_done),
            )
        hdr.addView(clearDoneBtn)

        panel.addView(
            hdr,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Add checklist item row: [EditText] [+ Add]
        val addRow = LinearLayout(host)
        addRow.setOrientation(LinearLayout.HORIZONTAL)
        addRow.setGravity(Gravity.CENTER_VERTICAL)
        addRow.setClipChildren(false)
        addRow.setClipToPadding(false)
        val arlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        arlp.topMargin = dp(host, 12f)
        arlp.bottomMargin = dp(host, 8f)

        val updateLiftRef = arrayOfNulls<Runnable?>(1)

        val addEt = EditText(host)
        addEt.setHint(I18n.resourceString(host, R.string.notes_add_item_hint))
        addEt.setTextColor(Color.WHITE)
        addEt.setHintTextColor(0x78FFFFFF)
        addEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        addEt.setSingleLine(true)
        addEt.setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        addEt.setImeOptions(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        addEt.setPadding(dp(host, 14f), dp(host, 9f), dp(host, 14f), dp(host, 9f))
        val etBg = GradientDrawable()
        etBg.setCornerRadius(dp(host, 12f).toFloat())
        etBg.setColor(0x1CFFFFFF)
        etBg.setStroke(dp(host, 1f), 0x33FFFFFF)
        addEt.setBackground(etBg)
        addEt.setOnFocusChangeListener({ v, has ->
            etBg.setStroke(dp(host, if (has) 1.8f else 1f), if (has) -0x1 else 0x33FFFFFF)
            etBg.setColor(if (has) 0x2BFFFFFF else 0x1CFFFFFF)
            if (updateLiftRef[0] != null) updateLiftRef[0]!!.run()
        })
        val etlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        etlp.setMarginEnd(dp(host, 10f))
        addRow.addView(addEt, etlp)

        val addBtn =
            HomeDashboard.createActionPill(
                host,
                "+ " + I18n.resourceString(host, R.string.text_add),
            )
        addRow.addView(addBtn)
        panel.addView(addRow, arlp)

        // Scrollable checklist + free-text memo
        val listBox = LinearLayout(host)
        listBox.setOrientation(LinearLayout.VERTICAL)

        val items = getNoteItems(host)
        val itemsContainer = LinearLayout(host)
        itemsContainer.setOrientation(LinearLayout.VERTICAL)
        itemsContainer.setClipChildren(false)
        itemsContainer.setClipToPadding(false)
        listBox.addView(
            itemsContainer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Free-text memo box
        val memoLbl = TextView(host)
        memoLbl.setText(I18n.resourceString(host, R.string.notes_memo_header))
        memoLbl.setTextColor(-0x66000001)
        memoLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        memoLbl.setTypeface(Ui.font(host, "semibold"))
        memoLbl.setLetterSpacing(0.06f)
        val mllp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        mllp.topMargin = dp(host, 10f)
        mllp.bottomMargin = dp(host, 6f)
        listBox.addView(memoLbl, mllp)

        val memoEt = EditText(host)
        memoEt.setText(getNotesFreeText(host))
        memoEt.setHint(I18n.resourceString(host, R.string.notes_memo_hint))
        memoEt.setTextColor(-0xd000001)
        memoEt.setHintTextColor(0x66FFFFFF)
        memoEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        memoEt.setMinLines(2)
        memoEt.setMaxLines(3)
        memoEt.setGravity(Gravity.TOP or Gravity.START)
        memoEt.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        memoEt.setPadding(dp(host, 12f), dp(host, 9f), dp(host, 12f), dp(host, 9f))
        val memoBg = GradientDrawable()
        memoBg.setCornerRadius(dp(host, 12f).toFloat())
        memoBg.setColor(0x16FFFFFF)
        memoBg.setStroke(dp(host, 1f), 0x28FFFFFF)
        memoEt.setBackground(memoBg)
        memoEt.setOnFocusChangeListener({ v, has ->
            memoBg.setStroke(dp(host, if (has) 1.8f else 1f), if (has) -0x1 else 0x28FFFFFF)
            memoBg.setColor(if (has) 0x24FFFFFF else 0x16FFFFFF)
            if (updateLiftRef[0] != null) updateLiftRef[0]!!.run()
        })
        listBox.addView(
            memoEt,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val sv = HomeDashboard.addModalScrollList(host, panel, listBox, 188, 0)

        updateLiftRef[0] = Runnable {
            if (panel.getHeight() <= 0) return@Runnable
            var targetY = 0f
            if (memoEt.isFocused()) {
                val desiredTop = dp(host, 14f)
                targetY = (-Math.max(0, panel.getTop() - desiredTop)).toFloat()
                sv.post({ sv.fullScroll(View.FOCUS_DOWN) })
            }
            panel.animate()!!.translationY(targetY).setDuration(180).start()
        }

        val renderItems = arrayOfNulls<Runnable?>(1)
        renderItems[0] = Runnable {
            itemsContainer.removeAllViews()
            if (items.isEmpty()) {
                val hint = TextView(host)
                hint.setText(I18n.resourceString(host, R.string.notes_no_items))
                hint.setTextColor(0x78FFFFFF)
                hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                hint.setPadding(dp(host, 6f), dp(host, 8f), dp(host, 6f), dp(host, 8f))
                itemsContainer.addView(hint)
                return@Runnable
            }
            for (i in items.indices) {
                val idx = i
                val it = items.get(i)
                val row = LinearLayout(host)
                row.setOrientation(LinearLayout.HORIZONTAL)
                row.setGravity(Gravity.CENTER_VERTICAL)
                row.setClipChildren(false)
                row.setClipToPadding(false)
                val rlp =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                rlp.bottomMargin = dp(host, 6f)

                val toggleBtn = LinearLayout(host)
                toggleBtn.setOrientation(LinearLayout.HORIZONTAL)
                toggleBtn.setGravity(Gravity.CENTER_VERTICAL)
                toggleBtn.setFocusable(true)
                toggleBtn.setClickable(true)
                toggleBtn.setPadding(dp(host, 12f), dp(host, 8f), dp(host, 12f), dp(host, 8f))
                val tbg = GradientDrawable()
                tbg.setCornerRadius(dp(host, 11f).toFloat())
                tbg.setColor(if (it!!.done) 0x10FFFFFF else 0x1CFFFFFF)
                toggleBtn.setBackground(tbg)

                val checkTv = TextView(host)
                checkTv.setText(if (it.done) "\u2713" else "\u25CB")
                checkTv.setTextColor(if (it.done) -0xb52180 else -0x533eb)
                checkTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                checkTv.setTypeface(Typeface.DEFAULT_BOLD)
                val clp =
                    LinearLayout.LayoutParams(dp(host, 22f), ViewGroup.LayoutParams.WRAP_CONTENT)
                toggleBtn.addView(checkTv, clp)

                val textTv = TextView(host)
                textTv.setText(it.text)
                textTv.setTextColor(if (it.done) 0x78FFFFFF else -0xb0b0a)
                textTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                if (it.done)
                    textTv.setPaintFlags(textTv.getPaintFlags() or Paint.STRIKE_THRU_TEXT_FLAG)
                toggleBtn.addView(
                    textTv,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )

                toggleBtn.setOnFocusChangeListener({ v, has ->
                    tbg.setColor(if (has) -0xd000001 else (if (it.done) 0x10FFFFFF else 0x1CFFFFFF))
                    textTv.setTextColor(
                        if (has) -0xeeeeec else (if (it.done) 0x78FFFFFF else -0xb0b0a)
                    )
                })
                toggleBtn.setOnClickListener({ v ->
                    it.done = !it.done
                    saveNoteItems(host, items)
                    renderItems[0]!!.run()
                })

                val tblp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                tblp.setMarginEnd(dp(host, 8f))
                row.addView(toggleBtn, tblp)

                val delBtn = HomeDashboard.createActionPill(host, "\u2715")
                delBtn.setPadding(dp(host, 11f), dp(host, 7f), dp(host, 11f), dp(host, 7f))
                delBtn.setOnClickListener({ v ->
                    if (idx >= 0 && idx < items.size) {
                        items.removeAt(idx)
                        saveNoteItems(host, items)
                        renderItems[0]!!.run()
                    }
                })
                row.addView(delBtn)

                itemsContainer.addView(row, rlp)
            }
        }
        renderItems[0]!!.run()

        val doAdd = Runnable {
            val txt =
                if (addEt.getText() != null) addEt.getText()!!.toString().trim({ it <= ' ' })
                else ""
            if (txt.isEmpty()) return@Runnable
            items.add(0, NoteItem(txt, false))
            saveNoteItems(host, items)
            addEt.setText("")
            renderItems[0]!!.run()
        }
        addBtn.setOnClickListener({ v -> doAdd.run() })
        addEt.setOnEditorActionListener({ v, actionId, ev ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                doAdd.run()
                return@setOnEditorActionListener true
            }
            false
        })

        clearDoneBtn.setOnClickListener({ v ->
            var removed = false
            for (i in items.indices.reversed()) {
                if (items.get(i)!!.done) {
                    items.removeAt(i)
                    removed = true
                }
            }
            if (removed) {
                saveNoteItems(host, items)
                renderItems[0]!!.run()
            }
        })

        renameBtn.setOnClickListener({ v ->
            val et = EditText(host)
            et.setText(getNotesTitle(host))
            et.setSingleLine(true)
            val ad =
                AlertDialog.Builder(host, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(I18n.resourceString(host, R.string.notes_widget_title_dialog))!!
                    .setView(et)!!
                    .setPositiveButton(
                        I18n.resourceString(host, R.string.text_save),
                        { dlg, w ->
                            setNotesTitle(host, et.getText()!!.toString())
                            titleTv.setText("📝  " + getNotesTitle(host)!!)
                        },
                    )!!
                    .setNegativeButton(I18n.resourceString(host, R.string.text_cancel), null)!!
                    .show()
            Ui.setupDialogEditText(et, ad)
        })

        // Bottom Save & Close button
        val footer = LinearLayout(host)
        footer.setOrientation(LinearLayout.HORIZONTAL)
        footer.setGravity(Gravity.END)
        footer.setClipChildren(false)
        footer.setClipToPadding(false)
        val flp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        flp.topMargin = dp(host, 10f)

        val saveBtn =
            HomeDashboard.createActionPill(
                host,
                I18n.resourceString(host, R.string.notes_save_and_close),
            )
        saveBtn.setOnClickListener({ v ->
            setNotesFreeText(
                host,
                if (memoEt.getText() != null) memoEt.getText()!!.toString() else "",
            )
            saveNoteItems(host, items)
            d.dismiss()
        })
        footer.addView(saveBtn)
        panel.addView(footer, flp)

        HomeDashboard.presentNativeGlassDialog(host, d, panel)
        // Register after presentNativeGlassDialog so pressing Back also persists edits & refreshes
        // card.
        d.setOnDismissListener({ dialog ->
            HomeDashboard.clearActiveDialogRef(d)
            setNotesFreeText(
                host,
                if (memoEt.getText() != null) memoEt.getText()!!.toString() else "",
            )
            saveNoteItems(host, items)
            HomeDashboard.refreshHostDashboardAndFocus(host, HomeDashboard.WIDGET_NOTES)
        })
        addEt.requestFocus()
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

    fun hasCalendarPermission(c: Context?): Boolean {
        return (c != null &&
            (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED))
    }

    fun getIcalUrl(c: Context?): String {
        return prefs(c!!)!!.getString(KEY_CAL_ICAL_URL, "")!!.trim({ it <= ' ' })
    }

    fun setIcalUrl(c: Context?, url: String?) {
        var clean: String? = if (url == null) "" else url.trim({ it <= ' ' })
        if (clean!!.startsWith("webcal://")) {
            clean = "https://" + clean.substring("webcal://".length)
        }
        prefs(c!!)!!
            .edit()!!
            .putString(KEY_CAL_ICAL_URL, clean)!!
            .remove(KEY_CAL_ICAL_CACHE_TS)!!
            .apply()
    }

    fun getLocalEvents(c: Context?): MutableList<CalEvent?> {
        val out = ArrayList<CalEvent?>()
        val raw = prefs(c!!)!!.getString(KEY_CAL_LOCAL_EVENTS, "")
        if (raw == null || raw.isEmpty()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                if (o == null) continue
                val ev = CalEvent()
                ev.id = o.optString("id", (i).toString())
                ev.title = o.optString("title", "").trim({ it <= ' ' })
                ev.startMs = o.optLong("startMs", 0L)
                ev.allDay = o.optBoolean("allDay", false)
                ev.source = "local"
                if (!ev.title!!.isEmpty() && ev.startMs > 0) out.add(ev)
            }
        } catch (ignored: Throwable) {}

        return out
    }

    fun addLocalEvent(c: Context?, title: String, startMs: Long, allDay: Boolean) {
        val list = getLocalEvents(c)
        val ev = CalEvent()
        ev.id = "loc_" + System.currentTimeMillis()
        ev.title = title.trim({ it <= ' ' })
        ev.startMs = startMs
        ev.allDay = allDay
        ev.source = "local"
        list.add(ev)
        saveLocalEvents(c, list)
    }

    fun deleteLocalEvent(c: Context?, id: String?) {
        val list = getLocalEvents(c)
        for (i in list.indices.reversed()) {
            if (id == list.get(i)!!.id) list.removeAt(i)
        }
        saveLocalEvents(c, list)
    }

    private fun saveLocalEvents(c: Context?, list: List<CalEvent?>) {
        val arr = JSONArray()
        for (ev in list) {
            try {
                val o = JSONObject()
                o.put("id", ev!!.id)
                o.put("title", ev.title)
                o.put("startMs", ev.startMs)
                o.put("allDay", ev.allDay)
                arr.put(o)
            } catch (ignored: Throwable) {}
        }
        prefs(c!!)!!.edit()!!.putString(KEY_CAL_LOCAL_EVENTS, arr.toString())!!.apply()
    }

    private fun startOfTodayMs(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.getTimeInMillis()
    }

    /**
     * Loads merged upcoming events (today .. +14 days) from Android Calendar, iCal URL, and local
     * events.
     */
    fun loadUpcomingEventsSync(c: Context?, forceRefreshIcal: Boolean): List<CalEvent?> {
        val startWin = startOfTodayMs()
        val endWin = startWin + 14L * 86_400_000L
        val merged = ArrayList<CalEvent?>()

        // 1) Local household events
        for (ev in getLocalEvents(c)) {
            if (ev!!.startMs >= startWin && ev.startMs <= endWin) {
                merged.add(ev)
            }
        }

        // 2) Android System / Google Calendar sync via CalendarContract.Instances
        if (hasCalendarPermission(c)) {
            var cur: Cursor? = null
            try {
                val builder = CalendarContract.Instances.CONTENT_URI!!.buildUpon()
                ContentUris.appendId(builder, startWin)
                ContentUris.appendId(builder, endWin)
                val proj =
                    arrayOf<String?>(
                        CalendarContract.Instances.EVENT_ID,
                        CalendarContract.Instances.TITLE,
                        CalendarContract.Instances.BEGIN,
                        CalendarContract.Instances.ALL_DAY,
                        CalendarContract.Instances.EVENT_LOCATION,
                    )
                cur =
                    c!!
                        .getContentResolver()!!
                        .query(
                            builder!!.build(),
                            proj,
                            null,
                            null,
                            CalendarContract.Instances.BEGIN + " ASC",
                        )
                if (cur != null) {
                    var count = 0
                    while (cur.moveToNext() && count < 40) {
                        val title = if (cur.isNull(1)) "" else cur.getString(1)
                        if (title == null || title.trim({ it <= ' ' }).isEmpty()) continue
                        var begin = cur.getLong(2)
                        val allDay = cur.getInt(3) != 0
                        // All-day events in CalendarContract are stored in UTC midnight; adjust to
                        // local date start
                        if (allDay) {
                            begin = utcMidnightToLocalMidnight(begin)
                        }
                        if (begin < startWin || begin > endWin) continue
                        val ev = CalEvent()
                        ev.id = "dev_" + cur.getLong(0) + "_" + begin
                        ev.title = title.trim({ it <= ' ' })
                        ev.startMs = begin
                        ev.allDay = allDay
                        ev.location =
                            if (cur.isNull(4)) ""
                            else
                                (if (cur.getString(4) != null)
                                    cur.getString(4)!!.trim({ it <= ' ' })
                                else "")
                        ev.source = "device"
                        merged.add(ev)
                        count++
                    }
                }
            } catch (ignored: Throwable) {} finally {
                if (cur != null) {
                    try {
                        cur.close()
                    } catch (ignored: Throwable) {}
                }
            }
        }

        // 3) Optional iCal (.ics) URL sync (Google Calendar Secret iCal, Apple iCloud, Nextcloud,
        // Home Assistant)
        val icalUrl = getIcalUrl(c)
        if (!icalUrl.isEmpty()) {
            val icsBody = fetchOrCachedIcal(c, icalUrl, forceRefreshIcal)
            if (icsBody != null && !icsBody.isEmpty()) {
                merged.addAll(parseIcalEvents(icsBody, startWin, endWin))
            }
        }

        // 4) Vietnamese lunar & public milestones when Vietnamese UI language is active
        if (I18n.LANG_VI == I18n.getLang(c)) {
            for (m in LunarCalendar.upcomingMilestones(startWin, 14)) {
                val ev = CalEvent()
                ev.id = m!!.id
                ev.title = m.title
                ev.startMs = m.dayStartMs
                ev.allDay = true
                ev.source = "lunar"
                merged.add(ev)
            }
        }

        Collections.sort<CalEvent?>(
            merged,
            object : Comparator<CalEvent?> {
                public override fun compare(a: CalEvent?, b: CalEvent?): Int {
                    return java.lang.Long.compare(a!!.startMs, b!!.startMs)
                }
            },
        )
        return merged
    }

    private fun utcMidnightToLocalMidnight(utcMs: Long): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")!!)
        utc.setTimeInMillis(utcMs)
        val loc = Calendar.getInstance()
        loc.set(
            utc.get(Calendar.YEAR),
            utc.get(Calendar.MONTH),
            utc.get(Calendar.DAY_OF_MONTH),
            0,
            0,
            0,
        )
        loc.set(Calendar.MILLISECOND, 0)
        return loc.getTimeInMillis()
    }

    private fun fetchOrCachedIcal(c: Context?, urlStr: String?, force: Boolean): String? {
        val sp = prefs(c!!)
        val age = System.currentTimeMillis() - sp!!.getLong(KEY_CAL_ICAL_CACHE_TS, 0L)
        val cached = sp.getString(KEY_CAL_ICAL_CACHE, "")
        if (!force && !cached!!.isEmpty() && age < 30L * 60_000L) {
            return cached
        }
        var conn: HttpURLConnection? = null
        try {
            conn = URL(urlStr).openConnection() as HttpURLConnection?
            conn!!.setConnectTimeout(6000)
            conn.setReadTimeout(7000)
            conn.setRequestProperty("User-Agent", "tvOSLauncher/2.2")
            if (conn.getResponseCode() == 200) {
                val sb = StringBuilder()
                BufferedReader(
                        InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8),
                        8192,
                    )
                    .use({ br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null && sb.length < 512000) {
                            sb.append(line).append('\n')
                        }
                    })
                val res = sb.toString()
                sp.edit()!!
                    .putString(KEY_CAL_ICAL_CACHE, res)!!
                    .putLong(KEY_CAL_ICAL_CACHE_TS, System.currentTimeMillis())!!
                    .apply()
                return res
            }
        } catch (ignored: Throwable) {} finally {
            if (conn != null) conn.disconnect()
        }
        return cached
    }

    private fun parseIcalEvents(ics: String, startWin: Long, endWin: Long): List<CalEvent?> {
        val out = ArrayList<CalEvent?>()
        // Unfold RFC 5545 folded lines (\r\n + space/tab)
        val unfolded = ics.replace(("\\r?\\n[ \\t]").toRegex(), "")
        val lines =
            unfolded.split(("\\r?\\n").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()
        var inEvent = false
        var summary: String? = ""
        var dtStart: String? = ""
        var location: String? = ""
        for (raw in lines) {
            val line = raw.trim({ it <= ' ' })
            if ("BEGIN:VEVENT".equals(line, ignoreCase = true)) {
                inEvent = true
                summary = ""
                dtStart = ""
                location = ""
            } else if ("END:VEVENT".equals(line, ignoreCase = true)) {
                if (inEvent && !summary!!.isEmpty() && !dtStart!!.isEmpty()) {
                    val parsed = parseIcalDate(dtStart)
                    if (parsed != null && parsed[0] >= startWin && parsed[0] <= endWin) {
                        val ev = CalEvent()
                        ev.id = "ics_" + parsed[0] + "_" + summary.hashCode()
                        ev.title = unescapeIcal(summary)
                        ev.location = unescapeIcal(location)
                        ev.startMs = parsed[0]
                        ev.allDay = parsed[1] == 1L
                        ev.source = "ical"
                        out.add(ev)
                    }
                }
                inEvent = false
            } else if (inEvent) {
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val key = line.substring(0, colon).toUpperCase(Locale.ROOT)
                val `val` = line.substring(colon + 1).trim({ it <= ' ' })
                if (key == "SUMMARY" || key.startsWith("SUMMARY;")) {
                    summary = `val`
                } else if (key == "DTSTART" || key.startsWith("DTSTART;")) {
                    dtStart = `val`
                } else if (key == "LOCATION" || key.startsWith("LOCATION;")) {
                    location = `val`
                }
            }
        }
        return out
    }

    private fun unescapeIcal(s: String?): String {
        if (s == null) return ""
        return s.replace("\\n", " ")
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
            .trim({ it <= ' ' })
    }

    /** Returns { epochMs, isAllDay (1 or 0) } or null. */
    private fun parseIcalDate(`val`: String?): LongArray? {
        if (`val` == null || `val`.length < 8) return null
        try {
            if (`val`.length == 8 && !`val`.contains("T")) {
                val df = SimpleDateFormat("yyyyMMdd", Locale.US)
                val d = df.parse(`val`)
                return if (d != null) longArrayOf(d.getTime(), 1L) else null
            }
            val utc = `val`.endsWith("Z")
            val clean = if (utc) `val`.substring(0, `val`.length - 1) else `val`
            if (clean.length >= 15) {
                val df = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
                if (utc) df.setTimeZone(TimeZone.getTimeZone("UTC")!!)
                val d = df.parse(clean.substring(0, 15))
                return if (d != null) longArrayOf(d.getTime(), 0L) else null
            }
        } catch (ignored: Throwable) {}

        return null
    }

    private fun formatEventShortWhen(c: Context?, ev: CalEvent): String? {
        val today = startOfTodayMs()
        val tomorrow = today + 86_400_000L
        val dayAfter = tomorrow + 86_400_000L
        val loc = I18n.locale(c)
        val tf = SimpleDateFormat(if (Scenes.isClock24h(c)) "HH:mm" else "h:mm a", loc)
        val df = SimpleDateFormat("EEE d", loc)

        if (ev.startMs >= today && ev.startMs < tomorrow) {
            return if (ev.allDay) I18n.resourceString(c, R.string.cal_today)
            else tf.format(Date(ev.startMs))
        }
        if (ev.startMs >= tomorrow && ev.startMs < dayAfter) {
            return I18n.resourceString(c, R.string.cal_tomorrow_short) +
                (if (ev.allDay) "" else " " + tf.format(Date(ev.startMs)))
        }
        return df.format(Date(ev.startMs)) +
            (if (ev.allDay) "" else " " + tf.format(Date(ev.startMs)))
    }

    // =========================================================================
    // CALENDAR WIDGET CARD & MODAL
    // =========================================================================

    fun createCalendarWidgetCard(host: MainActivity?): View {
        val card = HomeDashboard.createBaseGlassCard(host, -0x9f5a06)

        val rootRow = LinearLayout(host)
        rootRow.setOrientation(LinearLayout.HORIZONTAL)
        rootRow.setGravity(Gravity.CENTER_VERTICAL)

        // Left Apple-Calendar style day badge
        val dayBadge = LinearLayout(host)
        dayBadge.setOrientation(LinearLayout.VERTICAL)
        dayBadge.setGravity(Gravity.CENTER_HORIZONTAL)
        val badgeBg = GradientDrawable()
        badgeBg.setCornerRadius(dp(host, 10f).toFloat())
        badgeBg.setColor(0x20FFFFFF)
        badgeBg.setStroke(dp(host, 0.8f), 0x33FFFFFF)
        dayBadge.setBackground(badgeBg)
        dayBadge.setOutlineProvider(host!!.roundedOutline(floatArrayOf(dp(host, 10f).toFloat())))
        dayBadge.setClipToOutline(true)

        val now = Date()
        val loc = I18n.locale(host)
        val dowTv = TextView(host)
        dowTv.setText(SimpleDateFormat("EEE", loc).format(now).toUpperCase(loc))
        dowTv.setTextColor(Color.WHITE)
        dowTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
        dowTv.setTypeface(Ui.font(host, "semibold"))
        dowTv.setGravity(Gravity.CENTER)
        dowTv.setBackgroundColor(-0x2610bbbc)
        dowTv.setPadding(0, dp(host, 2f), 0, dp(host, 2f))
        dayBadge.addView(
            dowTv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val domTv = TextView(host)
        domTv.setText(SimpleDateFormat("d", loc).format(now))
        domTv.setTextColor(Color.WHITE)
        domTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
        domTv.setTypeface(Ui.font(host, "semibold"))
        domTv.setGravity(Gravity.CENTER)
        dayBadge.addView(
            domTv,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        if (I18n.LANG_VI == I18n.getLang(host)) {
            domTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            domTv.setIncludeFontPadding(false)
            val ld = LunarCalendar.today()
            val lunarTv = TextView(host)
            lunarTv.setText(ld.shortDayMonth() + " \u00c2L")
            val specialDay = (ld.day == 1 || ld.day == 15)
            lunarTv.setTextColor(if (specialDay) -0x21976 else -0x33000001)
            lunarTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f)
            lunarTv.setTypeface(Ui.font(host, if (specialDay) "semibold" else "regular"))
            lunarTv.setGravity(Gravity.CENTER)
            lunarTv.setSingleLine(true)
            lunarTv.setIncludeFontPadding(false)
            lunarTv.setPadding(0, 0, 0, dp(host, 2f))
            dayBadge.addView(
                lunarTv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        rootRow.addView(dayBadge, LinearLayout.LayoutParams(dp(host, 48f), dp(host, 56f)))

        // Right column: Header + upcoming events
        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)
        val colp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        colp.leftMargin = dp(host, 10f)

        val head = LinearLayout(host)
        head.setOrientation(LinearLayout.HORIZONTAL)
        head.setGravity(Gravity.CENTER_VERTICAL)
        val dot = View(host)
        head.addView(dot, LinearLayout.LayoutParams(dp(host, 6f), dp(host, 6f)))
        dot.setVisibility(View.GONE)
        val headerTitle =
            WidgetUi.heading(host, I18n.resourceString(host, R.string.text_dash_calendar))
        head.addView(
            headerTitle,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val badgeTv = TextView(host)
        badgeTv.setTextColor(-0x576c3a03)
        badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
        badgeTv.setSingleLine(true)
        head.addView(badgeTv)
        col.addView(
            head,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val linesBox = LinearLayout(host)
        linesBox.setOrientation(LinearLayout.VERTICAL)
        val lblp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lblp.topMargin = dp(host, 4f)
        col.addView(linesBox, lblp)

        rootRow.addView(col, colp)
        card.addView(
            rootRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val bindEmpty = Runnable {
            linesBox.removeAllViews()
            val tv = TextView(host)
            tv.setText(I18n.resourceString(host, R.string.cal_empty_card))
            tv.setTextColor(-0x61000001)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            tv.setMaxLines(2)
            tv.setEllipsize(TextUtils.TruncateAt.END)
            linesBox.addView(tv)
        }
        bindEmpty.run()

        val appCtx = host.getApplicationContext()
        IO.execute({
            val events = loadUpcomingEventsSync(appCtx, false)
            MAIN.post({
                if (!card.isAttachedToWindow() && host.isFinishing()) return@post
                linesBox.removeAllViews()
                if (events.isEmpty()) {
                    badgeTv.setText("")
                    bindEmpty.run()
                    return@post
                }
                val tmrw = startOfTodayMs() + 86_400_000L
                var todayCount = 0
                for (ev in events) {
                    if (ev!!.startMs < tmrw) todayCount++
                }
                badgeTv.setText(
                    if (todayCount > 0)
                        I18n.resourceString(host, R.string.cal_badge_today, todayCount)
                    else I18n.resourceString(host, R.string.cal_badge_upcoming, events.size)
                )
                val max = Math.min(3, events.size)
                for (i in 0 until max) {
                    val ev = events.get(i)
                    val rowTv = TextView(host)
                    rowTv.setText(formatEventShortWhen(host, ev!!) + "  ·  " + ev.title)
                    rowTv.setTextColor(if (i == 0) Color.WHITE else -0x33000001)
                    rowTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    rowTv.setSingleLine(true)
                    rowTv.setEllipsize(TextUtils.TruncateAt.END)
                    val rlp =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    if (i > 0) rlp.topMargin = dp(host, 2f)
                    linesBox.addView(rowTv, rlp)
                }
            })
        })

        card.setOnClickListener({ v -> showCalendarModal(host) })
        return card
    }

    fun showCalendarModal(host: MainActivity?) {
        val d = HomeDashboard.createNativeGlassDialog(host)
        val panel = HomeDashboard.createModalContainer(host, dp(host, 640f))

        val hdr = LinearLayout(host)
        hdr.setOrientation(LinearLayout.HORIZONTAL)
        hdr.setGravity(Gravity.CENTER_VERTICAL)
        hdr.setClipChildren(false)
        hdr.setClipToPadding(false)

        val loc = I18n.locale(host)
        val todayStr = SimpleDateFormat("EEEE, d MMM", loc).format(Date())
        val titleTv = TextView(host)
        val lunarSuffix =
            if (I18n.LANG_VI == I18n.getLang(host))
                ("  \u00b7  " + LunarCalendar.today().formatLong())
            else ""
        titleTv.setText(
            "📅  " +
                I18n.resourceString(host, R.string.text_dash_calendar) +
                "  ·  " +
                todayStr +
                lunarSuffix
        )
        titleTv.setTextColor(Color.WHITE)
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
        titleTv.setTypeface(Ui.font(host, "semibold"))
        titleTv.setSingleLine(true)
        titleTv.setEllipsize(TextUtils.TruncateAt.END)
        hdr.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn =
            HomeDashboard.createActionPill(host, I18n.resourceString(host, R.string.text_close))
        closeBtn.setOnClickListener({ v -> d.dismiss() })
        hdr.addView(closeBtn)
        panel.addView(
            hdr,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Action pills row: [+ Add Event] [Google / Device Calendar] [iCal URL]
        val actionsRow = LinearLayout(host)
        actionsRow.setOrientation(LinearLayout.HORIZONTAL)
        actionsRow.setGravity(Gravity.CENTER_VERTICAL)
        actionsRow.setClipChildren(false)
        actionsRow.setClipToPadding(false)
        val arlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        arlp.topMargin = dp(host, 12f)
        arlp.bottomMargin = dp(host, 12f)

        val addEvBtn =
            HomeDashboard.createActionPill(
                host,
                "+ " + I18n.resourceString(host, R.string.cal_add_event),
            )
        val p1 =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        p1.setMarginEnd(dp(host, 8f))
        actionsRow.addView(addEvBtn, p1)

        val permGranted = hasCalendarPermission(host)
        val syncBtn =
            HomeDashboard.createActionPill(
                host,
                if (permGranted) I18n.resourceString(host, R.string.cal_google_synced)
                else I18n.resourceString(host, R.string.cal_sync_google),
            )
        val p2 =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        p2.setMarginEnd(dp(host, 8f))
        actionsRow.addView(syncBtn, p2)

        val icalUrl = getIcalUrl(host)
        val icalBtn =
            HomeDashboard.createActionPill(
                host,
                if (icalUrl.isEmpty()) I18n.resourceString(host, R.string.cal_ical_url_btn)
                else I18n.resourceString(host, R.string.cal_ical_synced),
            )
        actionsRow.addView(icalBtn)

        panel.addView(actionsRow, arlp)

        val listBox = LinearLayout(host)
        listBox.setOrientation(LinearLayout.VERTICAL)
        HomeDashboard.addModalScrollList(host, panel, listBox, 270, 0)

        val reload = arrayOfNulls<Runnable?>(1)
        reload[0] = Runnable {
            listBox.removeAllViews()
            val loading = TextView(host)
            loading.setText(I18n.resourceString(host, R.string.cal_loading))
            loading.setTextColor(-0x66000001)
            loading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            loading.setPadding(dp(host, 6f), dp(host, 12f), dp(host, 6f), dp(host, 12f))
            listBox.addView(loading)

            val appCtx = host!!.getApplicationContext()
            IO.execute({
                val events = loadUpcomingEventsSync(appCtx, true)
                MAIN.post({
                    listBox.removeAllViews()
                    if (events.isEmpty()) {
                        val none = TextView(host)
                        none.setText(I18n.resourceString(host, R.string.cal_no_upcoming_14d))
                        none.setTextColor(-0x57000001)
                        none.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                        none.setPadding(dp(host, 8f), dp(host, 16f), dp(host, 8f), dp(host, 16f))
                        listBox.addView(none)
                        return@post
                    }
                    val dayFmt = SimpleDateFormat("EEEE, d MMM", I18n.locale(host))
                    val timeFmt =
                        SimpleDateFormat(
                            if (Scenes.isClock24h(host)) "HH:mm" else "h:mm a",
                            I18n.locale(host),
                        )
                    val today = startOfTodayMs()
                    val tmrw = today + 86_400_000L
                    val dayAfter = tmrw + 86_400_000L
                    var lastDayHeader: String? = null

                    for (ev in events) {
                        val dayHeader: String?
                        if (ev!!.startMs >= today && ev.startMs < tmrw) {
                            dayHeader = I18n.resourceString(host, R.string.cal_header_today)
                        } else if (ev.startMs >= tmrw && ev.startMs < dayAfter) {
                            dayHeader = I18n.resourceString(host, R.string.cal_header_tomorrow)
                        } else {
                            dayHeader =
                                dayFmt.format(Date(ev.startMs)).toUpperCase(I18n.locale(host))
                        }
                        if (dayHeader != lastDayHeader) {
                            lastDayHeader = dayHeader
                            val dh = TextView(host)
                            dh.setText(dayHeader)
                            dh.setTextColor(-0x6c3a03)
                            dh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                            dh.setTypeface(Ui.font(host, "semibold"))
                            dh.setLetterSpacing(0.06f)
                            val dhlp =
                                LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                )
                            dhlp.topMargin =
                                if (listBox.getChildCount() > 0) dp(host, 10f) else dp(host, 2f)
                            dhlp.bottomMargin = dp(host, 4f)
                            listBox.addView(dh, dhlp)
                        }

                        val row = LinearLayout(host)
                        row.setOrientation(LinearLayout.HORIZONTAL)
                        row.setGravity(Gravity.CENTER_VERTICAL)
                        row.setClipChildren(false)
                        row.setClipToPadding(false)
                        row.setPadding(dp(host, 12f), dp(host, 8f), dp(host, 12f), dp(host, 8f))
                        val rbg = GradientDrawable()
                        rbg.setCornerRadius(dp(host, 11f).toFloat())
                        rbg.setColor(0x18FFFFFF)
                        row.setBackground(rbg)

                        val tTv = TextView(host)
                        tTv.setText(
                            if (ev.allDay) I18n.resourceString(host, R.string.cal_all_day)
                            else timeFmt.format(Date(ev.startMs))
                        )
                        tTv.setTextColor(-0x402402)
                        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        tTv.setTypeface(Ui.font(host, "semibold"))
                        row.addView(
                            tTv,
                            LinearLayout.LayoutParams(
                                dp(host, 68f),
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            ),
                        )

                        val mid = LinearLayout(host)
                        mid.setOrientation(LinearLayout.VERTICAL)
                        val eTitle = TextView(host)
                        eTitle.setText(ev.title)
                        eTitle.setTextColor(Color.WHITE)
                        eTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        eTitle.setSingleLine(true)
                        eTitle.setEllipsize(TextUtils.TruncateAt.END)
                        mid.addView(eTitle)

                        val srcLabel =
                            if ("device" == ev.source)
                                I18n.resourceString(host, R.string.cal_source_device)
                            else
                                (if ("ical" == ev.source) "iCal"
                                else
                                    (if ("lunar" == ev.source)
                                        I18n.resourceString(host, R.string.cal_source_lunar)
                                    else I18n.resourceString(host, R.string.cal_source_local)))
                        val subLine =
                            if (!ev.location!!.isEmpty()) (ev.location + " · " + srcLabel)
                            else srcLabel
                        val eSub = TextView(host)
                        eSub.setText(subLine)
                        eSub.setTextColor(-0x77000001)
                        eSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        eSub.setSingleLine(true)
                        eSub.setEllipsize(TextUtils.TruncateAt.END)
                        mid.addView(eSub)
                        row.addView(
                            mid,
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )

                        if ("local" == ev.source) {
                            val del = HomeDashboard.createActionPill(host, "\u2715")
                            del.setPadding(dp(host, 10f), dp(host, 5f), dp(host, 10f), dp(host, 5f))
                            del.setOnClickListener({ v ->
                                deleteLocalEvent(host, ev.id)
                                reload[0]!!.run()
                                HomeDashboard.refreshHostDashboardAndFocus(
                                    host,
                                    HomeDashboard.WIDGET_CALENDAR,
                                )
                            })
                            row.addView(del)
                        }

                        val rlp =
                            LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            )
                        rlp.bottomMargin = dp(host, 5f)
                        listBox.addView(row, rlp)
                    }
                })
            })
        }
        reload[0]!!.run()

        addEvBtn.setOnClickListener({ v ->
            promptAddEventDialog(
                host,
                {
                    reload[0]!!.run()
                    HomeDashboard.refreshHostDashboardAndFocus(host, HomeDashboard.WIDGET_CALENDAR)
                },
            )
        })

        syncBtn.setOnClickListener({ v ->
            if (!hasCalendarPermission(host)) {
                d.dismiss()
                host!!.requestPermissions(
                    arrayOf<String?>(Manifest.permission.READ_CALENDAR),
                    REQ_CALENDAR_PERM,
                )
            } else {
                reload[0]!!.run()
                host!!.toast(I18n.resourceString(host, R.string.cal_synced_toast))
            }
        })

        icalBtn.setOnClickListener({ v ->
            promptIcalUrlDialog(
                host,
                {
                    d.dismiss()
                    showCalendarModal(host)
                    HomeDashboard.refreshHostDashboardAndFocus(host, HomeDashboard.WIDGET_CALENDAR)
                },
            )
        })

        HomeDashboard.presentNativeGlassDialog(host, d, panel)
        addEvBtn.requestFocus()
    }

    fun promptAddEventDialog(c: Context?, onAdded: Runnable?) {
        val box = LinearLayout(c)
        box.setOrientation(LinearLayout.VERTICAL)
        val p = dp(c, 16f)
        box.setPadding(p, dp(c, 10f), p, dp(c, 4f))

        val titleEt = EditText(c)
        titleEt.setHint(I18n.resourceString(c, R.string.cal_event_title_hint))
        titleEt.setSingleLine(true)
        box.addView(titleEt)

        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dateEt = EditText(c)
        dateEt.setHint("YYYY-MM-DD")
        dateEt.setText(df.format(Date()))
        dateEt.setSingleLine(true)
        box.addView(dateEt)

        val timeEt = EditText(c)
        timeEt.setHint(I18n.resourceString(c, R.string.cal_event_time_hint))
        timeEt.setSingleLine(true)
        box.addView(timeEt)

        val ad =
            AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(I18n.resourceString(c, R.string.cal_add_event_dialog_title))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(c, R.string.text_add),
                    { dlg, w ->
                        val title =
                            if (titleEt.getText() != null)
                                titleEt.getText()!!.toString().trim({ it <= ' ' })
                            else ""
                        val dateStr =
                            if (dateEt.getText() != null)
                                dateEt.getText()!!.toString().trim({ it <= ' ' })
                            else ""
                        val timeStr =
                            if (timeEt.getText() != null)
                                timeEt.getText()!!.toString().trim({ it <= ' ' })
                            else ""
                        if (title.isEmpty()) return@setPositiveButton
                        try {
                            val base =
                                df.parse(if (dateStr.isEmpty()) df.format(Date()) else dateStr)
                            val cal = Calendar.getInstance()
                            if (base != null) cal.setTime(base)
                            val allDay = timeStr.isEmpty()
                            if (!allDay) {
                                val parts =
                                    timeStr
                                        .split((":").toRegex())
                                        .dropLastWhile({ it.isEmpty() })
                                        .toTypedArray()
                                val hh =
                                    if (parts.size > 0)
                                        Integer.parseInt(parts[0].trim({ it <= ' ' }))
                                    else 9
                                val mm =
                                    if (parts.size > 1)
                                        Integer.parseInt(parts[1].trim({ it <= ' ' }))
                                    else 0
                                cal.set(Calendar.HOUR_OF_DAY, Math.max(0, Math.min(23, hh)))
                                cal.set(Calendar.MINUTE, Math.max(0, Math.min(59, mm)))
                            } else {
                                cal.set(Calendar.HOUR_OF_DAY, 0)
                                cal.set(Calendar.MINUTE, 0)
                            }
                            cal.set(Calendar.SECOND, 0)
                            cal.set(Calendar.MILLISECOND, 0)
                            addLocalEvent(c, title, cal.getTimeInMillis(), allDay)
                            if (onAdded != null) onAdded.run()
                        } catch (ignored: Throwable) {}
                    },
                )!!
                .setNegativeButton(I18n.resourceString(c, R.string.text_cancel), null)!!
                .show()
        Ui.setupDialogEditText(titleEt, ad)
    }

    fun promptIcalUrlDialog(c: Context?, onSaved: Runnable?) {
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
}
