package com.techgenius.tvoslauncher.present

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.techgenius.tvoslauncher.present.Model.Slide
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.ArrayList
import java.util.Locale
import java.util.UUID

/**
 * Media library and the single "Default" playlist (port of SignageRepository.kt /
 * SignageDatabase.kt). Same schema (signage.db: media, playlists) and storage
 * (files/media/&lt;uuid&gt;.&lt;ext&gt;).
 */
class Repo(c: Context) {

    private val db: Db?
    private val mediaDir: File?
    private val context: Context?

    init {
        context = c.getApplicationContext()
        db = Db(context)
        mediaDir = File(c.getFilesDir(), "media")
        mediaDir.mkdirs()
        playlist()
    }

    // ------------------------------------------------------------------ media

    @Synchronized
    fun listMedia(): List<Model.Media?> {
        val out = ArrayList<Model.Media?>()
        db!!
            .getReadableDatabase()!!
            .query("media", null, null, null, null, null, "created_at DESC")
            .use({ c -> while (c.moveToNext()) out.add(media(c)) })
        return out
    }

    @Synchronized
    fun getMedia(id: String?): Model.Media? {
        if (id == null) return null
        db!!
            .getReadableDatabase()!!
            .query("media", null, "id = ?", arrayOf<String?>(id), null, null, null, "1")
            .use({ c ->
                return if (c.moveToFirst()) media(c) else null
            })
    }

    fun file(m: Model.Media): File {
        return File(mediaDir, m.fileName!!)
    }

    /**
     * Stores an upload. `src` is moved when possible (uploads are streamed to a temp file first).
     */
    @Synchronized
    @Throws(IOException::class)
    fun saveUpload(src: File, originalName: String?, mimeType: String?): Model.Media {
        val id = UUID.randomUUID()!!.toString()
        val display = sanitizeDisplayName(originalName)
        val fileName = storedFileName(id, display)
        val dest = File(mediaDir, fileName!!)
        if (!src.renameTo(dest)) {
            java.io
                .FileInputStream(src)
                .use({ `in` ->
                    FileOutputStream(dest)
                        .use({ out ->
                            val buf = ByteArray(64 * 1024)
                            var n: Int
                            while (`in`.read(buf).also { n = it } > 0) out.write(buf, 0, n)
                        })
                })
            src.delete()
        }
        val m = Model.Media()
        m.id = id
        m.fileName = fileName
        m.displayName = display
        m.mimeType =
            if (mimeType == null || mimeType.trim({ it <= ' ' }).isEmpty()) guessMime(display)
            else mimeType
        m.sizeBytes = dest.length()
        m.createdAt = System.currentTimeMillis()
        val v = ContentValues()
        v.put("id", m.id)
        v.put("file_name", m.fileName)
        v.put("display_name", m.displayName)
        v.put("mime_type", m.mimeType)
        v.put("size_bytes", m.sizeBytes)
        v.put("created_at", m.createdAt)
        db!!.getWritableDatabase()!!.insertOrThrow("media", null, v)
        return m
    }

