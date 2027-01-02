package com.yup.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable
fun Dock(tab: Int, top: Boolean, locked: Boolean, select: (Int) -> Unit, move: (Boolean) -> Unit, modifier: Modifier) {
    val filled = listOf(Icons.Rounded.Home, Icons.Rounded.LibraryMusic, Icons.Rounded.GraphicEq, Icons.Rounded.Search, Icons.Rounded.Settings)
    val outline = listOf(Icons.Outlined.Home, Icons.Outlined.LibraryMusic, Icons.Outlined.GraphicEq, Icons.Outlined.Search, Icons.Outlined.Settings)
    var finger by remember { mutableStateOf<Float?>(null) }
    var lift by remember { mutableStateOf(0f) }
    val pick by rememberUpdatedState(select)
    val isTop by rememberUpdatedState(top)
    val fixed by rememberUpdatedState(locked)
    val press by animateFloatAsState(if (finger != null) 1f else 0f, spring(.55f, 420f), label = "press")
    val y by animateFloatAsState(lift, spring(.6f, 300f), label = "lift")
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().height(66.dp).offset { IntOffset(0, y.toInt()) }
        .graphicsLayer { scaleX = 1f + .035f * press; scaleY = 1f + .09f * press }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val cell = w / filled.size
        val goal = finger?.coerceIn(cell * .4f, w - cell * .4f) ?: ((tab + .5f) * cell)
        val center by animateFloatAsState(goal, spring(.72f, 480f), label = "bubble")
        val stretch by animateFloatAsState((abs(goal - center) / cell).coerceAtMost(1f), spring(.5f, 700f), label = "stretch")
        // at rest the bubble is a circle, while held it widens into a clear oval
        val rest = h * .88f
        val width = (rest + (cell * 1.35f - rest) * press + stretch * cell * .45f).coerceAtLeast(rest * .8f)
        val height = (rest + h * .1f * press - stretch * h * .12f)
        Box(Modifier.fillMaxSize().shadow(18.dp, CircleShape).liquid(33)
            .pointerInput(w) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var p = down.position
                    var dy = 0f
                    finger = p.x
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        p = change.position
                        dy = p.y - down.position.y
                        finger = p.x
                        lift = if (fixed) 0f else dy * if (abs(dy) > size.height) .6f else .08f
                        change.consume()
                    }
                    if (!fixed && abs(dy) > size.height * 2) move(!isTop)
                    else pick((p.x / cell).toInt().coerceIn(0, 4))
                    finger = null
                    lift = 0f
                }
            })
        Box(Modifier.offset { IntOffset((center - width / 2).toInt(), ((h - height) / 2).toInt()) }
            .requiredSize(with(density) { width.toDp() }, with(density) { height.toDp() })
            .align(Alignment.TopStart)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = .25f - .08f * press),
                        Color.White.copy(alpha = .08f),
                        Color.White.copy(alpha = .16f - .05f * press)
                    )
                ), CircleShape
            )
            .border(1.5.dp, Brush.verticalGradient(listOf(Color(0xCCFFFFFF), Color(0x40FFFFFF), Color(0x99FFFFFF))), CircleShape))
        Row(Modifier.fillMaxSize()) {
            val under = (center / cell).toInt().coerceIn(0, 4)
            filled.indices.forEach { i ->
                val s by animateFloatAsState(if (i == under) 1f + .16f * press else 1f, spring(.5f, 500f), label = "icon")
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
                    Icon(if (i == under) filled[i] else outline[i], null, Modifier.size(27.dp).scale(s), Color.White.copy(alpha = if (i == under) 1f else .76f))
                }
            }
        }
    }
}
