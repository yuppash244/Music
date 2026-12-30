package com.yup.music

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.math.*

fun Context.title(u: Uri): String = runCatching {
    contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0).substringBeforeLast('.') else null
    }
}.getOrNull() ?: "Unknown song"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("music", MODE_PRIVATE)
        if (Player.songs.isEmpty()) Player.songs = prefs.getString("songs", "")!!.split("\n").filter { it.isNotEmpty() }.map(Uri::parse)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { App() } }
    }
}

fun Modifier.glass(r: Int = 30) = clip(RoundedCornerShape(r.dp))
    .background(Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color(0x12FFFFFF))))
    .border(1.dp, Brush.linearGradient(listOf(Color(0x99FFFFFF), Color(0x14FFFFFF), Color(0x55FFFFFF))), RoundedCornerShape(r.dp))

@Composable
fun Pill(text: String, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1f else 0.95f, spring(Spring.DampingRatioMediumBouncy), label = "s")
    val c = MaterialTheme.colorScheme.primary
    Box(modifier.scale(scale).glass().background(if (selected) c.copy(alpha = .55f) else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp), Alignment.Center) { Text(text, color = Color.White) }
}

@Composable
fun App() {
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("music", Context.MODE_PRIVATE) }
    var hue by remember { mutableStateOf(prefs.getFloat("hue", 345f)) }
    var hue2 by remember { mutableStateOf(prefs.getFloat("hue2", 45f)) }
    var dark by remember { mutableStateOf(prefs.getFloat("dark", .12f)) }
    var tab by remember { mutableStateOf(0) }
    var side by remember { mutableStateOf(prefs.getString("side", "bottom")!!) }
    val a = Color.hsv(hue, .8f, 1f)
    val b = Color.hsv(hue2, .8f, 1f)
    fun saveTheme() = prefs.edit().putFloat("hue", hue).putFloat("hue2", hue2).putFloat("dark", dark).apply()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { runCatching { c.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        Player.songs = (Player.songs + uris).distinct()
        prefs.edit().putString("songs", Player.songs.joinToString("\n")).apply()
    }
    val drift by rememberInfiniteTransition(label = "bg").animateFloat(0f, 1f,
        infiniteRepeatable(tween(12000), RepeatMode.Reverse), label = "d")

    LaunchedEffect(Player.effect, Player.on, Player.playing) {
        var t = 0f
        while (Player.playing && Player.on && Player.effect == "3D rotate") {
            t += .05f; Player.pan(sin(t)); delay(50)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = a, secondary = b)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.hsv(hue, .45f, dark))) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            Canvas(Modifier.fillMaxSize()) {
                fun orb(color: Color, o: Offset) = drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .55f), Color.Transparent), o, w), w, o)
                orb(a, Offset(w * drift * .6f, h * .15f))
                orb(b, Offset(w * (1 - drift * .5f), h * (.9f - drift * .2f)))
            }
            val pad = PaddingValues(start = if (side == "left") 100.dp else 20.dp, end = if (side == "right") 100.dp else 20.dp,
                top = if (side == "top") 100.dp else 24.dp, bottom = if (side == "bottom") 100.dp else 24.dp)
            AnimatedContent(tab, Modifier.fillMaxSize().padding(pad), transitionSpec = {
                (fadeIn(tween(350)) + scaleIn(initialScale = .92f)) togetherWith fadeOut(tween(200))
            }, label = "tab") { page ->
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (page) {
                        0 -> item { NowPlaying(a, b) { pick.launch(arrayOf("audio/*")) } }
                        1 -> {
                            item { Pill("Add songs") { pick.launch(arrayOf("audio/*")) } }
                            itemsIndexed(Player.songs) { i, u ->
                                Pill(remember(u) { c.title(u) }, i == Player.index, Modifier.fillMaxWidth()) { Player.play(c, i) }
                            }
                        }
                        2 -> {
                            item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Pill(if (Player.on) "Effects on" else "Effects off", Player.on) { Player.on = !Player.on; Player.apply() }
                                Pill("Boost", Player.boost) { Player.boost = !Player.boost; Player.apply() }
                            } }
                            item { Slider(Player.volume, { Player.volume = it; Player.pan(0f) }) }
                            items(EFFECTS) { n ->
                                val used = Player.on && Player.effect == n
                                Pill(if (used) "$n  (in use)" else n, used, Modifier.fillMaxWidth()) { Player.effect = n; Player.on = true; Player.apply() }
                            }
                        }
                        else -> item {
                            Column(Modifier.glass().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Sunset" to (345f to 45f), "Ocean" to (218f to 170f), "Aurora" to (260f to 145f)).forEach { (n, p) ->
                                        Pill(n) { hue = p.first; hue2 = p.second; saveTheme() }
                                    }
                                }
                                Text("Accent one", color = a); Slider(hue, { hue = it; saveTheme() }, valueRange = 0f..360f)
                                Text("Accent two", color = b); Slider(hue2, { hue2 = it; saveTheme() }, valueRange = 0f..360f)
                                Text("Background brightness", color = Color.White); Slider(dark, { dark = it; saveTheme() }, valueRange = 0f..0.3f)
                            }
                        }
                    }
                }
            }

            // Movable dock: drag it, and it snaps to the nearest edge
            var size by remember { mutableStateOf(IntSize.Zero) }
            var drag by remember { mutableStateOf<Offset?>(null) }
            val m = 24f
            val target = when (side) {
                "top" -> Offset((w - size.width) / 2, m)
                "left" -> Offset(m, (h - size.height) / 2)
                "right" -> Offset(w - size.width - m, (h - size.height) / 2)
                else -> Offset((w - size.width) / 2, h - size.height - m)
            }
            val pos by animateOffsetAsState(drag ?: target, if (drag == null) spring(.65f, 300f) else snap(), label = "dock")
            val dockMod = Modifier.offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }.onSizeChanged { size = it }
                .pointerInput(target) {
                    detectDragGestures(
                        onDragStart = { drag = target },
                        onDrag = { change, d -> change.consume(); drag = drag?.plus(d) },
                        onDragCancel = { drag = null },
                        onDragEnd = {
                            drag?.let {
                                val x = (it.x + size.width / 2) / w
                                val y = (it.y + size.height / 2) / h
                                side = listOf("left" to x, "right" to 1 - x, "top" to y, "bottom" to 1 - y).minByOrNull { p -> p.second }!!.first
                                prefs.edit().putString("side", side).apply()
                            }
                            drag = null
                        })
                }.glass(40).padding(8.dp)
            val buttons = @Composable {
                listOf("Play", "Songs", "FX", "Theme").forEachIndexed { i, n -> Pill(n, tab == i) { tab = i } }
            }
            if (side == "left" || side == "right") Column(dockMod, horizontalAlignment = Alignment.CenterHorizontally) { buttons() }
            else Row(dockMod) { buttons() }
        }
    }
}

