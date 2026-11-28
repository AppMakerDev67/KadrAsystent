package pl.kadrasystent

import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions

enum class Mode(val label: String) {
    GENERAL("Obiekty"),   // wykrywa dowolny obiekt
    PORTRAIT("Twarze")    // wykrywa twarze
}

/** boxes – wszystkie wykrycia, subject – największe (wygładzone). Współrzędne 0..1. */
data class Detection(val boxes: List<RectF>, val subject: RectF?)

class FramingAnalyzer(private val onResult: (Detection) -> Unit) : ImageAnalysis.Analyzer {

    @Volatile
    var mode: Mode = Mode.GENERAL
        set(value) {
            field = value
            smoothed = null
        }

    /** Przedni aparat ma lustrzany podgląd – odwracamy oś X. */
    @Volatile
    var mirrorX: Boolean = false

    /** Gdy false, klatki są od razu odrzucane (oszczędza baterię). */
    @Volatile
    var active: Boolean = false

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

    private var smoothed: RectF? = null
    private var misses = 0
    private var lastTime = 0L

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (!active || now - lastTime < 110L) {
            imageProxy.close()
            return
        }
        lastTime = now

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

        if (mode == Mode.PORTRAIT) {
            faceDetector.process(input)
                .addOnSuccessListener { faces -> publish(faces.map { it.boundingBox }, w, h) }
                .addOnFailureListener { publish(emptyList(), w, h) }
                .addOnCompleteListener { imageProxy.close() }
        } else {
            objectDetector.process(input)
                .addOnSuccessListener { objs -> publish(objs.map { it.boundingBox }, w, h) }
                .addOnFailureListener { publish(emptyList(), w, h) }
                .addOnCompleteListener { imageProxy.close() }
        }
    }

    private fun toNorm(box: Rect, w: Float, h: Float): RectF {
        val l0 = (box.left / w).coerceIn(0f, 1f)
        val r0 = (box.right / w).coerceIn(0f, 1f)
        val flip = mirrorX
        return RectF(
            if (flip) 1f - r0 else l0,
            (box.top / h).coerceIn(0f, 1f),
            if (flip) 1f - l0 else r0,
            (box.bottom / h).coerceIn(0f, 1f)
        )
    }

    // Wywoływane na wątku głównym (domyślny executor listenerów ML Kit).
    private fun publish(rects: List<Rect>, w: Float, h: Float) {
        val norm = rects.map { toNorm(it, w, h) }
        val biggest = norm.maxByOrNull { it.width() * it.height() }
        if (biggest != null) {
            misses = 0
            val prev = smoothed
            smoothed = if (prev == null) RectF(biggest) else FrameLogic.lerp(prev, biggest, 0.4f)
        } else {
            misses++
            if (misses > 4) smoothed = null // krótkie zaniki wykrycia ignorujemy
        }
        onResult(Detection(norm, smoothed?.let { RectF(it) }))
    }
}
