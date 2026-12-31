package com.yup.music

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*

class Look(val name: String, val top: Long, val bottom: Long, val noti: Int) {
    val brush get() = Brush.verticalGradient(listOf(Color(top), Color(bottom)))
}

val LOOKS = listOf(
    Look("Midnight", 0xFF2B2470, 0xFF080A1C, R.drawable.noti_bg),
    Look("Black", 0xFF000000, 0xFF000000, R.drawable.bg_black),
    Look("Graphite", 0xFF4A4D55, 0xFF141518, R.drawable.bg_graphite),
    Look("Sunset", 0xFF8A2E5C, 0xFF1C0A14, R.drawable.bg_sunset),
    Look("Ocean", 0xFF0F5E7A, 0xFF04121C, R.drawable.bg_ocean),
    Look("Forest", 0xFF1F5E46, 0xFF06140F, R.drawable.bg_forest),
)

object Looks {
    private var picked by mutableStateOf(-1)
    private fun prefs(c: Context) = c.getSharedPreferences("music", Context.MODE_PRIVATE)
    fun current(c: Context) = LOOKS[if (picked >= 0) picked else prefs(c).getInt("look", 0).coerceIn(0, LOOKS.lastIndex)]
    fun set(c: Context, i: Int) { picked = i; prefs(c).edit().putInt("look", i).apply() }
}