@Composable
fun NowPlaying(a: Color, b: Color, add: () -> Unit) {
    val c = LocalContext.current
    var pos by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { pos = Player.position; delay(300) } }
    val phase by rememberInfiniteTransition(label = "v").animateFloat(0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "p")
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().height(230.dp).glass().padding(24.dp)) {
            val brush = Brush.horizontalGradient(listOf(a, b))
            for (i in 0 until 21) {
                val env = sin(PI * (i + 1) / 22).toFloat()
                val live = if (Player.playing) .35f + .65f * abs(sin(phase + i * 1.7f)) else .15f
                val len = size.height * env * live
                val x = size.width * (i + .5f) / 21
                drawLine(brush, Offset(x, (size.height - len) / 2), Offset(x, (size.height + len) / 2), size.width / 40, StrokeCap.Round)
            }
        }
        val song = Player.songs.getOrNull(Player.index)
        Text(song?.let { c.title(it) } ?: "Add songs to start", color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        val d = Player.duration
        Slider(if (d > 0) pos.toFloat() / d else 0f, { Player.seek((it * d).toInt()); pos = (it * d).toInt() })
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Pill("Prev") { Player.play(c, Player.index - 1) }
            Pill(if (Player.playing) "Pause" else "Play", true) { if (song == null) add() else Player.toggle(c) }
            Pill("Next") { Player.play(c, Player.index + 1) }
        }
    }
}
