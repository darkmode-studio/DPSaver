package com.darkmodestudio.dpsaver.enhance

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.darkmodestudio.dpsaver.model.CropShape
import com.darkmodestudio.dpsaver.model.EnhanceConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

object DpEnhancer {

    suspend fun enhance(source: Bitmap, config: EnhanceConfig): Bitmap = withContext(Dispatchers.Default) {
        var current = source.copy(Bitmap.Config.ARGB_8888, false)

        if (config.denoise > 0.02f) {
            current = edgePreservingDenoise(current, config.denoise.coerceIn(0f, 1f))
        }

        if (config.scale > 1) {
            var remaining = config.scale
            while (remaining > 1) {
                val step = if (remaining >= 2) 2 else remaining
                val targetW = (current.width * step).coerceAtMost(2048)
                val targetH = (current.height * step).coerceAtMost(2048)
                current = Bitmap.createScaledBitmap(current, targetW, targetH, true)
                remaining = if (remaining == 3) 1 else remaining / 2
            }
            if (config.scale == 3 && current.width < source.width * 3) {
                val targetW = (source.width * 3).coerceAtMost(2048)
                val targetH = (source.height * 3).coerceAtMost(2048)
                current = Bitmap.createScaledBitmap(current, targetW, targetH, true)
            }
        }

        if (config.sharpness > 0.02f || abs(config.contrast - 1f) > 0.01f) {
            current = applyUnsharpAndContrast(
                current,
                sharpness = config.sharpness.coerceIn(0f, 1f),
                contrast = config.contrast.coerceIn(0.8f, 1.4f)
            )
        }

        if (config.cropShape == CropShape.Circle) {
            current = applyCircleCrop(current)
        }

        current
    }

    private fun edgePreservingDenoise(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = pixels.copyOf()
        val threshold = (14 + strength * 26).roundToInt()

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = pixels[idx]
                val ca = (c ushr 24) and 0xFF
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF

                var sumR = cr
                var sumG = cg
                var sumB = cb
                var count = 1

                for (dy in -1..1) {
                    val nRow = (y + dy) * w
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nc = pixels[nRow + x + dx]
                        val nr = (nc ushr 16) and 0xFF
                        val ng = (nc ushr 8) and 0xFF
                        val nb = nc and 0xFF
                        if (abs(nr - cr) + abs(ng - cg) + abs(nb - cb) < threshold * 3) {
                            sumR += nr
                            sumG += ng
                            sumB += nb
                            count++
                        }
                    }
                }

                val avgR = sumR / count
                val avgG = sumG / count
                val avgB = sumB / count
                val r = (cr + (avgR - cr) * strength).roundToInt().coerceIn(0, 255)
                val g = (cg + (avgG - cg) * strength).roundToInt().coerceIn(0, 255)
                val b = (cb + (avgB - cb) * strength).roundToInt().coerceIn(0, 255)
                out[idx] = (ca shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyUnsharpAndContrast(src: Bitmap, sharpness: Float, contrast: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = pixels.copyOf()
        val amount = sharpness * 1.15f

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = pixels[idx]
                val a = (c ushr 24) and 0xFF
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF

                val up = pixels[(y - 1) * w + x]
                val down = pixels[(y + 1) * w + x]
                val left = pixels[row + x - 1]
                val right = pixels[row + x + 1]

                val blurR = (((up ushr 16) and 0xFF) + ((down ushr 16) and 0xFF) + ((left ushr 16) and 0xFF) + ((right ushr 16) and 0xFF)) / 4f
                val blurG = (((up ushr 8) and 0xFF) + ((down ushr 8) and 0xFF) + ((left ushr 8) and 0xFF) + ((right ushr 8) and 0xFF)) / 4f
                val blurB = ((up and 0xFF) + (down and 0xFF) + (left and 0xFF) + (right and 0xFF)) / 4f

                var r = cr + amount * (cr - blurR)
                var g = cg + amount * (cg - blurG)
                var b = cb + amount * (cb - blurB)

                r = ((r - 128f) * contrast + 128f)
                g = ((g - 128f) * contrast + 128f)
                b = ((b - 128f) * contrast + 128f)

                out[idx] = (a shl 24) or
                    (r.roundToInt().coerceIn(0, 255) shl 16) or
                    (g.roundToInt().coerceIn(0, 255) shl 8) or
                    b.roundToInt().coerceIn(0, 255)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyCircleCrop(src: Bitmap): Bitmap {
        val size = min(src.width, src.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawOval(rect, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val left = ((src.width - size) / 2f)
        val top = ((src.height - size) / 2f)
        canvas.drawBitmap(src, -left, -top, paint)
        return output
    }
}
