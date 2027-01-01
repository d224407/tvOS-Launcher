package com.techgenius.tvoslauncher.setup

import android.content.Context
import android.view.View
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.settings.decoration
import com.techgenius.tvoslauncher.ui.CheckMark
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ink
import com.techgenius.tvoslauncher.ui.Label
import com.techgenius.tvoslauncher.ui.Mist
import com.techgenius.tvoslauncher.ui.Pearl
import com.techgenius.tvoslauncher.ui.TvTarget
import com.techgenius.tvoslauncher.ui.pill
import kotlinx.coroutines.delay

internal class SetupButton(context: Context, title: String, emoji: Boolean) :
    TvTarget(context, title) {
    var caption by mutableStateOf(title)
    var active by mutableStateOf(false)

    init {
        render { focused ->
            Box(
                Modifier.pill(focused, active, 30.dp, Color(0x25FFFFFF))
                    .then(
                        if (emoji) Modifier.fillMaxSize()
                        else Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Label(caption, if (emoji) 26f else 14f, color = if (focused) Ink else Pearl)
            }
        }
        setOnFocusChangeListener { v, hot ->
            val zoom = if (hot) (if (emoji) 1.16f else 1.05f) else 1f
            v.animate().scaleX(zoom).scaleY(zoom).setDuration(160).start()
        }
    }
}

internal object SetupUi {
    @JvmStatic
    fun welcome(host: SetupActivity): View =
        host.decoration {
            val greetings = remember { host.resources.getStringArray(R.array.welcome_greetings) }
            var word by remember {
                mutableStateOf(I18n.resourceString(host, R.string.text_welcome))
            }
            LaunchedEffect(greetings) {
                var index =
                    when {
                        I18n.isTr(host) -> 1
                        I18n.isRtl(host) -> greetings.lastIndex
                        else -> 0
                    }
                while (greetings.isNotEmpty()) {
                    delay(2400)
                    index = (index + 1) % greetings.size
                    word = greetings[index]
                }
            }
            Crossfade(word, animationSpec = tween(440), label = "greeting") {
                Label(it, 52f, Modifier.fillMaxWidth(), font = "display", align = TextAlign.Center)
            }
        }

    @JvmStatic
    fun heading(context: Context, value: String, size: Float, title: Boolean): View =
        context.decoration {
            Label(
                value,
                size,
                color = if (title) Pearl else Mist,
                font = if (title) "display" else "regular",
                lines = Int.MAX_VALUE,
                align = TextAlign.Center,
            )
        }

    @JvmStatic
    fun steps(context: Context, index: Int, count: Int): View =
        context.decoration {
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (step in 1 until count - 1) {
                    val active = step == index
                    Spacer(
                        Modifier.size(if (active) 19.dp else 6.dp, 6.dp)
                            .background(if (active) Pearl else Color.White.copy(.32f), CircleShape)
                    )
                }
            }
        }

    @JvmStatic
    fun completed(context: Context): View =
        context.decoration {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.scale(3.6f)) { CheckMark(true, false) }
            }
        }
}
