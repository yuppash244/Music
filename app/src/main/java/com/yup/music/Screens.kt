package com.yup.music

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

fun Modifier.press(onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) .94f else 1f, spring(dampingRatio = .58f, stiffness = 520f), label = "press")
    scale(s).clickable(source, null, onClick = onClick)
}

@Composable
fun Header(text: String) = Text(text, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(bottom = 10.dp).graphicsLayer { },
    letterSpacing = (-.7).sp)

@Composable
fun SongRow(i: Int, queue: List<Int>) {
    val c = LocalContext.current
    val s = Player.songs[i]
    val active = i == Player.index
    var editing by remember { mutableStateOf(false) }
    if (editing) EditDialog(i) { editing = false }
    Row(Modifier.fillMaxWidth().press { Player.queue = queue; Player.play(c, i) }
        .padding(vertical = 4.dp).glass(30, if (active) .25f else .12f).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(s.uri, Modifier.size(54.dp), 27)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(s.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.artist, color = Color(0x99FFFFFF), fontSize = 13.sp, maxLines = 1)
        }
        if (active) Icon(Icons.Rounded.GraphicEq, "Playing", tint = MaterialTheme.colorScheme.primary)
        IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, "Edit names", Modifier.size(18.dp), Color(0x99FFFFFF)) }
    }
}

@Composable
fun Home(pad: PaddingValues, allowed: Boolean, ask: () -> Unit) {
    val c = LocalContext.current
    val a = MaterialTheme.colorScheme.primary
    val all = Player.music()
    val featured = Player.songs.getOrNull(Player.index) ?: all.firstOrNull()?.let { Player.songs.getOrNull(it) }
    val scope = rememberCoroutineScope()
    val heroScale by animateFloatAsState(
        if (Player.playing) 1.025f else 1f,
        spring(dampingRatio = .82f, stiffness = 150f),
        label = "home-hero-art"
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Header("Listen Now") }
        if (Updater.newer > 0) item {
            Text("Update ready. Tap to install. ${Updater.status}",
                Modifier.fillMaxWidth().press { scope.launch { Updater.update(c) } }
                    .glass(30, .4f).padding(16.dp), Color.White)
        }
        item {
            Row(
                Modifier.fillMaxWidth().height(194.dp)
                    .press {
                        if (featured != null) Player.play(c, Player.songs.indexOfFirst { it.uri == featured.uri }.coerceAtLeast(0))
                        else if (all.isNotEmpty()) { Player.queue = all.shuffled(); Player.play(c, Player.queue[0]) }
                    }
                    .clip(RoundedCornerShape(32.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF11152C), a.copy(alpha = .92f), Color(0xFF6448A8))))
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text("YOUR MUSIC", color = Color(0xCCFFFFFF), fontSize = 10.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(9.dp))
                    Text(featured?.title ?: "Your library",
                        color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(featured?.artist ?: "${all.size} songs ready to play",
                        color = Color(0xD9FFFFFF), fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.glass(24, .24f).padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(17.dp), Color.White)
                        Text("Play now", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (featured != null) {
                    Cover(featured.uri, Modifier.size(116.dp).graphicsLayer {
                        scaleX = heroScale
                        scaleY = heroScale
                        rotationZ = -3f
                    }, 24)
                } else {
                    Box(Modifier.size(92.dp).glass(30, .25f), Alignment.Center) {
                        Icon(Icons.Rounded.MusicNote, null, Modifier.size(42.dp), Color.White)
                    }
                }
            }
            if (!allowed) Button(ask) { Text("Allow access to your music") }
            Text("Your songs", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
        }
        items(all, key = { it }) { SongRow(it, all) }
    }
}

