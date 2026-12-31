package com.yup.music

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.io.File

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

@Composable
fun Now() {
    val c = LocalContext.current
    var pos by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { pos = Player.position; delay(100) } }
    val song = Player.songs.getOrNull(Player.index) ?: return
    var showLyrics by remember { mutableStateOf(false) }
    var names by remember { mutableStateOf(false) }
    var artOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val text = remember(song.uri, Extras.version, Extras.words) { Extras.file(c, song.uri, "lyrics").takeIf { it.exists() }?.readText() ?: "" }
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
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) runCatching {
            c.contentResolver.openInputStream(u)!!.use { i -> Extras.file(c, song.uri, "art").outputStream().use { i.copyTo(it) } }
            Extras.version++
        }
    }
    val size by animateFloatAsState(if (Player.playing) 1f else .82f, spring(.5f, 180f), label = "cover")
    val bg = art(song.uri)

    Box(Modifier.fillMaxSize().background(Looks.current(c).brush)) {
        if (bg != null) Image(bg, null, Modifier.fillMaxSize().alpha(.25f), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 90.dp, bottom = 36.dp).pointerInput(Unit) {
            var total = 0f
            detectVerticalDragGestures(onDragStart = { total = 0f },
                onDragEnd = { if (total < -100) showLyrics = true else if (total > 100) showLyrics = false }) { _, d -> total += d }
        }, horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedContent(showLyrics, Modifier.weight(1f).fillMaxWidth(), label = "view",
                transitionSpec = { (fadeIn(tween(350)) + scaleIn(initialScale = .9f)) togetherWith fadeOut(tween(150)) }) { lyrics ->
                if (lyrics) LyricsView(text, pos, status) else {
                    var swipe by remember { mutableStateOf(0f) }
                    Box(Modifier.fillMaxSize().pointerInput(Unit) {
                        detectHorizontalDragGestures(onDragEnd = {
                            if (swipe < -120) Player.step(c, 1) else if (swipe > 120) Player.step(c, -1)
                            swipe = 0f
                        }) { _, d -> swipe += d }
                    }, Alignment.Center) {
                        Cover(song.uri, Modifier.offset { IntOffset(swipe.toInt(), 0) }.fillMaxWidth().aspectRatio(1f).scale(size)
                            .shadow(32.dp, androidx.compose.foundation.shape.RoundedCornerShape(28.dp)), 28)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Column(Modifier.fillMaxWidth()) {
                Text(song.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Color(0xAAFFFFFF), maxLines = 1)
            }
            val d = Player.duration
            WaveBar(if (d > 0) pos.toFloat() / d else 0f, Player.playing) { pos = (it * d).toInt(); Player.seek(pos) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(time(pos), color = Color(0x99FFFFFF), fontSize = 12.sp); Text(time(d), color = Color(0x99FFFFFF), fontSize = 12.sp)
            }
            Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(30.dp), Alignment.CenterVertically) {
                IconButton({ Player.step(c, -1) }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(44.dp), Color.White) }
                Box(Modifier.size(76.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White).clickable { Player.toggle(c) }, Alignment.Center) {
                    Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", Modifier.size(44.dp), Color.Black)
                }
                IconButton({ Player.step(c, 1) }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(44.dp), Color.White) }
            }
            Row(Modifier.fillMaxWidth().glass(24).padding(vertical = 4.dp)) {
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
            confirmButton = { TextButton({ Extras.file(c, song.uri, "lyrics").let { f -> if (draft.isBlank()) f.delete() else f.writeText(draft) }; Extras.words++; editing = null; showLyrics = true }) { Text("Save") } },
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
