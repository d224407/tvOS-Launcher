package com.techgenius.tvoslauncher.home

import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.closeSheet
import com.techgenius.tvoslauncher.scene.closeSheetImmediate
import com.techgenius.tvoslauncher.scene.focusDock
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.openDockApp
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.rebuildDock
import com.techgenius.tvoslauncher.scene.refreshMoonBtn
import com.techgenius.tvoslauncher.scene.showOtherAppItemMenu
import com.techgenius.tvoslauncher.ui.Choice
import com.techgenius.tvoslauncher.ui.GlassMenus
import com.techgenius.tvoslauncher.ui.Glyph
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ink
import com.techgenius.tvoslauncher.ui.Label
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Mist
import com.techgenius.tvoslauncher.ui.Pearl
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.ui.lift
import com.techgenius.tvoslauncher.ui.pill
import com.techgenius.tvoslauncher.ui.surface
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.isRedditWallpaperActiveOnCurrentLook
import com.techgenius.tvoslauncher.wallpaper.prefs
import com.techgenius.tvoslauncher.wallpaper.skipToNextRedditWallpaperOnCurrentLook

internal object HomeSheets {
    @JvmStatic
    fun gear(scene: SceneHome, anchor: View?) {
        val host = scene.host
        fun text(id: Int) = I18n.resourceString(host, id)
        val options =
            mutableListOf(
                Choice(
                    text(R.string.text_home_settings_2f49b8),
                    text(R.string.text_language_weather_scenes_apps_and_people),
                    "sliders",
                ) {
                    scene.closeSheetImmediate()
                    host.returningFromSettings = true
                    host.startActivity(Intent(host, SettingsActivity::class.java))
                },
                Choice(
                    text(R.string.text_tv_settings_95b137),
                    text(R.string.text_wi_fi_picture_sound_and_the_rest_of_the),
                    "gear",
                ) {
                    scene.closeSheetImmediate()
                    host.startSafe(Intent(Settings.ACTION_SETTINGS))
                },
            )
        if (CustomMedia.isRedditWallpaperActiveOnCurrentLook(host)) {
            options +=
                Choice(
                    text(R.string.text_next_wallpaper_b7a1c2),
                    text(R.string.text_skip_to_the_next_reddit_wallpaper),
                    "refresh",
                ) {
                    scene.closeSheet()
                    host.toast(text(R.string.text_loading_next_reddit_wallpaper))
                    CustomMedia.skipToNextRedditWallpaperOnCurrentLook(host) {
                        if (Scenes.isScenesLook(host)) scene.sceneView!!.syncSettings()
                        else host.setWallpaper(host.wallStyle)
                    }
                }
        }
        val layer = scene.sheetLayer
        layer!!.setOnClickListener { if (scene.sheetLayer === layer) scene.closeSheet() }
        GlassMenus.panel(host, layer, anchor, "", options, 344f)
    }

    @JvmStatic
    fun applications(scene: SceneHome, apps: List<MainActivity.AppEntry>) {
        sheet(scene, 636f, 404f) { AppLibrary(scene, apps) }
    }

    @JvmStatic
    fun timer(scene: SceneHome) {
        sheet(scene, 560f, null) { SleepTimer(scene) }
    }

