package pl.kadrasystent

import android.graphics.ColorMatrix

/** Pomocnicze macierze kolorów. */
object ColorTools {
    fun saturation(s: Float): ColorMatrix = ColorMatrix().apply { setSaturation(s) }

    fun scale(r: Float, g: Float, b: Float): ColorMatrix = ColorMatrix(
        floatArrayOf(
            r, 0f, 0f, 0f, 0f,
            0f, g, 0f, 0f, 0f,
            0f, 0f, b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )

    fun contrast(c: Float, brightness: Float = 0f): ColorMatrix {
        val t = 128f * (1f - c) + brightness
        return ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }
}

/** Style kolorów – podgląd na żywo, zdjęcia i edytor. */
enum class ColorStyle(val label: String) {
    NORMAL("Normalny"),
    BRIGHT("Rozświetl"),
    VIVID("Żywy"),
    WARM("Ciepły"),
    COOL("Chłodny"),
    FILM("Filmowy"),
    BW("Czarno-biały");

    fun matrix(): ColorMatrix {
        val m = ColorMatrix()
        when (this) {
            NORMAL -> Unit
            BRIGHT -> {
                m.postConcat(ColorTools.saturation(1.25f))
                m.postConcat(ColorTools.contrast(1.05f, 18f))
            }
            VIVID -> {
                m.postConcat(ColorTools.saturation(1.4f))
                m.postConcat(ColorTools.contrast(1.1f))
            }
            WARM -> {
                m.postConcat(ColorTools.scale(1.08f, 1.0f, 0.90f))
                m.postConcat(ColorTools.saturation(1.1f))
            }
            COOL -> {
                m.postConcat(ColorTools.scale(0.92f, 1.0f, 1.09f))
                m.postConcat(ColorTools.saturation(1.05f))
            }
            FILM -> {
                m.postConcat(ColorTools.saturation(0.82f))
                m.postConcat(ColorTools.contrast(1.15f))
                m.postConcat(ColorTools.scale(1.04f, 1.0f, 0.95f))
            }
            BW -> {
                m.postConcat(ColorTools.saturation(0f))
                m.postConcat(ColorTools.contrast(1.1f))
            }
        }
        return m
    }
}
