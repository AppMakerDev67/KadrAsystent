package pl.kadrasystent

import android.graphics.Bitmap

/**
 * Programowy efekt HDR (tone mapping jednego zdjęcia): rozjaśnia cienie
 * i lekko ściąga światła. To nie jest prawdziwe łączenie wielu ekspozycji.
 */
object Hdr {
    private val lut = IntArray(256) { l ->
        val x = l / 255f
        val gain = 1f + 0.9f * (1f - x) * (1f - x) * (1f - x) - 0.1f * x * x * x
        (gain * 256f).toInt()
    }

    /** Przetwarza zmienną (mutable) bitmapę w miejscu, po 64 wiersze naraz. */
    fun apply(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        val rows = 64
        val buf = IntArray(w * rows)
        var y = 0
        while (y < h) {
            val n = minOf(rows, h - y)
            bmp.getPixels(buf, 0, w, 0, y, w, n)
            for (i in 0 until w * n) {
                val p = buf[i]
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                val l = (r * 77 + g * 150 + b * 29) shr 8
                val gain = lut[l]
                val r2 = minOf(255, (r * gain) shr 8)
                val g2 = minOf(255, (g * gain) shr 8)
                val b2 = minOf(255, (b * gain) shr 8)
                buf[i] = (p and 0xFF000000.toInt()) or (r2 shl 16) or (g2 shl 8) or b2
            }
            bmp.setPixels(buf, 0, w, 0, y, w, n)
            y += n
        }
    }
}
