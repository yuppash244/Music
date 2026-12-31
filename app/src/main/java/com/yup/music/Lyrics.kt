package com.yup.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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

// Looks the song up on LRCLIB, a free community lyrics database
fun findLyrics(title: String, artist: String, seconds: Int): String? {
    var t = title.replace(Regex("""\([^)]*\)|\[[^\]]*\]"""), " ")
        .replace(Regex("(?i)official (music )?(video|audio)|lyric video"), " ")
    var a = artist.replace(Regex("(?i)vevo| - topic|<unknown>|unknown artist"), " ")
    if (" - " in t) { a = t.substringBefore(" - "); t = t.substringAfter(" - ") }
    fun enc(s: String) = URLEncoder.encode(s.trim(), "UTF-8")
    fun search(query: String): JSONArray {
        val link = URL("https://lrclib.net/api/search?$query").openConnection()
        link.setRequestProperty("User-Agent", "MusicApp (github.com/yuppash244/Music)")
        link.connectTimeout = 8000
        link.readTimeout = 8000
        return JSONArray(link.getInputStream().bufferedReader().use { it.readText() })
    }
    var list = search("track_name=${enc(t)}&artist_name=${enc(a)}")
    if (list.length() == 0) list = search("q=${enc("$t $a")}")
    val near = (0 until list.length()).map { list.getJSONObject(it) }.filter { abs(it.optDouble("duration") - seconds) < 8 }
    fun pick(key: String) = near.firstNotNullOfOrNull { if (it.isNull(key)) null else it.optString(key).ifBlank { null } }
    return pick("syncedLyrics") ?: pick("plainLyrics")
}

@Composable
fun LyricsView(text: String, pos: Int, status: String) {
    val lines = remember(text) { withBreaks(lyricLines(text)) }
    val current = lines.indexOfLast { it.first != null && it.first!! <= pos }
    val state = rememberLazyListState()
    val back = lerp(MaterialTheme.colorScheme.primary, Color.Black, .55f)
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(back)) {
        val third = constraints.maxHeight / 3
        LaunchedEffect(current) {
            if (current < 0) return@LaunchedEffect
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == current }
            if (item != null) state.animateScrollBy((item.offset - third).toFloat(), tween(650, easing = FastOutSlowInEasing))
            else state.animateScrollToItem(current, -third)
        }
        if (lines.isEmpty()) Text(status.ifEmpty { "No lyrics yet. Tap Write to add them." }, Modifier.align(Alignment.Center).padding(24.dp), Color.White)
        else LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(horizontal = 20.dp, vertical = 40.dp)) {
            itemsIndexed(lines) { i, line ->
                val lit = i == current || line.first == null
                val color by animateColorAsState(if (lit) Color.White else Color.White.copy(alpha = if (i < current) .55f else .32f), tween(400), label = "c")
                val size by animateFloatAsState(if (lit) 1f else .9f, spring(.7f, 250f), label = "s")
                Text(line.second.ifBlank { "♪  ♪  ♪" }, Modifier.fillMaxWidth().clickable(enabled = line.first != null) { Player.seek(line.first!!) }.padding(vertical = 10.dp)
                    .graphicsLayer { scaleX = size; scaleY = size; transformOrigin = TransformOrigin(0f, .5f) },
                    color = color, fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
            }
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
        val sung = line.first!! + (1800 + line.second.length * 130).coerceAtMost(7000)
        if (line.second.isNotBlank() && next - sung > 2500) out += sung to ""
    }
    return out.filterIndexed { i, l -> l.second.isNotBlank() || i == 0 || out[i - 1].second.isNotBlank() }
}
