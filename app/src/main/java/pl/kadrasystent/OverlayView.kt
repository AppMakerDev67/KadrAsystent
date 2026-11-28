package pl.kadrasystent

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs

/** Siatka, maska proporcji, kadr (sugerowany lub własny), poziomica. */
class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var showGrid: Boolean = true
        set(value) { field = value; invalidate() }

    var cropRect: RectF = RectF(0f, 0f, 1f, 1f)
        set(value) { field = value; invalidate() }

    var framing: Framing? = null
        set(value) { field = value; invalidate() }

    /** Kadr rysowany właśnie palcem. */
    var drawing: RectF? = null
        set(value) { field = value; invalidate() }

    /** Przechył w stopniach; null = poziomica ukryta. */
    var levelDeg: Float? = null
        set(value) {
            val old = field
            field = value
            if ((old == null) != (value == null) || (old != null && value != null && abs(old - value) > 0.3f)) {
                invalidate()
            }
        }

    private val yellow = Color.rgb(255, 235, 59)
    private val green = Color.rgb(105, 240, 174)

    private val dimPaint = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 255, 255, 255)
        strokeWidth = 2f
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val tmp = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cl = cropRect.left * w
        val ct = cropRect.top * h
        val cr = cropRect.right * w
        val cb = cropRect.bottom * h

        // przyciemnienie poza obszarem zdjęcia
        if (cropRect.left > 0.002f || cropRect.top > 0.002f ||
            cropRect.right < 0.998f || cropRect.bottom < 0.998f
        ) {
            canvas.drawRect(0f, 0f, w, ct, dimPaint)
            canvas.drawRect(0f, cb, w, h, dimPaint)
            canvas.drawRect(0f, ct, cl, cb, dimPaint)
            canvas.drawRect(cr, ct, w, cb, dimPaint)
        }

        if (showGrid) {
            for (i in 1..2) {
                val x = cl + (cr - cl) * i / 3f
                val y = ct + (cb - ct) * i / 3f
                canvas.drawLine(x, ct, x, cb, gridPaint)
                canvas.drawLine(cl, y, cr, y, gridPaint)
            }
        }

        framing?.let { f ->
            f.frame?.let { drawFrame(canvas, it, if (f.good) green else yellow, w, h) }
        }
        drawing?.let { drawFrame(canvas, it, yellow, w, h) }

        levelDeg?.let { d ->
            val cx = w / 2f
            val cy = h / 2f
            val half = w * 0.18f
            levelPaint.color = if (abs(d) < 1f) green else yellow
            canvas.save()
            canvas.rotate(d, cx, cy)
            canvas.drawLine(cx - half, cy, cx + half, cy, levelPaint)
            canvas.restore()
            levelPaint.color = green
            canvas.drawLine(cx - 14f, cy, cx + 14f, cy, levelPaint)
            canvas.drawLine(cx, cy - 14f, cx, cy + 14f, levelPaint)
        }
    }

    private fun drawFrame(canvas: Canvas, r: RectF, color: Int, w: Float, h: Float) {
        tmp.set(r.left * w, r.top * h, r.right * w, r.bottom * h)
        framePaint.color = color
        canvas.drawRoundRect(tmp, 28f, 28f, framePaint)
        handlePaint.color = color
        canvas.drawCircle(tmp.right, tmp.bottom, 14f, handlePaint)
    }
}