    private fun sheet(
        scene: SceneHome,
        width: Float,
        height: Float?,
        content: @Composable () -> Unit,
    ) {
        val host = scene.host
        val layer = scene.sheetLayer
        val card = host.surface(content)
        card.background =
            LiquidGlass(
                    host.unit * 24,
                    0xC3181A22.toInt(),
                    host.glassSource,
                    host.screenW,
                    host.screenH,
                    host.unit,
                )
                .apply {
                    lens = host.unit * 10
                    rimStrength = .48f
                }
        layer!!.setOnClickListener { if (scene.sheetLayer === layer) scene.closeSheet() }
        layer.addView(
            card,
            FrameLayout.LayoutParams(
                Ui.px(host, width),
                height?.let { Ui.px(host, it) } ?: ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        host.root!!.addView(layer, host.match())
        layer.alpha = 0f
        card.scaleX = .94f
        card.scaleY = .94f
        layer.animate().alpha(1f).setDuration(180).start()
        card
            .animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220)
            .setInterpolator(MainActivity.LIFT)
            .start()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppLibrary(scene: SceneHome, apps: List<MainActivity.AppEntry>) {
    val host = scene.host
    val anchor = LocalView.current
    val focus = remember { FocusRequester() }
    val grid = rememberLazyGridState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val title = I18n.resourceString(host, R.string.text_applications)
    val columns = 5
    // -1 is the options button in the header.
    var cursor by remember { mutableIntStateOf(if (apps.isEmpty()) -1 else 0) }
    var pressed by remember { mutableStateOf(false) }
    fun openEntry(index: Int) {
        if (index < 0) {
            host.showMenu(
                anchor,
                title,
                listOf(I18n.resourceString(host, R.string.text_reset_layout)),
                listOf(
                    Runnable {
                        scene.closeSheetImmediate()
                        host.prefs!!
                            .edit()
                            .remove(MainActivity.PREF_ORDER)
                            .remove(MainActivity.PREF_OTHER)
                            .apply()
                        host.loadApps()
                        scene.rebuildDock()
                        scene.focusDock(0)
                    }
                ),
                -1,
            )
        } else {
            scene.closeSheetImmediate()
            scene.openDockApp(anchor, apps[index])
        }
    }
    fun menu(index: Int) {
        pressed = false
        cursor = index
        if (index >= 0) scene.showOtherAppItemMenu(apps[index], anchor) else openEntry(-1)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(cursor) {
        if (cursor < 0) return@LaunchedEffect
        val info = grid.layoutInfo
        val cell = info.visibleItemsInfo.find { it.index == cursor }
        if (cell == null || cell.offset.y < 0) grid.scrollToItem(cursor)
        else if (
            cell.offset.y + cell.size.height > info.viewportEndOffset - info.afterContentPadding
        ) {
            grid.scrollToItem(((cursor / columns - 2).coerceAtLeast(0)) * columns)
        }
    }
    Column(
        Modifier.fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent { key ->
                val event = key.nativeKeyEvent
                val down = event.action == KeyEvent.ACTION_DOWN
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (down && cursor >= 0) {
                            val forward = (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl
                            val next = cursor + if (forward) 1 else -1
                            if (next in apps.indices && next / columns == cursor / columns)
                                cursor = next
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (down) cursor = (cursor - columns).coerceAtLeast(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (down && apps.isNotEmpty()) {
                            if (cursor < 0) cursor = minOf(columns - 1, apps.lastIndex)
                            else if (cursor / columns < apps.lastIndex / columns)
                                cursor = minOf(cursor + columns, apps.lastIndex)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        if (!down) menu(cursor)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                    KeyEvent.KEYCODE_BUTTON_A -> {
                        if (down && event.repeatCount == 0) pressed = true
                        if (
                            down &&
                                pressed &&
                                (event.isLongPress || event.eventTime - event.downTime >= 500)
                        )
                            menu(cursor)
                        if (!down && pressed) {
                            pressed = false
                            if (!event.isCanceled) {
                                if (event.eventTime - event.downTime >= 500) menu(cursor)
                                else openEntry(cursor)
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph("apps", 18, Pearl)
            Label(title, 17f, Modifier.weight(1f), font = "semibold")
            Label(apps.size.toString(), 12f, color = Mist)
            Box(
                Modifier.size(30.dp)
                    .pill(cursor == -1, radius = 15.dp)
                    .focusProperties { canFocus = false }
                    .clickable { openEntry(-1) },
                contentAlignment = Alignment.Center,
            ) {
                Glyph("more", 16, if (cursor == -1) Ink else Pearl)
            }
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(.14f)))
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxWidth().weight(1f),
            state = grid,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            items(apps.size) { index ->
                val app = apps[index]
                val hot = index == cursor
                Column(
                    Modifier.height(101.dp)
                        .focusProperties { canFocus = false }
                        .combinedClickable(
                            onClick = { openEntry(index) },
                            onLongClick = { menu(index) },
                        )
                        .padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AppArt(
                        host,
                        app,
                        true,
                        14.dp,
                        hot,
                        Modifier.size(60.dp).scale(lift(hot, 1.11f)),
                    )
                    Label(
                        app.label.orEmpty(),
                        11f,
                        Modifier.padding(top = 7.dp, start = 3.dp, end = 3.dp),
                        if (hot) Pearl else Mist,
                        lines = 2,
                        align = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepTimer(scene: SceneHome) {
    val host = scene.host
    val remaining = remember { SleepReceiver.timerLeft(host) }
    val minutes = listOf(0, 15, 30, 45, 60, 90, 120)
    val selected =
        minutes.indexOfFirst { it >= remaining }.let { if (it < 0) minutes.lastIndex else it }
    val first = remember { FocusRequester() }
    fun text(id: Int) = I18n.resourceString(host, id)
    Column(
        Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Label(text(R.string.text_sleep_timer_e034d8), 18f, font = "semibold")
        Label(
            (if (remaining > 0)
                I18n.resourceString(host, R.string.message_sleep_off_in_minutes, remaining)
            else text(R.string.text_turn_the_tv_off_after)),
            12f,
            color = Mist,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            minutes.forEachIndexed { index, value ->
                val label =
                    if (value == 0) text(R.string.status_off)
                    else value.toString() + text(R.string.text_min_0240eb)
                val modifier =
                    Modifier.weight(1f)
                        .then(if (selected == index) Modifier.focusRequester(first) else Modifier)
                TimerChip(label, modifier, index, minutes.lastIndex, true) {
                    SleepReceiver.setTimer(host, value)
                    scene.refreshMoonBtn()
                    scene.closeSheet()
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            TimerChip(text(R.string.text_control_center), Modifier.weight(1f), 0, 2, false) {
                scene.closeSheet()
                host.showControlCenter()
            }
            TimerChip(text(R.string.text_search_946f53), Modifier.weight(1f), 1, 2, false) {
                scene.closeSheet()
                host.showSearch(null)
            }
            TimerChip(
                text(R.string.text_weather_forecast_1f637b),
                Modifier.weight(1f),
                2,
                2,
                false,
            ) {
                scene.closeSheet()
                host.showWeather()
            }
        }
    }
    LaunchedEffect(Unit) { first.requestFocus() }
}

@Composable
private fun TimerChip(
    text: String,
    modifier: Modifier,
    index: Int,
    last: Int,
    topRow: Boolean,
    action: () -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent {
                // Keep focus inside the two-row sheet even when a dock tile is directly underneath.
                when (it.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> topRow
                    KeyEvent.KEYCODE_DPAD_DOWN -> !topRow
                    KeyEvent.KEYCODE_DPAD_LEFT -> index == (if (rtl) last else 0)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> index == (if (rtl) 0 else last)
                    else -> false
                }
            }
            .pill(focused)
            .clickable(onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        Label(text, 11.5f, color = if (focused) Ink else Pearl, lines = 2, align = TextAlign.Center)
    }
}
