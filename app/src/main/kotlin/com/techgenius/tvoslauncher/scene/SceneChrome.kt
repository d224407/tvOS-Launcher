package com.techgenius.tvoslauncher.scene

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.search.close
import com.techgenius.tvoslauncher.settings.decoration
import com.techgenius.tvoslauncher.ui.Glyph
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ink
import com.techgenius.tvoslauncher.ui.Label
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Mist
import com.techgenius.tvoslauncher.ui.Pearl
import com.techgenius.tvoslauncher.ui.TvTarget
import com.techgenius.tvoslauncher.ui.lift
import com.techgenius.tvoslauncher.ui.pill

internal class SceneShortcut(scene: SceneHome, private val glyph: String, description: String) :
    TvTarget(scene.host, description) {
    var countdown by mutableStateOf("")
    private var people by mutableStateOf(emptyList<Pair<String, Boolean>>())

    init {
        val host = scene.host
        background =
            LiquidGlass(
                    21f * host.unit,
                    0x6614161C,
                    host.glassSource,
                    host.screenW,
                    host.screenH,
                    host.unit,
                )
                .apply {
                    lens = 5 * host.unit
                    rimStrength = .45f
                }
        render { focused ->
            val border =
                if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(22.dp))
                else Modifier
            if (glyph == "person") {
                Row(border.padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    people.forEach { (name, current) ->
                        Box(
                            Modifier.height(28.dp)
                                .widthIn(max = 123.dp)
                                .pill(current, radius = 14.dp, idle = Color.Transparent)
                                .padding(horizontal = 13.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Label(name, 11f, color = if (current) Ink else Mist, font = "semibold")
                        }
                    }
                }
            } else {
                Row(
                    border
                        .height(42.dp)
                        .widthIn(min = 42.dp)
                        .padding(horizontal = if (countdown.isBlank()) 0.dp else 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Glyph(glyph, 19, Pearl)
                    if (countdown.isNotEmpty())
                        Label(countdown, 11f, Modifier.padding(start = 6.dp), font = "semibold")
                }
            }
        }
        setOnFocusChangeListener { v, hot ->
            val lift = if (hot) (if (glyph == "person") 1.05f else 1.08f) else 1f
            v.animate()
                .scaleX(lift)
                .scaleY(lift)
                .setDuration(180)
                .setInterpolator(MainActivity.LIFT)
                .start()
            if (hot) {
                scene.hideShelf()
                scene.showDashboard()
            } else scene.overlay!!.post { scene.syncDashboardIfFocusChanged() }
        }
    }

    fun refreshPeople() {
        val current = Profiles.current(context)!!.id
        people =
            Profiles.list(context).map {
                I18n.profileName(context, it!!.name) to (it.id == current)
            }
        visibility = if (people.size > 1) View.VISIBLE else View.GONE
    }
}

internal class DockHint(host: MainActivity) : FrameLayout(host) {
    var caption by mutableStateOf("")

    init {
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        addView(
            host.decoration {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val color = Color(0xF01C1E24)
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        Modifier.height(26.dp)
                            .widthIn(min = 44.dp)
                            .background(color, shape)
                            .border(.8.dp, Color.White.copy(.24f), shape)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Label(caption, 11.5f, align = TextAlign.Center)
                    }
                    Canvas(Modifier.size(10.dp, 5.dp)) {
                        val triangle =
                            Path().apply {
                                moveTo(0f, 0f)
                                lineTo(size.width, 0f)
                                lineTo(size.width / 2, size.height)
                                close()
                            }
                        drawPath(triangle, color)
                    }
                }
            }
        )
    }
}

internal object WidgetUi {
    @JvmStatic
    fun heading(host: MainActivity, title: String): View =
        host.decoration {
            Label(
                title.uppercase(I18n.locale(host)),
                9f,
                color = Pearl.copy(.92f),
                font = "semibold",
            )
        }
}
