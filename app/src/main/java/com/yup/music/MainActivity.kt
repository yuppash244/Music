package com.yup.music

import android.Manifest
import android.content.ContentUris
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

val callPattern = Regex("call[ _-]*rec|phone[ _-]*record|record(ing)?s?/call", RegexOption.IGNORE_CASE)

fun scan(c: Context): List<Song> = runCatching {
    val out = mutableListOf<Song>()
    val tags = c.getSharedPreferences("tags", Context.MODE_PRIVATE)
    val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    c.contentResolver.query(base, arrayOf("_id", "title", "artist", "album", "_data", "is_music"), null, null, "title COLLATE NOCASE")?.use {
        while (it.moveToNext()) {
            val id = it.getLong(0)
            val call = callPattern.containsMatchIn("${it.getString(4)} ${it.getString(3)}")
            if (call || it.getInt(5) != 0) out += Song(ContentUris.withAppendedId(base, id),
                tags.getString("t$id", null) ?: it.getString(1) ?: "Unknown",
                tags.getString("a$id", null) ?: it.getString(2) ?: "Unknown artist",
                it.getString(3) ?: "Unknown album", call)
        }
    }
    out.sortedBy { it.call }
}.getOrDefault(emptyList())

private val covers = android.util.LruCache<String, ImageBitmap>(48)
private val noCover = java.util.Collections.synchronizedSet(HashSet<String>())

@Composable
fun art(uri: Uri?): ImageBitmap? {
    val c = LocalContext.current
    val key = "$uri/${Extras.version}"
    return produceState(covers.get(key), key) {
        val hit = covers.get(key)
        if (hit != null || uri == null || key in noCover) value = hit
        else {
            val loaded = withContext(Dispatchers.IO) { loadCover(c, uri) }
            if (loaded != null) covers.put(key, loaded) else noCover.add(key)
            value = loaded
        }
    }.value
}

