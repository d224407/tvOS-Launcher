package com.techgenius.tvoslauncher.scene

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
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ink
import com.techgenius.tvoslauncher.ui.Label
import com.techgenius.tvoslauncher.ui.Mist
import com.techgenius.tvoslauncher.ui.Pearl
import com.techgenius.tvoslauncher.ui.TvTarget
import com.techgenius.tvoslauncher.ui.lift
import com.techgenius.tvoslauncher.ui.pill

/** Both the local shelf and the cloud shelf can deliver a poster after the first frame. */
internal class WatchTile(host: MainActivity, data: SceneHome.WatchCardData, logo: Bitmap?) :
    TvTarget(host, listOfNotNull(data.appName, data.title, data.subtitle).joinToString(", ")) {
    var artwork by mutableStateOf<Bitmap?>(data.thumb)

    init {
        val name = data.appName.orEmpty().uppercase(I18n.locale(host))
        render { hot ->
            val poster = artwork?.takeUnless { it.isRecycled }
            val width =
                if (poster == null) 84f
                else (48f * poster.width / poster.height.coerceAtLeast(1)).coerceIn(30f, 86f)
            Row(
                Modifier.fillMaxSize()
                    .then(
                        if (hot) Modifier.border(2.dp, Color.White, RoundedCornerShape(15.dp))
                        else Modifier
                    )
                    .padding(start = 8.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(width.dp, 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1A1C22))
                ) {
                    if (poster != null)
                        Image(
                            poster.asImageBitmap(),
                            null,
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                }
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (logo != null && !logo.isRecycled)
                            Image(
                                logo.asImageBitmap(),
                                null,
                                Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)),
                            )
                        Label(name, 8f, color = Mist, font = "semibold")
                    }
                    Label(
                        data.title.orEmpty(),
                        11.5f,
                        Modifier.padding(top = 1.dp),
                        font = "semibold",
                    )
                    Label(data.subtitle.orEmpty(), 9.2f, color = Mist, font = "regular")
                    val fraction =
                        if (data.progress.isFinite()) data.progress.coerceIn(.05f, 1f) else .05f
                    Box(
                        Modifier.padding(top = 4.dp)
                            .height(2.5.dp)
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(Color.White.copy(.2f))
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Pearl))
                    }
                }
            }
        }
    }
}

internal object SearchUi {
    @JvmStatic
    fun chip(context: Context, title: String, selected: Boolean): View =
        TvTarget(context, title).apply {
            isSelected = selected
            render { hot ->
                Box(
                    Modifier.fillMaxHeight().pill(hot, selected, 14.dp).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Label(
                        title,
                        12.5f,
                        color = if (hot) Ink else Pearl,
                        font = if (selected) "semibold" else "medium",
                    )
                }
            }
            setOnFocusChangeListener { v, has ->
                val zoom = if (has) 1.05f else 1f
                v.animate().scaleX(zoom).scaleY(zoom).setDuration(150).start()
            }
        }

    /**
     * The existing poster loader owns the AndroidView. Compose owns its frame, focus and metadata.
     */
    @JvmStatic
    fun result(
        art: View,
        w: Int,
        h: Int,
        radius: Int,
        title: String?,
        detail: String?,
        center: Boolean,
    ): View =
        TvTarget(art.context, listOfNotNull(title, detail).joinToString(", ")).apply {
            render { hot ->
                val density = LocalDensity.current
                val width = with(density) { w.toDp() }
                val height = with(density) { h.toDp() }
                val shape = RoundedCornerShape(with(density) { radius.toDp() })
                val alignment = if (center) TextAlign.Center else TextAlign.Start
                Column(
                    Modifier.width(if (center) maxOf(width, 74.dp) else width),
                    horizontalAlignment =
                        if (center) Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    Box(
                        Modifier.size(width, height)
                            .scale(lift(hot, 1.07f))
                            .clip(shape)
                            .then(if (hot) Modifier.border(2.dp, Pearl, shape) else Modifier)
                    ) {
                        AndroidView(factory = { art }, modifier = Modifier.fillMaxSize())
                    }
                    Label(
                        title.orEmpty(),
                        11f,
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        if (hot) Pearl else Mist,
                        align = alignment,
                    )
                    if (!detail.isNullOrBlank())
                        Label(
                            detail,
                            9.8f,
                            Modifier.fillMaxWidth(),
                            if (hot) Mist else Mist.copy(.62f),
                            "regular",
                            align = alignment,
                        )
                }
            }
        }
}
