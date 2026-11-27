package pl.kadrasystent

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Rysuje siatkę trójpodziału, ramkę obiektu i punkt docelowy. */
class OverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var showGrid: Boolean = true
        set(value) { field = value; invalidate() }

    var framing: Framing? = null
        set(value) { field = value; invalidate() }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 255, 255, 255)
        strokeWidth = 2f
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 235, 59)
        strokeWidth = 4f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        if (showGrid) {
            for (i in 1..2) {
                canvas.drawLine(w * i / 3f, 0f, w * i / 3f, h, gridPaint)
                canvas.drawLine(0f, h * i / 3f, w, h * i / 3f, gridPaint)
            }
        }

        val f = framing ?: return
        val subject = f.subject ?: return

        boxPaint.color = if (f.good) Color.rgb(76, 175, 80) else Color.WHITE
        canvas.drawRect(subject.left * w, subject.top * h, subject.right * w, subject.bottom * h, boxPaint)

        val target = f.target ?: return
        if (!f.good) {
            canvas.drawLine(subject.centerX() * w, subject.centerY() * h, target.x * w, target.y * h, linePaint)
        }
        canvas.drawCircle(target.x * w, target.y * h, 26f, targetPaint)
    }
}
