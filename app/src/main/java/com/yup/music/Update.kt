package com.yup.music

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URL

// Checks GitHub releases and installs a newer build over this one, keeping all data
object Updater {
    var newer by mutableStateOf(0)
    var status by mutableStateOf("")
    private var link = ""
    private var busy = false

    @Suppress("DEPRECATION")
    fun installed(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionCode

    private fun open(address: String) = URL(address).openConnection().apply {
        setRequestProperty("User-Agent", "MusicApp")
        connectTimeout = 10000
        readTimeout = 15000
    }

    suspend fun check(c: Context) {
        if (busy) return
        status = "Checking…"
        runCatching {
            withContext(Dispatchers.IO) {
                JSONObject(open("https://api.github.com/repos/yuppash244/Music/releases/latest").getInputStream().bufferedReader().use { it.readText() })
            }
        }.onSuccess {
            val tag = it.optString("tag_name")
            val build = Regex("""build-(\d+)""", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val assets = it.optJSONArray("assets")
            val apk = assets?.let { list ->
                (0 until list.length()).map { index -> list.optJSONObject(index) }
                    .filterNotNull()
                    .firstOrNull { asset ->
                        asset.optString("name").endsWith(".apk", ignoreCase = true) &&
                            asset.optString("browser_download_url").startsWith("https://")
                    }
            }
            check(build > 0 && apk != null) { "Release does not contain a valid versioned APK" }
            link = apk.getString("browser_download_url")
            newer = if (build > installed(c)) build else 0
            status = if (newer > 0) "Build $newer is ready" else "You have the latest version"
        }.onFailure { status = "Couldn’t check. Try again later." }
    }

    suspend fun update(c: Context) {
        if (busy || link.isEmpty()) return
        busy = true
        val file = File(c.cacheDir, "update.apk")
        val partial = File(c.cacheDir, "update.apk.part")
        try {
            status = "Preparing update…"
            withContext(Dispatchers.IO) {
                partial.delete()
                val connection = open(link)
                val total = connection.contentLengthLong
                var done = 0L
                connection.getInputStream().use { input ->
                    partial.outputStream().buffered().use { out ->
                        val part = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(part)
                            if (n < 0) break
                            out.write(part, 0, n)
                            done += n
                            if (total > 0) status = "Downloading ${done * 100L / total}%"
                        }
                    }
                }
                check(done > 0L && (total <= 0L || done == total)) { "Incomplete APK download" }
                check(partial.renameTo(file)) { "Could not finalize APK download" }
            }
            val uri = FileProvider.getUriForFile(c, "com.yup.music.files", file)
            c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            status = "Tap Install to finish"
        } catch (error: Exception) {
            partial.delete()
            status = "Update failed. Check your connection and try again."
        } finally {
            busy = false
        }
    }
}

@Composable
fun UpdateCard() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(top = 16.dp).fillMaxWidth().glass(32, .14f).padding(18.dp), Arrangement.spacedBy(6.dp)) {
        Text("App update", color = Color.White, fontWeight = FontWeight.Bold)
        Text("Installed build ${Updater.installed(c)}. ${Updater.status}", color = Color(0xCCFFFFFF))
        Text(if (Updater.newer > 0) "Download and install" else "Check for updates",
            Modifier.press { scope.launch { if (Updater.newer > 0) Updater.update(c) else Updater.check(c) } }
                .glass(24, .4f).padding(horizontal = 20.dp, vertical = 12.dp), Color.White)
    }
}
