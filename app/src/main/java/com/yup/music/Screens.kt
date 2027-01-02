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
    val s by animateFloatAsState(if (down) .94f else 1f, spring(.45f, 500f), label = "press")
    scale(s).clickable(source, null, onClick = onClick)
}

@Composable
fun Header(text: String) = Text(text, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))

@Composable
fun SongRow(i: Int, queue: List<Int>) {
    val c = LocalContext.current
    val s = Player.songs.getOrNull(i) ?: return
    val active = i == Player.index
    var editing by remember { mutableStateOf(false) }
    if (editing) EditDialog(i) { editing = false }
    Row(Modifier.fillMaxWidth().press { Player.queue = queue; Player.play(c, i) }
        .padding(vertical = 4.dp).tile(36, if (active) .22f else .08f).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Header("Music") }
        if (Updater.newer > 0) item {
            val scope = rememberCoroutineScope()
            Text(if (Updater.status.startsWith("Build")) "${Updater.status}. Tap to update." else Updater.status, Modifier.fillMaxWidth().press { scope.launch { Updater.update(c) } }.glass(30, .4f).padding(16.dp), Color.White)
        }
        item {
            Row(Modifier.fillMaxWidth().height(140.dp).press { if (all.isNotEmpty()) { Player.queue = all.shuffled(); Player.play(c, Player.queue[0]) } }
                .clip(RoundedCornerShape(40.dp)).background(Brush.linearGradient(listOf(Color(0xFF14183D), a, Color(0xFF9B5CFF))))
                .glass(40, .04f).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Good vibes only", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Shuffle ${all.size} songs", color = Color(0xCCFFFFFF))
                }
                Box(Modifier.size(52.dp).glass(26, .35f), Alignment.Center) { Icon(Icons.Rounded.PlayArrow, "Shuffle", Modifier.size(32.dp), Color.White) }
            }
            if (!allowed) Button(ask) { Text("Allow access to your music") }
            else if (Stage.scanned && all.isEmpty()) Text("No songs yet. Copy music to your phone and it will show up here.", color = Color(0xCCFFFFFF))
            Text("Songs", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp))
        }
        items(all) { SongRow(it, all) }
    }
}

@Composable
fun Library(pad: PaddingValues) {
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Albums") }
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(open != null) { open = null }
    val songs = Player.songs.filter { !it.call }
    val calls = Player.songs.indices.filter { Player.songs[it].call }
    fun key(s: Song) = if (mode == "Albums") s.album else s.artist
    AnimatedContent(open, label = "lib", transitionSpec = { (fadeIn(tween(300)) + scaleIn(initialScale = .92f)) togetherWith fadeOut(tween(120)) }) { group ->
        if (group != null) {
            val ids = songs.indices.filter { key(songs[it]) == group }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
                item { IconButton({ open = null }) { Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White) }; Header(group) }
                items(ids) { SongRow(it, ids) }
            }
        } else LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = pad,
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(2) }) {
                Column {
                    Header("Library")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("Albums", "Artists", "Calls").forEach {
                            Text(it, Modifier.press { mode = it }.glass(20, if (mode == it) .3f else .08f).padding(horizontal = 18.dp, vertical = 10.dp), Color.White, maxLines = 1)
                        }
                    }
                }
            }
            if (mode == "Calls") {
                item(span = { GridItemSpan(2) }) { Text(if (calls.isEmpty()) "No call recordings found" else "Call recordings", color = Color.White) }
                items(calls, span = { GridItemSpan(2) }) { SongRow(it, calls) }
            } else items(songs.groupBy { key(it) }.toList()) { (name, list) ->
                Column(Modifier.press { open = name }.glass(36, .08f).padding(10.dp)) {
                    Cover(list[0].uri, Modifier.fillMaxWidth().aspectRatio(1f), if (mode == "Artists") 100 else 28)
                    Text(name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                    Text("${list.size} songs", color = Color(0x99FFFFFF), fontSize = 12.sp)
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
