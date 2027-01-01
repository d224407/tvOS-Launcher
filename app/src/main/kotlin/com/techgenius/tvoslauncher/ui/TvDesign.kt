package com.techgenius.tvoslauncher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal val Ink = Color(0xFF11131B)
internal val Pearl = Color(0xFFF8FAFF)
internal val Mist = Color(0xB8EDF2FF)
internal val Ice = Color(0xFFA7DBFF)

@Composable
internal fun TvTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val config = LocalConfiguration.current
    val scale =
        remember(ctx, config.screenWidthDp, config.screenHeightDp, config.densityDpi) {
            Ui.unit(ctx).coerceAtLeast(.1f)
        }
    // Use the same 960 × 540 coordinate system as the scene, clock and glass renderer.
    CompositionLocalProvider(
        LocalDensity provides Density(scale, 1f),
        LocalLayoutDirection provides
            if (I18n.isRtl(ctx)) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}

@Composable
internal fun Label(
    value: String,
    size: Float,
    modifier: Modifier = Modifier,
    color: Color = Pearl,
    font: String = "medium",
    lines: Int = 1,
    align: TextAlign = TextAlign.Start,
) {
    val context = LocalContext.current
    val family = remember(context, font) { FontFamily(Ui.font(context, font)!!) }
    BasicText(
        text = value,
        modifier = modifier,
        style =
            TextStyle(
                color = color,
                fontSize = size.sp,
                fontFamily = family,
                textAlign = align,
                lineHeight = (size * 1.24f).sp,
            ),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun Glyph(name: String, size: Int, color: Color) {
    val pixels = with(LocalDensity.current) { size.dp.roundToPx().coerceAtLeast(1) }
    val bitmap =
        remember(name, pixels) {
            Glyphs.get(name, pixels, android.graphics.Color.WHITE)?.asImageBitmap()
        }
    if (bitmap != null)
        Image(bitmap, null, Modifier.size(size.dp), colorFilter = ColorFilter.tint(color))
}

@Composable
internal fun CheckMark(active: Boolean, focused: Boolean) {
    val circle = if (active) Color(0xFF21AE77) else Color.Transparent
    Box(
        Modifier.size(17.dp)
            .background(circle, CircleShape)
            .border(.9.dp, if (focused) Ink.copy(.26f) else Color.White.copy(.34f), CircleShape)
    ) {
        if (active)
            Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                val path =
                    Path().apply {
                        moveTo(size.width * .12f, size.height * .5f)
                        lineTo(size.width * .4f, size.height * .78f)
                        lineTo(size.width * .9f, size.height * .22f)
                    }
                drawPath(
                    path,
                    Color.White,
                    style = Stroke(1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
    }
}

internal fun Modifier.frost(radius: Dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape)
        .background(
            Brush.linearGradient(listOf(Color(0xEC343948), Color(0xF0181D2A), Color(0xEE232A37)))
        )
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color(0x99FFFFFF), Color(0x1AFFFFFF), Color(0x4AFFFFFF))),
            shape,
        )
}

@Composable
internal fun Modifier.pill(
    focused: Boolean,
    active: Boolean = false,
    radius: Dp = 13.dp,
    idle: Color = Color(0x17FFFFFF),
): Modifier {
    val shape = RoundedCornerShape(radius)
    val fill by
        animateColorAsState(
            if (focused) Pearl else if (active) Color(0x3AFFFFFF) else idle,
            tween(100),
            label = "pill",
        )
    return background(fill, shape)
        .border(
            .7.dp,
            when {
                focused -> Color.White
                active -> Color(0x60FFFFFF)
                idle == Color.Transparent -> Color.Transparent
                else -> Color(0x14FFFFFF)
            },
            shape,
        )
}

/**
 * One Android focus stop per TV control. The Java controller depends on the identity, bounds and
 * long-press behaviour of the focused View for drag, PIN and launch flows. Only the outer view
 * receives input. The body is rendered entirely by Compose.
 */
internal open class TvTarget(context: Context, description: String) : FrameLayout(context) {
    private var highlighted by mutableStateOf(false)

    init {
        isFocusable = true
        isClickable = true
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        contentDescription = description
        clipChildren = false
        clipToPadding = false
        if (android.os.Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false)
    }

    fun render(body: @Composable (Boolean) -> Unit) {
        val surface =
            ComposeView(context).apply {
                id = View.generateViewId()
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                setContent { TvTheme { body(highlighted) } }
            }
        addView(
            surface,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    override fun onFocusChanged(
        gainFocus: Boolean,
        direction: Int,
        previouslyFocusedRect: android.graphics.Rect?,
    ) {
        highlighted = gainFocus
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true
}

internal fun Context.surface(content: @Composable () -> Unit) =
    ComposeView(this).apply {
        id = View.generateViewId()
        setContent { TvTheme(content) }
    }

@Composable
internal fun lift(focused: Boolean, factor: Float = 1.07f): Float {
    val zoom by animateFloatAsState(if (focused) factor else 1f, tween(150), label = "focus")
    return zoom
}
