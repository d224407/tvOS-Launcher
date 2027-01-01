package com.techgenius.tvoslauncher.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.home.DrawableArt
import com.techgenius.tvoslauncher.ui.CheckMark
import com.techgenius.tvoslauncher.ui.Glyph
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ice
import com.techgenius.tvoslauncher.ui.Ink
import com.techgenius.tvoslauncher.ui.Label
import com.techgenius.tvoslauncher.ui.Mist
import com.techgenius.tvoslauncher.ui.Pearl
import com.techgenius.tvoslauncher.ui.TvTarget
import com.techgenius.tvoslauncher.ui.pill
import com.techgenius.tvoslauncher.ui.surface

/** Keep the existing thumbnail loaders, drag controller and deep-link scroll positions. */
internal class SettingsUi(private val host: SettingsActivity) {
    var title by mutableStateOf("")
    var heading by mutableStateOf("")
    var hint by mutableStateOf("")
    var status by mutableStateOf<String?>(null)

    fun install(background: ImageView, sidebar: LinearLayout, details: ScrollView) {
        val screen =
            host.surface {
                Box(Modifier.fillMaxSize().background(Color(0xFF0B0C14))) {
                    AndroidView(factory = { background }, modifier = Modifier.matchParentSize())
                    Row(
                        Modifier.fillMaxSize()
                            .padding(start = 44.dp, end = 48.dp, top = 28.dp, bottom = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(26.dp),
                    ) {
                        Column(Modifier.width(288.dp).fillMaxHeight()) {
                            Box(
                                Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Label(title, 24f, font = "display")
                            }
                            AndroidView(
                                factory = { sidebar },
                                modifier = Modifier.fillMaxWidth().weight(1f),
                            )
                        }
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Box(
                                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Label(heading, 20f, font = "display", lines = 2)
                            }
                            AndroidView(
                                factory = { details },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                            status?.takeIf { it.isNotBlank() }?.let { Footer(it, true) }
                            if (hint.isNotEmpty()) Footer(hint, false)
                        }
                    }
                }
            }
        I18n.applyDirection(host, screen)
        host.setContentView(screen)
    }

    @Composable
    private fun Footer(text: String, notice: Boolean) {
        Label(
            text,
            if (notice) 11.5f else 10.5f,
            Modifier.padding(start = 18.dp, top = 6.dp, end = 12.dp)
                .background(Color(0xBD121522), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp),
            if (notice) Ice else Mist,
            lines = if (notice) 3 else 2,
        )
    }
}

internal class SidebarItem(context: Context, title: String, private val glyph: String) :
    TvTarget(context, title) {
    var active by mutableStateOf(false)
    var caption by mutableStateOf(title)

    init {
        render { hot ->
            Row(
                Modifier.fillMaxWidth()
                    .height(35.dp)
                    .pill(hot, active, 12.dp, Color.Transparent)
                    .padding(start = 7.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Box(
                    Modifier.size(27.dp)
                        .background(
                            if (hot) Color(0x18000000) else Color(0x1FFFFFFF),
                            RoundedCornerShape(7.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(glyph, 15, if (hot) Ink else Pearl)
                }
                Label(
                    caption,
                    14.5f,
                    Modifier.weight(1f),
                    if (hot) Ink else if (active) Pearl else Mist,
                    "semibold",
                )
            }
        }
    }
}

internal class PreferenceItem(
    context: Context,
    private val title: String,
    detail: String?,
    checked: Boolean,
    private val style: Style,
) : TvTarget(context, title) {
    enum class Style {
        SETUP,
        CHOICE,
        VALUE,
        DETAIL,
    }

    private var summary by mutableStateOf(detail.orEmpty())
    private var tick by mutableStateOf(checked)

    init {
        update(detail, checked)
        render { focused ->
            val setup = style == Style.SETUP
            val inline = style == Style.VALUE
            val primary = if (focused) Ink else Pearl
            val secondary = if (focused) Ink.copy(.69f) else Mist
            val minHeight =
                when {
                    inline -> 39.dp
                    setup && summary.isNotEmpty() -> 56.dp
                    setup -> 46.dp
                    else -> 40.dp
                }
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = minHeight)
                    .pill(focused, idle = if (setup) Color(0x26FFFFFF) else Color(0x16FFFFFF))
                    .padding(horizontal = 16.dp, vertical = if (inline) 6.dp else 9.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Label(
                        title,
                        if (setup) 15f else 14.5f,
                        color = primary,
                        font = if (setup) "medium" else "semibold",
                        lines = if (inline) 1 else 2,
                    )
                    if (!inline && summary.isNotBlank())
                        Label(
                            summary,
                            if (setup) 12f else 11.5f,
                            Modifier.padding(top = 2.dp),
                            secondary,
                            "regular",
                            if (setup) 3 else 2,
                        )
                }
                when (style) {
                    Style.VALUE ->
                        if (summary.isNotBlank()) {
                            Label(summary, 13.5f, Modifier.widthIn(max = 232.dp), secondary)
                        }
                    Style.DETAIL ->
                        Label(if (I18n.isRtl(context)) "‹" else "›", 18f, color = secondary)
                    Style.CHOICE -> CheckMark(tick, focused)
                    Style.SETUP -> if (tick) CheckMark(true, focused)
                }
            }
        }
    }

    fun update(text: String?, checked: Boolean) {
        summary = text.orEmpty()
        tick = checked
        contentDescription = if (summary.isBlank()) title else "$title, $summary"
        isSelected = checked
    }

    fun bindValue(source: SettingsActivity.Value) {
        update(runCatching { source.get() }.getOrNull(), false)
    }
}

internal class InfoItem(context: Context, title: String, detail: String?) {
    var value by mutableStateOf("")
    val view: View =
        context.decoration {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Label(title, 12.5f, color = Mist, lines = 3)
                    if (!detail.isNullOrBlank())
                        Label(detail, 10.5f, color = Mist.copy(.65f), font = "regular", lines = 5)
                }
                if (value.isNotBlank())
                    Label(value, 12.5f, Modifier.widthIn(max = 244.dp), Mist, lines = 3)
            }
        }
}

