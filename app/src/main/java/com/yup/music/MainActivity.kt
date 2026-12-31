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
    c.contentResolver.query(base, arrayOf("_id", "title", "artist", "album"), "is_music != 0", null, "title COLLATE NOCASE")?.use {
        while (it.moveToNext()) out += Song(ContentUris.withAppendedId(base, it.getLong(0)), it.getString(1) ?: "Unknown", it.getString(2) ?: "Unknown artist", it.getString(3) ?: "Unknown album")
    }
    out
}.getOrDefault(emptyList())

@Composable
fun art(uri: Uri?): ImageBitmap? {
    val c = LocalContext.current
    return produceState<ImageBitmap?>(null, uri, Extras.version) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val own = Extras.file(c, uri!!, "art")
                if (own.exists()) BitmapFactory.decodeFile(own.path, BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                    BitmapFactory.decodeFile(own.path, this)
                    inSampleSize = maxOf(1, maxOf(outWidth, outHeight) / 800)
                    inJustDecodeBounds = false
                })?.let { return@runCatching it.asImageBitmap() }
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
    var hue by remember { mutableStateOf(prefs.getFloat("blue", 225f)) }
    var tab by remember { mutableStateOf(0) }
    var dockTop by remember { mutableStateOf(prefs.getBoolean("top", false)) }
    remember { Glass.tint = prefs.getFloat("tint", .35f) }
    var locked by remember { mutableStateOf(prefs.getBoolean("locked", true)) }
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
        Box(Modifier.fillMaxSize().background(Color(0xFF080A1C))) {
            val pad = PaddingValues(20.dp, if (dockTop) 110.dp else 40.dp, 20.dp, if (dockTop) 100.dp else 180.dp)
            Box(Modifier.fillMaxSize().backdrop().background(Color(0xFF080A1C))
                .background(Brush.verticalGradient(0f to accent.copy(alpha = .4f), .5f to Color.Transparent, 1f to Color(0x669B5CFF)))) {
            AnimatedContent(tab, transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(.85f, 300f)) { it / 4 * dir } + fadeIn()) togetherWith fadeOut(tween(120))
            }, label = "tab") { page ->
                when (page) {
                    0 -> Home(pad, allowed) { ask.launch(permission) }
                    1 -> Library(pad)
                    3 -> {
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
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { Player.queue = emptyList(); Player.play(c, i) }.padding(vertical = 8.dp),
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
                    2 -> Effects(pad)
                    else -> Column(Modifier.fillMaxSize().padding(pad)) {
                        Text("Theme", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        Text("Accent color", color = accent, modifier = Modifier.padding(top = 20.dp))
                        Slider(hue, { hue = it; prefs.edit().putFloat("blue", it).apply() }, valueRange = 0f..360f)
                        Text("Liquid Glass: clear to tinted", color = Color.White, modifier = Modifier.padding(top = 16.dp))
                        Slider(Glass.tint, { Glass.tint = it; prefs.edit().putFloat("tint", it).apply() })
                        Toggle("Lock dock in place", locked) { locked = it; prefs.edit().putBoolean("locked", it).apply() }
                        Text("Unlock it, then drag it up or down to move it.", color = Color(0xAAFFFFFF))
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
            Dock(tab, dockTop, locked, { tab = it }, { dockTop = it; prefs.edit().putBoolean("top", it).apply() },
                Modifier.align(if (dockTop) Alignment.TopCenter else Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 28.dp))
            AnimatedVisibility(open, enter = slideInVertically(spring(.85f, 300f)) { it }, exit = slideOutVertically { it }) {
                Box(Modifier.fillMaxSize().background(Color(0xFF080A1C))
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

