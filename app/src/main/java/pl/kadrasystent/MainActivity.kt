package pl.kadrasystent

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var hintText: TextView
    private lateinit var zoomText: TextView
    private lateinit var btnMode: Button
    private lateinit var btnStyle: Button
    private lateinit var btnGrid: Button
    private lateinit var btnZoom: Button
    private lateinit var btnShutter: Button

    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var lastFraming: Framing? = null
    private var style = ColorStyle.NORMAL
    private var mode = Mode.GENERAL

    private lateinit var analysisExecutor: ExecutorService
    private lateinit var ioExecutor: ExecutorService
    private val analyzer = FramingAnalyzer { f -> onFraming(f) }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
            else hintText.text = "Aplikacja potrzebuje zgody na użycie aparatu"
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.overlay)
        hintText = findViewById(R.id.hintText)
        zoomText = findViewById(R.id.zoomText)
        btnMode = findViewById(R.id.btnMode)
        btnStyle = findViewById(R.id.btnStyle)
        btnGrid = findViewById(R.id.btnGrid)
        btnZoom = findViewById(R.id.btnZoom)
        btnShutter = findViewById(R.id.btnShutter)

        // TextureView pozwala nałożyć filtr kolorów na podgląd na żywo
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        previewView.previewStreamState.observe(this) { state ->
            if (state == PreviewView.StreamState.STREAMING) applyStyle()
        }

        analysisExecutor = Executors.newSingleThreadExecutor()
        ioExecutor = Executors.newSingleThreadExecutor()

        btnMode.setOnClickListener {
            mode = Mode.values()[(mode.ordinal + 1) % Mode.values().size]
            analyzer.mode = mode
            btnMode.text = "Tryb: ${mode.label}"
        }
        btnStyle.setOnClickListener {
            style = ColorStyle.values()[(style.ordinal + 1) % ColorStyle.values().size]
            applyStyle()
        }
        btnGrid.setOnClickListener {
            overlay.showGrid = !overlay.showGrid
            btnGrid.text = "Siatka: " + if (overlay.showGrid) "wł." else "wył."
        }
        btnZoom.setOnClickListener { applySuggestedZoom() }
        btnShutter.setOnClickListener { takePhoto() }

        // Zoom gestem szczypania
        val scaleDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val z = camera?.cameraInfo?.zoomState?.value ?: return true
                    camera?.cameraControl?.setZoomRatio(z.zoomRatio * detector.scaleFactor)
                    return true
                }
            })
        previewView.setOnTouchListener { v, event ->
            scaleDetector.onTouchEvent(event)
            if (event.action == android.view.MotionEvent.ACTION_UP) v.performClick()
            true
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) startCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor.shutdown()
        ioExecutor.shutdown()
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()

            val ratio43 = AspectRatioStrategy(
                AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO
            )
            val previewSelector = ResolutionSelector.Builder().setAspectRatioStrategy(ratio43).build()
            val analysisSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(ratio43)
                .setResolutionStrategy(
                    ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                )
                .build()

            val preview = Preview.Builder()
                .setResolutionSelector(previewSelector)
                .build()
                .also { it.setSurfaceProvider(previewView.surfaceProvider) }

            imageCapture = ImageCapture.Builder()
                .setResolutionSelector(previewSelector)
                .build()

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(analysisSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }

            provider.unbindAll()
            camera = provider.bindToLifecycle(
                this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis
            )
            camera?.cameraInfo?.zoomState?.observe(this) { z ->
                zoomText.text = "×" + String.format(Locale.getDefault(), "%.1f", z.zoomRatio)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onFraming(f: Framing) {
        lastFraming = f
        overlay.framing = f
        hintText.text = f.message
        hintText.setBackgroundColor(if (f.good) 0xCC2E7D32.toInt() else 0x99000000.toInt())
        btnZoom.isEnabled = f.zoomFactor != null
    }

    private fun applySuggestedZoom() {
        val factor = lastFraming?.zoomFactor ?: return
        val z = camera?.cameraInfo?.zoomState?.value ?: return
        val target = (z.zoomRatio * factor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
        camera?.cameraControl?.setZoomRatio(target)
    }

    private fun applyStyle() {
        val current = style
        btnStyle.text = "Styl: ${current.label}"
        val paint = if (current == ColorStyle.NORMAL) null else Paint().apply {
            colorFilter = ColorMatrixColorFilter(current.matrix())
        }
        for (i in 0 until previewView.childCount) {
            (previewView.getChildAt(i) as? TextureView)?.setLayerPaint(paint)
        }
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        val chosenStyle = style
        capture.takePicture(ioExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val src = image.toBitmap()
                    val rot = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                    val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, rot, true)
                    val result = if (chosenStyle == ColorStyle.NORMAL) rotated else {
                        val out = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
                        val p = Paint().apply { colorFilter = ColorMatrixColorFilter(chosenStyle.matrix()) }
                        Canvas(out).drawBitmap(rotated, 0f, 0f, p)
                        out
                    }
                    save(result)
                    toast("Zapisano w Zdjęcia/KadrAsystent")
                } catch (e: Exception) {
                    toast("Nie udało się zapisać zdjęcia: ${e.message}")
                } finally {
                    image.close()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                toast("Błąd aparatu: ${exception.message}")
            }
        })
    }

    private fun save(bitmap: Bitmap) {
        val name = "KADR_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/KadrAsystent")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert failed")
        contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun toast(msg: String) = runOnUiThread {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
