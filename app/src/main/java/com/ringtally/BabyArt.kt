package com.ringtally

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.pow

/**
 * Draws the baby for a given week of pregnancy. Everything grows smoothly with the fractional
 * week: overall size, head-to-body proportion, and from week 7 the arms and legs.
 */
object BabyArt {
    private const val SKIN = 0xFFF4C7B3.toInt()
    private const val EDGE = 0xFFC98F7F.toInt()
    private const val CORD = 0xFFE58F8B.toInt()
    private const val SAC = 0xFFF7C6BA.toInt()
    private const val EYE = 0xFF7A4B40.toInt()

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun clamp(x: Float, lo: Float = 0f, hi: Float = 1f) = if (x < lo) lo else if (x > hi) hi else x

    fun render(weeks: Float, px: Int): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val size = px.toFloat()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // The sac the baby floats in.
        paint.style = Paint.Style.FILL
        paint.color = SAC
        paint.alpha = 60
        c.drawCircle(size / 2, size / 2, size * 0.46f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.012f
        paint.color = SAC
        paint.alpha = 150
        c.drawCircle(size / 2, size / 2, size * 0.46f, paint)

        val t = clamp((weeks - 4f) / 36f)
        val f = 0.14f + 0.70f * t.toDouble().pow(0.85).toFloat()
        val s = f * 0.95f * size // unit box -> pixels
        val cx = size / 2 - 0.02f * s
        val cy = size / 2 - 0.03f * s

        fun x(u: Float) = cx + u * s
        fun y(v: Float) = cy + v * s

        paint.alpha = 255
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND

        fun cubic(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, w: Float, color: Int) {
            val p = Path()
            p.moveTo(x(x0), y(y0))
            p.cubicTo(x(x1), y(y1), x(x2), y(y2), x(x3), y(y3))
            paint.style = Paint.Style.STROKE
            paint.color = color
            paint.strokeWidth = w * s
            c.drawPath(p, paint)
        }

        fun quad(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, w: Float, color: Int) {
            val p = Path()
            p.moveTo(x(x0), y(y0))
            p.quadTo(x(x1), y(y1), x(x2), y(y2))
            paint.style = Paint.Style.STROKE
            paint.color = color
            paint.strokeWidth = w * s
            c.drawPath(p, paint)
        }

        val rh = lerp(0.21f, 0.15f, t)
        val bw = lerp(0.13f, 0.25f, t)
        val hx = -0.14f
        val hy = -0.20f

        // Umbilical cord
        if (weeks >= 6f) cubic(0.10f, 0.12f, 0.28f, 0.20f, 0.18f, 0.34f, 0.26f, 0.42f, 0.03f, CORD)

        // Body: dark edge first, then skin on top
        cubic(-0.04f, -0.10f, 0.22f, -0.10f, 0.26f, 0.20f, 0.04f, 0.31f, bw + 0.022f, EDGE)
        cubic(-0.04f, -0.10f, 0.22f, -0.10f, 0.26f, 0.20f, 0.04f, 0.31f, bw, SKIN)

        // Legs appear from week 7 and are fully grown by week 16
        val g = clamp((weeks - 7f) / 9f)
        if (g > 0f) {
            val ex = lerp(0.05f, -0.19f, g)
            val ey = lerp(0.28f, 0.12f, g)
            val kx = lerp(0.05f, -0.16f, g)
            val ky = lerp(0.28f, 0.38f, g)
            val lw = lerp(0.03f, 0.085f, g)
            quad(0.05f, 0.28f, kx, ky, ex, ey, lw + 0.022f, EDGE)
            quad(0.05f, 0.28f, kx, ky, ex, ey, lw, SKIN)
        }

        // Head
        paint.style = Paint.Style.FILL
        paint.color = EDGE
        c.drawCircle(x(hx), y(hy), (rh + 0.011f) * s, paint)
        paint.color = SKIN
        c.drawCircle(x(hx), y(hy), rh * s, paint)

        // Arm
        if (g > 0f) {
            val ex = lerp(-0.02f, -0.09f, g)
            val ey = lerp(0.0f, 0.17f, g)
            val kx = lerp(-0.02f, -0.14f, g)
            val ky = lerp(0.0f, 0.05f, g)
            val aw = lerp(0.025f, 0.06f, g)
            quad(-0.02f, 0.0f, kx, ky, ex, ey, aw + 0.022f, EDGE)
            quad(-0.02f, 0.0f, kx, ky, ex, ey, aw, SKIN)
        }

        // Closed eye from week 10
        if (weeks >= 10f) {
            val p = Path()
            p.moveTo(x(hx - 0.075f), y(hy + 0.03f))
            p.quadTo(x(hx - 0.055f), y(hy + 0.05f), x(hx - 0.035f), y(hy + 0.03f))
            paint.style = Paint.Style.STROKE
            paint.color = EYE
            paint.strokeWidth = 0.012f * s
            c.drawPath(p, paint)
        }
        return bmp
    }
}
