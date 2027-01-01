package com.techgenius.tvoslauncher.ui

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.scene.SceneHome

/**
 * Windows added directly by WindowManager do not inherit an Activity's view tree. Each is a
 * one-shot window. Start the composition on attach and tear it down on detach.
 */
internal class OverlayTree private constructor() :
    SavedStateRegistryOwner, View.OnAttachStateChangeListener {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = registry

    private val state = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = state.savedStateRegistry

    override fun onViewAttachedToWindow(v: View) {
        registry.currentState = Lifecycle.State.RESUMED
    }

    override fun onViewDetachedFromWindow(v: View) {
        v.removeOnAttachStateChangeListener(this)
        registry.currentState = Lifecycle.State.DESTROYED
    }

    companion object {
        @JvmStatic
        fun install(root: View) {
            val owner = OverlayTree()
            owner.state.performAttach()
            owner.state.performRestore(null)
            root.setViewTreeLifecycleOwner(owner)
            root.setViewTreeSavedStateRegistryOwner(owner)
            root.addOnAttachStateChangeListener(owner)
        }
    }
}

internal class ControlTile(context: Context, glyph: String, title: String?, info: String?) :
    TvTarget(context, title ?: glyph) {
    var detail by mutableStateOf(info.orEmpty())

    init {
        render { hot ->
            val tint =
                when (glyph) {
                    "wifi",
                    "bluetooth" -> Color(0xFF0A84FF)
                    "power" -> if (hot) Color(0xFFD7372A) else Color(0xFFFF544B)
                    "ambient" -> if (hot) Color(0xFFD97706) else Color(0xFFFFD60A)
                    else -> if (hot) Ink else Pearl
                }
            if (title == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Glyph(glyph, 26, tint)
                }
            } else {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(glyph, 25, tint)
                    Column(Modifier.weight(1f)) {
                        Label(title, 12.5f, color = if (hot) Ink else Pearl, font = "semibold")
                        if (detail.isNotEmpty())
                            Label(
                                detail,
                                10.5f,
                                color = if (hot) Ink.copy(.72f) else Mist,
                                font = "regular",
                            )
                    }
                }
            }
        }
    }
}

internal class RecentTile(
    context: Context,
    title: String,
    badge: Bitmap,
    art: Bitmap,
    widthPx: Int,
    heightPx: Int,
) : TvTarget(context, title) {
    var showLabel by mutableStateOf(false)

    init {
        render {
            val density = LocalDensity.current
            val width = with(density) { widthPx.toDp() }
            val height = with(density) { heightPx.toDp() }
            Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.height(24.dp).padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        badge.asImageBitmap(),
                        null,
                        Modifier.size(40.dp, 24.dp).clip(RoundedCornerShape(6.dp)),
                    )
                    Label(
                        title,
                        14f,
                        Modifier.weight(1f).alpha(if (showLabel) 1f else 0f),
                        font = "semibold",
                    )
                }
                val shape = RoundedCornerShape(30.dp)
                Image(
                    art.asImageBitmap(),
                    null,
                    Modifier.size(width, height)
                        .shadow(20.dp, shape)
                        .border(1.dp, Color.White.copy(.17f), shape),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

internal object OverlayUi {
    @JvmStatic
    fun application(context: Context, app: MainActivity.AppEntry): View {
        val bitmap = SceneHome.resolveSquareAppIcon(context, app)
        val white = SceneHome.hasWhiteCorners(bitmap)
        return TvTarget(context, app.label.orEmpty()).apply {
            isFocusableInTouchMode = true
            render { hot ->
                Column(
                    Modifier.fillMaxSize().padding(top = 6.dp, start = 4.dp, end = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shape = RoundedCornerShape(14.5.dp)
                    Box(
                        Modifier.size(60.dp)
                            .scale(lift(hot, 1.11f))
                            .clip(shape)
                            .background(
                                if (white) Color.White else Color(app.color or 0xFF000000.toInt())
                            )
                            .then(
                                if (hot) Modifier.border(2.dp, if (white) Ink else Pearl, shape)
                                else Modifier
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (bitmap != null && !bitmap.isRecycled)
                            Image(
                                bitmap.asImageBitmap(),
                                null,
                                Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        else Label(app.label.orEmpty().take(1), 22f)
                    }
                    Label(
                        app.label.orEmpty(),
                        11.5f,
                        Modifier.padding(top = 7.dp),
                        if (hot) Pearl else Mist,
                        if (hot) "semibold" else "medium",
                        2,
                        TextAlign.Center,
                    )
                }
            }
        }
    }

    @JvmStatic
    fun closeAll(context: Context): View {
        val label = I18n.resourceString(context, R.string.text_close_all)
        return TvTarget(context, label).apply {
            alpha = .7f
            render { hot ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(84.dp)
                            .pill(hot, radius = 42.dp, idle = Color.White.copy(.2f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph("trash", 32, if (hot) Ink else Pearl)
                    }
                    Label(label, 14f, font = "semibold")
                }
            }
        }
    }

    /** The PIN verifier and digit buffer stay exclusively in PinLock. */
    @JvmStatic
    fun key(context: Context, symbol: String, special: Boolean): View =
        TvTarget(context, symbol).apply {
            isFocusableInTouchMode = true
            render { hot ->
                Box(
                    Modifier.fillMaxSize()
                        .pill(
                            hot,
                            radius = 15.dp,
                            idle = Color.White.copy(if (special) .09f else .16f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Label(
                        symbol,
                        if (special) 16f else 18f,
                        color = if (hot) Ink else Pearl,
                        font = "semibold",
                    )
                }
            }
        }
}

internal class OverlayOption(context: Context, glyph: String, label: String, subtitle: String?) :
    TvTarget(context, label) {
    init {
        render { hot ->
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 43.dp)
                    .pill(hot, idle = Color.Transparent)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val color = if (hot) Ink else Pearl
                Box(
                    Modifier.size(28.dp)
                        .background(
                            if (hot) Ink.copy(.1f) else Pearl.copy(.12f),
                            RoundedCornerShape(7.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(glyph, 16, color)
                }
                Column(Modifier.weight(1f)) {
                    Label(label, 13.5f, color = color, font = "semibold", lines = 2)
                    if (!subtitle.isNullOrBlank())
                        Label(
                            subtitle,
                            10f,
                            color = if (hot) Ink.copy(.68f) else Mist,
                            font = "regular",
                            lines = 3,
                        )
                }
            }
        }
    }
}
