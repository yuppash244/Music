package com.yup.music

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.min

object Extras {
    var version by mutableStateOf(0)
    var words by mutableStateOf(0)
    fun file(c: Context, u: Uri, type: String) = File(c.filesDir, "$type-${u.lastPathSegment}")
}

fun time(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

fun lyricLines(text: String): List<Pair<Int?, String>> = text.lines().map { line ->
    val m = Regex("""^\[(\d+):(\d+(?:\.\d+)?)](.*)""").find(line.trim())
    if (m == null) null to line else (m.groupValues[1].toInt() * 60000 + (m.groupValues[2].toFloat() * 1000).toInt()) to m.groupValues[3].trim()
}

// The full player as a sheet that springs up and follows the finger when pulled down
@Composable
fun PlayerSheet(open: Boolean, close: () -> Unit) {
    val slide = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var height by remember { mutableStateOf(1600f) }
    LaunchedEffect(open) { slide.animateTo(if (open) 0f else 1f, spring(.9f, 280f)) }
    val visible by remember { derivedStateOf { slide.value < .998f } }
    if (!open && !visible) return
    BackHandler(open) { close() }
    Box(Modifier.fillMaxSize().graphicsLayer {
        height = size.height
        translationY = slide.value * size.height
        shape = RoundedCornerShape(min(40f, slide.value * 600f).coerceAtLeast(0f).dp)
        clip = true
    }.pointerInput(Unit) { detectTapGestures { } }) {
        Now(pull = { px -> scope.launch { slide.snapTo((px / height).coerceIn(0f, 1f)) } },
            release = { if (slide.value > .18f) close() else scope.launch { slide.animateTo(0f, spring(.8f, 350f)) } })
        IconButton(close, Modifier.padding(top = 36.dp, start = 12.dp)) {
            Icon(Icons.Rounded.KeyboardArrowDown, "Close", Modifier.size(34.dp), Color.White)
        }
    }
}

// slowly turning colours taken from the cover
@Composable
private fun Aurora(uri: Uri) {
    val img = art(uri)
    val turn = rememberInfiniteTransition(label = "aurora").animateFloat(0f, 360f,
        infiniteRepeatable(tween(70000, easing = LinearEasing)), label = "turn")
    Crossfade(img, animationSpec = tween(900), label = "background") { picture ->
        if (picture != null) {
            val tiny = remember(picture) {
                Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(picture.asAndroidBitmap(), 64, 64, true), 12, 12, true).asImageBitmap()
            }
            Image(tiny, null, Modifier.fillMaxSize().graphicsLayer { rotationZ = turn.value; scaleX = 2.6f; scaleY = 2.6f },
                contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0x73000000)))
}

// only this part redraws while the song moves along
@Composable
private fun Progress(position: State<Int>) {
    val d = Player.duration
    val pos = position.value
    WaveBar(if (d > 0) pos.toFloat() / d else 0f, Player.playing) { Player.seek((it * d).toInt()) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(time(pos), color = Color(0x99FFFFFF), fontSize = 12.sp)
        Text(time(d), color = Color(0x99FFFFFF), fontSize = 12.sp)
    }
}

