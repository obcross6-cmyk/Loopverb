package com.loopverb.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.hypot

/** A sensible top value for shapes, per effect (not always the maximum: 24 dB of boost is rarely wanted). */
private fun CurveTarget.shapeHigh() = when (this) { CurveTarget.BOOST -> 12f; CurveTarget.BASS -> 18f; CurveTarget.REVERB -> 0.6f; CurveTarget.MUFFLE -> 0.8f; CurveTarget.PAN8D -> 1f }

/**
 * Effects over time. Each effect can have a curve; where it does, playback follows the curve instead of the slider.
 * Edits are heard live on the playing song; Save keeps them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CurveEditorDialog(song: Song, vm: MainViewModel, onDismiss: () -> Unit) {
    var curves by remember(song.id) { mutableStateOf(parseCurves(song.curves)) }
    var target by remember { mutableStateOf(curves.keys.firstOrNull() ?: CurveTarget.REVERB) }
    val duration = song.durationMs.takeIf { it > 0 } ?: vm.durationMs.coerceAtLeast(1)
    val playingThis = vm.currentId == song.id.toString()
    fun change(new: CurveSet) {
        curves = new
        if (playingThis) vm.previewEffects(song.copy(curves = formatCurves(new))) // hear it straight away
    }
    fun setCurve(c: Curve?) = change(if (c == null || c.points.isEmpty()) curves - target else curves + (target to c))
    val curve = curves[target]

    Dialog(onDismissRequest = { if (playingThis) vm.previewEffects(song); onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Effect curves", style = MaterialTheme.typography.headlineSmall)
                        Text(song.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    TextButton(onClick = { if (playingThis) vm.previewEffects(song); onDismiss() }) { Text("Cancel") }
                    Button(onClick = { vm.saveCurves(song, curves); onDismiss() }) { Text("Save") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    CurveTarget.entries.forEach { t ->
                        FilterChip(selected = t == target, onClick = { target = t },
                            label = { Text(if (curves.containsKey(t)) "${t.label} •" else t.label) })
                    }
                }
                Text("Tap to add a point · drag to move · long-press to delete",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp)) {
                    CurveGraph(curve, target, duration, if (playingThis) vm.positionMs else null, onChange = { setCurve(it) })
                    if (curve == null) {
                        Text("No curve: ${target.label} uses its slider.\nTap the graph or pick a shape below.",
                            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Smooth", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = curve?.smooth ?: true, onCheckedChange = { s -> curve?.let { setCurve(it.copy(smooth = s)) } },
                        enabled = curve != null, modifier = Modifier.padding(horizontal = 8.dp))
                    Box(Modifier.weight(1f))
                    TextButton(onClick = { setCurve(null) }, enabled = curve != null) { Text("Clear ${target.label}") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CurveShape.entries.forEach { shape ->
                        SuggestionChip(onClick = {
                            setCurve(Curve(shapePoints(shape, duration, target.min, target.shapeHigh()), smooth = curve?.smooth ?: true))
                        }, label = { Text(shape.label) })
                    }
                }
                if (curves.isNotEmpty()) {
                    Text("Downloads with effects follow the volume curve; other curves are baked in at their average.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

/** The graph: time across, value up. Draws the curve, its points and where the song is now. */
@Composable
private fun CurveGraph(curve: Curve?, target: CurveTarget, duration: Long, positionMs: Long?, onChange: (Curve?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val hitPx = with(density) { 30.dp.toPx() }
    val pad = with(density) { 14.dp.toPx() }
    val latest by rememberUpdatedState(curve)
    val onChangeLatest by rememberUpdatedState(onChange)
    var dragIndex by remember { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth()) {
            Text(target.format(target.max), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            dragIndex?.let { i -> latest?.points?.getOrNull(i)?.let { p ->
                Text("${formatTime(p.timeMs)} · ${target.format(p.value)}", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            } }
        }
        Canvas(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(colors.surfaceContainer.copy(alpha = 0.6f))
                .semantics { contentDescription = "${target.label} curve" }
                .pointerInput(target, duration) {
                    fun toPoint(o: Offset): CurvePoint {
                        val w = size.width - 2 * pad; val h = size.height - 2 * pad
                        val t = ((o.x - pad) / w).coerceIn(0f, 1f) * duration
                        val v = target.min + (1 - ((o.y - pad) / h).coerceIn(0f, 1f)) * (target.max - target.min)
                        return CurvePoint(t.toLong(), v)
                    }
                    fun toOffset(p: CurvePoint) = Offset(
                        pad + p.timeMs.toFloat() / duration * (size.width - 2 * pad),
                        pad + (1 - (p.value - target.min) / (target.max - target.min)) * (size.height - 2 * pad),
                    )
                    fun nearest(o: Offset): Int? = latest?.points?.withIndex()
                        ?.minByOrNull { hypot(toOffset(it.value).x - o.x, toOffset(it.value).y - o.y) }
                        ?.takeIf { hypot(toOffset(it.value).x - o.x, toOffset(it.value).y - o.y) <= hitPx }?.index
                    detectTapGestures(
                        onTap = { o ->
                            val c = latest ?: Curve(emptyList())
                            onChangeLatest(c.copy(points = (c.points + toPoint(o)).sortedBy { it.timeMs }))
                        },
                        onLongPress = { o ->
                            val c = latest ?: return@detectTapGestures
                            nearest(o)?.let { i -> onChangeLatest(c.copy(points = c.points.filterIndexed { k, _ -> k != i })) }
                        },
                    )
                }
                .pointerInput(target, duration) {
                    detectDragGestures(
                        onDragStart = { o ->
                            val pts = latest?.points ?: return@detectDragGestures
                            val w = size.width - 2 * pad; val h = size.height - 2 * pad
                            dragIndex = pts.withIndex().minByOrNull { (_, p) ->
                                hypot(pad + p.timeMs.toFloat() / duration * w - o.x, pad + (1 - (p.value - target.min) / (target.max - target.min)) * h - o.y)
                            }?.takeIf { (_, p) ->
                                hypot(pad + p.timeMs.toFloat() / duration * w - o.x, pad + (1 - (p.value - target.min) / (target.max - target.min)) * h - o.y) <= hitPx
                            }?.index
                        },
                        onDragEnd = { dragIndex = null },
                        onDragCancel = { dragIndex = null },
                        onDrag = { change, _ ->
                            val i = dragIndex ?: return@detectDragGestures
                            val c = latest ?: return@detectDragGestures
                            change.consume()
                            val w = size.width - 2 * pad; val h = size.height - 2 * pad
                            val o = change.position
                            // Stay between the neighbours, so dragging never reorders points.
                            val lo = c.points.getOrNull(i - 1)?.timeMs?.plus(1) ?: 0L
                            val hi = c.points.getOrNull(i + 1)?.timeMs?.minus(1) ?: duration
                            val t = (((o.x - pad) / w).coerceIn(0f, 1f) * duration).toLong().coerceIn(lo, hi.coerceAtLeast(lo))
                            val v = target.min + (1 - ((o.y - pad) / h).coerceIn(0f, 1f)) * (target.max - target.min)
                            onChangeLatest(c.copy(points = c.points.mapIndexed { k, p -> if (k == i) CurvePoint(t, v) else p }))
                        },
                    )
                },
        ) {
            val w = size.width - 2 * pad; val h = size.height - 2 * pad
            fun x(t: Long) = pad + t.toFloat() / duration * w
            fun y(v: Float) = pad + (1 - (v - target.min) / (target.max - target.min)) * h
            // Grid: quarters of the range and of the song.
            for (k in 0..4) {
                drawLine(colors.outlineVariant.copy(alpha = 0.5f), Offset(pad, pad + h * k / 4), Offset(pad + w, pad + h * k / 4), 1f)
                drawLine(colors.outlineVariant.copy(alpha = 0.3f), Offset(pad + w * k / 4, pad), Offset(pad + w * k / 4, pad + h), 1f)
            }
            curve?.let { c ->
                val line = Path(); val fill = Path()
                val steps = 240
                for (k in 0..steps) {
                    val t = duration * k / steps
                    val px = x(t); val py = y(c.valueAt(t) ?: target.min)
                    if (k == 0) { line.moveTo(px, py); fill.moveTo(px, pad + h); fill.lineTo(px, py) } else { line.lineTo(px, py); fill.lineTo(px, py) }
                }
                fill.lineTo(pad + w, pad + h); fill.close()
                drawPath(fill, Brush.verticalGradient(listOf(colors.primary.copy(alpha = 0.35f), Color.Transparent), startY = pad, endY = pad + h))
                drawPath(line, colors.primary, style = Stroke(width = 3.dp.toPx()))
                c.points.forEachIndexed { i, p ->
                    val r = if (i == dragIndex) 9.dp.toPx() else 7.dp.toPx()
                    drawCircle(colors.background, r + 2.dp.toPx(), Offset(x(p.timeMs), y(p.value)))
                    drawCircle(if (i == dragIndex) colors.tertiary else colors.primary, r, Offset(x(p.timeMs), y(p.value)))
                }
            }
            positionMs?.let { drawLine(colors.tertiary, Offset(x(it.coerceIn(0, duration)), pad), Offset(x(it.coerceIn(0, duration)), pad + h), 2.dp.toPx()) }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(target.format(target.min), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("0:00 → ${formatTime(duration)}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}
