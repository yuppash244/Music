package com.yup.music

import androidx.compose.animation.core.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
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
fun Dock(
    tab: Int,
    top: Boolean,
    locked: Boolean,
    select: (Int) -> Unit,
    move: (Boolean) -> Unit,
    modifier: Modifier,
    song: Song? = null,
    compactPlayer: Boolean = false,
    openPlayer: () -> Unit = {}
) {
    val filled = listOf(Icons.Rounded.Home, Icons.Rounded.LibraryMusic, Icons.Rounded.GraphicEq, Icons.Rounded.Search, Icons.Rounded.Settings)
    val outline = listOf(Icons.Outlined.Home, Icons.Outlined.LibraryMusic, Icons.Outlined.GraphicEq, Icons.Outlined.Search, Icons.Outlined.Settings)
    var finger by remember { mutableStateOf<Float?>(null) }
    var lift by remember { mutableStateOf(0f) }
    val pick by rememberUpdatedState(select)
    val open by rememberUpdatedState(openPlayer)
    val isTop by rememberUpdatedState(top)
    val fixed by rememberUpdatedState(locked)
    val showPlayer = compactPlayer && song != null
    val pulse = rememberInfiniteTransition(label = "dock-art-pulse").animateFloat(1f, 1.045f,
        infiniteRepeatable(tween(1250, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "art-pulse")
    val playerProgress by animateFloatAsState(if (showPlayer) 1f else 0f,
        spring(dampingRatio = .72f, stiffness = 360f), label = "dock-player-slot")
    val press by animateFloatAsState(if (finger != null) 1f else 0f, spring(.55f, 420f), label = "press")
    val y by animateFloatAsState(lift, spring(.6f, 300f), label = "lift")
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxWidth().height(66.dp).offset { IntOffset(0, y.toInt()) }
        .graphicsLayer { scaleX = 1f + .025f * press; scaleY = 1f + .06f * press }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val baseCell = w / 6f
        val playerWidthPx = baseCell * playerProgress
        val navCell = (w - playerWidthPx) / 5f
        val selectedCenter = playerWidthPx + (tab + .5f) * navCell
        val goal = finger?.coerceIn(playerWidthPx + navCell * .4f, w - navCell * .4f) ?: selectedCenter
        val center by animateFloatAsState(goal, spring(.72f, 480f), label = "bubble")
        val stretch by animateFloatAsState((abs(goal - center) / navCell).coerceAtMost(1f), spring(.5f, 700f), label = "stretch")
        val rest = h * .88f
        val width = (rest + (navCell * 1.35f - rest) * press + stretch * navCell * .45f).coerceAtLeast(rest * .8f)
        val height = rest + h * .1f * press - stretch * h * .12f

        Box(Modifier.fillMaxSize().shadow(20.dp, CircleShape).liquid(33)
            .pointerInput(w, playerProgress) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var p = down.position
                    var dy = 0f
                    var moved = false
                    val startedOnPlayer = showPlayer && down.position.x < playerWidthPx
                    if (!startedOnPlayer) finger = p.x
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        p = change.position
                        dy = p.y - down.position.y
                        if (abs(p.x - down.position.x) > viewConfiguration.touchSlop ||
                            abs(dy) > viewConfiguration.touchSlop) moved = true
                        if (!startedOnPlayer) finger = p.x
                        lift = if (fixed) 0f else dy * if (abs(dy) > size.height) .6f else .08f
                        change.consume()
                    }
                    if (startedOnPlayer && !moved) {
                        open()
                    } else if (!fixed && abs(dy) > size.height * 2) {
                        move(!isTop)
                    } else if (!startedOnPlayer) {
                        val navIndex = ((p.x - playerWidthPx) / navCell).toInt().coerceIn(0, 4)
                        pick(navIndex)
                    }
                    finger = null
                    lift = 0f
                }
            }) {
            Box(Modifier.offset { IntOffset((center - width / 2).toInt(), ((h - height) / 2).toInt()) }
                .requiredSize(with(density) { width.toDp() }, with(density) { height.toDp() })
                .align(Alignment.TopStart)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .25f - .08f * press),
                    Color.White.copy(alpha = .075f), Color.White.copy(alpha = .17f - .05f * press))), CircleShape)
                .border(1.5.dp, Brush.verticalGradient(listOf(Color(0xDFFFFFFF), Color(0x35FFFFFF), Color(0x99FFFFFF))), CircleShape))

            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(with(density) { playerWidthPx.toDp() }).fillMaxHeight(),
                    contentAlignment = Alignment.Center) {
                    if (song != null) {
                        Box(Modifier.size(46.dp).graphicsLayer {
                            alpha = playerProgress
                            scaleX = .78f + .22f * playerProgress
                            scaleY = .78f + .22f * playerProgress
                        }.shadow(10.dp, CircleShape).clip(CircleShape)
                            .border(1.dp, Color(0xCCFFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                            Cover(song.uri, Modifier.fillMaxSize().graphicsLayer {
                                scaleX = if (Player.playing) pulse.value else 1f
                                scaleY = if (Player.playing) pulse.value else 1f
                            }, 23)
                            Box(Modifier.align(Alignment.BottomEnd).size(19.dp)
                                .background(Color(0xDD171820), CircleShape)
                                .border(1.dp, Color(0x99FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    "Open player", Modifier.size(12.dp), Color.White)
                            }
                        }
                    }
                }
                filled.indices.forEach { i ->
                    val s by animateFloatAsState(if (i == tab) 1.08f + .1f * press else 1f,
                        spring(.5f, 500f), label = "dock-icon")
                    Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
                        AnimatedContent(
                            targetState = i == tab,
                            transitionSpec = {
                                (scaleIn(spring(dampingRatio = .62f, stiffness = 520f), initialScale = .55f) + fadeIn(tween(110))) togetherWith
                                    (scaleOut(tween(100), targetScale = .7f) + fadeOut(tween(90)))
                            },
                            label = "dock-icon-state"
                        ) { selected ->
                            Icon(if (selected) filled[i] else outline[i], null,
                                Modifier.size(27.dp).scale(s),
                                Color.White.copy(alpha = if (selected) 1f else .76f))
                        }
                    }
                }
            }
        }
    }
}
