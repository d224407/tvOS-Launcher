package com.techgenius.tvoslauncher.ui

import android.app.Activity
import android.content.DialogInterface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import androidx.activity.ComponentDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.closeMenu
import com.techgenius.tvoslauncher.home.match
import com.techgenius.tvoslauncher.home.text

internal data class Choice(
    val title: String,
    val subtitle: String = "",
    val glyph: String? = null,
    val checked: Boolean = false,
    val danger: Boolean = false,
    val footer: Boolean = false,
    val action: () -> Unit,
)

/** One logical cursor. Holding OK while a menu opens must never fire the first command. */
@Composable
internal fun ChoiceList(title: String, rows: List<Choice>, initial: Int, compact: Boolean) {
    if (rows.isEmpty()) return
    val first = initial.coerceIn(rows.indices)
    var cursor by remember { mutableIntStateOf(first) }
    val list = rememberLazyListState(first)
    val focus = remember { FocusRequester() }
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(cursor) {
        val bounds = list.layoutInfo
        val row = bounds.visibleItemsInfo.find { it.index == cursor }
        when {
            row == null || row.offset < bounds.viewportStartOffset -> list.scrollToItem(cursor)
            row.offset + row.size > bounds.viewportEndOffset ->
                list.animateScrollBy((row.offset + row.size - bounds.viewportEndOffset).toFloat())
        }
    }
    Column(
        Modifier.fillMaxWidth()
            .heightIn(max = 466.dp)
            .focusRequester(focus)
            .onPreviewKeyEvent { key ->
                val event = key.nativeKeyEvent
                val down = event.action == KeyEvent.ACTION_DOWN
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (down) {
                            armed = false
                            val delta = if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                            cursor = (cursor + rows.size + delta) % rows.size
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_BUTTON_A -> {
                        if (down && event.repeatCount == 0) armed = true
                        if (event.action == KeyEvent.ACTION_UP && armed) {
                            armed = false
                            if (!event.isCanceled) rows[cursor].action()
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(if (compact) 9.dp else 13.dp)
    ) {
        if (title.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(
                    title,
                    if (compact) 14f else 18f,
                    Modifier.weight(1f),
                    font = "semibold",
                    lines = 2,
                )
                if (rows.size > 7)
                    Label(
                        "${cursor + 1} / ${rows.size}",
                        11f,
                        Modifier.padding(start = 8.dp),
                        color = Mist,
                    )
            }
            Spacer(Modifier.fillMaxWidth().height(.8.dp).background(Color.White.copy(.14f)))
            Spacer(Modifier.height(7.dp))
        }
        LazyColumn(
            Modifier.weight(1f, fill = false),
            state = list,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(rows.size) { i ->
                val item = rows[i]
                val hot = cursor == i
                val foreground =
                    when {
                        item.danger && hot -> Color(0xFFB6222B)
                        item.danger -> Color(0xFFFF928C)
                        hot -> Ink
                        item.footer -> Ice
                        else -> Pearl
                    }
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = if (compact) 35.dp else 42.dp)
                        .pill(
                            hot,
                            item.checked,
                            12.dp,
                            if (item.footer) Color(0x14FFFFFF) else Color.Transparent,
                        )
                        .focusProperties { canFocus = false }
                        .clickable { item.action() }
                        .semantics { selected = item.checked }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item.glyph?.let { Glyph(it, 20, foreground) }
                    Column(Modifier.weight(1f)) {
                        Label(
                            item.title,
                            if (compact) 13.5f else 14.5f,
                            color = foreground,
                            font = if (hot) "semibold" else "medium",
                            lines = 4,
                        )
                        if (item.subtitle.isNotBlank())
                            Label(
                                item.subtitle,
                                11.5f,
                                Modifier.padding(top = 2.dp),
                                if (hot) Ink.copy(.72f) else Mist,
                                "regular",
                                3,
                            )
                    }
                    if (item.checked) CheckMark(true, hot)
                }
            }
        }
    }
}

/** Drop-in list API for the old Java callers. The dialog owns its own Compose lifecycle. */
internal class GlassChoices(private val host: Activity, private val title: String) {
    private var options = emptyList<String>()
    private var selected = -1
    private var onPick: DialogInterface.OnClickListener? = null

    private data class Button(
        val name: String,
        val which: Int,
        val listener: DialogInterface.OnClickListener?,
    )

    private val buttons = mutableListOf<Button>()

    fun setItems(items: Array<out CharSequence?>, action: DialogInterface.OnClickListener) = apply {
        options = items.map { it?.toString().orEmpty() }
        onPick = action
    }

    fun setSingleChoiceItems(
        items: Array<out CharSequence?>,
        current: Int,
        action: DialogInterface.OnClickListener,
    ) = apply {
        setItems(items, action)
        selected = current
    }

    fun setNegativeButton(name: String, listener: DialogInterface.OnClickListener?) = apply {
        buttons.add(Button(name, DialogInterface.BUTTON_NEGATIVE, listener))
    }

    fun setPositiveButton(name: String, listener: DialogInterface.OnClickListener?) = apply {
        buttons.add(Button(name, DialogInterface.BUTTON_POSITIVE, listener))
    }

    fun show() {
        if (host.isFinishing || host.isDestroyed) return
        val dialog = ComponentDialog(host, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setOwnerActivity(host)
        val checked =
            if (selected in options.indices) selected
            else options.indexOfFirst { it.trimStart().startsWith("✓") }
        fun commit(which: Int, callback: DialogInterface.OnClickListener?) {
            if (!dialog.isShowing) return
            dialog.dismiss()
            callback?.onClick(dialog, which)
        }
        val rows =
            options
                .mapIndexed { index, text ->
                    val value = text.trimStart().removePrefix("✓").trimStart()
                    Choice(
                        value.substringBefore('\n'),
                        value.substringAfter('\n', ""),
                        checked = index == checked,
                    ) {
                        commit(index, onPick)
                    }
                }
                .toMutableList()
        if (buttons.isEmpty())
            setNegativeButton(I18n.resourceString(host, R.string.text_cancel), null)
        buttons.forEach { button ->
            rows +=
                Choice(
                    button.name,
                    danger = button.which == DialogInterface.BUTTON_POSITIVE,
                    footer = true,
                ) {
                    commit(button.which, button.listener)
                }
        }
        val view =
            dialog.context.surface {
                Box(Modifier.fillMaxWidth().frost(23.dp)) {
                    ChoiceList(title, rows, checked, false)
                }
            }
        dialog.setContentView(view)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnKeyListener { _, key, event ->
            MainActivity.navSound(host, event)
            if (key == KeyEvent.KEYCODE_ESCAPE || key == KeyEvent.KEYCODE_MENU) {
                if (event.action == KeyEvent.ACTION_UP) dialog.cancel()
                true
            } else false
        }
        val lifecycle = (host as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && dialog.isShowing) dialog.dismiss()
        }
        lifecycle?.addObserver(observer)
        dialog.setOnDismissListener { lifecycle?.removeObserver(observer) }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            setDimAmount(.52f)
            setLayout(Ui.px(host, 456f), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}

internal object GlassMenus {
    @JvmStatic
    fun actions(
        host: MainActivity,
        layer: FrameLayout,
        anchor: View?,
        title: String,
        labels: List<String>,
        actions: List<Runnable>,
        danger: Int,
    ) {
        val rows =
            labels.zip(actions).mapIndexed { i, (text, action) ->
                Choice(text, danger = i == danger) {
                    if (host.menuLayer === layer) {
                        host.closeMenu()
                        action.run()
                    }
                }
            }
        if (rows.isEmpty()) {
            host.closeMenu()
            return
        }
        layer.setBackgroundColor(0x62000000)
        layer.setOnClickListener { if (host.menuLayer === layer) host.closeMenu() }
        panel(host, layer, anchor, title, rows, 286f)
    }

    fun panel(
        host: MainActivity,
        layer: FrameLayout,
        anchor: View?,
        title: String,
        rows: List<Choice>,
        width: Float,
    ) {
        val card = host.surface { ChoiceList(title, rows, 0, true) }
        val w = Ui.px(host, width)
        val pad = Ui.px(host, 22f)
        val location = IntArray(2)
        anchor?.getLocationInWindow(location)
        val center = anchor == null || anchor.width > host.screenW / 2
        card.background =
            LiquidGlass(
                    21f * host.unit,
                    0xCC161922.toInt(),
                    host.glassSource,
                    host.screenW,
                    host.screenH,
                    host.unit,
                )
                .apply { lens = host.unit * 8 }
        val params =
            FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        if (!center && anchor != null) {
            params.gravity = Gravity.TOP or Gravity.LEFT
            val right = location[0] + anchor.width + pad
            params.leftMargin =
                (if (right + w + pad <= host.screenW) right else location[0] - w - pad).coerceIn(
                    pad,
                    host.screenW - w - pad,
                )
            card.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val top =
                    (location[1] + (anchor.height - v.height) / 2).coerceIn(
                        pad,
                        maxOf(pad, host.screenH - v.height - pad),
                    )
                if (params.topMargin != top) {
                    params.topMargin = top
                    v.layoutParams = params
                }
            }
        }
        layer.addView(card, params)
        host.root!!.addView(layer, host.match())
        layer.alpha = 0f
        layer.animate().alpha(1f).setDuration(140).start()
        card.scaleX = .94f
        card.scaleY = .94f
        card
            .animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(200)
            .setInterpolator(MainActivity.LIFT)
            .start()
    }
}
