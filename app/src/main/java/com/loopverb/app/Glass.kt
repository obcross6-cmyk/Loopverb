package com.loopverb.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass

/** What glass surfaces see through: the app background and the scrolling content (set in [LoopverbApp]). */
val LocalHaze: ProvidableCompositionLocal<HazeState?> = staticCompositionLocalOf { null }

/** Space the floating glass bars take at the bottom; lists pad by this so their last row can scroll clear. */
val LocalBottomBarHeight: ProvidableCompositionLocal<Dp> = staticCompositionLocalOf { 0.dp }

/** Glass colours for the current look (set once per screen by [LoopverbTheme]; the screen restarts when the look changes). */
object GlassPalette {
    var dark = true
    /** Android 8–11 have no live blur: a near-solid glass instead. */
    val fallback get() = if (dark) Color(0xF0231D2D) else Color(0xF2F4EEFA)
    /** Faint sheen on glass surfaces. */
    val sheen get() = if (dark) Color(0x14FFFFFF) else Color(0x33FFFFFF)
    /** Ink for lines/text drawn straight on glass or the background (white on dark, near-black on light). */
    val ink get() = if (dark) Color.White else Color(0xFF1C1724)
}

private val GlassFallback get() = GlassPalette.fallback

/** Real liquid glass (blur + refraction + rim light) over [state]; plain translucent fill where unsupported. */
fun Modifier.liquidGlass(state: HazeState?, radius: Dp, tint: Color = GlassPalette.sheen, blur: Dp = 14.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    if (state == null) return clip(shape).background(GlassFallback)
    val style = GlassStyle.regular.then {
        shape(shape)
        tint(tint)
        fallbackColor(GlassFallback)
        // depth 1 = fully diffused; the default keeps sharp detail in short shapes like the mini player.
        optics { copy(blurRadius = OpticalSizeValue.Fixed(blur), depth = OpticalSizeValue.Fixed(1f)) }
    }
    return hazeGlass(HazeInput.Sources(state), style).clip(shape)
}

/** Darker, blurrier glass for bars with text on them, so rows scrolling underneath don't fight the bar's own text. */
val BarTint get() = if (GlassPalette.dark) Color(0xA3171220) else Color(0xB8F7F2FC)
val BarBlur = 26.dp

/** Cheap frosted card for list rows: a faint white sheen and a bright top edge, no live blur. */
fun Modifier.frostCard(radius: Dp, highlighted: Boolean, accent: Color): Modifier {
    val shape = RoundedCornerShape(radius)
    val fill = if (highlighted) Brush.verticalGradient(listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.16f)))
    else if (GlassPalette.dark) Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.035f)))
    else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.45f)))
    val edge = if (GlassPalette.dark) Brush.verticalGradient(listOf(Color.White.copy(alpha = if (highlighted) 0.40f else 0.22f), Color.White.copy(alpha = 0.03f)))
    else Brush.verticalGradient(listOf(Color.White, Color(0x22000000)))
    return clip(shape).background(fill).border(1.dp, edge, shape)
}

/** Soft colour blobs behind everything, so the glass has something to bend and blur. */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val dark = GlassPalette.dark
    Canvas(modifier.background(if (dark) Color(0xFF0D0A13) else Color(0xFFF6F2FA))) {
        fun blob(cx: Float, cy: Float, r: Float, c: Color) =
            drawCircle(Brush.radialGradient(listOf(c, Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
        val w = size.width; val h = size.height
        if (dark) {
            blob(w * 0.05f, h * 0.10f, w * 0.85f, Color(0x804B2A85))
            blob(w * 0.95f, h * 0.38f, w * 0.75f, Color(0x66B04BD8))
            blob(w * 0.20f, h * 0.75f, w * 0.80f, Color(0x552A4BD8))
            blob(w * 0.90f, h * 0.95f, w * 0.70f, Color(0x55FF8AC4))
        } else {
            blob(w * 0.05f, h * 0.10f, w * 0.85f, Color(0x55B79CF0))
            blob(w * 0.95f, h * 0.38f, w * 0.75f, Color(0x44E39BF5))
            blob(w * 0.20f, h * 0.75f, w * 0.80f, Color(0x3390A8F5))
            blob(w * 0.90f, h * 0.95f, w * 0.70f, Color(0x44FFB3D6))
        }
    }
}
