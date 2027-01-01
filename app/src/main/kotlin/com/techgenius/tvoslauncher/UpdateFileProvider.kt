package com.techgenius.tvoslauncher

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.techgenius.tvoslauncher.update.getUpdatesFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.ArrayList

/**
 * Minimal, zero-dependency, read-only ContentProvider that exposes only downloaded
 * tvOS-Launcher-*.apk update files to Android's system PackageInstaller via content:// URIs.
 */
class UpdateFileProvider : ContentProvider() {

    public override fun onCreate(): Boolean {
        return true
    }

    public override fun getType(uri: Uri): String? {
        return if (resolveSafeApk(uri) != null) APK_MIME else null
    }

    public override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val file = resolveSafeApk(uri)
        val cols =
            if ((projection != null && projection.size > 0)) projection
            else arrayOf<String?>(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, if (file != null) 1 else 0)
        if (file == null) {
            return cursor
        }
        val row = arrayOfNulls<Any?>(cols.size)
        for (i in cols.indices) {
            val col = cols[i]
            if (OpenableColumns.DISPLAY_NAME == col) {
                row[i] = file.getName()
            } else if (OpenableColumns.SIZE == col) {
                row[i] = file.length()
            } else if ("mime_type" == col) {
                row[i] = APK_MIME
            } else {
                row[i] = null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    @Throws(FileNotFoundException::class)
    public override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if ("r" != mode) {
            throw SecurityException("UpdateFileProvider is read-only")
        }
        val file = resolveSafeApk(uri)
        if (file == null || !file.isFile()) {
            throw FileNotFoundException("Update APK not found for " + uri)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    public override fun insert(uri: Uri, values: ContentValues?): Uri? {
        throw UnsupportedOperationException("Read-only provider")
    }

    public override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int {
        throw UnsupportedOperationException("Read-only provider")
    }

    public override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int {
        throw UnsupportedOperationException("Read-only provider")
    }

    private fun resolveSafeApk(uri: Uri?): File? {
        if (uri == null || AUTHORITY != uri.getAuthority()) {
            return null
        }
        val segs = uri.getPathSegments()
        if (segs == null || segs.size != 1) {
            return null
        }
        val name = segs.get(0)
        if (
            name == null ||
                name.isEmpty() ||
                name.contains("..") ||
                name.contains("/") ||
                name.contains("\\")
        ) {
            return null
        }
        if (!name.matches(("tvOS-Launcher-[A-Za-z0-9._-]+\\.apk").toRegex())) {
            return null
        }
        val ctx = getContext()
        if (ctx == null) {
            return null
        }
        val dirs = ArrayList<File?>()
        try {
            dirs.add(AppUpdater.getUpdatesFolder(ctx))
        } catch (ignored: Throwable) {}

        dirs.add(File("/storage/emulated/0/Download/tvOSLauncherUpdates"))
        try {
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (dl != null) dirs.add(File(dl, "tvOSLauncherUpdates"))
        } catch (ignored: Throwable) {}

        try {
            val extCache = ctx.getExternalCacheDir()
            if (extCache != null) dirs.add(File(extCache, "tvOSLauncherUpdates"))
        } catch (ignored: Throwable) {}

        dirs.add(File(ctx.getCacheDir(), "tvOSLauncherUpdates"))

        for (dir in dirs) {
            if (dir == null || !dir.isDirectory()) continue
            val candidate = File(dir, name)
            if (!candidate.isFile()) continue
            try {
                val dirCanon = dir.getCanonicalPath()
                val fileCanon = candidate.getCanonicalPath()
                if (fileCanon.startsWith(dirCanon + File.separator)) {
                    return candidate
                }
            } catch (ignored: IOException) {}
        }
        return null
    }

    companion object {
        val AUTHORITY = "com.techgenius.tvoslauncher.updateprovider"
        val APK_MIME = "application/vnd.android.package-archive"

        fun getUriForApk(apkFile: File): Uri? {
            return Uri.Builder()
                .scheme("content")!!
                .authority(AUTHORITY)!!
                .appendPath(apkFile.getName())!!
                .build()
        }
    }
}
