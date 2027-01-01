package com.techgenius.tvoslauncher.scene

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.view.View
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.fetchNextRedditWallpaperAsync
import com.techgenius.tvoslauncher.wallpaper.getCustomLockTimestamp
import com.techgenius.tvoslauncher.wallpaper.getCustomLockWallpaper
import com.techgenius.tvoslauncher.wallpaper.getCustomSceneForeground
import com.techgenius.tvoslauncher.wallpaper.getCustomSceneForegroundTimestamp
import com.techgenius.tvoslauncher.wallpaper.getCustomSceneWallpaper
import com.techgenius.tvoslauncher.wallpaper.getNextShuffledFolderBitmap
import com.techgenius.tvoslauncher.wallpaper.getPreferredWallpaperBounds
import com.techgenius.tvoslauncher.wallpaper.getRedditIntervalMinutes
import com.techgenius.tvoslauncher.wallpaper.getRedditWallpaperBitmap
import com.techgenius.tvoslauncher.wallpaper.getRedditWallpaperTimestamp
import com.techgenius.tvoslauncher.wallpaper.isMaxResolutionWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.prefs
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.HashMap
import java.util.Locale

/**
 * Multi-layer Scene View that renders the active scene (and crossfades to the next scene),
 * including background, shade gradients, refractive glass clock, waterline reflection,
 * foreground mountain/tree cutouts, and the date + weather line.
 */
class SceneView(c: Context?) : View(c) {
    internal val handler = Handler(Looper.getMainLooper())
    internal val cache = HashMap<String?, LoadedScene?>()
    internal var activeIds: List<String?> = ArrayList<String?>()
    internal var activeIdx = 0
    internal var currentId: String? = "night"
    internal var prevId: String? = null
    internal var crossfade = 1f
    internal var fadeAnim: ValueAnimator? = null
    internal var listener: OnSceneChangedListener? = null
    internal var advanceGen = 0

    internal var weatherTemp: String? = null
    internal var weatherDesc: String? = null
    internal var weatherCode = -1
    var isLockScreenMode = false
        set(lockMode) {
            if (this.isLockScreenMode != lockMode) {
                field = lockMode
                this.cachedFrameKey = null
                syncSettings()
            }
        }

    var isClassicClockOnlyMode = false
        set(clockOnly) {
            if (this.isClassicClockOnlyMode != clockOnly) {
                field = clockOnly
                this.cachedFrameKey = null
                invalidate()
            }
        }

    internal var lastMaxResSetting = false
    internal var folderFlipCounter = 0

    internal val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    internal val crossfadePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    internal val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val clockFillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    internal val clockWetPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    internal val clockFrostPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    internal val clockStrokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    internal val clockShadowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    internal val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    internal val greetPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    internal val srcRect = Rect()
    internal val fullDstRect = Rect()
    internal val digitBounds = Rect()
    internal val dstRect = RectF()
    internal val shaderMatrix = Matrix()

    internal var lastNotifiedBg: Bitmap? = null
    internal var cachedFrameBmp: Bitmap? = null
    internal var cachedFrameKey: String? = null
    internal var nextFrameBmp: Bitmap? = null
    internal var nextFrameKey: String? = null
    internal var lastTickSignature: String? = null

    internal val rotateTick =
        object : Runnable {
            public override fun run() {
                advanceScene()
            }
        }

    internal val clockTick =
        object : Runnable {
            public override fun run() {
                val ctx = getContext()
                val sig = formatTime(ctx) + "|" + buildGreeting(ctx)
                if (sig != lastTickSignature) {
                    lastTickSignature = sig
                    invalidate()
                }
                val now = System.currentTimeMillis()
                val delay = 15000L - (now % 15000L)
                handler.postDelayed(this, Math.max(1000L, delay))
            }
        }

    internal var classicWallBmp: Bitmap? = null

    val currentBgBitmap: Bitmap?
        get() {
            val ls = ensureLoaded(currentId)
            return if (ls != null) ls.bg else null
        }

    internal val duoClockPath = android.graphics.Path()
    internal val duoSubPath = android.graphics.Path()
    internal val duoCharPath = android.graphics.Path()
    internal val duoScaleMatrix = Matrix()

    fun interface OnSceneChangedListener {
        fun onSceneChanged(currentBgBitmap: Bitmap?)
    }

    internal class LoadedScene(val spec: Scenes.Spec?) {
        var customTs: Long = 0
        var customFgTs: Long = 0
        var ownsBg = true
        var ownsFg = true
        var bg: Bitmap? = null
        var fg: Bitmap? = null
        var glassBaked: Bitmap? = null
        var glassWetBaked: Bitmap? = null
        var glassShader: BitmapShader? = null
        var glassWetShader: BitmapShader? = null
        /**
         * Clock uses the same Liquid Glass look as the dock / cards (custom, classic, reddit,
         * folder walls).
         */
        var dockGlass: Boolean = false
        /** Average luminance behind the clock region (0..1). */
        var clockLum = 0.35f

        fun recycle() {
            if (ownsBg && bg != null && !bg!!.isRecycled()) bg!!.recycle()
            if (ownsFg && fg != null && !fg!!.isRecycled()) fg!!.recycle()
            if (glassBaked != null && !glassBaked!!.isRecycled()) glassBaked!!.recycle()
            if (glassWetBaked != null && !glassWetBaked!!.isRecycled())
                glassWetBaked!!.recycle()
            bg = null
            fg = null
            glassBaked = null
            glassWetBaked = null
            glassShader = null
            glassWetShader = null
        }
    }

    init {
        bmpPaint.setDither(true)
        shadePaint.setDither(true)
        lastMaxResSetting = CustomMedia.isMaxResolutionWallpaperEnabled(c)
        clockFillPaint.setStyle(Paint.Style.FILL)
        clockWetPaint.setStyle(Paint.Style.FILL)
        clockFrostPaint.setStyle(Paint.Style.FILL)

        clockStrokePaint.setStyle(Paint.Style.STROKE)
        clockStrokePaint.setStrokeCap(Paint.Cap.ROUND)
        clockStrokePaint.setStrokeJoin(Paint.Join.ROUND)

        clockShadowPaint.setStyle(Paint.Style.FILL)

        val textExtraFlags = Paint.SUBPIXEL_TEXT_FLAG or Paint.DITHER_FLAG
        for (tp in
            arrayOf<TextPaint?>(
                clockFillPaint,
                clockWetPaint,
                clockFrostPaint,
                clockStrokePaint,
                clockShadowPaint,
                datePaint,
                greetPaint,
            )) {
            tp!!.setFlags(tp.getFlags() or textExtraFlags)
        }

        datePaint.setTypeface(Ui.font(c, "semibold"))
        greetPaint.setTypeface(Ui.font(c, "semibold"))
    }

    fun setOnSceneChangedListener(l: OnSceneChangedListener?) {
        this.listener = l
    }

    fun setWeather(temp: String?, desc: String?, code: Int) {
        val changed =
            (this.weatherTemp != temp || this.weatherDesc != desc || this.weatherCode != code)
        this.weatherTemp = temp
        this.weatherDesc = desc
        this.weatherCode = code
        if (changed) invalidate()
    }

    fun setClassicWallpaperBitmap(bmp: Bitmap?) {
        if (this.classicWallBmp != bmp) {
            this.classicWallBmp = bmp
            val old = cache.remove("__classic_wall__")
            if (old != null) old.recycle()
            this.cachedFrameKey = null
            invalidate()
        }
    }

