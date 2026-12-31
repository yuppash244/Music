package com.yup.music

import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

object Glass {
    var layer by mutableStateOf<GraphicsLayer?>(null)
    var tint by mutableStateOf(.35f)
}

fun Modifier.backdrop(): Modifier = composed {
    val content = rememberGraphicsLayer()
    val small = rememberGraphicsLayer()
    DisposableEffect(small) {
        small.compositingStrategy = CompositingStrategy.Offscreen
        Glass.layer = small
        onDispose { Glass.layer = null }
    }
    drawWithContent {
        content.record { this@drawWithContent.drawContent() }
        val f = 4f + Glass.tint * 6f
        small.record(size = IntSize(ceil(size.width / f).toInt(), ceil(size.height / f).toInt())) {
            scale(1f / f, Offset.Zero) { drawLayer(content) }
        }
        drawLayer(content)
    }
}

// zoom above 1 magnifies what is behind, like a lens
fun Modifier.liquid(r: Int, zoom: Float = 1f): Modifier = composed {
    var at by remember { mutableStateOf(Offset.Zero) }
    val shape = RoundedCornerShape(r.dp)
    onGloballyPositioned { at = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            Glass.layer?.let {
                val f = 4f + Glass.tint * 6f
                scale(zoom) { translate(-at.x, -at.y) { scale(f, Offset.Zero) { drawLayer(it) } } }
            }
            drawRect(Color(0xFF1C1C1E).copy(alpha = Glass.tint * .8f))
            drawRect(Brush.verticalGradient(listOf(Color(0x30FFFFFF), Color(0x05FFFFFF), Color(0x18FFFFFF))))
        }
        .border(1.2.dp, Brush.linearGradient(listOf(Color(0xCCFFFFFF), Color(0x14FFFFFF), Color(0x14FFFFFF), Color(0x80FFFFFF))), shape)
}