@Composable
fun Now(pull: (Float) -> Unit, release: () -> Unit) {
    val c = LocalContext.current
    val song = Player.songs.getOrNull(Player.index) ?: return
    val scope = rememberCoroutineScope()
    var showLyrics by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var names by remember { mutableStateOf(false) }
    var artOpen by remember { mutableStateOf(false) }
    val position = remember { mutableStateOf(Player.position) }
    LaunchedEffect(Unit) { while (true) { position.value = Player.position; delay(100) } }
    val text = remember(song.uri, Extras.words) { Extras.file(c, song.uri, "lyrics").takeIf { it.exists() }?.readText() ?: "" }
    var status by remember(song.uri) { mutableStateOf("") }
    LaunchedEffect(song.uri, song.title, song.artist) {
        val file = Extras.file(c, song.uri, "lyrics")
        if (file.exists()) return@LaunchedEffect
        status = "Finding lyrics…"
        while (Player.duration == 0) delay(200)
        val seconds = Player.duration / 1000
        withContext(Dispatchers.IO) { runCatching { findLyrics(song.title, song.artist, seconds) } }
            .onSuccess { if (it != null) { file.writeText(it); Extras.words++ } else status = "No lyrics found for this song" }
            .onFailure { status = "Couldn’t get lyrics. Check your internet." }
    }
    val sync = remember { c.getSharedPreferences("sync", Context.MODE_PRIVATE) }
    var offset by remember(song.uri) { mutableStateOf(sync.getInt(song.uri.toString(), 0)) }
    var other by remember(song.uri) { mutableStateOf(0) }
    val shift = { ms: Int -> offset = ms; sync.edit().putInt(song.uri.toString(), ms).apply() }
    val another: () -> Unit = {
        other++
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { findLyrics(song.title, song.artist, Player.duration / 1000, other) } }
                .onSuccess { if (it != null) { Extras.file(c, song.uri, "lyrics").writeText(it); shift(0); Extras.words++ } }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) runCatching {
            c.contentResolver.openInputStream(u)!!.use { i -> Extras.file(c, song.uri, "art").outputStream().use { i.copyTo(it) } }
            Extras.version++
        }
    }
    val pullNow by rememberUpdatedState(pull)
    val releaseNow by rememberUpdatedState(release)

    Box(Modifier.fillMaxSize().background(Looks.current(c).brush)) {
        Aurora(song.uri)
        Column(Modifier.fillMaxSize().pointerInput(Unit) {
            var total = 0f
            detectVerticalDragGestures(onDragStart = { total = 0f },
                onDragEnd = {
                    if (!showLyrics && total < -100) showLyrics = true
                    else if (showLyrics && total > 100) showLyrics = false
                    else releaseNow()
                }, onDragCancel = { releaseNow() }) { _, d -> total += d; if (!showLyrics) pullNow(total) }
        }.padding(start = 28.dp, end = 28.dp, top = 90.dp, bottom = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val big = minOf(maxWidth, maxHeight)
                val density = LocalDensity.current
                val bigPx = with(density) { big.toPx() }
                val smallPx = with(density) { 60.dp.toPx() }
                val wide = constraints.maxWidth.toFloat()
                val tall = constraints.maxHeight.toFloat()
                val morph = animateFloatAsState(if (showLyrics) 1f else 0f, spring(.84f, 240f), label = "morph")
                val play = animateFloatAsState(if (Player.playing) 1f else .76f, spring(.56f, 190f), label = "play")
                val swipe = remember { Animatable(0f) }
                val leaving by remember { derivedStateOf { morph.value > .02f } }
                if (showLyrics || leaving) Box(Modifier.fillMaxSize().padding(top = 74.dp).graphicsLayer {
                    alpha = morph.value.coerceIn(0f, 1f)
                    translationY = (1f - morph.value) * 180f
                }) { LyricsView(text, { position.value }, status, offset, shift, another) }
                if (showLyrics) Column(Modifier.padding(start = 74.dp, top = 8.dp).graphicsLayer { alpha = morph.value.coerceIn(0f, 1f) }) {
                    Text(song.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = Color(0xAAFFFFFF), fontSize = 13.sp, maxLines = 1)
                }
                // the cover only scales and moves on the graphics chip, so it never re-lays out mid-animation
                Box(Modifier.align(Alignment.Center).size(big).graphicsLayer {
                    val m = morph.value
                    val s = play.value + (smallPx / bigPx - play.value) * m
                    scaleX = s
                    scaleY = s
                    translationX = swipe.value + m * (smallPx / 2 - wide / 2)
                    translationY = m * (smallPx / 2 - tall / 2)
                    rotationZ = swipe.value / 80f
                    shadowElevation = 26.dp.toPx() * (1f - m).coerceIn(0f, 1f)
                    shape = RoundedCornerShape(36.dp)
                    clip = true
                }.clickable(enabled = showLyrics) { showLyrics = false }.pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragEnd = {
                        scope.launch {
                            if (swipe.value < -140) Player.step(c, 1) else if (swipe.value > 140) Player.step(c, -1)
                            swipe.animateTo(0f, spring(.65f, 300f))
                        }
                    }) { _, d -> scope.launch { swipe.snapTo(swipe.value + d) } }
                }) {
                    AnimatedContent(song.uri, label = "art", transitionSpec = {
                        (fadeIn(tween(450)) + scaleIn(spring(.8f, 220f), .9f)) togetherWith fadeOut(tween(300))
                    }) { Cover(it, Modifier.fillMaxSize(), 0) }
                }
            }
            Spacer(Modifier.height(20.dp))
            AnimatedVisibility(!showLyrics) {
                Column(Modifier.fillMaxWidth()) {
                    Text(song.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = Color(0xAAFFFFFF), maxLines = 1)
                }
            }
            Progress(position)
            Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(30.dp), Alignment.CenterVertically) {
                Box(Modifier.size(60.dp).press { Player.step(c, -1) }, Alignment.Center) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(44.dp), Color.White) }
                Box(Modifier.size(76.dp).press { Player.toggle(c) }.background(Color.White, androidx.compose.foundation.shape.CircleShape), Alignment.Center) {
                    AnimatedContent(Player.playing, label = "play", transitionSpec = { scaleIn(initialScale = .4f) + fadeIn() togetherWith scaleOut(targetScale = .4f) + fadeOut() }) {
                        Icon(if (it) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", Modifier.size(44.dp), Color.Black)
                    }
                }
                Box(Modifier.size(60.dp).press { Player.step(c, 1) }, Alignment.Center) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(44.dp), Color.White) }
            }
            Row(Modifier.fillMaxWidth().glass(40).padding(vertical = 4.dp)) {
                Action(Icons.Rounded.Notes, if (showLyrics) "Cover" else "Lyrics") { showLyrics = !showLyrics }
                Action(Icons.Rounded.Edit, "Names") { names = true }
                Action(Icons.Rounded.EditNote, "Write") { editing = text }
                Action(Icons.Rounded.Image, "Artwork") { artOpen = true }
                Action(Icons.Rounded.Refresh, "Reset") { Extras.file(c, song.uri, "art").delete(); Extras.version++ }
            }
        }
    }
    if (names) EditDialog(Player.index) { names = false }
    if (artOpen) ArtDialog(song, { pick.launch("image/*") }) { artOpen = false }
    editing?.let { draft ->
        AlertDialog({ editing = null },
            title = { Text("Lyrics") },
            text = { OutlinedTextField(draft, { editing = it }, Modifier.height(300.dp), placeholder = { Text("Paste lyrics. Lines like [01:23.00] follow the song.") }) },
            confirmButton = {
                TextButton({
                    val f = Extras.file(c, song.uri, "lyrics")
                    if (draft.isBlank()) f.delete() else f.writeText(draft)
                    Extras.words++; editing = null; showLyrics = true
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel") } })
    }
}

@Composable
fun RowScope.Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, click: () -> Unit) {
    Column(Modifier.weight(1f).press(click).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), Color.White)
        Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1)
    }
}
