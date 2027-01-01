package com.wartamimi.opgdesigner.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import com.wartamimi.opgdesigner.R

/** Latar di belakang grafis selama merancang. Tidak ikut tersimpan. */
enum class Backdrop(val label: Int) { Camera(R.string.back_camera), Checker(R.string.back_checker), Dark(R.string.back_dark), Light(R.string.back_light), Green(R.string.back_green) }

fun DrawScope.checker(cell: Float, at: Offset = Offset.Zero, area: Size = size) {
    drawRect(Color(0xFF3A3338), at, area)
    clipRect(at.x, at.y, at.x + area.width, at.y + area.height) {
        for (row in 0..(area.height / cell).toInt()) for (col in (row % 2)..(area.width / cell).toInt() step 2) {
            drawRect(Color(0xFF4C444A), Offset(at.x + col * cell, at.y + row * cell), Size(cell, cell))
        }
    }
}

/** Gambar latar di kotak [at] sebesar [area]. */
fun DrawScope.backdrop(kind: Backdrop, at: Offset = Offset.Zero, area: Size = size) {
    when (kind) {
        Backdrop.Checker -> checker(area.height / 22f, at, area)
        Backdrop.Dark -> drawRect(Color(0xFF101114), at, area)
        Backdrop.Light -> drawRect(Color(0xFFE9EAEE), at, area)
        Backdrop.Green -> drawRect(Color(0xFF00B140), at, area)
        // Pengganti gambar kamera: seseorang di tengah, seperti gambar kecil template di OPhoneLive.
        Backdrop.Camera -> clipRect(at.x, at.y, at.x + area.width, at.y + area.height) {
            val h = area.height
            val x = at.x + area.width / 2
            drawRect(Brush.verticalGradient(listOf(Color(0xFF5A6478), Color(0xFF272C38)), at.y, at.y + h), at, area)
            drawCircle(Color(0xFF8792A8), h * 0.15f, Offset(x, at.y + h * 0.42f))
            drawOval(Color(0xFF8792A8), Offset(x - h * 0.34f, at.y + h * 0.62f), Size(h * 0.68f, h * 0.8f))
        }
    }
}
