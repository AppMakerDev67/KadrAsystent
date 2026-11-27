package pl.kadrasystent

import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlin.math.hypot
import kotlin.math.sqrt

enum class Mode(val label: String) {
    GENERAL("Ogólny"),   // wykrywa dowolny obiekt
    PORTRAIT("Portret")  // wykrywa twarze
}

/**
 * Wynik analizy kadru. Współrzędne są znormalizowane (0..1) względem obrazu.
 * zoomFactor: mnożnik zoomu, który poprawi kadr (null = zoom OK).
 */
data class Framing(
    val subject: RectF?,
    val target: PointF?,
    val message: String,
    val zoomFactor: Float?,
    val good: Boolean
)

class FramingAnalyzer(private val onResult: (Framing) -> Unit) : ImageAnalysis.Analyzer {

    @Volatile
    var mode: Mode = Mode.GENERAL
        set(value) {
            field = value
            smoothed = null
        }

    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .build()
    )

    private val objectDetector = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .build()
    )

    /** Przedni aparat ma lustrzany podgląd – odwracamy oś X, żeby wskazówki pasowały do ekranu. */
    @Volatile
    var mirrorX: Boolean = false

    private var smoothed: RectF? = null
    private var misses = 0

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val media = imageProxy.image
        if (media == null) {
            imageProxy.close()
            return
        }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val input = InputImage.fromMediaImage(media, rotation)
        val w: Float
        val h: Float
        if (rotation % 180 == 0) {
            w = imageProxy.width.toFloat(); h = imageProxy.height.toFloat()
        } else {
            w = imageProxy.height.toFloat(); h = imageProxy.width.toFloat()
        }
        val currentMode = mode

        if (currentMode == Mode.PORTRAIT) {
            faceDetector.process(input)
                .addOnSuccessListener { faces ->
                    val best = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    publish(best?.boundingBox, w, h, currentMode)
                }
                .addOnFailureListener { publish(null, w, h, currentMode) }
                .addOnCompleteListener { imageProxy.close() }
        } else {
            objectDetector.process(input)
                .addOnSuccessListener { objects ->
                    val best = objects.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    publish(best?.boundingBox, w, h, currentMode)
                }
                .addOnFailureListener { publish(null, w, h, currentMode) }
                .addOnCompleteListener { imageProxy.close() }
        }
    }

    // Wywoływane na wątku głównym (domyślny executor listenerów ML Kit).
    private fun publish(box: Rect?, w: Float, h: Float, mode: Mode) {
        if (box != null) {
            misses = 0
            val l0 = (box.left / w).coerceIn(0f, 1f)
            val r0 = (box.right / w).coerceIn(0f, 1f)
            val flip = mirrorX
            val n = RectF(
                if (flip) 1f - r0 else l0,
                (box.top / h).coerceIn(0f, 1f),
                if (flip) 1f - l0 else r0,
                (box.bottom / h).coerceIn(0f, 1f)
            )
            val prev = smoothed
            smoothed = if (prev == null) n else RectF(
                mix(prev.left, n.left), mix(prev.top, n.top),
                mix(prev.right, n.right), mix(prev.bottom, n.bottom)
            )
        } else {
            misses++
            if (misses > 4) smoothed = null // krótkie zaniki wykrycia ignorujemy
        }
        onResult(evaluate(smoothed, mode))
    }

    private fun mix(a: Float, b: Float) = a + (b - a) * 0.4f

    private fun evaluate(box: RectF?, mode: Mode): Framing {
        if (box == null) {
            val msg = if (mode == Mode.PORTRAIT) "Szukam twarzy – skieruj aparat na osobę"
            else "Szukam obiektu – skieruj aparat na temat zdjęcia"
            return Framing(null, null, msg, null, false)
        }

        val cx = box.centerX()
        val cy = box.centerY()
        val area = box.width() * box.height()

        // Zakres dobrego rozmiaru obiektu (ułamek powierzchni kadru)
        val minArea: Float
        val maxArea: Float
        val goodArea: Float
        if (mode == Mode.PORTRAIT) {
            minArea = 0.03f; maxArea = 0.35f; goodArea = 0.10f
        } else {
            minArea = 0.10f; maxArea = 0.65f; goodArea = 0.30f
        }

        // Punkty trójpodziału; w portrecie preferujemy górne (oczy na 1/3 wysokości)
        val third = 1f / 3f
        val targets = if (mode == Mode.PORTRAIT) {
            listOf(PointF(third, third), PointF(2 * third, third))
        } else {
            listOf(
                PointF(third, third), PointF(2 * third, third),
                PointF(third, 2 * third), PointF(2 * third, 2 * third)
            )
        }
        val target = targets.minByOrNull { hypot(it.x - cx, it.y - cy) }!!

        if (area < minArea) {
            val f = sqrt(goodArea / area).coerceAtMost(4f)
            return Framing(box, target, "Przybliż ×${fmt(f)} – obiekt jest za mały (Auto zoom)", f, false)
        }
        if (area > maxArea) {
            val f = sqrt(goodArea / area).coerceAtLeast(0.25f)
            return Framing(box, target, "Oddal – obiekt zajmuje za dużo kadru (Auto zoom)", f, false)
        }

        val thr = 0.07f
        val dx = cx - target.x
        val dy = cy - target.y
        val parts = mutableListOf<String>()
        // Obiekt na prawo od celu => przesuń aparat w prawo (obiekt "wjedzie" w lewo)
        if (dx > thr) parts += "w prawo" else if (dx < -thr) parts += "w lewo"
        if (dy > thr) parts += "w dół" else if (dy < -thr) parts += "w górę"

        return if (parts.isEmpty()) {
            Framing(box, target, "Świetny kadr! Zrób zdjęcie", null, true)
        } else {
            Framing(box, target, "Przesuń aparat " + parts.joinToString(" i "), null, false)
        }
    }

    private fun fmt(f: Float) = String.format("%.1f", f)
}
