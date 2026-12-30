package com.yup.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

fun scan(c: Context): List<Song> = runCatching {
    val out = mutableListOf<Song>()
    val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    c.contentResolver.query(base, arrayOf("_id", "title", "artist"), "is_music != 0", null, "title COLLATE NOCASE")?.use {
        while (it.moveToNext()) out += Song(ContentUris.withAppendedId(base, it.getLong(0)), it.getString(1) ?: "Unknown", it.getString(2) ?: "Unknown artist")
    }
    out
}.getOrDefault(emptyList())

@Composable
fun art(uri: Uri?): ImageBitmap? {
    val c = LocalContext.current
    return produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(c, uri!!)
                    r.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                        ?.let { Bitmap.createScaledBitmap(it, 480, 480, true).asImageBitmap() }
                } finally { r.release() }
            }.getOrNull()
        }
    }.value
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

fun Modifier.glass(r: Int = 28, fill: Float = .14f) = clip(RoundedCornerShape(r.dp))
    .background(Color.White.copy(alpha = fill))
    .border(1.dp, Brush.verticalGradient(listOf(Color(0xAAFFFFFF), Color(0x18FFFFFF), Color(0x66FFFFFF))), RoundedCornerShape(r.dp))

@Composable
fun Cover(uri: Uri?, modifier: Modifier, r: Int) {
    val img = art(uri)
    val a = MaterialTheme.colorScheme.primary
    Box(modifier.clip(RoundedCornerShape(r.dp)).background(Brush.linearGradient(listOf(a, a.copy(alpha = .25f)))), Alignment.Center) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(.45f), Color.White)
    }
}