    fun onRedditWallpaperUpdated() {
        val it = cache.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (Scenes.REDDIT_WALLPAPER_ID == Scenes.baseSceneId(e.key)) {
                val ls = e.value
                if (ls != null) ls.recycle()
                it.remove()
            }
        }
        ensureLoaded(currentId)
        notifySceneBackdrop()
        cachedFrameKey = null
        invalidate()
    }

    fun syncSettings() {
        advanceGen++
        val c = getContext()
        val maxRes = CustomMedia.isMaxResolutionWallpaperEnabled(c)
        if (this.lastMaxResSetting != maxRes) {
            this.lastMaxResSetting = maxRes
            for (ls in cache.values) {
                if (ls != null) ls.recycle()
            }
            cache.clear()
            this.cachedFrameKey = null
        }
        val enabled = if (isLockScreenMode) Scenes.getEnabledLockSceneIds(c) else Scenes.getEnabledSceneIds(c)
        activeIds = enabled
        val preferKey = if (isLockScreenMode) "prefer_lock_scene_id" else "prefer_scene_id"
        val prefer = Scenes.prefs(c!!)!!.getString(preferKey, null)
        if (prefer != null) {
            Scenes.prefs(c)!!.edit()!!.remove(preferKey)!!.apply()
            if (activeIds.contains(prefer)) {
                currentId = prefer
                prevId = null
                crossfade = 1f
            }
        }
        val curBase = Scenes.baseSceneId(currentId)
        if (!activeIds.contains(curBase)) {
            currentId = activeIds.get(0)
            activeIdx = 0
            prevId = null
            crossfade = 1f
        } else {
            activeIdx = activeIds.indexOf(curBase)
        }
        if (
            (Scenes.FOLDER_SHUFFLE_ID == Scenes.baseSceneId(currentId) ||
                Scenes.LOCK_FOLDER_SHUFFLE_ID == Scenes.baseSceneId(currentId) ||
                Scenes.REDDIT_WALLPAPER_ID == Scenes.baseSceneId(currentId))
        ) {
            val old = cache.remove(currentId)
            if (old != null) old.recycle()
        }
        ensureLoaded(currentId)
        evictUnusedScenes()
        notifySceneBackdrop()
        scheduleNextRotation()
        invalidate()
    }

    internal fun evictUnusedScenes() {
        val it = cache.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val k = e.key
            if (k != currentId && k != prevId) {
                val ls = e.value
                if (ls != null) ls.recycle()
                it.remove()
            }
        }
    }

    fun releaseCache() {
        stop()
        for (ls in cache.values) {
            if (ls != null) ls.recycle()
        }
        cache.clear()
        if (cachedFrameBmp != null && !cachedFrameBmp!!.isRecycled()) {
            cachedFrameBmp!!.recycle()
        }
        cachedFrameBmp = null
        cachedFrameKey = null
        if (nextFrameBmp != null && !nextFrameBmp!!.isRecycled()) {
            nextFrameBmp!!.recycle()
        }
        nextFrameBmp = null
        nextFrameKey = null
        lastNotifiedBg = null
    }

    internal fun notifySceneBackdrop() {
        if (listener != null) {
            val ls = ensureLoaded(currentId)
            if (ls != null && ls.bg != null && ls.bg != lastNotifiedBg) {
                lastNotifiedBg = ls.bg
                listener!!.onSceneChanged(ls.bg)
            }
        }
    }

    fun start() {
        handler.removeCallbacks(clockTick)
        handler.post(clockTick)
        scheduleNextRotation()
    }

    fun stop() {
        advanceGen++
        handler.removeCallbacks(clockTick)
        handler.removeCallbacks(rotateTick)
        if (fadeAnim != null) fadeAnim!!.cancel()
        if (nextFrameBmp != null && !nextFrameBmp!!.isRecycled()) {
            nextFrameBmp!!.recycle()
        }
        nextFrameBmp = null
        nextFrameKey = null
        if (prevId != null) {
            prevId = null
            crossfade = 1f
            evictUnusedScenes()
        }
    }

    internal fun canRotate(): Boolean {
        if (isClassicClockOnlyMode) return false
        if (activeIds.size > 1) return true
        for (id in activeIds) {
            val b = Scenes.baseSceneId(id)
            if (
                Scenes.FOLDER_SHUFFLE_ID == b ||
                    Scenes.LOCK_FOLDER_SHUFFLE_ID == b ||
                    Scenes.REDDIT_WALLPAPER_ID == b
            ) {
                return true
            }
        }
        return false
    }

    internal fun scheduleNextRotation() {
        handler.removeCallbacks(rotateTick)
        if (canRotate()) {
            var delayMs = Scenes.getStaySeconds(getContext()) * 1000L
            if (Scenes.REDDIT_WALLPAPER_ID == Scenes.baseSceneId(currentId)) {
                val mins =
                    CustomMedia.getRedditIntervalMinutes(getContext(), CustomMedia.SCOPE_SCENE)
                delayMs = Math.max(60_000L, mins * 60_000L)
            }
            handler.postDelayed(rotateTick, delayMs)
        }
    }

    fun advanceScene() {
        if (!canRotate()) return
        val gen = ++advanceGen
        activeIdx = (activeIdx + 1) % activeIds.size
        val nextBase = activeIds.get(activeIdx)
        if (Scenes.REDDIT_WALLPAPER_ID == nextBase) {
            CustomMedia.fetchNextRedditWallpaperAsync(
                getContext(),
                CustomMedia.SCOPE_SCENE,
                {
                    if (gen != advanceGen || !isAttachedToWindow())
                        return@fetchNextRedditWallpaperAsync
                    folderFlipCounter = (folderFlipCounter + 1) % 2
                    prepareAndCrossfade(Scenes.REDDIT_WALLPAPER_ID + "#" + folderFlipCounter, gen)
                },
            )
            scheduleNextRotation()
            return
        }
        val nextId: String?
        if (Scenes.FOLDER_SHUFFLE_ID == nextBase || Scenes.LOCK_FOLDER_SHUFFLE_ID == nextBase) {
            folderFlipCounter = (folderFlipCounter + 1) % 2
            nextId = nextBase + "#" + folderFlipCounter
            val stale = cache.remove(nextId)
            if (stale != null) stale.recycle()
        } else {
            nextId = nextBase
        }
        prepareAndCrossfade(nextId, gen)
        scheduleNextRotation()
    }

    internal fun prepareAndCrossfade(targetId: String?, gen: Int) {
        val w = getWidth()
        val h = getHeight()
        val ctx = getContext()!!.getApplicationContext()
        val maxRes = CustomMedia.isMaxResolutionWallpaperEnabled(ctx)
        val maxDimW = if (maxRes) 4096 else 1920
        val maxDimH = if (maxRes) 4096 else 1080
        val fw = Math.max(1, Math.min(if (w > 0) w else 1920, maxDimW))
        val fh = Math.max(1, Math.min(if (h > 0) h else 1080, maxDimH))
        SCENE_IO.execute({
            if (gen != advanceGen) return@execute
            val nextLs = loadSceneForId(ctx, targetId)
            if (gen != advanceGen || nextLs.bg == null) return@execute
            val targetKey = buildFrameKey(ctx, targetId, fw, fh)
            val cfg = frameBitmapConfig()
            val rendered = Bitmap.createBitmap(fw, fh, cfg)
            drawScene(Canvas(rendered), nextLs, fw, fh, 1f)
            handler.post({
                if (gen != advanceGen || !isAttachedToWindow()) {
                    if (!rendered.isRecycled()) rendered.recycle()
                    if (!cache.containsValue(nextLs)) nextLs.recycle()
                    return@post
                }
                cache.put(targetId, nextLs)
                prevId = currentId
                currentId = targetId
                if (nextFrameBmp != null && !nextFrameBmp!!.isRecycled()) {
                    nextFrameBmp!!.recycle()
                }
                nextFrameBmp = rendered
                nextFrameKey = targetKey
                notifySceneBackdrop()

                if (cachedFrameBmp == null || cachedFrameBmp!!.isRecycled()) {
                    cachedFrameBmp = nextFrameBmp
                    cachedFrameKey = nextFrameKey
                    nextFrameBmp = null
                    nextFrameKey = null
                    prevId = null
                    crossfade = 1f
                    evictUnusedScenes()
                    invalidate()
                    return@post
                }

                if (fadeAnim != null) fadeAnim!!.cancel()
                crossfade = 0f
                fadeAnim = ValueAnimator.ofFloat(0f, 1f)
                fadeAnim!!.setDuration(1200L)
                fadeAnim!!.addUpdateListener({ a ->
                    crossfade = (a.getAnimatedValue() as Float?)!!
                    if (crossfade >= 1f) {
                        if (cachedFrameBmp != null && !cachedFrameBmp!!.isRecycled()) {
                            cachedFrameBmp!!.recycle()
                        }
                        cachedFrameBmp = nextFrameBmp
                        cachedFrameKey = nextFrameKey
                        nextFrameBmp = null
                        nextFrameKey = null
                        prevId = null
                        evictUnusedScenes()
                    }
                    invalidate()
                })
                fadeAnim!!.start()
            })
        })
    }

    internal fun loadSceneForId(c: Context?, id: String?): LoadedScene {
        val base = Scenes.baseSceneId(id)
        val wb = CustomMedia.getPreferredWallpaperBounds(c)
        val reqW = wb[0]
        val reqH = wb[1]
        val cSlot = Scenes.customSlotFromId(base)
        if (cSlot > 0) {
            val ts = CustomMedia.getCustomSceneTimestamp(c, cSlot)
            val fgTs = CustomMedia.getCustomSceneForegroundTimestamp(c, cSlot)
            val ls = LoadedScene(Scenes.byId(base))
            ls.customTs = ts
            ls.customFgTs = fgTs
            ls.ownsBg = false
            ls.ownsFg = false
            ls.bg = CustomMedia.getCustomSceneWallpaper(c, cSlot, reqW, reqH)
            if (ls.bg == null) {
                ls.ownsBg = true
                ls.bg = Scenes.loadAssetBitmap(c, Scenes.ALL[0]!!.bgAsset, reqW, reqH)
            }
            ls.fg = CustomMedia.getCustomSceneForeground(c, cSlot, reqW, reqH)
            bakeLoadedGlassFromBg(ls, false)
            return ls
        }
        if (Scenes.REDDIT_WALLPAPER_ID == base) {
            val rBmp =
                CustomMedia.getRedditWallpaperBitmap(c, CustomMedia.SCOPE_SCENE, reqW, reqH)
            val rTs = CustomMedia.getRedditWallpaperTimestamp(c, CustomMedia.SCOPE_SCENE)
            val ls = LoadedScene(Scenes.REDDIT_WALLPAPER_SPEC)
            if (rBmp != null && !rBmp.isRecycled()) {
                ls.customTs = rTs
                ls.ownsBg = false
                ls.bg = rBmp
            } else {
                ls.customTs = -1L
                ls.ownsBg = true
                ls.bg = Scenes.loadAssetBitmap(c, Scenes.ALL[0]!!.bgAsset, reqW, reqH)
            }
            bakeLoadedGlassFromBg(ls, false)
            return ls
        }
        if (Scenes.LOCK_CUSTOM_ID == base) {
            val ts = CustomMedia.getCustomLockTimestamp(c)
            val ls = LoadedScene(Scenes.LOCK_CUSTOM_SPEC)
            ls.customTs = ts
            ls.ownsBg = false
            ls.bg = CustomMedia.getCustomLockWallpaper(c, reqW, reqH)
            if (ls.bg == null) {
                ls.ownsBg = true
                ls.bg = Scenes.loadAssetBitmap(c, Scenes.ALL[0]!!.bgAsset, reqW, reqH)
            }
            bakeLoadedGlassFromBg(ls, false)
            return ls
        }
        if (Scenes.FOLDER_SHUFFLE_ID == base || Scenes.LOCK_FOLDER_SHUFFLE_ID == base) {
            val scope =
                if (Scenes.LOCK_FOLDER_SHUFFLE_ID == base) CustomMedia.SCOPE_LOCK
                else CustomMedia.SCOPE_SCENE
            val spec =
                if (Scenes.LOCK_FOLDER_SHUFFLE_ID == base) Scenes.LOCK_FOLDER_SHUFFLE_SPEC
                else Scenes.FOLDER_SHUFFLE_SPEC
            val ls = LoadedScene(spec)
            ls.customTs = System.currentTimeMillis()
            ls.ownsBg = true
            ls.bg = CustomMedia.getNextShuffledFolderBitmap(c, scope, reqW, reqH, true)
            if (ls.bg == null) {
                ls.bg = Scenes.loadAssetBitmap(c, Scenes.ALL[0]!!.bgAsset, reqW, reqH)
            }
            bakeLoadedGlassFromBg(ls, false)
            return ls
        }
        val spec = Scenes.byId(base)
        val ls = LoadedScene(spec)
        if (base.startsWith("grad:")) {
            ls.bg = Scenes.createGradientBitmap(base, reqW, reqH)
        } else {
            ls.bg = Scenes.loadAssetBitmap(c, spec!!.bgAsset, reqW, reqH)
        }
        if (spec!!.fgAsset != null) {
            ls.fg = Scenes.loadAssetBitmap(c, spec.fgAsset, reqW, reqH)
        }
        if (spec.glassAsset != null) {
            val rawGlass = Scenes.loadAssetBitmap(c, spec.glassAsset, 480, 270)
            if (rawGlass != null) {
                ls.glassBaked = bakeGlassTexture(rawGlass, spec.darkClock, false)
                ls.glassShader =
                    BitmapShader(ls.glassBaked!!, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                if (spec.waterSplit) {
                    ls.glassWetBaked = bakeGlassTexture(rawGlass, false, true)
                    ls.glassWetShader =
                        BitmapShader(
                            ls.glassWetBaked!!,
                            Shader.TileMode.CLAMP,
                            Shader.TileMode.CLAMP,
                        )
                }
                rawGlass.recycle()
            }
        } else {
            bakeLoadedGlassFromBg(ls, spec.darkClock)
        }
        return ls
    }

    internal fun ensureLoaded(id: String?): LoadedScene {
        val c = getContext()
        if (
            isClassicClockOnlyMode && classicWallBmp != null && !classicWallBmp!!.isRecycled()
        ) {
            var cls = cache.get("__classic_wall__")
            val genId = classicWallBmp!!.getGenerationId()
            if (
                cls != null &&
                    cls.bg == classicWallBmp &&
                    cls.customTs == genId.toLong() &&
                    cls.glassBaked != null
            ) {
                return cls
            }
            if (cls != null) cls.recycle()
            cls = LoadedScene(Scenes.ALL[0])
            cls.customTs = genId.toLong()
            cls.ownsBg = false
            cls.bg = classicWallBmp
            bakeLoadedGlassFromBg(cls, false)
            cache.put("__classic_wall__", cls)
            return cls
        }
        var ls = cache.get(id)
        val base = Scenes.baseSceneId(id)
        val cSlot = Scenes.customSlotFromId(base)
        if (cSlot > 0) {
            val ts = CustomMedia.getCustomSceneTimestamp(c, cSlot)
            val fgTs = CustomMedia.getCustomSceneForegroundTimestamp(c, cSlot)
            if (
                (ls != null &&
                    ls.bg != null &&
                    !ls.bg!!.isRecycled() &&
                    ls.customTs == ts &&
                    ls.customFgTs == fgTs &&
                    (ls.fg == null || !ls.fg!!.isRecycled()))
            ) {
                return ls
            }
            if (ls != null) ls.recycle()
            ls = loadSceneForId(c, id)
            cache.put(id, ls)
            return ls
        }
        if (Scenes.REDDIT_WALLPAPER_ID == base) {
            val rBmp =
                CustomMedia.getRedditWallpaperBitmap(c, CustomMedia.SCOPE_SCENE, 1920, 1080)
            val rTs = CustomMedia.getRedditWallpaperTimestamp(c, CustomMedia.SCOPE_SCENE)
            if (
                (ls != null &&
                    ls.bg != null &&
                    !ls.bg!!.isRecycled() &&
                    (((rBmp != null && ls.bg == rBmp && ls.customTs == rTs) ||
                        (rBmp == null && ls.customTs == -1L))))
            ) {
                return ls
            }
            if (ls != null) ls.recycle()
            ls = LoadedScene(Scenes.REDDIT_WALLPAPER_SPEC)
            if (rBmp != null && !rBmp.isRecycled()) {
                ls.customTs = rTs
                ls.ownsBg = false
                ls.bg = rBmp
            } else {
                ls.customTs = -1L
                ls.ownsBg = true
                ls.bg = Scenes.loadAssetBitmap(c, Scenes.ALL[0]!!.bgAsset, 1920, 1080)
                CustomMedia.fetchNextRedditWallpaperAsync(
                    c,
                    CustomMedia.SCOPE_SCENE,
                    {
                        cache.remove(id)
                        cachedFrameKey = null
                        notifySceneBackdrop()
                        invalidate()
                    },
                )
            }
            bakeLoadedGlassFromBg(ls, false)
            cache.put(id, ls)
            return ls
        }
        if (Scenes.LOCK_CUSTOM_ID == base) {
            val ts = CustomMedia.getCustomLockTimestamp(c)
            if (ls != null && ls.bg != null && !ls.bg!!.isRecycled() && ls.customTs == ts) {
                return ls
            }
            if (ls != null) ls.recycle()
            ls = loadSceneForId(c, id)
            cache.put(id, ls)
            return ls
        }
        if (Scenes.FOLDER_SHUFFLE_ID == base || Scenes.LOCK_FOLDER_SHUFFLE_ID == base) {
            if (ls != null && ls.bg != null && !ls.bg!!.isRecycled()) {
                return ls
            }
            ls = loadSceneForId(c, id)
            cache.put(id, ls)
            return ls
        }
        if (ls != null && ls.bg != null && !ls.bg!!.isRecycled()) return ls
        ls = loadSceneForId(c, id)
        cache.put(id, ls)
        return ls
    }

    internal fun frameBitmapConfig(): Bitmap.Config {
        return if (
            (isClassicClockOnlyMode ||
                CustomMedia.isMaxResolutionWallpaperEnabled(getContext()))
        )
            Bitmap.Config.ARGB_8888
        else Bitmap.Config.RGB_565
    }

    internal fun buildFrameKey(ctx: Context?, sceneId: String?, fw: Int, fh: Int): String {
        val cSlot = Math.max(1, Scenes.customSlotFromId(Scenes.baseSceneId(sceneId)))
        return (sceneId +
            "|" +
            isLockScreenMode +
            "|" +
            isClassicClockOnlyMode +
            "|" +
            CustomMedia.isMaxResolutionWallpaperEnabled(ctx) +
            "|" +
            Scenes.isSmallClockEnabled(ctx) +
            "|" +
            formatTime(ctx) +
            "|" +
            I18n.formatSceneDate(ctx, Date()) +
            "|" +
            (if (isLockScreenMode) "" else (if (weatherTemp != null) weatherTemp else "")) +
            "|" +
            (if (isLockScreenMode) "" else (if (weatherDesc != null) weatherDesc else "")) +
            "|" +
            (if (isLockScreenMode) -1 else weatherCode) +
            "|" +
            Scenes.getClockStyle(ctx) +
            "|" +
            Scenes.getClockColor(ctx) +
            "|" +
            Scenes.getDefaultClockPos(ctx) +
            "|" +
            Scenes.getCustomClockPos(ctx) +
            "|" +
            Scenes.getClassicClockPos(ctx) +
            "|" +
            Scenes.getLockClockPos(ctx) +
            "|" +
            CustomMedia.getCustomSceneTimestamp(ctx, cSlot) +
            "|" +
            CustomMedia.getCustomSceneForegroundTimestamp(ctx, cSlot) +
            "|" +
            CustomMedia.getRedditWallpaperTimestamp(ctx, CustomMedia.SCOPE_SCENE) +
            "|" +
            (if (classicWallBmp != null && !classicWallBmp!!.isRecycled())
                classicWallBmp!!.getGenerationId()
            else 0) +
            "|" +
            CustomMedia.getCustomLockTimestamp(ctx) +
            "|" +
            Scenes.isShowGreetingEnabled(ctx) +
            "|" +
            buildGreeting(ctx) +
            "|" +
            fw +
            "x" +
            fh)
    }

    protected override fun onDraw(canvas: Canvas) {
        val w = getWidth()
        val h = getHeight()
        if (w <= 0 || h <= 0) return
        fullDstRect.set(0, 0, w, h)

        if (
            (prevId != null &&
                crossfade < 1f &&
                !isClassicClockOnlyMode &&
                cachedFrameBmp != null &&
                !cachedFrameBmp!!.isRecycled() &&
                nextFrameBmp != null &&
                !nextFrameBmp!!.isRecycled())
        ) {
            bmpPaint.setAlpha(255)
            canvas.drawBitmap(cachedFrameBmp!!, null, fullDstRect, bmpPaint)
            crossfadePaint.setAlpha(Math.round(255 * crossfade))
            canvas.drawBitmap(nextFrameBmp!!, null, fullDstRect, crossfadePaint)
            return
        }

        val cur = ensureLoaded(currentId)
        if (cur != null) {
            if (isClassicClockOnlyMode) {
                drawScene(canvas, cur, w, h, 1f)
                return
            }
            val maxRes = CustomMedia.isMaxResolutionWallpaperEnabled(getContext())
            val fw = if (maxRes) Math.min(w, 4096) else Math.min(w, 1920)
            val fh = if (maxRes) Math.min(h, 4096) else Math.min(h, 1080)
            val cfg = frameBitmapConfig()
            val frameKey = buildFrameKey(getContext(), currentId, fw, fh)
            if (
                (frameKey != cachedFrameKey ||
                    cachedFrameBmp == null ||
                    cachedFrameBmp!!.isRecycled() ||
                    cachedFrameBmp!!.getWidth() != fw ||
                    cachedFrameBmp!!.getHeight() != fh ||
                    cachedFrameBmp!!.getConfig() != cfg)
            ) {
                if (
                    (cachedFrameBmp == null ||
                        cachedFrameBmp!!.isRecycled() ||
                        cachedFrameBmp!!.getWidth() != fw ||
                        cachedFrameBmp!!.getHeight() != fh ||
                        cachedFrameBmp!!.getConfig() != cfg)
                ) {
                    if (cachedFrameBmp != null && !cachedFrameBmp!!.isRecycled())
                        cachedFrameBmp!!.recycle()
                    cachedFrameBmp = Bitmap.createBitmap(fw, fh, cfg)
                } else if (cfg == Bitmap.Config.ARGB_8888) {
                    cachedFrameBmp!!.eraseColor(Color.TRANSPARENT)
                }
                val off = Canvas(cachedFrameBmp!!)
                drawScene(off, cur, fw, fh, 1f)
                cachedFrameKey = frameKey
            }
            bmpPaint.setAlpha(255)
            canvas.drawBitmap(cachedFrameBmp!!, null, fullDstRect, bmpPaint)
        }
    }

    internal fun drawScene(canvas: Canvas?, ls: LoadedScene, w: Int, h: Int, alpha: Float) {
        if (ls.bg == null) return
        val alphaInt = Math.round(255 * Math.max(0f, Math.min(1f, alpha)))
        val layerSave = alphaInt < 255
        if (layerSave) {
            canvas!!.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), alphaInt)
        }

        val sp = ls.spec
        if (!isClassicClockOnlyMode) {
            // 1. Background image (center-crop)
            drawCenterCrop(canvas!!, ls.bg!!, w, h)

            // 2. Scene shade gradient
            if ("water" == sp!!.id) {
                shadePaint.setShader(
                    LinearGradient(
                        0f,
                        0f,
                        0f,
                        h.toFloat(),
                        intArrayOf(
                            Color.argb(56, 14, 22, 40),
                            Color.argb(15, 14, 22, 40),
                            Color.argb(128, 0, 0, 0),
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
            } else if ("dawn" == sp.id) {
                shadePaint.setShader(
                    LinearGradient(
                        0f,
                        0f,
                        0f,
                        h.toFloat(),
                        intArrayOf(
                            Color.argb(66, 30, 18, 12),
                            Color.argb(20, 30, 18, 12),
                            Color.argb(128, 0, 0, 0),
                        ),
                        floatArrayOf(0f, 0.42f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
            } else {
                shadePaint.setShader(
                    LinearGradient(
                        0f,
                        0f,
                        0f,
                        h.toFloat(),
                        intArrayOf(
                            Color.TRANSPARENT,
                            Color.TRANSPARENT,
                            Color.argb(128, 0, 0, 0),
                        ),
                        floatArrayOf(0f, 0.60f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shadePaint)
        }

        // 3. Giant Glass Clock (iPhone Duo / Rounded / Tall Glass)
        val u = Math.min(w / 960f, h / 540f)
        val ctx = getContext()
        val style = Scenes.getClockStyle(ctx)
        val isDuo = Scenes.CLOCK_STYLE_DUO == style
        val isRounded = Scenes.CLOCK_STYLE_ROUNDED == style

        val tf =
            if (isDuo) Ui.font(ctx, "clock_duo")
            else if (isRounded) Ui.font(ctx, "clock_rounded") else Ui.font(ctx, "clock")
        clockFillPaint.setTypeface(tf)
        clockWetPaint.setTypeface(tf)
        clockFrostPaint.setTypeface(tf)
        clockStrokePaint.setTypeface(tf)
        clockShadowPaint.setTypeface(tf)

        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val varSettings = if (isDuo) "'wght' 345, 'wdth' 75" else null
            clockFillPaint.setFontVariationSettings(varSettings)
            clockWetPaint.setFontVariationSettings(varSettings)
            clockFrostPaint.setFontVariationSettings(varSettings)
            clockStrokePaint.setFontVariationSettings(varSettings)
            clockShadowPaint.setFontVariationSettings(varSettings)
        }

        val cornerFx = if (isDuo) android.graphics.CornerPathEffect(3.8f * u) else null
        clockFillPaint.setPathEffect(cornerFx)
        clockWetPaint.setPathEffect(cornerFx)
        clockFrostPaint.setPathEffect(cornerFx)
        clockStrokePaint.setPathEffect(cornerFx)
        clockShadowPaint.setPathEffect(cornerFx)

        val timeStr = formatTime(ctx)
        val baseClockSizeU = if (isClassicClockOnlyMode) 186f else sp!!.clockSizeU
        val clockPx =
            (if (isRounded) baseClockSizeU * 0.78f
            else if (isDuo) baseClockSizeU * 0.84f else baseClockSizeU) * u
        val scaleY = if (isRounded) 1.24f else if (isDuo) 1.24f else 1.0f
        val letterSp = if (isDuo) 0.01f else if (isRounded) -0.01f else -0.02f

        clockFillPaint.setTextSize(clockPx)
        clockFillPaint.setLetterSpacing(letterSp)
        clockWetPaint.setTextSize(clockPx)
        clockWetPaint.setLetterSpacing(letterSp)
        clockFrostPaint.setTextSize(clockPx)
        clockFrostPaint.setLetterSpacing(letterSp)
        clockStrokePaint.setTextSize(clockPx)
        clockStrokePaint.setLetterSpacing(letterSp)
        clockShadowPaint.setTextSize(clockPx)
        clockShadowPaint.setLetterSpacing(letterSp)

        val greetPx = 12.5f * u
        val datePx = 13.5f * u
        val defClockPos = Scenes.getDefaultClockPos(ctx)
        val useUserClockPos: Boolean
        val activeClockPos: String?
        if (isLockScreenMode) {
            useUserClockPos = true
            activeClockPos = Scenes.getLockClockPos(ctx)
        } else if (isClassicClockOnlyMode) {
            useUserClockPos = true
            activeClockPos = Scenes.getClassicClockPos(ctx)
        } else if (Scenes.isCustomId(sp!!.id)) {
            useUserClockPos = true
            activeClockPos = Scenes.getCustomClockPos(ctx)
        } else if (Scenes.CLOCK_POS_DYNAMIC != defClockPos) {
            useUserClockPos = true
            activeClockPos = defClockPos
        } else {
            useUserClockPos = false
            activeClockPos = Scenes.CLOCK_POS_CENTER
        }

        val smallClockMode =
            !isClassicClockOnlyMode && !isLockScreenMode && Scenes.isSmallClockEnabled(ctx)
        val isRightAligned =
            !isLockScreenMode && useUserClockPos && Scenes.CLOCK_POS_RIGHT == activeClockPos
        val topOffsetU = if (isRightAligned) 62f else 19f
        val baseDateTopU =
            if ((isClassicClockOnlyMode || smallClockMode)) 45f else sp!!.dateTopU
        val baseClockTopU = if (isClassicClockOnlyMode) 68f else sp!!.clockTopU
        val dateBaselineY = Math.max((46f + topOffsetU) * u, (baseDateTopU + topOffsetU) * u)
        val greetBaselineY = dateBaselineY - (18.5f * u)

        clockFillPaint.getTextBounds("0847", 0, 4, digitBounds)
        val rawCapH = Math.max(clockPx * 0.68f, (-digitBounds.top).toFloat())
        val visualCapH = rawCapH * scaleY
        val minClockTopY = dateBaselineY + (14f * u)
        val clockVisualTopY = Math.max((baseClockTopU + topOffsetU) * u, minClockTopY)
        val baselineY = clockVisualTopY + visualCapH

        val textW = measureClockWidth(timeStr, clockFillPaint, u, isDuo || isRounded)
        val clockX: Float
        if (useUserClockPos) {
            if (Scenes.CLOCK_POS_LEFT == activeClockPos) {
                clockX = 48f * u
            } else if (Scenes.CLOCK_POS_RIGHT == activeClockPos) {
                clockX = w.toFloat() - textW - (48f * u)
            } else {
                clockX = (w - textW) * 0.5f
            }
        } else {
            clockX = if (sp!!.leftAlign) (sp.clockLeftU * u) else ((w - textW) * 0.5f)
        }

        val clockColor = Scenes.getClockColor(ctx)
        val customColor = Scenes.CLOCK_COLOR_GLASS != clockColor
        val topGradY = baselineY - visualCapH
        val darkClk = !isClassicClockOnlyMode && sp!!.darkClock

        if (customColor) {
            val colorGrad =
                LinearGradient(
                    0f,
                    topGradY,
                    0f,
                    baselineY,
                    Scenes.clockColorTopArgb(clockColor),
                    Scenes.clockColorBotArgb(clockColor),
                    Shader.TileMode.CLAMP,
                )
            clockFillPaint.setShader(colorGrad)
            clockWetPaint.setShader(colorGrad)
            clockFrostPaint.setShader(
                LinearGradient(
                    0f,
                    topGradY,
                    0f,
                    topGradY + visualCapH * 0.45f,
                    Color.argb(0x2E, 255, 255, 255),
                    Color.argb(0, 255, 255, 255),
                    Shader.TileMode.CLAMP,
                )
            )
            clockStrokePaint.setStrokeWidth(Math.max(1.8f, (if (isDuo) 2.2f else 1.5f) * u))
            clockStrokePaint.setShader(
                LinearGradient(
                    0f,
                    topGradY,
                    0f,
                    baselineY,
                    intArrayOf(Color.argb(245, 255, 255, 255), Color.argb(190, 255, 255, 255)),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
            clockShadowPaint.setColor(Color.argb(88, 0, 0, 0))
        } else {
            if (ls.glassShader != null && ls.glassBaked != null) {
                shaderMatrix.reset()
                shaderMatrix.setScale(
                    w.toFloat() / ls.glassBaked!!.getWidth(),
                    h.toFloat() / ls.glassBaked!!.getHeight(),
                )
                ls.glassShader!!.setLocalMatrix(shaderMatrix)
                clockFillPaint.setShader(ls.glassShader)
            } else {
                clockFillPaint.setShader(null)
            }
            clockWetPaint.setShader(null)

            clockFrostPaint.setShader(
                LinearGradient(
                    0f,
                    topGradY,
                    0f,
                    baselineY,
                    if (darkClk)
                        intArrayOf(
                            Color.argb(38, 255, 255, 255),
                            Color.argb(68, 255, 255, 255),
                            Color.argb(118, 255, 255, 255),
                        )
                    else
                        intArrayOf(
                            Color.argb(52, 218, 224, 255),
                            Color.argb(86, 236, 232, 255),
                            Color.argb(138, 255, 242, 252),
                        ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )

            clockStrokePaint.setStrokeWidth(Math.max(1.7f, (if (isDuo) 2.1f else 1.2f) * u))
            clockStrokePaint.setShader(
                LinearGradient(
                    0f,
                    topGradY,
                    0f,
                    baselineY,
                    if (darkClk)
                        intArrayOf(
                            Color.argb(210, 255, 255, 255),
                            Color.argb(160, 255, 255, 255),
                            Color.argb(230, 255, 255, 255),
                        )
                    else
                        intArrayOf(
                            Color.argb(228, 244, 248, 255),
                            Color.argb(185, 232, 236, 255),
                            Color.argb(250, 255, 255, 255),
                        ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
            clockShadowPaint.setColor(Color.argb(42, 0, 0, 0))

            if (ls.dockGlass && (isClassicClockOnlyMode || ls.fg == null)) {
                // Dock / card Liquid Glass: soft top glow + diagonal specular rim that catches
                // light on
                // the top-left edge and fades down the sides (same as
                // LiquidGlass).
                clockFrostPaint.setShader(
                    LinearGradient(
                        0f,
                        topGradY,
                        0f,
                        topGradY + visualCapH * 0.55f,
                        Color.argb(0x1F, 255, 255, 255),
                        Color.argb(0, 255, 255, 255),
                        Shader.TileMode.CLAMP,
                    )
                )
                val brightBehind = ls.clockLum >= 0.45f
                val k = if (brightBehind) 255 else 235
                clockStrokePaint.setStrokeWidth(Math.max(1.6f, (if (isDuo) 2.0f else 1.6f) * u))
                clockStrokePaint.setShader(
                    LinearGradient(
                        clockX,
                        topGradY,
                        clockX + textW,
                        baselineY,
                        intArrayOf(
                            Color.argb(k, 255, 255, 255),
                            Color.argb(Math.round(k * 0.55f), 255, 255, 255),
                            Color.argb(Math.round(k * 0.32f), 255, 255, 255),
                            Color.argb(Math.round(k * 0.42f), 255, 255, 255),
                            Color.argb(Math.round(k * 0.85f), 255, 255, 255),
                        ),
                        floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                clockShadowPaint.setColor(Color.argb(if (brightBehind) 34 else 46, 0, 0, 0))
            }
        }

        if (!smallClockMode) {
            if (!isClassicClockOnlyMode && sp!!.waterSplit) {
                val waterY = h * 0.55f
                canvas!!.save()
                canvas.clipRect(0f, 0f, w.toFloat(), waterY)
                drawStylizedClock(
                    canvas,
                    timeStr,
                    clockX,
                    baselineY,
                    scaleY,
                    rawCapH,
                    clockPx,
                    u,
                    isDuo,
                    isRounded,
                    false,
                    ls,
                    darkClk,
                    customColor,
                )
                canvas.restore()

                canvas.save()
                canvas.clipRect(0f, waterY, w.toFloat(), h.toFloat())
                if (!customColor && ls.glassWetShader != null && ls.glassWetBaked != null) {
                    shaderMatrix.reset()
                    shaderMatrix.setScale(
                        w.toFloat() / ls.glassWetBaked!!.getWidth(),
                        h.toFloat() / ls.glassWetBaked!!.getHeight(),
                    )
                    ls.glassWetShader!!.setLocalMatrix(shaderMatrix)
                    clockWetPaint.setShader(ls.glassWetShader)
                }
                drawStylizedClock(
                    canvas,
                    timeStr,
                    clockX,
                    baselineY,
                    scaleY,
                    rawCapH,
                    clockPx,
                    u,
                    isDuo,
                    isRounded,
                    true,
                    ls,
                    darkClk,
                    customColor,
                )
                canvas.restore()
            } else {
                drawStylizedClock(
                    canvas,
                    timeStr,
                    clockX,
                    baselineY,
                    scaleY,
                    rawCapH,
                    clockPx,
                    u,
                    isDuo,
                    isRounded,
                    false,
                    ls,
                    darkClk,
                    customColor,
                )
            }
        }

        // 4. Foreground cutout (mountain ridge / volcano / fog hills / rainforest canopy)
        if (!isClassicClockOnlyMode && ls.fg != null) {
            drawCenterCrop(canvas!!, ls.fg!!, w, h)
        }

        // 5. Line 1 (Greeting with person name) + Line 2 (Date & Weather) above the clock
        val darkDt = !isClassicClockOnlyMode && sp!!.darkDate
        if (Scenes.isShowGreetingEnabled(ctx)) {
            val greeting = buildGreeting(ctx)
            greetPaint.setTextSize(greetPx)
            greetPaint.setLetterSpacing(0.015f)
            if (darkDt) {
                greetPaint.setColor(Color.argb(185, 22, 32, 29))
                greetPaint.clearShadowLayer()
            } else {
                greetPaint.setColor(Color.argb(215, 240, 242, 248))
                greetPaint.setShadowLayer(7f * u, 0f, 1.5f * u, Color.argb(135, 0, 0, 0))
            }
            val greetW = greetPaint.measureText(greeting)
            val greetX: Float
            if (useUserClockPos || smallClockMode) {
                if (Scenes.CLOCK_POS_LEFT == activeClockPos) {
                    greetX = 52f * u
                } else if (Scenes.CLOCK_POS_RIGHT == activeClockPos) {
                    greetX = w.toFloat() - greetW - (52f * u)
                } else {
                    greetX = (w - greetW) * 0.5f
                }
            } else {
                greetX = if (sp!!.leftAlign) (sp.dateLeftU * u) else ((w - greetW) * 0.5f)
            }
            canvas!!.drawText(greeting!!, greetX, greetBaselineY, greetPaint)
        }

        val dateStr = I18n.formatSceneDate(ctx, Date())
        var fullHeader: String? = dateStr
        if (weatherTemp != null && !weatherTemp!!.isEmpty()) {
            val wxDesc =
                if (weatherDesc != null && !weatherDesc!!.isEmpty()) " " + weatherDesc!! else ""
            fullHeader = dateStr + "   ·   " + weatherTemp + wxDesc
        }
        datePaint.setTextSize(datePx)
        datePaint.setLetterSpacing(0.01f)
        if (darkDt) {
            datePaint.setColor(Color.argb(225, 22, 32, 29))
            datePaint.clearShadowLayer()
        } else {
            datePaint.setColor(Color.argb(246, 248, 248, 252))
            datePaint.setShadowLayer(8f * u, 0f, 1.5f * u, Color.argb(145, 0, 0, 0))
        }
        val dateW = datePaint.measureText(fullHeader)
        val dateX: Float
        if (useUserClockPos || smallClockMode) {
            if (Scenes.CLOCK_POS_LEFT == activeClockPos) {
                dateX = 52f * u
            } else if (Scenes.CLOCK_POS_RIGHT == activeClockPos) {
                dateX = w.toFloat() - dateW - (52f * u)
            } else {
                dateX = (w - dateW) * 0.5f
            }
        } else {
            dateX = if (sp!!.leftAlign) (sp.dateLeftU * u) else ((w - dateW) * 0.5f)
        }
        canvas!!.drawText(fullHeader!!, dateX, dateBaselineY, datePaint)

        if (smallClockMode) {
            val smallClockPx = datePx + (2f * u)
            datePaint.setTextSize(smallClockPx)
            datePaint.setLetterSpacing(0.02f)
            val smallW = datePaint.measureText(timeStr)
            val smallX: Float
            if (Scenes.CLOCK_POS_LEFT == activeClockPos) {
                smallX = 52f * u
            } else if (Scenes.CLOCK_POS_RIGHT == activeClockPos) {
                smallX = w.toFloat() - smallW - (52f * u)
            } else {
                smallX = (w - smallW) * 0.5f
            }
            val smallY = dateBaselineY + (21f * u)
            canvas.drawText(timeStr, smallX, smallY, datePaint)
            datePaint.setTextSize(datePx)
            datePaint.setLetterSpacing(0.01f)
        }

        if (layerSave) {
            canvas.restore()
        }
    }

    internal fun appendDuoTextPath(
        paint: TextPaint?,
        str: String,
        destX: Float,
        baselineY: Float,
        scaleY: Float,
        outPath: android.graphics.Path?,
    ) {
        duoSubPath.reset()
        val len = str.length
        val cBounds = RectF()
        for (i in 0 until len) {
            val advX = if (i == 0) 0f else paint!!.measureText(str, 0, i)
            val ch = str.get(i)
            duoCharPath.reset()
            paint!!.getTextPath(str, i, i + 1, advX, baselineY, duoCharPath)
            if (ch != '0' && ch != '8') {
                try {
                    val pm = android.graphics.PathMeasure(duoCharPath, false)
                    val contours = ArrayList<android.graphics.Path?>()
                    var smallestIdx = -1
                    var smallestArea = java.lang.Float.MAX_VALUE
                    do {
                        val cp = android.graphics.Path()
                        if (pm.getSegment(0f, pm.getLength(), cp, true)) {
                            cp.close()
                            cp.computeBounds(cBounds, true)
                            val area = cBounds.width() * cBounds.height()
                            if (area > 0f && area < smallestArea) {
                                smallestArea = area
                                smallestIdx = contours.size
                            }
                            contours.add(cp)
                        }
                    } while (pm.nextContour())

                    if (contours.size > 1) {
                        val hasHole = (ch == '6' || ch == '9')
                        val merged = android.graphics.Path()
                        var first = true
                        for (c in contours.indices) {
                            if (hasHole && c == smallestIdx) continue
                            if (first) {
                                merged.set(contours.get(c)!!)
                                first = false
                            } else {
                                merged.op(contours.get(c)!!, android.graphics.Path.Op.UNION)
                            }
                        }
                        if (hasHole && smallestIdx >= 0) {
                            merged.op(
                                contours.get(smallestIdx)!!,
                                android.graphics.Path.Op.DIFFERENCE,
                            )
                        }
                        if (!first) {
                            duoCharPath.set(merged)
                        }
                    }
                } catch (ignored: Exception) {}
            }
            duoSubPath.addPath(duoCharPath)
        }
        duoScaleMatrix.reset()
        duoScaleMatrix.setScale(DUO_SCALE_X, scaleY, 0f, baselineY)
        duoScaleMatrix.postTranslate(destX, 0f)
        duoSubPath.transform(duoScaleMatrix)
        outPath!!.addPath(duoSubPath)
    }

    internal fun measureClockWidth(
        timeStr: String?,
        paint: TextPaint?,
        u: Float,
        customColon: Boolean,
    ): Float {
        if (!customColon) return paint!!.measureText(timeStr)
        val colonIdx = timeStr!!.indexOf(':')
        if (colonIdx < 0) return paint!!.measureText(timeStr)
        val hrs = timeStr.substring(0, colonIdx)
        val mins = timeStr.substring(colonIdx + 1)
        val isDuo = paint!!.getPathEffect() != null
        val sx = if (isDuo) DUO_SCALE_X else 1f
        val colonSpace = (if (isDuo) 20f else 22f) * u
        return (paint.measureText(hrs) + paint.measureText(mins)) * sx + colonSpace
    }

    /**
     * Renders the clock in iPhone Duo (frosted translucent glass slab + crisp specular rim
     * matching duo.png), iPhone Rounded, or Tall Glass style, with solid circular frosted-glass
     * colon dots.
     */
    internal fun drawStylizedClock(
        canvas: Canvas?,
        timeStr: String?,
        startX: Float,
        baselineY: Float,
        scaleY: Float,
        rawCapH: Float,
        clockPx: Float,
        u: Float,
        isDuo: Boolean,
        isRounded: Boolean,
        wet: Boolean,
        ls: LoadedScene?,
        darkClock: Boolean,
        customColor: Boolean,
    ) {
        val fillP = if (wet) clockWetPaint else clockFillPaint
        val colonIdx = if ((isDuo || isRounded)) timeStr!!.indexOf(':') else -1
        val isUncoveredBg = isClassicClockOnlyMode || ls == null || ls.fg == null

        if (!customColor && !wet && isUncoveredBg && ls != null && ls.dockGlass) {
            drawDockGlassClock(
                canvas,
                timeStr,
                startX,
                baselineY,
                scaleY,
                rawCapH,
                clockPx,
                u,
                isDuo,
                colonIdx,
                fillP,
            )
            return
        }

        if (isDuo && colonIdx >= 0) {
            // iPhone Duo Lock Screen Clock (matching duo.png 12:08):
            // Bahnschrift Condensed ('wght' 345, 'wdth' 75) unified via Path.Op.UNION, scaled
            // to tall narrow
            // iOS Duo proportions, with rounded corners and true-circle colon dots.
            val hrs = timeStr!!.substring(0, colonIdx)
            val mins = timeStr.substring(colonIdx + 1)
            val hrsW = fillP.measureText(hrs) * DUO_SCALE_X
            val colonSpace = 20f * u
            val colonCx = startX + hrsW + colonSpace * 0.5f
            val minsX = startX + hrsW + colonSpace

            duoClockPath.reset()
            appendDuoTextPath(fillP, hrs, startX, baselineY, scaleY, duoClockPath)
            appendDuoTextPath(fillP, mins, minsX, baselineY, scaleY, duoClockPath)

            val visualCapH = rawCapH * scaleY
            val dotR = visualCapH * 0.048f
            val dotY1 = baselineY - visualCapH * 0.65f
            val dotY2 = baselineY - visualCapH * 0.36f
            duoClockPath.addCircle(colonCx, dotY1, dotR, android.graphics.Path.Direction.CW)
            duoClockPath.addCircle(colonCx, dotY2, dotR, android.graphics.Path.Direction.CW)

            if (!wet) {
                clockShadowPaint.setAlpha(if (isUncoveredBg) 74 else 38)
                canvas!!.save()
                canvas.translate(0f, 3f * u)
                canvas.drawPath(duoClockPath, clockShadowPaint)
                canvas.restore()
            }

            // 1. Refractive blurred background glass fill inside the numerals & colon dots
            fillP.setAlpha(if (wet) 155 else (if (isUncoveredBg) 242 else 215))
            canvas!!.drawPath(duoClockPath, fillP)

            // 2. Balanced frosted translucent gradient fill: bright enough to read clearly over
            // any
            //    custom or classic wallpaper while letting the blurred background colors shine
            // through.
            clockFrostPaint.setAlpha(if (wet) 120 else (if (isUncoveredBg) 152 else 235))
            canvas.drawPath(duoClockPath, clockFrostPaint)
            if (isUncoveredBg && !wet) {
                clockStrokePaint.setStrokeWidth(Math.max(1.4f, 1.55f * u))
                clockStrokePaint.setAlpha(150)
                canvas.drawPath(duoClockPath, clockStrokePaint)
            }
            return
        }

        canvas!!.save()
        if (scaleY != 1f) {
            canvas.scale(1f, scaleY, startX, baselineY)
        }

        if (colonIdx < 0) {
            // Tall Glass mode
            if (!wet) {
                clockShadowPaint.setAlpha(if (isUncoveredBg) 68 else 42)
                canvas.drawText(timeStr!!, startX, baselineY + 4f * u, clockShadowPaint)
            }
            fillP.setAlpha(if (wet) 158 else 255)
            canvas.drawText(timeStr!!, startX, baselineY, fillP)
            if (isUncoveredBg && !wet) {
                clockFrostPaint.setAlpha(120)
                canvas.drawText(timeStr, startX, baselineY, clockFrostPaint)
            }
            clockStrokePaint.setAlpha(if (wet) 60 else (if (isUncoveredBg) 145 else 140))
            canvas.drawText(timeStr, startX, baselineY, clockStrokePaint)
            canvas.restore()
            return
        }

        val hrs = timeStr!!.substring(0, colonIdx)
        val mins = timeStr.substring(colonIdx + 1)
        val hrsW = fillP.measureText(hrs)
        val colonSpace = 24f * u
        val colonCx = startX + hrsW + colonSpace * 0.5f
        val minsX = startX + hrsW + colonSpace

        val dotR = clockPx * 0.048f
        val dotY1 = baselineY - rawCapH * 0.68f
        val dotY2 = baselineY - rawCapH * 0.42f

        // iPhone Rounded Lock Screen Clock
        if (!wet) {
            clockShadowPaint.setAlpha(if (isUncoveredBg) 70 else 46)
            canvas.drawText(hrs, startX, baselineY + 3.5f * u, clockShadowPaint)
            canvas.drawText(mins, minsX, baselineY + 3.5f * u, clockShadowPaint)
        }
        fillP.setAlpha(if (wet) 158 else 255)
        canvas.drawText(hrs, startX, baselineY, fillP)
        canvas.drawText(mins, minsX, baselineY, fillP)
        canvas.drawCircle(colonCx, dotY1, dotR, fillP)
        canvas.drawCircle(colonCx, dotY2, dotR, fillP)

        if (isUncoveredBg && !wet) {
            clockFrostPaint.setAlpha(120)
            canvas.drawText(hrs, startX, baselineY, clockFrostPaint)
            canvas.drawText(mins, minsX, baselineY, clockFrostPaint)
            canvas.drawCircle(colonCx, dotY1, dotR, clockFrostPaint)
            canvas.drawCircle(colonCx, dotY2, dotR, clockFrostPaint)
        }

        clockStrokePaint.setStrokeWidth(Math.max(1.5f, 1.5f * u))
        clockStrokePaint.setAlpha(if (wet) 65 else (if (isUncoveredBg) 155 else 165))
        canvas.drawText(hrs, startX, baselineY, clockStrokePaint)
        canvas.drawText(mins, minsX, baselineY, clockStrokePaint)
        canvas.drawCircle(colonCx, dotY1, dotR, clockStrokePaint)
        canvas.drawCircle(colonCx, dotY2, dotR, clockStrokePaint)

        canvas.restore()
    }

    /**
     * Clock digits rendered as the same Liquid Glass material used by the dock and the Continue
     * Watching / widget cards: blurred wallpaper body with an adaptive tint, a soft top glow, a
     * diagonal specular rim and a gentle drop shadow for separation.
     */
    internal fun drawDockGlassClock(
        canvas: Canvas?,
        timeStr: String?,
        startX: Float,
        baselineY: Float,
        scaleY: Float,
        rawCapH: Float,
        clockPx: Float,
        u: Float,
        isDuo: Boolean,
        colonIdx: Int,
        fillP: TextPaint?,
    ) {
        val path = android.graphics.Path()
        if (isDuo && colonIdx >= 0) {
            val hrs = timeStr!!.substring(0, colonIdx)
            val mins = timeStr.substring(colonIdx + 1)
            val hrsW = fillP!!.measureText(hrs) * DUO_SCALE_X
            val colonSpace = 20f * u
            val colonCx = startX + hrsW + colonSpace * 0.5f
            val minsX = startX + hrsW + colonSpace
            appendDuoTextPath(fillP, hrs, startX, baselineY, scaleY, path)
            appendDuoTextPath(fillP, mins, minsX, baselineY, scaleY, path)
            val visualCapH = rawCapH * scaleY
            val dotR = visualCapH * 0.048f
            path.addCircle(
                colonCx,
                baselineY - visualCapH * 0.65f,
                dotR,
                android.graphics.Path.Direction.CW,
            )
            path.addCircle(
                colonCx,
                baselineY - visualCapH * 0.36f,
                dotR,
                android.graphics.Path.Direction.CW,
            )
        } else if (colonIdx >= 0) {
            val hrs = timeStr!!.substring(0, colonIdx)
            val mins = timeStr.substring(colonIdx + 1)
            val hrsW = fillP!!.measureText(hrs)
            val colonSpace = 24f * u
            val colonCx = startX + hrsW + colonSpace * 0.5f
            val minsX = startX + hrsW + colonSpace
            val tmp = android.graphics.Path()
            fillP.getTextPath(hrs, 0, hrs.length, startX, baselineY, tmp)
            path.addPath(tmp)
            tmp.reset()
            fillP.getTextPath(mins, 0, mins.length, minsX, baselineY, tmp)
            path.addPath(tmp)
            val dotR = clockPx * 0.048f
            path.addCircle(
                colonCx,
                baselineY - rawCapH * 0.68f,
                dotR,
                android.graphics.Path.Direction.CW,
            )
            path.addCircle(
                colonCx,
                baselineY - rawCapH * 0.42f,
                dotR,
                android.graphics.Path.Direction.CW,
            )
            if (scaleY != 1f) {
                val sm = android.graphics.Matrix()
                sm.setScale(1f, scaleY, startX, baselineY)
                path.transform(sm)
            }
        } else {
            fillP!!.getTextPath(timeStr, 0, timeStr!!.length, startX, baselineY, path)
            if (scaleY != 1f) {
                val sm = android.graphics.Matrix()
                sm.setScale(1f, scaleY, startX, baselineY)
                path.transform(sm)
            }
        }

        // 1. Soft drop shadow for separation from the wallpaper
        val shA = clockShadowPaint.getColor().ushr(24)
        clockShadowPaint.setAlpha(Math.max(24, shA))
        canvas!!.save()
        canvas.translate(0f, 3f * u)
        canvas.drawPath(path, clockShadowPaint)
        canvas.restore()

        // 2. Glass body: blurred wallpaper + adaptive tint (baked into the shader)
        fillP.setAlpha(255)
        canvas.drawPath(path, fillP)

        // 3. Top glow
        clockFrostPaint.setAlpha(255)
        canvas.drawPath(path, clockFrostPaint)

        // 4. Specular rim
        clockStrokePaint.setAlpha(255)
        canvas.drawPath(path, clockStrokePaint)
    }

    internal fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, viewW: Int, viewH: Int) {
        val bw = bmp.getWidth()
        val bh = bmp.getHeight()
        val scale = Math.max(viewW.toFloat() / bw, viewH.toFloat() / bh)
        val sw = viewW / scale
        val sh = viewH / scale
        val sx = Math.max(0, Math.round((bw - sw) * 0.5f))
        val sy = Math.max(0, Math.round((bh - sh) * 0.5f))
        srcRect.set(
            sx,
            sy,
            Math.min(bw, Math.round(sx + sw)),
            Math.min(bh, Math.round(sy + sh)),
        )
        dstRect.set(0f, 0f, viewW.toFloat(), viewH.toFloat())
        bmpPaint.setAlpha(255)
        canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
    }

    companion object {

        internal val SCENE_IO = Ui.newIdlePool(1, 20L, "scene-io")

        internal fun bakeLoadedGlassFromBg(ls: LoadedScene, darkClock: Boolean) {
            if (ls.bg != null && !ls.bg!!.isRecycled()) {
                val w = 480
                val h = 270
                val cropped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val cropCv = Canvas(cropped)
                val bw = ls.bg!!.getWidth()
                val bh = ls.bg!!.getHeight()
                val scale =
                    Math.max(w.toFloat() / Math.max(1, bw), h.toFloat() / Math.max(1, bh))
                val sw = w / scale
                val sh = h / scale
                val sx = Math.max(0, Math.round((bw - sw) * 0.5f))
                val sy = Math.max(0, Math.round((bh - sh) * 0.5f))
                cropCv.drawBitmap(
                    ls.bg!!,
                    Rect(
                        sx,
                        sy,
                        Math.min(bw, Math.round(sx + sw)),
                        Math.min(bh, Math.round(sy + sh)),
                    ),
                    Rect(0, 0, w, h),
                    Paint(Paint.FILTER_BITMAP_FLAG),
                )

                // Sample average luminance of the clock region (upper-middle 10%..55%)
                var sumLum = 0f
                var count = 0
                var py = h / 10
                while (py < (h * 55) / 100) {
                    var px = w / 8
                    while (px < (w * 7) / 8) {
                        val c = cropped.getPixel(px, py)
                        val r = ((c shr 16) and 0xFF) / 255f
                        val g = ((c shr 8) and 0xFF) / 255f
                        val b = (c and 0xFF) / 255f
                        sumLum += (0.2126f * r + 0.7152f * g + 0.0722f * b)
                        count++
                        px += 8
                    }
                    py += 6
                }
                val avgLum = if (count > 0) (sumLum / count) else 0.35f

                // Deep refractive blur so background colors blend smoothly into the clock
                // digits
                val smallBlur = Ui.blur(cropped, 160, 90, 8, 3)
                val base =
                    Bitmap.createScaledBitmap(
                        if (smallBlur != null) smallBlur else cropped,
                        w,
                        h,
                        true,
                    )
                if (smallBlur != null && smallBlur != base && smallBlur != cropped)
                    smallBlur.recycle()
                cropped.recycle()

                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val cv = Canvas(out)
                val cm = ColorMatrix()
                if (darkClock) {
                    cm.setSaturation(0.95f)
                    val sc =
                        ColorMatrix(
                            floatArrayOf(
                                0.48f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0.48f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0.48f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0f,
                                1f,
                                0f,
                            )
                        )
                    cm.postConcat(sc)
                } else {
                    // Dock / card Liquid Glass body: the blurred wallpaper itself with gentle
                    // saturation,
                    // then an adaptive tint exactly like LiquidGlass.tintFor():
                    // darker glass
                    // over bright artwork, light frost over dark artwork, so digits always
                    // stand out.
                    cm.setSaturation(1.6f)
                    // Same colour lift as Ui.glassBackdrop() used by the dock and cards
                    cm.postConcat(
                        ColorMatrix(
                            floatArrayOf(
                                1.05f,
                                0f,
                                0f,
                                0f,
                                14f,
                                0f,
                                1.05f,
                                0f,
                                0f,
                                14f,
                                0f,
                                0f,
                                1.05f,
                                0f,
                                14f,
                                0f,
                                0f,
                                0f,
                                1f,
                                0f,
                            )
                        )
                    )
                }
                val p = Paint(Paint.FILTER_BITMAP_FLAG)
                p.setColorFilter(ColorMatrixColorFilter(cm))
                cv.drawBitmap(base, 0f, 0f, p)
                if (base != out) base.recycle()

                if (!darkClock) {
                    // Exactly LiquidGlass.tintFor(): up to 36% black over bright
                    // art,
                    // a light white frost (max ~14%) over dark art.
                    val tint: Int
                    if (avgLum >= 0.45f) {
                        val a =
                            Math.round(
                                0x1F + (Math.min(avgLum, 0.85f) - 0.45f) / 0.4f * (0x5C - 0x1F)
                            )
                        tint = Color.argb(a, 0, 0, 0)
                    } else {
                        val a = Math.round((0.45f - Math.max(avgLum, 0.05f)) / 0.4f * 0x24)
                        tint = Color.argb(a, 255, 255, 255)
                    }
                    cv.drawColor(tint)
                    ls.dockGlass = true
                    ls.clockLum = avgLum
                } else {
                    // Luminous specular glass sheen while keeping background colors vivid
                    val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
                    val colors =
                        intArrayOf(
                            Color.argb(46, 255, 255, 255),
                            Color.argb(22, 255, 255, 255),
                            Color.argb(10, 255, 255, 255),
                            Color.argb(26, 255, 255, 255),
                        )
                    sheen.setShader(
                        LinearGradient(
                            0f,
                            0f,
                            w * 0.45f,
                            h.toFloat(),
                            colors,
                            floatArrayOf(0f, 0.35f, 0.65f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    )
                    cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sheen)
                }

                ls.glassBaked = out
                ls.glassShader =
                    BitmapShader(ls.glassBaked!!, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
        }

        internal fun bakeGlassTexture(
            src: Bitmap?,
            darkClock: Boolean,
            wetBlur: Boolean,
        ): Bitmap? {
            val w = 480
            val h = 270
            val base = Ui.blur(src, w, h, if (wetBlur) 4 else 2, 2)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cv = Canvas(out)

            val cm = ColorMatrix()
            if (darkClock) {
                // Fog scene: brightness(0.46) saturate(0.9)
                cm.setSaturation(0.9f)
                val scale =
                    ColorMatrix(
                        floatArrayOf(
                            0.46f,
                            0f,
                            0f,
                            0f,
                            0f,
                            0f,
                            0.46f,
                            0f,
                            0f,
                            0f,
                            0f,
                            0f,
                            0.46f,
                            0f,
                            0f,
                            0f,
                            0f,
                            0f,
                            1f,
                            0f,
                        )
                    )
                cm.postConcat(scale)
            } else {
                // Standard glass clock: brightness(1.08) saturate(1.25)
                cm.setSaturation(1.25f)
                val scale =
                    ColorMatrix(
                        floatArrayOf(
                            1.08f,
                            0f,
                            0f,
                            0f,
                            10f,
                            0f,
                            1.08f,
                            0f,
                            0f,
                            8f,
                            0f,
                            0f,
                            1.08f,
                            0f,
                            10f,
                            0f,
                            0f,
                            0f,
                            1f,
                            0f,
                        )
                    )
                cm.postConcat(scale)
            }
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            p.setColorFilter(ColorMatrixColorFilter(cm))
            cv.drawBitmap(base!!, 0f, 0f, p)
            if (base != src) base.recycle()

            // Specular diagonal glass sheen (160deg)
            val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
            val colors =
                if (darkClock)
                    intArrayOf(
                        Color.argb(65, 255, 255, 255),
                        Color.argb(28, 255, 255, 255),
                        Color.argb(10, 255, 255, 255),
                        Color.argb(25, 255, 255, 255),
                    )
                else
                    intArrayOf(
                        Color.argb(68, 255, 255, 255),
                        Color.argb(28, 255, 255, 255),
                        Color.argb(10, 255, 255, 255),
                        Color.argb(26, 255, 255, 255),
                    )
            sheen.setShader(
                LinearGradient(
                    0f,
                    0f,
                    w * 0.45f,
                    h.toFloat(),
                    colors,
                    floatArrayOf(0f, 0.35f, 0.65f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
            cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sheen)
            return out
        }

        internal fun buildGreeting(c: Context?): String? {
            val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val greet: String?
            if (hr >= 5 && hr < 12) {
                greet = I18n.resourceString(c, R.string.text_good_morning)
            } else if (hr >= 12 && hr < 18) {
                greet = I18n.resourceString(c, R.string.text_good_afternoon)
            } else if (hr >= 18 && hr < 22) {
                greet = I18n.resourceString(c, R.string.text_good_evening)
            } else {
                greet = I18n.resourceString(c, R.string.text_good_night)
            }
            try {
                val cur = Profiles.current(c)
                if (cur != null && cur.name != null) {
                    val name = I18n.profileName(c, cur.name).trim({ it <= ' ' })
                    if (!name.isEmpty()) {
                        return greet + ", " + name
                    }
                }
            } catch (ignored: Exception) {}

            return greet
        }

        internal val DUO_SCALE_X = 0.86f

        internal fun formatTime(c: Context?): String {
            val pattern = if (Scenes.isClock24h(c)) "HH:mm" else "h:mm"
            return SimpleDateFormat(pattern, Locale.US).format(Date())
        }
    }
}
