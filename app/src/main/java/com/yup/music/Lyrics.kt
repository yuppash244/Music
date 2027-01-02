package com.yup.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.TextButton
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import org.json.JSONArray
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

// Looks the song up on LRCLIB. Rank candidates instead of rejecting duration variants.
fun findLyrics(title: String, artist: String, seconds: Int, version: Int = 0): String? = runCatching {
    fun clean(value: String): String = value
        .replace(Regex("""\\([^)]*\\)|\\[[^]]*\\]"""), " ")
        .replace(Regex("(?i)official (music )?(video|audio)|lyric video|vevo| - topic"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().lowercase()
    val rawTitle = title.trim()
    val rawArtist = artist.trim()
    val titleCandidates = linkedSetOf(rawTitle)
    titleCandidates += rawTitle.replace(Regex("""\\([^)]*\\)|\\[[^]]*\\]"""), " ").trim()
    if (" - " in rawTitle) titleCandidates += rawTitle.substringAfter(" - ").trim()
    val artistCandidates = linkedSetOf(rawArtist, rawArtist.replace(Regex("(?i)vevo| - topic|<unknown>|unknown artist"), " ").trim())
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    val results = linkedMapOf<String, org.json.JSONObject>()
    fun request(query: String) {
        runCatching {
            val conn = URL("https://lrclib.net/api/search?$query").openConnection().apply {
                connectTimeout = 6000; readTimeout = 8000
                setRequestProperty("User-Agent", "MusicApp (github.com/yuppash244/Music)")
            }
            try {
                val array = JSONArray(conn.getInputStream().bufferedReader().use { it.readText() })
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val key = item.optString("id", item.toString())
                    results.putIfAbsent(key, item)
                }
            } finally { (conn as? java.net.HttpURLConnection)?.disconnect() }
        }
    }
    for (t in titleCandidates) for (a in artistCandidates) {
        if (t.isNotBlank() && a.isNotBlank()) request("track_name=${enc(t)}&artist_name=${enc(a)}")
    }
    if (results.isEmpty()) request("q=${enc("$rawTitle $rawArtist")}")
    val targetTitle = clean(rawTitle)
    val targetArtist = clean(rawArtist)
    val ranked = results.values.mapNotNull { item ->
        val synced = item.optString("syncedLyrics").takeIf { it.isNotBlank() }
        val plain = item.optString("plainLyrics").takeIf { it.isNotBlank() }
        if (synced == null && plain == null) return@mapNotNull null
        val foundTitle = clean(item.optString("trackName"))
        val foundArtist = clean(item.optString("artistName"))
        val duration = item.optDouble("duration", -1.0)
        val titleScore = when {
            foundTitle == targetTitle -> 100
            foundTitle.contains(targetTitle) || targetTitle.contains(foundTitle) -> 65
            else -> 0
        }
        val artistScore = when {
            foundArtist == targetArtist -> 50
            foundArtist.contains(targetArtist) || targetArtist.contains(foundArtist) -> 25
            else -> 0
        }
        val durationPenalty = if (duration > 0 && seconds > 0) (kotlin.math.abs(duration - seconds) * 1.5).toInt().coerceAtMost(35) else 8
        Triple(item, titleScore + artistScore - durationPenalty + if (synced != null) 8 else 0, synced ?: plain!!)
    }.sortedByDescending { it.second }
    ranked.getOrNull(version.mod(ranked.size))?.third
}.getOrNull()

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun LyricsView(text: String, position: () -> Int, status: String, offset: Int, shift: (Int) -> Unit, another: () -> Unit) {
    val lines = remember(text) { withBreaks(lyricLines(text)) }
    val current by remember(lines, offset) { derivedStateOf { lines.indexOfLast { it.first != null && it.first!! <= position() - offset } } }
    val state = rememberLazyListState()
    val back = lerp(MaterialTheme.colorScheme.primary, Color.Black, .55f)
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(40.dp)).background(back)) {
        val third = constraints.maxHeight / 3
        LaunchedEffect(current) {
            if (current < 0) return@LaunchedEffect
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == current }
            if (item != null) state.animateScrollBy((item.offset - third).toFloat(), tween(650, easing = FastOutSlowInEasing))
            else state.animateScrollToItem(current, -third)
        }
        if (lines.isEmpty()) Text(status.ifEmpty { "No lyrics yet. Tap Write to add them." }, Modifier.align(Alignment.Center).padding(24.dp), Color.White)
        else LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 90.dp)) {
            itemsIndexed(lines) { i, line ->
                val lit = i == current || line.first == null
                val color by animateColorAsState(if (lit) Color.White else Color.White.copy(alpha = if (i < current) .55f else .32f), tween(400), label = "c")
                val size by animateFloatAsState(if (lit) 1f else .9f, spring(.7f, 250f), label = "s")
                Text(line.second.ifBlank { "♪  ♪  ♪" }, Modifier.fillMaxWidth().combinedClickable(enabled = line.first != null,
                    onLongClick = { shift(position() - line.first!!) }, onClick = { Player.seek(line.first!! + offset) }).padding(vertical = 10.dp)
                    .graphicsLayer { scaleX = size; scaleY = size; transformOrigin = TransformOrigin(0f, .5f) },
                    color = color, fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(10.dp).glass(30, .5f).padding(horizontal = 6.dp)) {
            TextButton({ shift(offset - 500) }) { Text("Earlier", color = Color.White, fontSize = 13.sp) }
            TextButton({ shift(offset + 500) }) { Text("Later", color = Color.White, fontSize = 13.sp) }
            TextButton(another) { Text("Other version", color = Color.White, fontSize = 13.sp) }
        }
    }
}

fun withBreaks(raw: List<Pair<Int?, String>>): List<Pair<Int?, String>> {
    val timed = raw.filter { it.first != null }.sortedBy { it.first }
    if (timed.isEmpty()) return raw.filter { it.second.isNotBlank() }
    val out = mutableListOf<Pair<Int?, String>>()
    if (timed[0].first!! > 3000) out += 0 to ""
    timed.forEachIndexed { i, line ->
        out += line
        val next = timed.getOrNull(i + 1)?.first ?: Int.MAX_VALUE
        // only line start times are known, so guess how long the line is sung from its length
        val sung = line.first!! + (4000 + line.second.length * 150).coerceAtMost(11000)
        if (line.second.isNotBlank() && next - sung > 6000) out += sung to ""
    }
    return out.filterIndexed { i, l -> l.second.isNotBlank() || i == 0 || out[i - 1].second.isNotBlank() }
}
