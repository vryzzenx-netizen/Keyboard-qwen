package ru.liquidglass.keyboard

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.random.Random

data class Palette(
    val name: String,
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val warm: Int,
    val cool: Int
)

object GlassThemes {

    val all = listOf(
        Palette("Аврора",
            0xFF7C5CFF.toInt(), 0xFF38E1FF.toInt(),
            0xFFFF4FD8.toInt(), 0xFFFFB454.toInt(),
            0xFF3DDC97.toInt()),
        Palette("Закат",
            0xFFFF6A3D.toInt(), 0xFFFF2E88.toInt(),
            0xFFFFB454.toInt(), 0xFF7C5CFF.toInt(),
            0xFF38E1FF.toInt()),
        Palette("Лагуна",
            0xFF2EE6C8.toInt(), 0xFF2E7BFF.toInt(),
            0xFF38E1FF.toInt(), 0xFFFFB454.toInt(),
            0xFFB6FF3D.toInt()),
        Palette("Неон",
            0xFFB6FF3D.toInt(), 0xFF38E1FF.toInt(),
            0xFFFF4FD8.toInt(), 0xFF7C5CFF.toInt(),
            0xFFFFB454.toInt())
    )

    private val cache = object : LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Bitmap>?
        ) = size > 3
    }

    fun pal(i: Int) = all[i.coerceIn(0, all.size - 1)]

    fun aurora(w: Int, h: Int, p: Palette): Bitmap {
        val bw = (w / 2).coerceAtLeast(2)
        val bh = (h / 2).coerceAtLeast(2)
        val key = "${bw}x$bh#${p.name}"
        cache[key]?.let { return it }

        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.shader = LinearGradient(
            0f, 0f, 0f, bh.toFloat(),
            0xFF0A0F22.toInt(), 0xFF0C1130.toInt(),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), paint)

        fun blob(fx: Float, fy: Float, fr: Float, color: Int, alpha: Int) {
            val x = fx * bw
            val y = fy * bh
            val r = fr * bw
            val c0 = (alpha shl 24) or (color and 0x00FFFFFF)
            val c1 = color and 0x00FFFFFF
            paint.shader = RadialGradient(x, y, r, c0, c1, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, paint)
        }

        blob(0.16f, 0.22f, 0.62f, p.primary, 205)
        blob(0.86f, 0.16f, 0.55f, p.secondary, 190)
        blob(0.55f, 0.95f, 0.70f, p.tertiary, 170)
        blob(0.20f, 1.00f, 0.50f, p.primary, 120)
        blob(1.00f, 0.80f, 0.34f, p.warm, 110)
        blob(0.02f, 0.62f, 0.30f, p.cool, 90)

        val rnd = Random(42)
        val px = IntArray(64 * 64) {
            val v = rnd.nextInt(256)
            (rnd.nextInt(20) shl 24) or (v shl 16) or (v shl 8) or v
        }
        val tile = Bitmap.createBitmap(px, 64, 64, Bitmap.Config.ARGB_8888)
        paint.shader = BitmapShader(
            tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT
        )
        c.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), paint)

        cache[key] = bmp
        return bmp
    }
}