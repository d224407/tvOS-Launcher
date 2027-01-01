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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.dashboard.NotesCalendarWidgets.NoteItem
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.scene.WidgetUi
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

internal fun NotesCalendarWidgets.getNotesTitle(c: Context?): String? {
    val s = prefs(c!!)!!.getString(KEY_NOTES_TITLE, "")!!.trim({ it <= ' ' })
    return if (s.isEmpty()) I18n.resourceString(c, R.string.text_dash_notes) else s
}

internal fun NotesCalendarWidgets.setNotesTitle(c: Context?, title: String?) {
    prefs(c!!)!!
        .edit()!!
        .putString(KEY_NOTES_TITLE, if (title == null) "" else title.trim({ it <= ' ' }))!!
        .apply()
}

internal fun NotesCalendarWidgets.getNotesFreeText(c: Context?): String? {
    return prefs(c!!)!!.getString(KEY_NOTES_TEXT, "")
}

internal fun NotesCalendarWidgets.setNotesFreeText(c: Context?, text: String?) {
    prefs(c!!)!!.edit()!!.putString(KEY_NOTES_TEXT, if (text == null) "" else text)!!.apply()
}

internal fun NotesCalendarWidgets.getNoteItems(c: Context?): MutableList<NoteItem?> {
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

internal fun NotesCalendarWidgets.saveNoteItems(c: Context?, items: List<NoteItem?>?) {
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

// SHARED NOTES WIDGET CARD & MODAL

internal fun NotesCalendarWidgets.createNotesWidgetCard(host: MainActivity?): View {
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

internal fun NotesCalendarWidgets.showNotesModal(host: MainActivity?) {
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
