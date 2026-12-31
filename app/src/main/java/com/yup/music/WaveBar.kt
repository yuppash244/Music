package com.yup.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.*

@Composable
fun WaveBar(fraction: Float, playing: Boolean, seek: (Float) -> Unit) {
    val height by animateFloatAsState(if (playing) 1f else 0f, tween(700), label = "height")
    val smooth by animateFloatAsState(fraction, tween(250, easing = LinearEasing), label = "progress")
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "phase")
    var drag by remember { mutableStateOf<Float?>(null) }
    val send by rememberUpdatedState(seek)
    Canvas(Modifier.fillMaxWidth().height(44.dp)
        .pointerInput(Unit) { detectTapGestures { send((it.x / size.width).coerceIn(0f, 1f)) } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { drag = it.x / size.width },
                onDragEnd = { drag?.let { send(it.coerceIn(0f, 1f)) }; drag = null },
                onDragCancel = { drag = null }) { change, _ -> drag = change.position.x / size.width }
        }) {
        val end = size.width * (drag ?: smooth).coerceIn(0f, 1f)
        val mid = size.height / 2
        val stroke = 4.dp.toPx()
        fun y(x: Float) = mid + height * 5.dp.toPx() * sin(x / 38.dp.toPx() * 2 * PI.toFloat() - phase)
        val wave = Path().apply {
            moveTo(0f, y(0f))
            var x = 3f
            while (x < end) { lineTo(x, y(x)); x += 3f }
            lineTo(end, y(end))
        }
        drawLine(Color(0x40FFFFFF), Offset(end, mid), Offset(size.width, mid), stroke, StrokeCap.Round)
        drawPath(wave, Color.White, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Color.White, (if (drag != null) 11 else 7).dp.toPx(), Offset(end, y(end)))
    }
}
