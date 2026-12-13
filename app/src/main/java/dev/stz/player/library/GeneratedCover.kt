package dev.stz.player.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * A plain Material 3 cover for a song that has none: a tonal background and two or three of
 * Material's shapes. The colours and shapes follow from the album or title, so a song always
 * gets the same one and the songs of an album match.
 */
object GeneratedCover {
    fun draw(track: Track, pixels: Int, dark: Boolean): Bitmap {
        val seed = (if (track.album.isBlank() || track.album.startsWith("<")) track.title else "${track.artist}\n${track.album}")
            .lowercase().hashCode()
        val random = Random(seed)
        val hue = random.nextInt(360).toFloat()
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val size = pixels.toFloat()

        fun tone(chroma: Float, lightness: Float, shift: Float = 0f) =
            Color.HSVToColor(floatArrayOf((hue + shift + 360f) % 360f, chroma, lightness))

        canvas.drawColor(if (dark) tone(0.35f, 0.22f) else tone(0.18f, 0.93f))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val fills = if (dark) {
            listOf(tone(0.45f, 0.62f), tone(0.30f, 0.42f, 40f), tone(0.38f, 0.80f, -30f))
        } else {
            listOf(tone(0.55f, 0.62f), tone(0.30f, 0.80f, 40f), tone(0.45f, 0.45f, -30f))
        }
        val kinds = (0 until 5).shuffled(random).take(2 + random.nextInt(2))
        // Large shapes reaching past the edges, as on Material's own illustrations.
        val spots = listOf(
            floatArrayOf(0.30f, 0.32f, 0.36f),
            floatArrayOf(0.74f, 0.70f, 0.30f),
            floatArrayOf(0.78f, 0.20f, 0.16f),
        )
        kinds.forEachIndexed { index, kind ->
            val (x, y, r) = spots[index].let { Triple(it[0] * size, it[1] * size, it[2] * size) }
            paint.color = fills[index]
            val turn = random.nextFloat() * 360f
            canvas.save()
            canvas.rotate(turn, x, y)
            when (kind) {
                0 -> canvas.drawPath(wavy(x, y, r, 8, 0.10f), paint) // flower
                1 -> canvas.drawPath(wavy(x, y, r, 12, 0.05f), paint) // cookie
                2 -> canvas.drawRoundRect(RectF(x - r, y - r * 0.55f, x + r, y + r * 0.55f), r * 0.55f, r * 0.55f, paint) // pill
                3 -> canvas.drawArc(RectF(x - r, y - r, x + r, y + r), 0f, 180f, true, paint) // half circle
                else -> canvas.drawPath(wavy(x, y, r, 4, 0.16f), paint) // clover
            }
            canvas.restore()
        }
        return bitmap
    }

    /** A circle whose edge rises and falls [lobes] times. */
    private fun wavy(x: Float, y: Float, radius: Float, lobes: Int, depth: Float): Path {
        val path = Path()
        val steps = 180
        for (k in 0..steps) {
            val angle = 2 * PI * k / steps
            val r = radius * (1 - depth + depth * cos(lobes * angle)).toFloat()
            val px = x + r * cos(angle).toFloat()
            val py = y + r * sin(angle).toFloat()
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        return path
    }
}
