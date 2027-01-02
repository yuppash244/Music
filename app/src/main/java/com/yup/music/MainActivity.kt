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
                (slideInHorizontally(spring(.85f, 300f)) { it / 4 * dir } + fadeIn()) togetherWith fadeOut(tween(120))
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
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad)) {
                        Text("Settings", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        UpdateCard()
                        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Use my photo", Modifier.press { photoPick.launch("image/*") }.glass(20, .4f).padding(horizontal = 18.dp, vertical = 12.dp), Color.White)
                            if (Wall.version >= 0 && Wall.file(c).exists()) Text("Remove photo",
                                Modifier.press { Wall.file(c).delete(); Wall.version++ }.glass(20, .1f).padding(horizontal = 18.dp, vertical = 12.dp), Color.White)
                        }
                        LazyRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(LOOKS) { i, l ->
                                Box(Modifier.press { Looks.set(c, i); Wall.file(c).delete(); Wall.version++ }.clip(RoundedCornerShape(18.dp)).background(l.brush)
                                    .border(if (l == look) 3.dp else 1.dp, Color(0x99FFFFFF), RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 24.dp)) {
                                    Text(l.name, color = Color.White)
                                }
                            }
                        }
                        Text("Accent color", color = accent, modifier = Modifier.padding(top = 20.dp))
                        listOf(0xFFFF3B5C, 0xFFFF6B35, 0xFFFFB020, 0xFFFFE14D, 0xFFA8E063, 0xFF1ED760, 0xFF00C9A7, 0xFF22D3EE, 0xFF3B9EFF,
                            0xFF5B7CFA, 0xFF8B5CF6, 0xFFC45CFF, 0xFFFF5CC8, 0xFFFF8FA3, 0xFFC9A27E, 0xFF9CA3AF, 0xFFE5E7EB, 0xFFB91C4B).chunked(6).forEach { row ->
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { v ->
                                    val color = Color(v)
                                    Box(Modifier.size(40.dp).press { swatch = color.toArgb(); prefs.edit().putInt("swatch", swatch).apply() }
                                        .clip(CircleShape).background(color).border(if (accent == color) 3.dp else 0.dp, if (accent == color) Color.White else Color.Transparent, CircleShape))
                                }
                            }
                        }
                        Slider(hue, { hue = it; swatch = 0; prefs.edit().putInt("swatch", 0).apply(); prefs.edit().putFloat("blue", it).apply() }, valueRange = 0f..360f)
                        Text("Liquid Glass: clear to tinted", color = Color.White, modifier = Modifier.padding(top = 16.dp))
                        Slider(Glass.tint, { Glass.tint = it; prefs.edit().putFloat("tint", it).apply() })
                        Toggle("Lock dock in place", locked) { locked = it; prefs.edit().putBoolean("locked", it).apply() }
                        Text("Unlock it, then drag it up or down to move it.", color = Color(0xAAFFFFFF))
                    }
                } }
            }
            }
            if (song != null) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val compact = small && !dockTop
                    val playerWidth by animateDpAsState(
                        if (compact) 62.dp else maxWidth - 24.dp,
                        spring(dampingRatio = .78f, stiffness = 360f),
                        label = "player-width"
                    )
                    val playerHeight by animateDpAsState(
                        if (compact) 62.dp else 64.dp,
                        spring(dampingRatio = .76f, stiffness = 390f),
                        label = "player-height"
                    )
                    val playerX by animateDpAsState(if (compact) 14.dp else 12.dp, spring(.78f, 380f), label = "player-x")
                    val playerLift by animateDpAsState(if (compact) 30.dp else 104.dp, spring(.78f, 340f), label = "player-y")
                    val contentAlpha by animateFloatAsState(if (compact) 0f else 1f, tween(150, easing = FastOutSlowInEasing), label = "player-labels")
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .offset(x = playerX, y = -playerLift)
                            .width(playerWidth)
                            .height(playerHeight)
                            .shadow(if (compact) 18.dp else 10.dp, RoundedCornerShape(if (compact) 32.dp else 34.dp))
                            .liquid(if (compact) 32 else 34)
                            .clickable { open = true }
                    ) {
                        AnimatedContent(
                            targetState = compact,
                            transitionSpec = {
                                (fadeIn(tween(190, easing = FastOutSlowInEasing)) +
                                    scaleIn(spring(dampingRatio = .72f, stiffness = 420f), initialScale = .82f))
                                    .togetherWith(
                                        fadeOut(tween(110, easing = FastOutSlowInEasing)) +
                                            scaleOut(tween(170, easing = FastOutSlowInEasing), targetScale = .9f)
                                    )
                            },
                            label = "player-content-morph",
                            modifier = Modifier.fillMaxSize()
                        ) { isCompact ->
                            if (isCompact) {
                                Box(Modifier.fillMaxSize().padding(5.dp), contentAlignment = Alignment.Center) {
                                    Cover(song.uri, Modifier.fillMaxSize(), 28)
                                    Box(
                                        Modifier.align(Alignment.BottomEnd).size(24.dp)
                                            .background(Color(0xD916171C), CircleShape)
                                            .border(1.dp, Color(0x99FFFFFF), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = "Open player",
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxSize().padding(9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Cover(song.uri, Modifier.size(46.dp), 23)
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(song.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        Text(song.artist, color = Color(0xFFB3B3B3), maxLines = 1, fontSize = 12.sp)
                                    }
                                    IconButton({ Player.toggle(c) }) {
                                        Icon(if (Player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            "Play or pause", tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val dockStart by animateDpAsState(if (small && !dockTop) 82.dp else 12.dp,
                spring(dampingRatio = .82f, stiffness = 360f), label = "dock-left-space")
            Dock(tab, dockTop, locked, { tab = it; small = false }, { dockTop = it; prefs.edit().putBoolean("top", it).apply() },
                Modifier.align(if (dockTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(start = if (dockTop) 12.dp else dockStart, end = 12.dp, top = 28.dp, bottom = 28.dp)
                    .graphicsLayer {
                        val t = tucked.value
                        scaleX = 1f - .18f * t
                        scaleY = 1f - .18f * t
                        translationY = t * 16.dp.toPx()
                        transformOrigin = TransformOrigin(.5f, 1f)
                    })
            PlayerSheet(open) { open = false }
        }
    }
}

@Composable
fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), Color.White)
    Switch(on, set)
}

