package com.darkmodestudio.dpsaver.enhance

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.darkmodestudio.dpsaver.model.CropShape
import com.darkmodestudio.dpsaver.model.EnhanceConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object DpEnhancer {

    suspend fun enhance(source: Bitmap, config: EnhanceConfig): Bitmap = withContext(Dispatchers.Default) {
        var current = source.copy(Bitmap.Config.ARGB_8888, false)

        if (config.denoise > 0.02f) {
            current = edgePreservingDenoise(current, config.denoise.coerceIn(0f, 1f))
        }

        if (config.scale > 1) {
            val targetW = (current.width * config.scale).coerceAtMost(2048)
            val targetH = (current.height * config.scale).coerceAtMost(2048)
            current = bicubicScale(current, targetW, targetH)
        }

        if (config.sharpness > 0.02f || abs(config.contrast - 1f) > 0.01f) {
            current = applyUnsharpAndContrast(
                current,
                sharpness = config.sharpness.coerceIn(0f, 1f),
                contrast = config.contrast.coerceIn(0.8f, 1.4f)
            )
        }

        current = when (config.cropShape) {
            CropShape.Circle -> applyCircleCrop(current)
            CropShape.SquarePad -> applySquarePad(current)
            CropShape.Original -> current
        }

        current
    }

    /**
     * Separable Catmull-Rom bicubic resampler for crisp avatar upscaling without bilinear muddiness.
     */
    private fun bicubicScale(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
        val srcW = src.width
        val srcH = src.height
        if (srcW == dstW && srcH == dstH) return src

        val srcPixels = IntArray(srcW * srcH)
        src.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        // Horizontal pass: srcW x srcH -> dstW x srcH
        val temp = IntArray(dstW * srcH)
        val scaleX = srcW.toFloat() / dstW.toFloat()
        for (y in 0 until srcH) {
            val srcRow = y * srcW
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                val fx = (x + 0.5f) * scaleX - 0.5f
                val ix = floor(fx).toInt()
                val t = fx - ix
                val w0 = catmullRom(t + 1f)
                val w1 = catmullRom(t)
                val w2 = catmullRom(1f - t)
                val w3 = catmullRom(2f - t)

                val p0 = srcPixels[srcRow + (ix - 1).coerceIn(0, srcW - 1)]
                val p1 = srcPixels[srcRow + ix.coerceIn(0, srcW - 1)]
                val p2 = srcPixels[srcRow + (ix + 1).coerceIn(0, srcW - 1)]
                val p3 = srcPixels[srcRow + (ix + 2).coerceIn(0, srcW - 1)]
                temp[dstRow + x] = blend4(p0, p1, p2, p3, w0, w1, w2, w3)
            }
        }

        // Vertical pass: dstW x srcH -> dstW x dstH
        val dstPixels = IntArray(dstW * dstH)
        val scaleY = srcH.toFloat() / dstH.toFloat()
        for (y in 0 until dstH) {
            val fy = (y + 0.5f) * scaleY - 0.5f
            val iy = floor(fy).toInt()
            val t = fy - iy
            val w0 = catmullRom(t + 1f)
            val w1 = catmullRom(t)
            val w2 = catmullRom(1f - t)
            val w3 = catmullRom(2f - t)

            val r0 = (iy - 1).coerceIn(0, srcH - 1) * dstW
            val r1 = iy.coerceIn(0, srcH - 1) * dstW
            val r2 = (iy + 1).coerceIn(0, srcH - 1) * dstW
            val r3 = (iy + 2).coerceIn(0, srcH - 1) * dstW
            val dstRow = y * dstW

            for (x in 0 until dstW) {
                dstPixels[dstRow + x] = blend4(
                    temp[r0 + x], temp[r1 + x], temp[r2 + x], temp[r3 + x],
                    w0, w1, w2, w3
                )
            }
        }

        return Bitmap.createBitmap(dstPixels, dstW, dstH, Bitmap.Config.ARGB_8888)
    }

    private fun catmullRom(d: Float): Float {
        val x = abs(d)
        return when {
            x <= 1f -> (1.5f * x - 2.5f) * x * x + 1f
            x < 2f -> ((-0.5f * x + 2.5f) * x - 4f) * x + 2f
            else -> 0f
        }
    }

    private fun blend4(
        p0: Int, p1: Int, p2: Int, p3: Int,
        w0: Float, w1: Float, w2: Float, w3: Float
    ): Int {
        val a = (((p0 ushr 24) and 0xFF) * w0 + ((p1 ushr 24) and 0xFF) * w1 +
            ((p2 ushr 24) and 0xFF) * w2 + ((p3 ushr 24) and 0xFF) * w3).roundToInt().coerceIn(0, 255)
        val r = (((p0 ushr 16) and 0xFF) * w0 + ((p1 ushr 16) and 0xFF) * w1 +
            ((p2 ushr 16) and 0xFF) * w2 + ((p3 ushr 16) and 0xFF) * w3).roundToInt().coerceIn(0, 255)
        val g = (((p0 ushr 8) and 0xFF) * w0 + ((p1 ushr 8) and 0xFF) * w1 +
            ((p2 ushr 8) and 0xFF) * w2 + ((p3 ushr 8) and 0xFF) * w3).roundToInt().coerceIn(0, 255)
        val b = ((p0 and 0xFF) * w0 + (p1 and 0xFF) * w1 +
            (p2 and 0xFF) * w2 + (p3 and 0xFF) * w3).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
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

    /**
     * Composites circular-masked or non-square avatars onto a soft blurred-color square canvas.
     */
    private fun applySquarePad(src: Bitmap): Bitmap {
        val size = max(src.width, src.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        // Fast soft backdrop via heavy downsample -> upsample
        val tiny = Bitmap.createScaledBitmap(src, 12, 12, true)
        val backdrop = Bitmap.createScaledBitmap(tiny, size, size, true)
        tiny.recycle()
        canvas.drawColor(Color.parseColor("#0D0F12"))
        val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 155 }
        canvas.drawBitmap(backdrop, 0f, 0f, bgPaint)
        backdrop.recycle()

        val inset = (size * 0.06f)
        val innerSize = size - inset * 2f
        val dstRect = RectF(inset, inset, inset + innerSize, inset + innerSize)
        canvas.drawBitmap(src, null, dstRect, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return output
    }
}