fun loadCover(c: Context, uri: Uri, largest: Int = 360): ImageBitmap? = runCatching {
    val own = Extras.file(c, uri, "art")
    val bytes = if (own.exists()) own.readBytes() else MediaMetadataRetriever().let { r ->
        try { r.setDataSource(c, uri); r.embeddedPicture } finally { r.release() }
    }
    bytes?.let {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(it, 0, it.size, o)
        o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / largest)
        o.inJustDecodeBounds = false
        BitmapFactory.decodeByteArray(it, 0, it.size, o)?.asImageBitmap()
    }
}.getOrNull()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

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
    var swatch by remember { mutableStateOf(prefs.getInt("swatch", 0)) }
    val accent = if (swatch != 0) Color(swatch) else Color.hsv(hue, .7f, 1f)

    val look = Looks.current(c)
    val photoPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) runCatching {
            c.contentResolver.openInputStream(u)!!.use { i -> Wall.file(c).outputStream().use { i.copyTo(it) } }
            Wall.version++
        }
    }
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var allowed by remember { mutableStateOf(c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(permission) }
    val refreshLibrary: suspend () -> Unit = {
        val found = withContext(Dispatchers.IO) { scan(c) }
        val currentUri = Player.songs.getOrNull(Player.index)?.uri
        val oldQueueUris = Player.queue.mapNotNull { Player.songs.getOrNull(it)?.uri }
        Player.songs = found
        val currentIndex = found.indexOfFirst { it.uri == currentUri }
        if (currentIndex >= 0) Player.index = currentIndex
        else if (found.isNotEmpty()) Player.index = Player.index.coerceIn(found.indices)
        Player.queue = oldQueueUris.mapNotNull { uri -> found.indexOfFirst { it.uri == uri }.takeIf { it >= 0 } }
    }
    LaunchedEffect(allowed) { if (allowed) refreshLibrary() }
    DisposableEffect(allowed) {
        if (!allowed) return@DisposableEffect onDispose { }
        val handler = Handler(Looper.getMainLooper())
        val scope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val refresh = Runnable { scope.launch { refreshLibrary() } }
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(refresh)
                handler.postDelayed(refresh, 700)
            }
            override fun onChange(selfChange: Boolean, uri: Uri?) = onChange(selfChange)
        }
        c.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        onDispose {
            handler.removeCallbacks(refresh)
            c.contentResolver.unregisterContentObserver(observer)
            scope.cancel()
        }
    }
    LaunchedEffect(Unit) { Updater.check(c) }
    LaunchedEffect(Player.effect, Player.on, Player.playing) {
        var t = 0f
        while (Player.playing && Player.on && Player.effect == "3D rotate") { t += .05f; Player.pan(sin(t)); delay(50) }
    }

    val song = Player.songs.getOrNull(Player.index)
    var open by remember { mutableStateOf(false) }
    BackHandler(tab != 0 && !open) { tab = 0 }
    val saved = rememberSaveableStateHolder()

    MaterialTheme(colorScheme = darkColorScheme(primary = accent, onSurface = Color.White)) {
        Box(Modifier.fillMaxSize().background(Color(look.bottom))) {
            val pad = PaddingValues(20.dp, if (dockTop) 110.dp else 40.dp, 20.dp, if (dockTop) 100.dp else 180.dp)
            Backdrop(look, accent)
            var small by remember { mutableStateOf(false) }
            LaunchedEffect(tab) { small = false }
            val scroll = remember {
                object : NestedScrollConnection {
                    var travel = 0f
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (consumed.y * travel < 0f) travel = 0f
                        travel += consumed.y
                        if (travel < -40f) small = true else if (travel > 40f || available.y > 4f) small = false
                        return Offset.Zero
                    }
                }
            }
            val tucked = animateFloatAsState(if (small && !dockTop) 1f else 0f, spring(.78f, 260f), label = "tuck")
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (Stage.covered) 0f else 1f }.nestedScroll(scroll)) {
            AnimatedContent(tab, transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(dampingRatio = .86f, stiffness = 360f)) { it / 3 * dir } +
                    fadeIn(tween(220)) + scaleIn(spring(dampingRatio = .86f, stiffness = 360f), initialScale = .975f)) togetherWith
                    (slideOutHorizontally(tween(170)) { -it / 6 * dir } +
                    fadeOut(tween(140)) + scaleOut(tween(170), targetScale = .985f))
            }, label = "tab") { page ->
                saved.SaveableStateProvider(page) { when (page) {
                    0 -> Home(pad, allowed) { ask.launch(permission) }
                    1 -> Library(pad)
                    3 -> {
                        val list = Player.songs.withIndex().filter { !it.value.call && page == 3 && "${it.value.title} ${it.value.artist}".contains(query, true) }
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
                            items(list) { (i, _) -> SongRow(i, Player.music()) }
                        }
                    }
                    2 -> Effects(pad)
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column {
                            Text("Settings", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold,
                                letterSpacing = (-.7).sp)
                            Text("Make Music feel like yours", color = Color(0xAAFFFFFF), fontSize = 14.sp,
                                modifier = Modifier.padding(top = 3.dp))
                        }
                        Column(Modifier.fillMaxWidth().glass(30, .13f).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("APP & UPDATES", color = Color(0xBFFFFFFF), fontSize = 11.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            UpdateCard()
                        }
                        Column(Modifier.fillMaxWidth().glass(30, .13f).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("YOUR BACKGROUND", color = Color(0xBFFFFFFF), fontSize = 11.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Choose photo", Modifier.press { photoPick.launch("image/*") }
                                    .glass(20, .3f).padding(horizontal = 16.dp, vertical = 12.dp), Color.White)
                                if (Wall.file(c).exists()) Text("Remove photo",
                                    Modifier.press { Wall.file(c).delete(); Wall.version++ }
                                        .glass(20, .1f).padding(horizontal = 16.dp, vertical = 12.dp), Color.White)
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                itemsIndexed(LOOKS) { i, l ->
                                    val selected = l == look
                                    Column(Modifier.width(112.dp).press {
                                        Looks.set(c, i); Wall.file(c).delete(); Wall.version++
                                    }.clip(RoundedCornerShape(20.dp)).background(l.brush)
                                        .border(if (selected) 2.dp else 1.dp,
                                            if (selected) Color.White else Color(0x55FFFFFF),
                                            RoundedCornerShape(20.dp)).padding(12.dp)) {
                                        Box(Modifier.fillMaxWidth().height(54.dp), Alignment.Center) {
                                            if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = Color.White)
                                        }
                                        Text(l.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth().glass(30, .13f).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("ACCENT COLOR", color = Color(0xBFFFFFFF), fontSize = 11.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            listOf(0xFFFF3B5C, 0xFFFF6B35, 0xFFFFB020, 0xFFFFE14D, 0xFFA8E063, 0xFF1ED760,
                                0xFF00C9A7, 0xFF22D3EE, 0xFF3B9EFF, 0xFF5B7CFA, 0xFF8B5CF6, 0xFFC45CFF,
                                0xFFFF5CC8, 0xFFFF8FA3, 0xFFC9A27E, 0xFF9CA3AF, 0xFFE5E7EB, 0xFFB91C4B)
                                .chunked(6).forEach { colors ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        colors.forEach { v ->
                                            val color = Color(v)
                                            val selected = accent == color
                                            Box(Modifier.size(38.dp).press {
                                                swatch = color.toArgb()
                                                prefs.edit().putInt("swatch", swatch).apply()
                                            }.clip(CircleShape).background(color).border(
                                                if (selected) 3.dp else 0.dp,
                                                if (selected) Color.White else Color.Transparent, CircleShape))
                                        }
                                    }
                                }
                            Text("Custom hue", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                            Slider(hue, { hue = it; swatch = 0; prefs.edit().putInt("swatch", 0).apply()
                                prefs.edit().putFloat("blue", it).apply() }, valueRange = 0f..360f)
                        }
                        Column(Modifier.fillMaxWidth().glass(30, .13f).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("LIQUID GLASS", color = Color(0xBFFFFFFF), fontSize = 11.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Text("Glass tint", color = Color.White, fontSize = 14.sp)
                            Slider(Glass.tint, { Glass.tint = it; prefs.edit().putFloat("tint", it).apply() })
                            Divider(color = Color(0x33FFFFFF))
                            Toggle("Lock dock in place", locked) {
                                locked = it; prefs.edit().putBoolean("locked", it).apply()
                            }
                            Text("Unlock the dock to drag it to the top or bottom of the screen.",
                                color = Color(0xAAFFFFFF), fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                } }
            }
            }
            AnimatedVisibility(
                visible = song != null && !small && !dockTop,
                enter = slideInVertically(
                    animationSpec = spring(dampingRatio = .72f, stiffness = 330f),
                    initialOffsetY = { it }
                ) + fadeIn(tween(240)) + scaleIn(spring(dampingRatio = .78f, stiffness = 330f), initialScale = .90f),
                exit = slideOutVertically(
                    animationSpec = spring(dampingRatio = .78f, stiffness = 390f),
                    targetOffsetY = { it + 58 }
                ) + fadeOut(tween(170)) + scaleOut(
                    spring(dampingRatio = .72f, stiffness = 420f), targetScale = .38f
                ),
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp, vertical = 108.dp)
            ) {
                song?.let { current ->
                    Row(
                        Modifier.fillMaxWidth().height(70.dp)
                            .shadow(18.dp, RoundedCornerShape(28.dp))
                            .liquid(28)
                            .clickable { open = true }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Cover(current.uri, Modifier.size(52.dp), 20)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(current.title, color = Color.White, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                            Text(current.artist, color = Color(0xBFFFFFFF), maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                        }
                        IconButton(onClick = { Player.step(c, -1) }) {
                            Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White)
                        }
                        IconButton(onClick = { Player.toggle(c) }) {
                            AnimatedContent(Player.playing, label = "mini-play-state",
                            transitionSpec = {
                                (scaleIn(spring(dampingRatio = .58f, stiffness = 520f), initialScale = .55f) + fadeIn(tween(100))) togetherWith
                                    (scaleOut(tween(90), targetScale = .7f) + fadeOut(tween(80)))
                            }) { playing ->
                            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "Play or pause", tint = Color.White, modifier = Modifier.size(27.dp))
                        }
                        }
                        IconButton(onClick = { Player.step(c, 1) }) {
                            Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White)
                        }
                    }
                }
            }
            Dock(tab, dockTop, locked, { tab = it; small = false }, { dockTop = it; prefs.edit().putBoolean("top", it).apply() },
                Modifier.align(if (dockTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 28.dp)
                    .graphicsLayer {
                        val t = tucked.value
                        scaleX = 1f - .18f * t
                        scaleY = 1f - .18f * t
                        translationY = t * 16.dp.toPx()
                        transformOrigin = TransformOrigin(.5f, 1f)
                    },
                song = song,
                compactPlayer = small && !dockTop,
                openPlayer = { open = true })

            PlayerSheet(open) { open = false }
        }
    }
}

@Composable
fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), Color.White)
    Switch(on, set)
}

