package com.techgenius.tvoslauncher.present

import android.content.Context
import android.content.res.Configuration
import com.techgenius.tvoslauncher.I18n
import com.techgenius.tvoslauncher.R
import java.util.ArrayList
import java.util.Collections
import java.util.HashSet
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Presentation data model, ported from pb-marketer-tv (Models.kt, JsonCodecs.kt, PlaylistRules.kt).
 * Wire format and validation are unchanged so existing behaviour is preserved.
 */
object Model {

    val DEFAULT_IMAGE_DURATION_SEC = 10
    val DEFAULT_WEBPAGE_DURATION_SEC = 20
    val DEFAULT_VIDEO_DURATION_SEC = 0
    val DEFAULT_WEBPAGE_SCROLL_PAUSE_SEC = 5
    val DEFAULT_WEBPAGE_SCROLL_SPEED_PX_PER_SEC = 40

    val IMAGE = "image"
    val VIDEO = "video"
    val WEBPAGE = "webpage"
    val CONTAIN = "contain"
    val COVER = "cover"
    val FILL = "fill"

    class Slide {
        var id: String? = UUID.randomUUID()!!.toString()
        var type: String? = null
        var durationSec: Int = 0
        var mediaId: String? = null
        var url: String? = null
        var fitMode: String? = CONTAIN
        var muted = true
        var loop = false
        var webpageAutoScroll = true
        var webpageScrollSpeedPxPerSec = DEFAULT_WEBPAGE_SCROLL_SPEED_PX_PER_SEC
        var webpageScrollPauseSec = DEFAULT_WEBPAGE_SCROLL_PAUSE_SEC
        var enabled = true
        var order = 0

        @Throws(JSONException::class)
        fun toJson(): JSONObject {
            return JSONObject()
                .put("id", id)
                .put("type", type)
                .put("durationSec", durationSec)
                .put("mediaId", if (mediaId == null) JSONObject.NULL else mediaId)
                .put("url", if (url == null) JSONObject.NULL else url)
                .put("fitMode", fitMode)
                .put("muted", muted)
                .put("loop", loop)
                .put("webpageAutoScroll", webpageAutoScroll)
                .put("webpageScrollSpeedPxPerSec", webpageScrollSpeedPxPerSec)
                .put("webpageScrollPauseSec", webpageScrollPauseSec)
                .put("enabled", enabled)
                .put("order", order)
        }

        companion object {

            fun fromJson(json: JSONObject, fallbackOrder: Int): Slide {
                val type = typeFromWire(json.optString("type"))
                if (type == null) throw IllegalArgumentException("Slide type is required")
                val defaultDuration =
                    if (IMAGE == type) DEFAULT_IMAGE_DURATION_SEC
                    else if (VIDEO == type) DEFAULT_VIDEO_DURATION_SEC
                    else DEFAULT_WEBPAGE_DURATION_SEC
                val s = Slide()
                val id = json.optString("id")
                if (!id.trim({ it <= ' ' }).isEmpty()) s.id = id
                s.type = type
                s.durationSec = json.optInt("durationSec", defaultDuration)
                s.mediaId = optNullableString(json, "mediaId")
                s.url = optNullableString(json, "url")
                s.fitMode = fitFromWire(json.optString("fitMode"))
                s.muted = json.optBoolean("muted", true)
                s.loop = json.optBoolean("loop", false)
                s.webpageAutoScroll = json.optBoolean("webpageAutoScroll", true)
                s.webpageScrollSpeedPxPerSec =
                    json.optInt(
                        "webpageScrollSpeedPxPerSec",
                        DEFAULT_WEBPAGE_SCROLL_SPEED_PX_PER_SEC,
                    )
                s.webpageScrollPauseSec =
                    json.optInt("webpageScrollPauseSec", DEFAULT_WEBPAGE_SCROLL_PAUSE_SEC)
                s.enabled = json.optBoolean("enabled", true)
                s.order = json.optInt("order", fallbackOrder)
                return s
            }
        }
    }

    class Media {
        var id: String? = null
        var fileName: String? = null
        var displayName: String? = null
        var mimeType: String? = null
        var sizeBytes: Long = 0
        var createdAt: Long = 0

