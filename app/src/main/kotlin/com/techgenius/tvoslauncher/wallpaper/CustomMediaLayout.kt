package com.techgenius.tvoslauncher.wallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia.ImagePickedCallback
import com.techgenius.tvoslauncher.wallpaper.CustomMedia.PendingSystemPick
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashMap
import java.util.Locale

internal fun CustomMedia.createEditorControlRow(
    activity: Activity?,
    parent: LinearLayout,
    u: Float,
    label: String?,
): LinearLayout {
    val container = LinearLayout(activity)
    container.setOrientation(LinearLayout.VERTICAL)
    val clp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    clp.bottomMargin = Math.round(10 * u)

    val lbl = TextView(activity)
    lbl.setText(label)
    lbl.setTextColor(-0x66000001)
    lbl.setTypeface(Ui.font(activity, "medium"))
    Ui.textSize(lbl, 11f)
    val llp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    llp.bottomMargin = Math.round(4 * u)
    container.addView(lbl, llp)

    val buttons = LinearLayout(activity)
    buttons.setOrientation(LinearLayout.HORIZONTAL)
    buttons.setGravity(Gravity.CENTER_VERTICAL)
    container.addView(
        buttons,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    parent.addView(container, clp)
    return buttons
}

internal fun CustomMedia.showDirectoryBrowser(
    activity: Activity?,
    title: String?,
    currentDir: File?,
    allowIco: Boolean,
    maxW: Int,
    maxH: Int,
    resetLabel: String?,
    onReset: Runnable?,
    callback: ImagePickedCallback?,
) {
    if (activity == null || activity.isFinishing()) return

    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()

    if (currentDir == null) {
        if (resetLabel != null && onReset != null) {
            labels.add("↺  " + resetLabel)
            actions.add(onReset)
        }
        val roots = getStorageRoots(activity)
        for (entry in roots.entries) {
            val dir = entry.value
            labels.add(entry.key)
            actions.add({
                showDirectoryBrowser(
                    activity,
                    title,
                    dir,
                    allowIco,
                    maxW,
                    maxH,
                    resetLabel,
                    onReset,
                    callback,
                )
            })
        }
        labels.add(
            "📂  " + I18n.resourceString(activity, R.string.text_open_system_file_picker)
        )
        actions.add({
            try {
                pendingSystemPick = PendingSystemPick(activity, allowIco, maxW, maxH, callback)
                val intent = Intent(Intent.ACTION_GET_CONTENT)
                intent.setType("image/*")
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                activity.startActivityForResult(
                    Intent.createChooser(intent, title),
                    REQ_SYSTEM_FILE_PICKER,
                )
            } catch (t: Throwable) {
                pendingSystemPick = null
                android.widget.Toast.makeText(
                        activity,
                        I18n.resourceString(
                            activity,
                            R.string.text_no_system_file_picker_available_on_this,
                        ),
                        android.widget.Toast.LENGTH_SHORT,
                    )!!
                    .show()
            }
        })
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            labels.add(
                "🔓  " + I18n.resourceString(activity, R.string.text_grant_all_files_access)
            )
            actions.add({
                try {
                    val i =
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + activity.getPackageName()!!),
                        )
                    activity.startActivity(i)
                } catch (t: Throwable) {
                    try {
                        activity.startActivity(
                            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        )
                    } catch (ignored: Throwable) {}
                }
            })
        }
    } else {
        labels.add(
            "⬆️  .. (" + I18n.resourceString(activity, R.string.text_back_to_folders) + ")"
        )
        actions.add({
            val parent = currentDir.getParentFile()
            if (
                (parent != null &&
                    parent.canRead() &&
                    currentDir.getAbsolutePath() != "/storage/emulated/0" &&
                    currentDir.getAbsolutePath() != "/sdcard")
            ) {
                showDirectoryBrowser(
                    activity,
                    title,
                    parent,
                    allowIco,
                    maxW,
                    maxH,
                    resetLabel,
                    onReset,
                    callback,
                )
            } else {
                showDirectoryBrowser(
                    activity,
                    title,
                    null,
                    allowIco,
                    maxW,
                    maxH,
                    resetLabel,
                    onReset,
                    callback,
                )
            }
        })

        val files = currentDir.listFiles()
        if (files != null && files.size > 0) {
            val dirs = ArrayList<File?>()
            val imgs = ArrayList<File?>()
            for (f in files) {
                if (f!!.getName().startsWith(".")) continue
                if (f.isDirectory()) {
                    dirs.add(f)
                } else if (f.isFile() && matchesImageExtension(f.getName(), allowIco)) {
                    imgs.add(f)
                }
            }
            Collections.sort<File?>(
                dirs,
                { a, b -> a!!.getName().compareTo(b!!.getName(), ignoreCase = true) },
            )
            Collections.sort<File?>(
                imgs,
                { a, b -> a!!.getName().compareTo(b!!.getName(), ignoreCase = true) },
            )

            for (d in dirs) {
                labels.add("📁  " + d!!.getName())
                actions.add({
                    showDirectoryBrowser(
                        activity,
                        title,
                        d,
                        allowIco,
                        maxW,
                        maxH,
                        resetLabel,
                        onReset,
                        callback,
                    )
                })
            }
            for (img in imgs) {
                val kb = Math.max(1L, img!!.length() / 1024L)
                labels.add("🖼️  " + img.getName() + "  (" + kb + " KB)")
                actions.add({
                    Thread(
                            {
                                val decoded = decodeImageOrIco(img, maxW, maxH)
                                activity.runOnUiThread({
                                    if (decoded != null) {
                                        pendingPickedUri = null
                                        pendingPickedFile = img
                                        try {
                                            callback!!.onImagePicked(decoded)
                                        } finally {
                                            pendingPickedFile = null
                                            pendingPickedUri = null
                                        }
                                    } else {
                                        android.widget.Toast.makeText(
                                                activity,
                                                I18n.resourceString(
                                                    activity,
                                                    R.string.text_could_not_decode_image_file,
                                                ),
                                                android.widget.Toast.LENGTH_SHORT,
                                            )!!
                                            .show()
                                    }
                                })
                            },
                            "decode-file",
                        )
                        .start()
                })
            }
        }
        if (labels.size == 1) {
            val exts = if (allowIco) ".jpg, .jpeg, .png, .ico" else ".jpg, .jpeg, .png"
            labels.add(
                "ℹ️  " + I18n.resourceString(activity, R.string.folder_no_image_files, exts)
            )
            actions.add({
                showDirectoryBrowser(
                    activity,
                    title,
                    currentDir,
                    allowIco,
                    maxW,
                    maxH,
                    resetLabel,
                    onReset,
                    callback,
                )
            })
        }
    }

    val dlgTitle =
        if (currentDir == null)
            title + " (" + (if (allowIco) "JPG, PNG, ICO" else "JPG, PNG") + ")"
        else currentDir.getAbsolutePath()

    GlassChoices(activity, dlgTitle!!)
        .setItems(
            labels.toTypedArray<String?>(),
            { d, which ->
                if (which >= 0 && which < actions.size) {
                    actions.get(which)!!.run()
                }
            },
        )
        .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)
        .show()
}