@Composable
fun Library(pad: PaddingValues) {
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Albums") }
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(open != null) { open = null }
    val indexed = Player.songs.withIndex().filter { !it.value.call }
    val calls = Player.songs.indices.filter { Player.songs[it].call }
    fun groupName(song: Song) = if (mode == "Albums") song.album else song.artist
    val groups = indexed.groupBy { groupName(it.value) }.toList().sortedBy { it.first.lowercase() }
    AnimatedContent(open, label = "library-detail",
        transitionSpec = {
            (fadeIn(spring(dampingRatio = .82f, stiffness = 300f)) +
                scaleIn(spring(dampingRatio = .82f, stiffness = 300f), initialScale = .94f)) togetherWith
                (fadeOut(tween(130)) + scaleOut(tween(130), targetScale = .98f))
        }) { group ->
        if (group != null) {
            val tracks = indexed.filter { groupName(it.value) == group }
            val queue = tracks.map { it.index }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ open = null }) { Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White) }
                        Text("LIBRARY", color = Color(0xAAFFFFFF), fontSize = 11.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    }
                    Text(group, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp))
                    Text("${tracks.size} songs", color = Color(0xAAFFFFFF), fontSize = 13.sp)
                }
                items(tracks, key = { it.value.uri.toString() }) { track -> SongRow(track.index, queue) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = pad.calculateTopPadding(), bottom = 12.dp)) {
                    Header("Library")
                    Row(Modifier.fillMaxWidth().glass(28, .12f).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("Albums", "Artists", "Calls").forEach { choice ->
                            val selected = mode == choice
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(22.dp))
                                .background(if (selected) Color.White.copy(alpha = .20f) else Color.Transparent)
                                .press { mode = choice }.padding(vertical = 11.dp), Alignment.Center) {
                                Text(choice, color = Color.White, fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                    Text(when (mode) {
                        "Calls" -> "Recordings"
                        "Artists" -> "${groups.size} artists"
                        else -> "${groups.size} albums"
                    }, color = Color(0xAAFFFFFF), fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
                }
                if (mode == "Calls") {
                    if (calls.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.MicNone, null, Modifier.size(42.dp), Color(0x99FFFFFF))
                            Text("No call recordings found", color = Color(0xCCFFFFFF),
                                modifier = Modifier.padding(top = 10.dp))
                        }
                    } else LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 150.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(calls, key = { Player.songs[it].uri.toString() }) { SongRow(it, calls) }
                    }
                } else if (groups.isEmpty()) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(48.dp), Color(0x99FFFFFF))
                            Text("Your library is waiting", color = Color.White, fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                            Text("Add music to your device to see it here", color = Color(0xAAFFFFFF),
                                fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                    }
                } else LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(
                    start = 20.dp, end = 20.dp, bottom = 150.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(groups, key = { it.first }) { (name, tracks) ->
                        Column(Modifier.press { open = name }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f).shadow(14.dp, RoundedCornerShape(24.dp))
                                .clip(RoundedCornerShape(24.dp))) {
                                Cover(tracks.first().value.uri, Modifier.fillMaxSize(), 24)
                                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(54.dp)
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000)))))
                            }
                            Text(name, color = Color.White, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 8.dp))
                            Text("${tracks.size} songs", color = Color(0x99FFFFFF), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Effects(pad: PaddingValues) {
    val a = MaterialTheme.colorScheme.primary
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = pad,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(2) }) {
            Column {
                Header("Sound effects")
                Column(Modifier.glass(36, .1f).padding(18.dp)) {
                    Toggle("Effects", Player.on) { Player.on = it; Player.apply() }
                    Toggle("Volume boost", Player.boost) { Player.boost = it; Player.apply() }
                    Slider(Player.volume, { Player.volume = it; Player.apply() })
                }
            }
        }
        items(EFFECTS) { n ->
            val used = Player.on && Player.effect == n
            val bg by animateColorAsState(if (used) a.copy(alpha = .55f) else Color.Transparent, label = "c")
            Column(Modifier.press { Player.effect = n; Player.on = true; Player.apply() }.glass(40, .08f).background(bg)
                .fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Equalizer, null, Modifier.size(30.dp), Color.White)
                Text(n, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

fun searchArt(q: String): List<String> {
    val json = JSONObject(URL("https://itunes.apple.com/search?entity=song&limit=12&term=" + URLEncoder.encode(q, "UTF-8")).readText())
    val r = json.getJSONArray("results")
    return (0 until r.length()).map { r.getJSONObject(it).optString("artworkUrl100").replace("100x100", "600x600") }.filter { it.isNotEmpty() }.distinct()
}

fun saveArt(c: Context, song: Uri, link: String) {
    val bytes = URL(link).readBytes()
    require(BitmapFactory.decodeByteArray(bytes, 0, bytes.size) != null)
    Extras.file(c, song, "art").writeBytes(bytes)
}

@Composable
fun ArtDialog(song: Song, fromPhone: () -> Unit, close: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("${song.title} ${song.artist}") }
    var links by remember { mutableStateOf(listOf<String>()) }
    var status by remember { mutableStateOf("Search, or paste an image link") }
    fun use(link: String) = scope.launch {
        status = "Downloading…"
        runCatching { withContext(Dispatchers.IO) { saveArt(c, song.uri, link) } }
            .onSuccess { Extras.version++; close() }.onFailure { status = "Couldn’t download that image" }
    }
    AlertDialog(close, title = { Text("Artwork") }, text = {
        Column {
            OutlinedTextField(q, { q = it }, singleLine = true)
            Text(status, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(links) { link ->
                    val img by produceState<ImageBitmap?>(null, link) {
                        value = withContext(Dispatchers.IO) {
                            runCatching { URL(link.replace("600x600", "200x200")).openStream().use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull()
                        }
                    }
                    img?.let { Image(it, "Use this artwork", Modifier.size(110.dp).clip(RoundedCornerShape(12.dp)).press { use(link) }) }
                }
            }
        }
    }, confirmButton = {
        TextButton({
            if (q.startsWith("http")) use(q.trim()) else scope.launch {
                status = "Searching…"
                runCatching { withContext(Dispatchers.IO) { searchArt(q) } }
                    .onSuccess { links = it; status = if (it.isEmpty()) "Nothing found" else "Tap a picture to use it" }
                    .onFailure { status = "Check your internet connection" }
            }
        }) { Text("Search") }
    }, dismissButton = { TextButton({ close(); fromPhone() }) { Text("From phone") } })
}

@Composable
fun EditDialog(i: Int, close: () -> Unit) {
    val c = LocalContext.current
    val song = Player.songs.getOrNull(i) ?: return
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    AlertDialog(close, title = { Text("Edit song") }, text = {
        Column {
            OutlinedTextField(title, { title = it }, label = { Text("Song name") }, singleLine = true)
            OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true)
        }
    }, confirmButton = {
        TextButton({
            val id = song.uri.lastPathSegment
            c.getSharedPreferences("tags", Context.MODE_PRIVATE).edit().putString("t$id", title).putString("a$id", artist).apply()
            Player.songs = Player.songs.map { if (it.uri == song.uri) it.copy(title = title, artist = artist) else it }
            close()
        }) { Text("Save") }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}
