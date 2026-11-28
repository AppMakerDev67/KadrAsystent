package pl.kadrasystent

import android.graphics.RectF
import java.util.Locale

/**
 * Wynik oceny kadru. Wszystkie współrzędne są znormalizowane (0..1) w układzie podglądu.
 * frame – sugerowany lub zablokowany kadr; zoomFactor – mnożnik zoomu (null = nie dotyczy).
 */
data class Framing(
    val frame: RectF?,
    val subject: RectF?,
    val message: String,
    val zoomFactor: Float?,
    val good: Boolean,
    val tracking: Boolean
)

object FrameLogic {
    /** Proporcje podglądu (szerokość / wysokość) – 3:4. */
    const val VIEW_ASPECT = 0.75f

    fun fmt(f: Float): String = String.format(Locale.getDefault(), "%.1f", f)

    /** Prostokąt, który zostanie na zdjęciu po przycięciu do proporcji ratio (szer/wys). */
    fun cropRect(ratio: Float): RectF {
        return if (ratio >= VIEW_ASPECT) {
            val h = VIEW_ASPECT / ratio
            RectF(0f, (1f - h) / 2f, 1f, (1f + h) / 2f)
        } else {
            val w = ratio / VIEW_ASPECT
            RectF((1f - w) / 2f, 0f, (1f + w) / 2f, 1f)
        }
    }

    fun lerp(a: RectF, b: RectF, t: Float): RectF = RectF(
        a.left + (b.left - a.left) * t,
        a.top + (b.top - a.top) * t,
        a.right + (b.right - a.right) * t,
        a.bottom + (b.bottom - a.bottom) * t
    )

    /** Idealny kadr wokół obiektu: właściwy rozmiar i obiekt na punkcie trójpodziału. */
    fun autoFrame(subject: RectF, mode: Mode, ratio: Float): RectF {
        val fill = if (mode == Mode.PORTRAIT) 0.35f else 0.50f
        val a = VIEW_ASPECT / ratio // wysokość kadru = szerokość * a
        val w = maxOf(subject.width() / fill, subject.height() / (fill * a))
            .coerceIn(0.12f, 1.6f)
        val h = w * a
        val cx = subject.centerX()
        val cy = subject.centerY()

        val txs = floatArrayOf(1f / 3f, 2f / 3f)
        val tys = if (mode == Mode.PORTRAIT) floatArrayOf(1f / 3f) else floatArrayOf(1f / 3f, 2f / 3f)

        var best: RectF? = null
        var bestDist = Float.MAX_VALUE
        for (tx in txs) {
            for (ty in tys) {
                val left = cx - tx * w
                val top = cy - ty * h
                val rc = RectF(left, top, left + w, top + h)
                val dx = rc.centerX() - 0.5f
                val dy = rc.centerY() - 0.5f
                val d = dx * dx + dy * dy
                if (d < bestDist) {
                    bestDist = d
                    best = rc
                }
            }
        }
        return best ?: RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /** Podpowiedź: co zrobić, żeby kadr frame wypełnił obszar zdjęcia crop. */
    fun guide(frame: RectF, subject: RectF?, crop: RectF, tracking: Boolean): Framing {
        val suffix = if (tracking) "" else " · bez śledzenia"
        val z = crop.width() / frame.width()
        val dx = (frame.centerX() - crop.centerX()) / crop.width()
        val dy = (frame.centerY() - crop.centerY()) / crop.height()

        fun direction(thr: Float): String? {
            val parts = mutableListOf<String>()
            if (dx > thr) parts.add("w prawo") else if (dx < -thr) parts.add("w lewo")
            if (dy > thr) parts.add("w dół") else if (dy < -thr) parts.add("w górę")
            return if (parts.isEmpty()) null else parts.joinToString(" i ")
        }

        val coarse = direction(0.18f)
        if (coarse != null) {
            return Framing(frame, subject, "Przesuń aparat $coarse$suffix", null, false, tracking)
        }
        if (z > 1.18f) {
            val f = z.coerceAtMost(5f)
            return Framing(frame, subject, "Przybliż ×${fmt(f)} – dotknij tutaj$suffix", f, false, tracking)
        }
        if (z < 0.85f) {
            val f = z.coerceAtLeast(0.3f)
            return Framing(frame, subject, "Oddal ×${fmt(f)} – dotknij tutaj$suffix", f, false, tracking)
        }
        val fine = direction(0.05f)
        if (fine != null) {
            return Framing(frame, subject, "Prawie! Lekko $fine$suffix", null, false, tracking)
        }
        return Framing(frame, subject, "Idealnie! Zrób zdjęcie", null, true, tracking)
    }
}
