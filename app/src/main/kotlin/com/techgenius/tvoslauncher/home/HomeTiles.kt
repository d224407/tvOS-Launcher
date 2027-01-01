package com.techgenius.tvoslauncher.home

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.View
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.getSpecialDockIconBitmap
import com.techgenius.tvoslauncher.scene.getSquareAppIcon
import com.techgenius.tvoslauncher.ui.CheckMark
import com.techgenius.tvoslauncher.ui.Glyph
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ink
import com.techgenius.tvoslauncher.ui.Label
import com.techgenius.tvoslauncher.ui.Mist
import com.techgenius.tvoslauncher.ui.Pearl
import com.techgenius.tvoslauncher.ui.TvTarget
import com.techgenius.tvoslauncher.ui.lift
import com.techgenius.tvoslauncher.ui.pill
import com.techgenius.tvoslauncher.ui.surface
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.hasCustomAppIcon
import kotlin.math.roundToInt

/** Launcher icons can be AdaptiveIconDrawable or VectorDrawable, as well as bitmaps. */
@Composable
internal fun DrawableArt(drawable: Drawable, crop: Boolean, modifier: Modifier) {
    val art = remember(drawable) { drawable.constantState?.newDrawable()?.mutate() ?: drawable }
    Canvas(modifier) {
        val w = art.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: size.width
        val h = art.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: size.height
        if (w <= 0 || h <= 0) return@Canvas
        val ratio =
            if (crop) maxOf(size.width / w, size.height / h)
            else minOf(size.width / w, size.height / h)
        val left = ((size.width - w * ratio) / 2).roundToInt()
        val top = ((size.height - h * ratio) / 2).roundToInt()
        val old = art.copyBounds()
        art.setBounds(left, top, left + (w * ratio).roundToInt(), top + (h * ratio).roundToInt())
        art.draw(drawContext.canvas.nativeCanvas)
        art.bounds = old
    }
}

@Composable
internal fun AppArt(
    host: MainActivity,
    entry: MainActivity.AppEntry,
    square: Boolean,
    radius: Dp,
    focused: Boolean,
    modifier: Modifier = Modifier,
) {
    val custom =
        remember(entry) { square && CustomMedia.hasCustomAppIcon(host, entry.key, entry.pkg) }
    val gear =
        entry.key == SceneHome.GEAR_KEY ||
            (!custom &&
                (entry.key == MainActivity.SETTINGS_KEY || entry.pkg == MainActivity.TV_SETTINGS))
    val folder = entry.key == SceneHome.MORE_KEY || entry.key == MainActivity.FOLDER_KEY
    val bitmap =
        remember(entry, square) {
            when {
                !square -> null
                gear -> host.sceneHome!!.getSpecialDockIconBitmap("icons/System Settings.png")
                folder -> host.sceneHome!!.getSpecialDockIconBitmap("icons/Apps.png")
                else -> host.sceneHome!!.getSquareAppIcon(entry)
            }
        }
    val white =
        remember(bitmap) {
            bitmap != null && !bitmap.isRecycled && SceneHome.hasWhiteCorners(bitmap)
        }
    val base =
        when {
            !square && entry.banner != null -> Color(0xFF1C1C1E)
            square && gear -> Color(0xFF707075)
            square && folder -> Color(0xFFF2F2F4)
            custom -> Color(0xFF141519)
            entry.color != 0 -> Color(entry.color)
            else -> Color(0xFF1A1C22)
        }
    val shape = RoundedCornerShape(radius)
    val rim =
        if (focused && square) Modifier.border(2.dp, if (white) Ink.copy(.67f) else Pearl, shape)
        else Modifier
    Box(modifier.clip(shape).background(base).then(rim), contentAlignment = Alignment.Center) {
        when {
            bitmap != null && !bitmap.isRecycled ->
                Image(
                    bitmap.asImageBitmap(),
                    null,
                    Modifier.fillMaxSize().scale(if (custom || gear || folder) 1f else 1.05f),
                    contentScale = ContentScale.Crop,
                )
            !square && entry.banner != null ->
                DrawableArt(entry.banner!!, true, Modifier.fillMaxSize())
            square && (gear || folder) ->
                Glyph(if (gear) "gear" else "more", 24, if (gear) Pearl else Ink)
            entry.icon != null ->
                DrawableArt(
                    entry.icon!!,
                    square,
                    if (square) Modifier.fillMaxSize()
                    else Modifier.fillMaxHeight(.55f).aspectRatio(1f),
                )
            else -> Label(entry.label.orEmpty().take(1), 20f)
        }
        if (focused) {
            Box(
                Modifier.matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(.17f), Color.Transparent, Color.Transparent)
                        )
                    )
            )
        }
    }
}

internal class ShelfTabs(host: MainActivity) : TvTarget(host, "") {
    var continuing by mutableStateOf(false)
    private val labels =
        listOf(R.string.text_suggestions, R.string.text_continue_watching).map {
            I18n.resourceString(host, it)
        }

    init {
        isClickable = false
        render { focused ->
            Row(Modifier.padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { index, text ->
                    val selected = (index == 1) == continuing
                    Box(
                        Modifier.height(24.dp)
                            .pill(focused && selected, selected, 12.dp, Color.Transparent)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Label(
                            text,
                            12.5f,
                            color = if (!selected) Mist else if (focused) Ink else Pearl,
                        )
                    }
                }
            }
        }
    }

    fun selectContinue(enabled: Boolean) {
        continuing = enabled
        contentDescription = labels[if (enabled) 1 else 0]
    }
}

internal object HomeTiles {
    @JvmStatic
    fun tile(
        host: MainActivity,
        entry: MainActivity.AppEntry,
        square: Boolean,
        radiusPx: Float,
    ): View =
        TvTarget(host, entry.label.orEmpty()).apply {
            isLongClickable = true
            render { focused ->
                val radius = with(LocalDensity.current) { radiusPx.toDp() }
                AppArt(host, entry, square, radius, focused, Modifier.fillMaxSize())
            }
        }

    @JvmStatic
    fun caption(host: MainActivity, name: String): View =
        host
            .surface {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Label(name, 15f)
                }
            }
            .apply { descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }

    @JvmStatic
    fun profile(
        host: MainActivity,
        avatar: Bitmap?,
        label: String,
        add: Boolean,
        current: Boolean,
    ): View =
        TvTarget(host, label).apply {
            isFocusableInTouchMode = true
            render { focused ->
                Column(
                    Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(120.dp).scale(lift(focused, 1.1f))) {
                        Box(
                            Modifier.matchParentSize()
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0x44FFFFFF), Color(0x12FFFFFF))
                                    )
                                )
                                .border(
                                    if (focused) 3.dp else 1.dp,
                                    if (focused) Pearl else Color.White.copy(.26f),
                                    CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (add) Label("+", 44f, font = "regular")
                            else if (avatar != null && !avatar.isRecycled)
                                Image(avatar.asImageBitmap(), null, Modifier.fillMaxSize())
                        }
                        if (current)
                            Box(Modifier.align(Alignment.TopEnd).padding(3.dp).scale(1.25f)) {
                                CheckMark(true, focused)
                            }
                    }
                    Label(label, 15f, Modifier.padding(top = 14.dp), if (focused) Pearl else Mist)
                }
            }
        }
}
