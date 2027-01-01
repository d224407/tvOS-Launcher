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
import com.techgenius.tvoslauncher.ui.I18n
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

internal fun CustomMedia.backupSettingsToDownload(activity: Activity?, onDone: Runnable?) {
    if (activity == null || activity.isFinishing()) return
    ensureStoragePermissions(activity)
    Thread(
            {
                val dlDir = resolveDownloadFolder()
                val outFile = File(dlDir, SETTINGS_BACKUP_FILENAME)
                var ok = false
                var errMsg: String? = null
                try {
                    val json = buildSettingsBackupJson(activity)
                    val bytes = json.toByteArray(java.nio.charset.StandardCharsets.UTF_8)
                    try {
                        if (!dlDir.exists()) dlDir.mkdirs()
                        FileOutputStream(outFile, false)
                            .use({ fos ->
                                fos.write(bytes)
                                fos.flush()
                            })
                        ok = outFile.exists() && outFile.length() > 0
                    } catch (writeErr: Throwable) {
                        errMsg = writeErr.message
                        // Fallback on Android 10+ Scoped Storage if direct file write to
                        // existing file was blocked
                        if (Build.VERSION.SDK_INT >= 29) {
                            try {
                                val cr = activity.getContentResolver()
                                try {
                                    cr!!.delete(
                                        android.provider.MediaStore.Downloads
                                            .EXTERNAL_CONTENT_URI,
                                        android.provider.MediaStore.MediaColumns.DISPLAY_NAME +
                                            "=?",
                                        arrayOf<String?>(SETTINGS_BACKUP_FILENAME),
                                    )
                                } catch (ignored: Throwable) {}

                                val cv = android.content.ContentValues()
                                cv.put(
                                    android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                                    SETTINGS_BACKUP_FILENAME,
                                )
                                cv.put(
                                    android.provider.MediaStore.MediaColumns.MIME_TYPE,
                                    "application/json",
                                )
                                cv.put(
                                    android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                                    Environment.DIRECTORY_DOWNLOADS,
                                )
                                val uri =
                                    cr!!.insert(
                                        android.provider.MediaStore.Downloads
                                            .EXTERNAL_CONTENT_URI,
                                        cv,
                                    )
                                if (uri != null) {
                                    cr.openOutputStream(uri, "w")!!.use({ os ->
                                        if (os != null) {
                                            os.write(bytes)
                                            os.flush()
                                            ok = true
                                        }
                                    })
                                }
                            } catch (msErr: Throwable) {
                                errMsg = msErr.message
                            }
                        }
                    }
                } catch (e: Throwable) {
                    errMsg = e.message
                }

                val success = ok
                val finalPath =
                    "Download/" +
                        SETTINGS_BACKUP_FILENAME +
                        "\n(" +
                        outFile.getAbsolutePath() +
                        ")"
                val finalErr = errMsg
                activity.runOnUiThread({
                    if (activity.isFinishing()) return@runOnUiThread
                    if (onDone != null) onDone.run()
                    if (success) {
                        AlertDialog.Builder(
                                activity,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(activity, R.string.text_settings_backed_up)
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    activity,
                                    R.string
                                        .message_your_current_tvos_launcher_settings_have_been_sa,
                                    finalPath,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(activity, R.string.text_ok),
                                null,
                            )!!
                            .show()
                    } else {
                        AlertDialog.Builder(
                                activity,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(activity, R.string.text_backup_failed)
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    activity,
                                    R.string.settings_backup_write_failed,
                                    if (finalErr != null) "\n\n" + finalErr else "",
                                    SETTINGS_BACKUP_FILENAME,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(
                                    activity,
                                    R.string.text_grant_storage_access,
                                ),
                                { d, w ->
                                    if (Build.VERSION.SDK_INT >= 30) {
                                        try {
                                            activity.startActivity(
                                                Intent(
                                                    Settings
                                                        .ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                                    Uri.parse(
                                                        "package:" + activity.getPackageName()!!
                                                    ),
                                                )
                                            )
                                            return@setPositiveButton
                                        } catch (ignored: Throwable) {}
                                    }
                                    ensureStoragePermissions(activity)
                                },
                            )!!
                            .setNegativeButton(
                                I18n.resourceString(activity, R.string.text_cancel),
                                null,
                            )!!
                            .show()
                    }
                })
            },
            "settings-backup",
        )
        .start()
}
