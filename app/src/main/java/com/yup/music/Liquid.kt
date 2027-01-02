package com.yup.music

import android.content.Context
import android.graphics.*
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.*

object Glass { var tint by mutableStateOf(.35f) }

object Wall {
    var version by mutableStateOf(0)
    var soft by mutableStateOf<ImageBitmap?>(null)
    var size by mutableStateOf(IntSize.Zero)
    fun file(c: Context) = File(c.filesDir, "wallpaper")
}

private fun loadPhoto(c: Context, w: Int, h: Int): Bitmap? = runCatching {
    val f = Wall.file(c)
    val src = if (!f.exists()) null
    else if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / 1600))
    } else BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 2 })
    src?.let {
        val scale = max(w / it.width.toFloat(), h / it.height.toFloat())
        val cw = (w / scale).toInt().coerceIn(1, it.width)
        val ch = (h / scale).toInt().coerceIn(1, it.height)
        Bitmap.createBitmap(it, (it.width - cw) / 2, (it.height - ch) / 2, cw, ch)
    }
}.getOrNull()

// a tiny, blurred copy of the wallpaper: glass surfaces show the part that is behind them
private fun soften(photo: Bitmap?, look: Look, accent: Int, w: Int, h: Int): Bitmap {
    val sw = max(2, w / 16)
    val sh = max(2, h / 16)
    val out = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    if (photo != null) {
        var b: Bitmap = photo
        while (b.width > sw * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, max(1, b.height / 2), true)
        canvas.drawBitmap(Bitmap.createScaledBitmap(b, sw, sh, true), 0f, 0f, null)
        canvas.drawColor(0x40000000)
        val px = IntArray(sw * sh)
        out.getPixels(px, 0, sw, 0, 0, sw, sh)
        repeat(2) {
            val old = px.copyOf()
            for (y in 0 until sh) for (x in 0 until sw) {
                var r = 0; var g = 0; var bl = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val p = old[(y + dy).coerceIn(0, sh - 1) * sw + (x + dx).coerceIn(0, sw - 1)]
                    r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255
                }
                px[y * sw + x] = android.graphics.Color.rgb(r / 9, g / 9, bl / 9)
            }
        }
        out.setPixels(px, 0, sw, 0, 0, sw, sh)
    } else {
        val paint = Paint()
        paint.shader = LinearGradient(0f, 0f, 0f, sh.toFloat(), look.top.toInt(), look.bottom.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, sw.toFloat(), sh.toFloat(), paint)
        if (look.top != look.bottom) for ((x, y) in listOf(.9f to .25f, .05f to .75f)) {
            paint.shader = RadialGradient(sw * x, sh * y, sw * .85f, accent and 0x00FFFFFF or 0x77000000, accent and 0x00FFFFFF, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, sw.toFloat(), sh.toFloat(), paint)
        }
    }
    return out
}

@Composable
fun Backdrop(look: Look, accent: Color) {
    val c = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val photo by produceState<Bitmap?>(null, Wall.version) { value = withContext(Dispatchers.IO) { loadPhoto(c, w, h) } }
        val soft = remember(photo, look, accent, w, h) { soften(photo, look, accent.toArgb(), w, h).asImageBitmap() }
        SideEffect { Wall.soft = soft; Wall.size = IntSize(w, h) }
        val sharp = photo
        if (sharp == null) Image(soft, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        else {
            Image(sharp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color(0x55000000)))
        }
    }
}

fun Modifier.frost(r: Int, solid: Float, lift: Float): Modifier = composed {
    var at by remember { mutableStateOf(Offset.Zero) }
    val shape = RoundedCornerShape(r.dp)
    onGloballyPositioned { at = it.positionInRoot() }.clip(shape).drawBehind {
        Wall.soft?.let {
            drawImage(it, dstOffset = IntOffset(-at.x.roundToInt(), -at.y.roundToInt()), dstSize = Wall.size, alpha = solid, filterQuality = FilterQuality.Low)
        }
        drawRect(Color.White.copy(alpha = lift))
        drawRect(Brush.verticalGradient(listOf(Color(0x30FFFFFF), Color(0x03FFFFFF), Color(0x14FFFFFF))))
    }.border(1.dp, Brush.linearGradient(listOf(Color(0xB3FFFFFF), Color(0x12FFFFFF), Color(0x0DFFFFFF), Color(0x66FFFFFF))), shape)
}

fun Modifier.glass(r: Int = 28, fill: Float = .14f) = frost(r, 1f, fill * .6f)
fun Modifier.liquid(r: Int, zoom: Float = 1f) = frost(r, .95f + Glass.tint * .05f, .07f)

// cheap glass for long lists: it does not sample the wallpaper, so scrolling stays fast
fun Modifier.tile(r: Int, strength: Float): Modifier = clip(RoundedCornerShape(r.dp))
    .background(Color.White.copy(alpha = strength))
    .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(r.dp))