@Composable
fun App() {
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("music", Context.MODE_PRIVATE) }
    var hue by remember { mutableStateOf(prefs.getFloat("accent", 142f)) }
    var tab by remember { mutableStateOf(0) }
    var dockTop by remember { mutableStateOf(prefs.getBoolean("top", false)) }
    remember { Glass.tint = prefs.getFloat("tint", .35f) }
    var query by remember { mutableStateOf("") }
    val accent = Color.hsv(hue, .7f, 1f)

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var allowed by remember { mutableStateOf(c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(permission) }
    LaunchedEffect(allowed) { if (allowed && !Player.playing) Player.songs = withContext(Dispatchers.IO) { scan(c) } }
    LaunchedEffect(Player.effect, Player.on, Player.playing) {
        var t = 0f
        while (Player.playing && Player.on && Player.effect == "3D rotate") { t += .05f; Player.pan(sin(t)); delay(50) }
    }

    val song = Player.songs.getOrNull(Player.index)
    var open by remember { mutableStateOf(false) }
    BackHandler(open) { open = false }

    MaterialTheme(colorScheme = darkColorScheme(primary = accent, onSurface = Color.White)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF121212))) {
            val pad = PaddingValues(20.dp, if (dockTop) 110.dp else 40.dp, 20.dp, if (dockTop) 100.dp else 180.dp)
            Box(Modifier.fillMaxSize().backdrop().background(Color(0xFF121212))
                .background(Brush.verticalGradient(0f to accent.copy(alpha = .3f), .45f to Color.Transparent))) {
            AnimatedContent(tab, transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(.85f, 300f)) { it / 4 * dir } + fadeIn()) togetherWith fadeOut(tween(120))
            }, label = "tab") { page ->
                when (page) {
                    0 -> Home(pad, allowed) { ask.launch(permission) }
                    1, 3 -> {
                        val list = Player.songs.withIndex().filter { page == 1 || "${it.value.title} ${it.value.artist}".contains(query, true) }
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
                            item {
                                Text(if (page == 1) "Library" else "Search", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(12.dp))
                                if (page == 3) TextField(query, { query = it }, Modifier.fillMaxWidth().glass(), singleLine = true,
                                    placeholder = { Text("Songs or artists") },
                                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                                if (!allowed) Button({ ask.launch(permission) }) { Text("Allow access to your music") }
                                else if (Player.songs.isEmpty()) Text("No music files found on this phone", color = Color.White)
                            }
                            items(list) { (i, s) ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { Player.play(c, i) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Cover(s.uri, Modifier.size(52.dp), 12)
                                    Column(Modifier.padding(start = 14.dp)) {
                                        Text(s.title, color = if (i == Player.index) accent else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                        Text(s.artist, color = Color(0xAAFFFFFF), maxLines = 1, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                    2 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item { Text("Sound", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold) }
                        item {
                            Column(Modifier.glass().padding(18.dp)) {
                                Toggle("Effects", Player.on) { Player.on = it; Player.apply() }
                                Toggle("Volume boost", Player.boost) { Player.boost = it; Player.apply() }
                                Slider(Player.volume, { Player.volume = it; Player.pan(0f) })
                            }
                        }
                        items(EFFECTS) { n ->
                            val used = Player.on && Player.effect == n
                            Row(Modifier.fillMaxWidth().glass(22, if (used) .3f else .1f).clickable { Player.effect = n; Player.on = true; Player.apply() }.padding(18.dp)) {
                                Text(n, Modifier.weight(1f), Color.White)
                                if (used) Icon(Icons.Rounded.Check, "In use", tint = accent)
                            }
                        }
                    }
                    else -> Column(Modifier.fillMaxSize().padding(pad)) {
                        Text("Theme", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        Text("Accent color", color = accent, modifier = Modifier.padding(top = 20.dp))
                        Slider(hue, { hue = it; prefs.edit().putFloat("accent", it).apply() }, valueRange = 0f..360f)
                        Text("Liquid Glass: clear to tinted", color = Color.White, modifier = Modifier.padding(top = 16.dp))
                        Slider(Glass.tint, { Glass.tint = it; prefs.edit().putFloat("tint", it).apply() })
                        Text("Hold the dock and drag it up or down to move it.", color = Color(0xAAFFFFFF))
                    }
                }
            }
            }
            if (song != null) Row(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (dockTop) 24.dp else 104.dp)
                .fillMaxWidth().liquid(22).clickable { open = true }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(song.uri, Modifier.size(44.dp), 6)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(song.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(song.artist, color = Color(0xFFB3B3B3), maxLines = 1, fontSize = 12.sp)
                }
                IconButton({ Player.toggle(c) }) { Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", tint = Color.White) }
            }
            Dock(tab, dockTop, { tab = it }, { dockTop = it; prefs.edit().putBoolean("top", it).apply() },
                Modifier.align(if (dockTop) Alignment.TopCenter else Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 28.dp))
            AnimatedVisibility(open, enter = slideInVertically(spring(.85f, 300f)) { it }, exit = slideOutVertically { it }) {
                Box(Modifier.fillMaxSize().background(Color(0xFF121212))
                    .background(Brush.verticalGradient(listOf(accent.copy(alpha = .45f), Color.Transparent)))
                    .pointerInput(Unit) { detectTapGestures { } }) {
                    Now()
                    IconButton({ open = false }, Modifier.padding(top = 36.dp, start = 12.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Close", Modifier.size(34.dp), Color.White)
                    }
                }
            }
        }
    }
}

@Composable
fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), Color.White)
    Switch(on, set)
}

@Composable
fun Dock(tab: Int, top: Boolean, select: (Int) -> Unit, move: (Boolean) -> Unit, modifier: Modifier) {
    val icons = listOf(Icons.Rounded.Home, Icons.Rounded.LibraryMusic, Icons.Rounded.GraphicEq, Icons.Rounded.Search, Icons.Rounded.Palette)
    var finger by remember { mutableStateOf<Float?>(null) }
    var lift by remember { mutableStateOf(0f) }
    BoxWithConstraints(modifier.fillMaxWidth().height(68.dp).offset { IntOffset(0, lift.toInt()) }) {
        val w = constraints.maxWidth.toFloat()
        val cell = w / icons.size
        val x by animateFloatAsState(finger?.minus(cell / 2)?.coerceIn(0f, w - cell) ?: (tab * cell), spring(.7f, 400f), label = "lens")
        val grow by animateFloatAsState(if (finger != null) 1.22f else 1f, spring(.5f, 500f), label = "grow")
        val pick by rememberUpdatedState(select)
        val isTop by rememberUpdatedState(top)
        Box(Modifier.fillMaxSize().shadow(18.dp, CircleShape).liquid(34)
            .pointerInput(w) { detectTapGestures { pick((it.x / cell).toInt().coerceIn(0, 4)) } }
            .pointerInput(w) {
                detectHorizontalDragGestures(onDragStart = { finger = it.x },
                    onDragEnd = { finger?.let { pick((it / cell).toInt().coerceIn(0, 4)) }; finger = null },
                    onDragCancel = { finger = null }) { p, _ -> finger = p.position.x }
            }
            .pointerInput(w) {
                detectDragGesturesAfterLongPress(onDrag = { p, d -> p.consume(); lift += d.y },
                    onDragEnd = { if (abs(lift) > 200f) move(!isTop); lift = 0f }, onDragCancel = { lift = 0f })
            })
        // the sliding glass lens
        Box(Modifier.offset { IntOffset(x.toInt(), 0) }.width(maxWidth / 5).fillMaxHeight().padding(3.dp).scale(grow).liquid(32, 1.3f))
        Row(Modifier.fillMaxSize()) {
            icons.forEachIndexed { i, icon ->
                val s by animateFloatAsState(if (i == tab) 1.15f else 1f, spring(.45f, 500f), label = "icon")
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Icon(icon, null, Modifier.size(30.dp).scale(s), Color.White) }
            }
        }
    }
}