        @Throws(JSONException::class)
        fun toJson(): JSONObject {
            return JSONObject()
                .put("id", id)
                .put("fileName", fileName)
                .put("displayName", displayName)
                .put("mimeType", mimeType)
                .put("sizeBytes", sizeBytes)
                .put("createdAt", createdAt)
        }

        /** "image", "video" or "" from MIME type, falling back to the extension. */
        fun kind(): String {
            if (mimeType != null && mimeType!!.startsWith("image/")) return IMAGE
            if (mimeType != null && mimeType!!.startsWith("video/")) return VIDEO
            val ext = extension(if (displayName != null) displayName else fileName)
            when (ext) {
                "jpg",
                "jpeg",
                "png",
                "gif",
                "webp" -> return IMAGE
                "mp4",
                "m4v",
                "webm",
                "mkv",
                "mov",
                "3gp",
                "3gpp",
                "avi" -> return VIDEO
                else -> return ""
            }
        }
    }

    class Playlist {
        var id: String? = null
        var name: String? = null
        var slides: List<Slide?> = ArrayList<Slide?>()
        var createdAt: Long = 0
        var updatedAt: Long = 0
        var active: Boolean = false

        @Throws(JSONException::class)
        fun toJson(): JSONObject {
            val a = JSONArray()
            for (s in sortedByOrder(slides)) a.put(s!!.toJson())
            return JSONObject()
                .put("id", id)
                .put("name", name)
                .put("slides", a)
                .put("createdAt", createdAt)
                .put("updatedAt", updatedAt)
                .put("active", active)
        }
    }

    /** What the TV player is doing, for the browser's Now Playing bar. */
    class Status {
        var available = true
        var state: String? = "idle"
        var playlistId: String? = null
        var playlistName: String? = null
        var slideId: String? = null
        var slideType: String? = null
        var mediaName: String? = null
        var url: String? = null
        var error: String? = null
        var slideIndex = -1
        var slideCount = 0

        fun copy(): Status {
            val s = Status()
            s.available = available
            s.state = state
            s.playlistId = playlistId
            s.playlistName = playlistName
            s.slideId = slideId
            s.slideType = slideType
            s.mediaName = mediaName
            s.url = url
            s.error = error
            s.slideIndex = slideIndex
            s.slideCount = slideCount
            return s
        }

        @Throws(JSONException::class)
        fun toJson(): JSONObject {
            return JSONObject()
                .put("available", available)
                .put("state", state)
                .put("playlistId", nul(playlistId))
                .put("playlistName", nul(playlistName))
                .put("slideId", nul(slideId))
                .put("slideIndex", slideIndex)
                .put("slideCount", slideCount)
                .put("slideType", nul(slideType))
                .put("mediaName", nul(mediaName))
                .put("url", nul(url))
                .put("error", nul(error))
        }
    }

    // ------------------------------------------------------------------ codecs

    fun slidesToJson(slides: List<Slide?>?): String {
        val a = JSONArray()
        try {
            for (s in sortedByOrder(slides)) a.put(s!!.toJson())
        } catch (e: JSONException) {
            throw IllegalStateException(e)
        }

        return a.toString()
    }

    fun slidesFromJson(value: String?): List<Slide?> {
        val out = ArrayList<Slide?>()
        if (value == null || value.trim({ it <= ' ' }).isEmpty()) return out
        try {
            val a = JSONArray(value)
            for (i in 0 until a.length()) out.add(Slide.fromJson(a.getJSONObject(i)!!, i))
        } catch (e: JSONException) {
            throw IllegalArgumentException(e)
        }

        return sortedByOrder(out)
    }

    /** Body of PUT /api/playlist: {name, slides[]} with order re-indexed by position. */
    fun slidesFromRequest(json: JSONObject): List<Slide?> {
        val a = json.optJSONArray("slides")
        val out = ArrayList<Slide?>()
        if (a == null) return out
        for (i in 0 until a.length()) {
            val s =
                Slide.fromJson(
                    if (a.optJSONObject(i) == null) JSONObject() else a.optJSONObject(i),
                    i,
                )
            s.order = i
            out.add(s)
        }
        return out
    }