    /** Deletes a file and any slides that use it. */
    @Synchronized
    fun deleteMedia(id: String?): Boolean {
        val m = getMedia(id)
        if (m == null) return false
        val p = playlist()
        val keep = ArrayList<Model.Slide?>()
        for (s in p!!.slides) if (id != s!!.mediaId) keep.add(s)
        val w = db!!.getWritableDatabase()
        w!!.beginTransaction()
        try {
            w.delete("media", "id = ?", arrayOf<String?>(id))
            if (keep.size != p.slides.size) {
                p.slides = Model.normalized(keep)
                p.updatedAt = System.currentTimeMillis()
                w.update("playlists", values(p), "id = ?", arrayOf<String?>(p.id))
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        file(m).delete()
        return true
    }

    // ------------------------------------------------------------------ playlist

    /** The single playlist, created (or migrated) on demand. */
    @Synchronized
    fun playlist(): Model.Playlist? {
        val all = ArrayList<Model.Playlist?>()
        db!!
            .getReadableDatabase()!!
            .query("playlists", null, null, null, null, null, "active DESC, updated_at DESC")
            .use({ c -> while (c.moveToNext()) all.add(playlist(c)) })
        if (
            all.size == 1 &&
                PLAYLIST_ID == all.get(0)!!.id &&
                PLAYLIST_NAME == all.get(0)!!.name &&
                all.get(0)!!.active
        ) {
            return all.get(0)
        }
        var sel: Model.Playlist? = null
        for (p in all) if (p!!.active) {
            sel = p
            break
        }
        if (sel == null && !all.isEmpty()) sel = all.get(0)
        val now = System.currentTimeMillis()
        val r = Model.Playlist()
        r.id = PLAYLIST_ID
        r.name = PLAYLIST_NAME
        r.slides = Model.normalized(if (sel == null) ArrayList<Model.Slide?>() else sel.slides)
        r.createdAt = if (sel == null) now else sel.createdAt
        r.updatedAt = now
        r.active = true
        val w = db.getWritableDatabase()
        w!!.beginTransaction()
        try {
            w.delete("playlists", null, null)
            w.insertOrThrow("playlists", null, values(r))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return r
    }

    @Synchronized
    fun savePlaylist(slides: List<Model.Slide?>?): Model.Playlist {
        val p = playlist()
        val norm = Model.normalized(slides)
        val errors = Model.validate(context, false, PLAYLIST_NAME, norm)
        if (!errors.isEmpty())
            throw IllegalArgumentException(android.text.TextUtils.join("; ", errors))
        p!!.name = PLAYLIST_NAME
        p.slides = norm
        p.updatedAt = System.currentTimeMillis()
        p.active = true
        db!!
            .getWritableDatabase()!!
            .update("playlists", values(p), "id = ?", arrayOf<String?>(p.id))
        return p
    }

    class Db(c: Context?) : SQLiteOpenHelper(c, "signage.db", null, 1) {

        public override fun onCreate(d: SQLiteDatabase) {
            d.execSQL(
                ("CREATE TABLE media (id TEXT PRIMARY KEY NOT NULL, file_name TEXT NOT NULL, " +
                    "display_name TEXT NOT NULL, mime_type TEXT NOT NULL, size_bytes INTEGER NOT NULL, created_at INTEGER NOT NULL)")
            )
            d.execSQL(
                ("CREATE TABLE playlists (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, slides_json TEXT NOT NULL, " +
                    "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, active INTEGER NOT NULL DEFAULT 0)")
            )
            d.execSQL("CREATE INDEX idx_playlists_active ON playlists(active)")
        }

        public override fun onUpgrade(d: SQLiteDatabase?, oldV: Int, newV: Int) {
            if (oldV < 1) onCreate(d!!)
        }
    }

    companion object {
        val PLAYLIST_ID = "default"
        val PLAYLIST_NAME = "Default"

        // ------------------------------------------------------------------ mapping

        private fun values(p: Model.Playlist): ContentValues {
            val v = ContentValues()
            v.put("id", p.id)
            v.put("name", p.name)
            v.put("slides_json", Model.slidesToJson(p.slides))
            v.put("created_at", p.createdAt)
            v.put("updated_at", p.updatedAt)
            v.put("active", if (p.active) 1 else 0)
            return v
        }

        private fun media(c: Cursor): Model.Media {
            val m = Model.Media()
            m.id = c.getString(c.getColumnIndexOrThrow("id"))
            m.fileName = c.getString(c.getColumnIndexOrThrow("file_name"))
            m.displayName = c.getString(c.getColumnIndexOrThrow("display_name"))
            m.mimeType = c.getString(c.getColumnIndexOrThrow("mime_type"))
            m.sizeBytes = c.getLong(c.getColumnIndexOrThrow("size_bytes"))
            m.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
            return m
        }

        private fun playlist(c: Cursor): Model.Playlist {
            val p = Model.Playlist()
            p.id = c.getString(c.getColumnIndexOrThrow("id"))
            p.name = c.getString(c.getColumnIndexOrThrow("name"))
            p.slides = Model.slidesFromJson(c.getString(c.getColumnIndexOrThrow("slides_json")))
            p.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
            p.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
            p.active = c.getInt(c.getColumnIndexOrThrow("active")) == 1
            return p
        }

        fun sanitizeDisplayName(original: String?): String {
            var raw: String? = if (original == null) "" else original
            raw = raw!!.substring(raw.lastIndexOf('/') + 1)
            raw = raw.substring(raw.lastIndexOf('\\') + 1)
            val s = raw.replace(("[^A-Za-z0-9._ -]").toRegex(), "_").trim({ it <= ' ' })
            return if (s.isEmpty()) "upload" else s
        }

        fun storedFileName(id: String?, display: String): String? {
            val dot = display.lastIndexOf('.')
            var ext: String? = if (dot < 0) "" else display.substring(dot + 1)
            if (ext!!.length < 1 || ext.length > 12) return id
            ext = ext.replace(("[^A-Za-z0-9]").toRegex(), "")
            return if (ext.isEmpty()) id else id + "." + ext
        }

        fun guessMime(name: String?): String {
            when (Model.extension(name)) {
                "jpg",
                "jpeg" -> return "image/jpeg"
                "png" -> return "image/png"
                "gif" -> return "image/gif"
                "webp" -> return "image/webp"
                "mp4",
                "m4v" -> return "video/mp4"
                "webm" -> return "video/webm"
                "mkv" -> return "video/x-matroska"
                "mov" -> return "video/quicktime"
                "3gp",
                "3gpp" -> return "video/3gpp"
                "avi" -> return "video/x-msvideo"
                else -> return "application/octet-stream"
            }
        }

        private fun lower(s: String): String {
            return s.toLowerCase(Locale.US)
        }
    }
}