internal fun Context.decoration(content: @Composable () -> Unit) =
    surface(content).apply {
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        isFocusable = false
    }

internal object SettingsText {
    @JvmStatic
    fun note(context: Context, text: String): View =
        context.decoration {
            Label(text, 11.5f, color = Mist.copy(.72f), font = "regular", lines = Int.MAX_VALUE)
        }

    @JvmStatic
    fun section(context: Context, text: String): View =
        context.decoration { Label(text, 10.5f, color = Mist, font = "semibold") }
}

/** All wallpaper sources, including folder previews, share this focus and selection surface. */
internal class PreviewItem(
    context: Context,
    title: String,
    private val icon: android.graphics.drawable.Drawable? = null,
    private val actionLabel: String? = null,
) : TvTarget(context, title) {
    var caption by mutableStateOf(title)
    var artwork by mutableStateOf<android.graphics.Bitmap?>(null)
    private var enabledChoice by mutableStateOf(false)
    private var moving by mutableStateOf(false)

    fun showSelection(enabled: Boolean, lifted: Boolean) {
        enabledChoice = enabled
        moving = lifted
        isSelected = enabled
    }

    init {
        render { hot ->
            val primary = if (hot) Ink else Pearl
            Row(
                Modifier.fillMaxSize().pill(hot).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val shape = RoundedCornerShape(6.dp)
                val image = artwork
                if (actionLabel != null) {
                    Box(Modifier.size(28.dp).clip(shape)) {
                        if (icon != null) DrawableArt(icon, false, Modifier.fillMaxSize())
                    }
                } else {
                    Box(Modifier.size(46.dp, 26.dp).clip(shape).background(Color(0x40111621))) {
                        if (image != null && !image.isRecycled) {
                            Image(
                                image.asImageBitmap(),
                                null,
                                Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
                Label(caption, 14.5f, Modifier.weight(1f), primary, "semibold")
                when {
                    actionLabel != null ->
                        Label(actionLabel, 13.5f, color = if (hot) Ink.copy(.67f) else Mist)
                    moving -> Glyph("updown", 20, primary)
                    else -> CheckMark(enabledChoice, hot)
                }
            }
        }
    }
}
