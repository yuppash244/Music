package com.yup.music

import android.graphics.Bitmap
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
    var image by mutableStateOf<ImageBitmap?>(null)
    var size = IntSize.Zero
    var tint by mutableStateOf(.35f)
}

// Records the screen behind the glass and keeps a small soft copy of it
fun Modifier.backdrop(): Modifier = composed {
    val layer = rememberGraphicsLayer()
    LaunchedEffect(layer) {
        while (true) {
            runCatching {
                val full = layer.toImageBitmap()
                val small = withContext(Dispatchers.Default) {
                    var b = full.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
                    repeat(2 + (Glass.tint * 2).roundToInt()) { b = Bitmap.createScaledBitmap(b, max(1, b.width / 2), max(1, b.height / 2), true) }
                    b.asImageBitmap()
                }
                Glass.size = IntSize(full.width, full.height)
                Glass.image = small
            }
            delay(120)
        }
    }
    drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
}

// zoom above 1 magnifies what is behind, like a lens
fun Modifier.liquid(r: Int, zoom: Float = 1f): Modifier = composed {
    var at by remember { mutableStateOf(Offset.Zero) }
    val shape = RoundedCornerShape(r.dp)
    onGloballyPositioned { at = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            Glass.image?.let {
                scale(zoom) {
                    drawImage(it, dstOffset = IntOffset(-at.x.roundToInt(), -at.y.roundToInt()), dstSize = Glass.size, filterQuality = FilterQuality.Low)
                }
            }
            drawRect(Color(0xFF1C1C1E).copy(alpha = Glass.tint * .8f))
            drawRect(Brush.verticalGradient(listOf(Color(0x30FFFFFF), Color(0x05FFFFFF), Color(0x18FFFFFF))))
        }
        .border(1.2.dp, Brush.linearGradient(listOf(Color(0xCCFFFFFF), Color(0x14FFFFFF), Color(0x14FFFFFF), Color(0x80FFFFFF))), shape)
}
