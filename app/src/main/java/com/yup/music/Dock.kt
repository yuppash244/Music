package com.yup.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable
fun Dock(tab: Int, top: Boolean, locked: Boolean, select: (Int) -> Unit, move: (Boolean) -> Unit, modifier: Modifier) {
    val icons = listOf(Icons.Rounded.Home, Icons.Rounded.LibraryMusic, Icons.Rounded.GraphicEq, Icons.Rounded.Search, Icons.Rounded.Palette)
    var finger by remember { mutableStateOf<Offset?>(null) }
    var last by remember { mutableStateOf(Offset.Zero) }
    var lift by remember { mutableStateOf(0f) }
    val pick by rememberUpdatedState(select)
    val current by rememberUpdatedState(tab)
    val isTop by rememberUpdatedState(top)
    val fixed by rememberUpdatedState(locked)
    val press by animateFloatAsState(if (finger != null) 1f else 0f, spring(.4f, 350f), label = "press")
    val y by animateFloatAsState(lift, spring(.5f, 300f), label = "lift")
    BoxWithConstraints(modifier.fillMaxWidth().height(68.dp).offset { IntOffset(0, y.toInt()) }
        .graphicsLayer {
            scaleX = 1f + .035f * press
            scaleY = 1f + .07f * press
            translationX = finger?.takeIf { !fixed }?.let { (it.x - size.width / 2) * .025f } ?: 0f
        }) {
        val w = constraints.maxWidth.toFloat()
        val cell = w / icons.size
        val goal = finger?.let { (it.x - cell / 2).coerceIn(0f, w - cell) } ?: (tab * cell)
        val x by animateFloatAsState(goal, spring(.62f, 320f), label = "lens")
        // the drop stretches while it travels and settles with a wobble
        val stretch by animateFloatAsState((abs(goal - x) / cell).coerceAtMost(1f), spring(.35f, 600f), label = "stretch")
        Box(Modifier.fillMaxSize().shadow(20.dp, CircleShape).liquid(34)
            .drawBehind {
                if (press > 0f) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = (.4f * press).coerceIn(0f, 1f)), Color.Transparent), last, size.height * 1.4f), size.height * 1.4f, last)
            }
            .pointerInput(w) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var p = down.position
                    var dy = 0f
                    finger = p; last = p
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        p = change.position
                        dy = p.y - down.position.y
                        finger = p; last = p
                        lift = if (fixed) 0f else dy * if (abs(dy) > size.height) .6f else .08f
                        change.consume()
                    }
                    if (!fixed && abs(dy) > size.height * 2) move(!isTop)
                    else pick((p.x / cell).toInt().coerceIn(0, 4))
                    finger = null; lift = 0f
                }
            })
        Box(Modifier.offset { IntOffset(x.toInt(), 0) }.width(maxWidth / 5).fillMaxHeight().padding(4.dp)
            .graphicsLayer { scaleX = 1f + .45f * stretch + .18f * press; scaleY = 1f - .18f * stretch + .22f * press }
            .liquid(40, 1.3f).background(Color.White.copy(alpha = .08f)))
        Row(Modifier.fillMaxSize()) {
            icons.forEachIndexed { i, icon ->
                val near = finger?.let { (1f - abs(it.x - (i + .5f) * cell) / cell).coerceAtLeast(0f) } ?: 0f
                val s by animateFloatAsState(1f + .4f * near + if (i == current) .1f else 0f, spring(.4f, 450f), label = "icon")
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Icon(icon, null, Modifier.size(28.dp).scale(s), Color.White) }
            }
        }
    }
}