@Composable
fun Now() {
    val c = LocalContext.current
    var pos by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { pos = Player.position; delay(300) } }
    val song = Player.songs.getOrNull(Player.index)
    val size by animateFloatAsState(if (Player.playing) 1f else .84f, spring(.55f, 200f), label = "cover")
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Cover(song?.uri, Modifier.fillMaxWidth().aspectRatio(1f).scale(size).shadow(30.dp, RoundedCornerShape(32.dp)), 32)
        Spacer(Modifier.height(28.dp))
        Text(song?.title ?: "Nothing to play", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(song?.artist ?: "Add music to your phone", color = Color(0xAAFFFFFF), maxLines = 1)
        val d = Player.duration
        Slider(if (d > 0) pos.toFloat() / d else 0f, { pos = (it * d).toInt(); Player.seek(pos) })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            IconButton({ Player.play(c, Player.index - 1) }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(44.dp), Color.White) }
            Box(Modifier.size(78.dp).glass(40, .24f).clickable { Player.toggle(c) }, Alignment.Center) {
                Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", Modifier.size(46.dp), Color.White)
            }
            IconButton({ Player.play(c, Player.index + 1) }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(44.dp), Color.White) }
        }
    }
}

@Composable
fun Home(pad: PaddingValues, allowed: Boolean, ask: () -> Unit) {
    val c = LocalContext.current
    val songs = Player.songs
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(if (hour < 12) "Good morning" else if (hour < 18) "Good afternoon" else "Good evening",
                color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            if (!allowed) Button(ask) { Text("Allow access to your music") }
            else if (songs.isEmpty()) Text("No music files found on this phone", color = Color(0xFFB3B3B3))
        }
        items(songs.take(6).withIndex().chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (i, s) ->
                    Row(Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2A2A))
                        .clickable { Player.play(c, i) }, verticalAlignment = Alignment.CenterVertically) {
                        Cover(s.uri, Modifier.size(56.dp), 0)
                        Text(s.title, Modifier.padding(8.dp), Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (songs.isNotEmpty()) item {
            Text("Your songs", Modifier.padding(top = 20.dp, bottom = 8.dp), Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(songs) { i, s ->
                    Column(Modifier.width(140.dp).clickable { Player.play(c, i) }) {
                        Cover(s.uri, Modifier.size(140.dp), 8)
                        Text(s.title, Modifier.padding(top = 6.dp), Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, color = Color(0xFFB3B3B3), fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
