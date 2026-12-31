package com.yup.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

object Glass { var tint by mutableStateOf(.35f) }

// zoom above 1 marks the sliding bubble, which is a light highlight
fun Modifier.liquid(r: Int, zoom: Float = 1f): Modifier = composed {
    val shape = RoundedCornerShape(r.dp)
    val look = Looks.current(LocalContext.current)
    val fill = if (zoom > 1f) Color.White.copy(alpha = .12f)
        else lerp(Color(look.bottom), Color.White, .1f).copy(alpha = .72f + Glass.tint * .26f)
    clip(shape).background(fill)
        .background(Brush.verticalGradient(listOf(Color(0x2EFFFFFF), Color(0x05FFFFFF), Color(0x12FFFFFF))))
        .border(1.2.dp, Brush.linearGradient(listOf(Color(0xCCFFFFFF), Color(0x14FFFFFF), Color(0x14FFFFFF), Color(0x80FFFFFF))), shape)
}