@Throws(Exception::class)
internal fun CustomMedia.buildSettingsBackupJson(c: Context?): String {
    val root = org.json.JSONObject()
    root.put("format", "tvos-launcher-backup")
    root.put("version", 1)
    root.put("timestamp", System.currentTimeMillis())

    val prefNames =
        java.util.LinkedHashSet<String?>(java.util.Arrays.asList<String?>(*KNOWN_PREF_NAMES))
    try {
        val spDir = File(c!!.getApplicationInfo()!!.dataDir, "shared_prefs")
        val files = spDir.listFiles()
        if (files != null) {
            for (f in files) {
                val n = f!!.getName()
                if (n.endsWith(".xml")) {
                    prefNames.add(n.substring(0, n.length - 4))
                }
            }
        }
    } catch (ignored: Throwable) {}

    val prefsObj = org.json.JSONObject()
    for (pName in prefNames) {
        if (pName == null || pName.isEmpty()) continue
        val sp = c!!.getSharedPreferences(pName, Context.MODE_PRIVATE)
        val all = sp!!.getAll()
        if (all == null || all.isEmpty()) continue

        val entriesObj = org.json.JSONObject()
        for (entry in all.entries) {
            val k = entry.key
            val v = entry.value
            if (k == null || v == null) continue
            val item = org.json.JSONObject()
            if (v is Boolean) {
                item.put("t", "bool")
                item.put("v", v as Boolean?)
            } else if (v is Int) {
                item.put("t", "int")
                item.put("v", v as Int?)
            } else if (v is Long) {
                item.put("t", "long")
                item.put("v", v as Long?)
            } else if (v is Float) {
                item.put("t", "float")
                item.put("v", (v as Float).toDouble())
            } else if (v is String) {
                item.put("t", "string")
                item.put("v", v as String?)
            } else if (v is Set<*>) {
                item.put("t", "set")
                val arr = org.json.JSONArray()
                for (elem in (v as Set<*>?)!!) {
                    if (elem != null) arr.put(elem.toString())
                }
                item.put("v", arr)
            } else {
                continue
            }
            entriesObj.put(k, item)
        }
        if (entriesObj.length() > 0) {
            prefsObj.put(pName, entriesObj)
        }
    }
    root.put("prefs", prefsObj)
    return root.toString(2)
}
