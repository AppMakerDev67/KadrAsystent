package pl.kadrasystent

import android.graphics.ColorMatrix

/** Style kolorów – stosowane na żywo w podglądzie i na zapisanym zdjęciu. */
enum class ColorStyle(val label: String) {
    NORMAL("Normalny"),
    BRIGHT("Rozświetl"),
    VIVID("Żywy"),
    WARM("Ciepły"),
    COOL("Chłodny"),
    FILM("Filmowy");

    fun matrix(): ColorMatrix {
        val m = ColorMatrix()
        when (this) {
            NORMAL -> Unit
            BRIGHT -> {
                m.postConcat(saturation(1.25f))
                m.postConcat(contrast(1.05f, 18f))
            }
            VIVID -> {
                m.postConcat(saturation(1.4f))
                m.postConcat(contrast(1.1f))
            }
            WARM -> {
                m.postConcat(scale(1.08f, 1.0f, 0.90f))
                m.postConcat(saturation(1.1f))
            }
            COOL -> {
                m.postConcat(scale(0.92f, 1.0f, 1.09f))
                m.postConcat(saturation(1.05f))
            }
            FILM -> {
                m.postConcat(saturation(0.82f))
                m.postConcat(contrast(1.15f))
                m.postConcat(scale(1.04f, 1.0f, 0.95f))
            }
        }
        return m
    }

    private fun saturation(s: Float) = ColorMatrix().apply { setSaturation(s) }

    private fun scale(r: Float, g: Float, b: Float) = ColorMatrix(
        floatArrayOf(
            r, 0f, 0f, 0f, 0f,
            0f, g, 0f, 0f, 0f,
            0f, 0f, b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )

    private fun contrast(c: Float, brightness: Float = 0f): ColorMatrix {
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