    // ------------------------------------------------------------------ rules

    /** Playlist rules. Web messages use the launcher's language; internal errors remain English. */
    fun validate(
        c: Context?,
        localized: Boolean,
        name: String?,
        slides: List<Slide?>?,
    ): List<String?> {
        var c = c
        if (!localized) {
            val configuration = Configuration(c!!.getResources()!!.getConfiguration())
            configuration.setLocale(Locale.US)
            c = c.createConfigurationContext(configuration)
        }
        val errors = ArrayList<String?>()
        val trimmed = if (name == null) "" else name.trim({ it <= ' ' })
        if (trimmed.isEmpty())
            errors.add(message(c, localized, R.string.presentation_name_required))
        if (trimmed.length > 80)
            errors.add(message(c, localized, R.string.presentation_name_too_long))
        val ids = HashSet<String?>()
        for (i in slides!!.indices) {
            val s = slides.get(i)
            val n = i + 1
            if (!ids.add(s!!.id))
                errors.add(fmt(c, localized, R.string.presentation_duplicate_id, n))
            if (VIDEO != s.type && (s.durationSec < 1 || s.durationSec > 86400)) {
                errors.add(fmt(c, localized, R.string.presentation_invalid_duration, n))
            }
            if (s.order < 0) errors.add(fmt(c, localized, R.string.presentation_negative_order, n))
            if (IMAGE == s.type || VIDEO == s.type) {
                if (s.mediaId == null || s.mediaId!!.trim({ it <= ' ' }).isEmpty())
                    errors.add(fmt(c, localized, R.string.presentation_media_required, n))
            } else {
                val url = if (s.url == null) "" else s.url
                if (!url!!.startsWith("http://") && !url.startsWith("https://")) {
                    errors.add(fmt(c, localized, R.string.presentation_invalid_url, n))
                }
                if (s.webpageScrollSpeedPxPerSec < 5 || s.webpageScrollSpeedPxPerSec > 1000) {
                    errors.add(fmt(c, localized, R.string.presentation_invalid_scroll_speed, n))
                }
                if (s.webpageScrollPauseSec < 0 || s.webpageScrollPauseSec > 300) {
                    errors.add(fmt(c, localized, R.string.presentation_invalid_wait, n))
                }
            }
        }
        return errors
    }

    private fun message(c: Context?, localized: Boolean, resourceId: Int): String? {
        return if (localized) I18n.resourceString(c, resourceId) else c!!.getString(resourceId)
    }

    private fun fmt(c: Context?, localized: Boolean, resourceId: Int, n: Int): String {
        return String.format(Locale.US, message(c, localized, resourceId)!!, n)
    }

    fun normalized(slides: List<Slide?>?): List<Slide?> {
        val out = sortedByOrder(slides)
        for (i in out.indices) out.get(i)!!.order = i
        return out
    }

    // ------------------------------------------------------------------ helpers

    fun sortedByOrder(slides: List<Slide?>?): List<Slide?> {
        val out = ArrayList<Slide?>(slides!!)
        Collections.sort<Slide?>(out, { a, b -> Integer.compare(a!!.order, b!!.order) })
        return out
    }

    fun typeFromWire(v: String?): String? {
        if (v == null) return null
        val t = v.trim({ it <= ' ' }).toLowerCase(Locale.US)
        return if (IMAGE == t || VIDEO == t || WEBPAGE == t) t else null
    }

    fun fitFromWire(v: String?): String {
        val t = if (v == null) "" else v.trim({ it <= ' ' }).toLowerCase(Locale.US)
        return if (COVER == t || FILL == t) t else CONTAIN
    }

    fun optNullableString(json: JSONObject, name: String?): String? {
        if (!json.has(name) || json.isNull(name)) return null
        val s = json.optString(name)
        return if (s.trim({ it <= ' ' }).isEmpty()) null else s
    }

    fun extension(name: String?): String {
        if (name == null) return ""
        val dot = name.lastIndexOf('.')
        return if (dot < 0) "" else name.substring(dot + 1).toLowerCase(Locale.US)
    }

    fun nul(o: Any?): Any {
        return if (o == null) JSONObject.NULL else o
    }
}
