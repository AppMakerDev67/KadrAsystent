package pl.kadrasystent

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ThumbnailUtils
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private enum class Cap { PHOTO, VIDEO }

    private lateinit var previewView: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var hintText: TextView
    private lateinit var zoomText: TextView
    private lateinit var recordText: TextView
    private lateinit var btnFlash: Button
    private lateinit var btnHdr: Button
    private lateinit var btnSettings: Button
    private lateinit var btnDetect: Button
    private lateinit var btnStyle: Button
    private lateinit var btnZoom: Button
    private lateinit var tabPhoto: TextView
    private lateinit var tabVideo: TextView
    private lateinit var btnShutter: Button
    private lateinit var btnSwitch: Button
    private lateinit var thumb: ImageView
    private lateinit var prefs: SharedPreferences

    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var cap = Cap.PHOTO
    private var lastFraming: Framing? = null
    private var lastUri: android.net.Uri? = null
    private var style = ColorStyle.NORMAL
    private var detectMode = Mode.GENERAL
    private var flashMode = ImageCapture.FLASH_MODE_AUTO
    private var hdr = false
    private var gridOn = true
    private var hintsOn = true
    private var mirrorSelfie = true

    @Volatile
    private var busy = false

    private lateinit var analysisExecutor: ExecutorService
    private lateinit var ioExecutor: ExecutorService
    private val analyzer = FramingAnalyzer { f -> onFraming(f) }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.CAMERA] == true) bindCamera()
            else hintText.text = "Aplikacja potrzebuje zgody na użycie aparatu"
        }

    private val audioLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.overlay)
        hintText = findViewById(R.id.hintText)
        zoomText = findViewById(R.id.zoomText)
        recordText = findViewById(R.id.recordText)
        btnFlash = findViewById(R.id.btnFlash)
        btnHdr = findViewById(R.id.btnHdr)
        btnSettings = findViewById(R.id.btnSettings)
        btnDetect = findViewById(R.id.btnDetect)
        btnStyle = findViewById(R.id.btnStyle)
        btnZoom = findViewById(R.id.btnZoom)
        tabPhoto = findViewById(R.id.tabPhoto)
        tabVideo = findViewById(R.id.tabVideo)
        btnShutter = findViewById(R.id.btnShutter)
        btnSwitch = findViewById(R.id.btnSwitch)
        thumb = findViewById(R.id.thumb)

        prefs = getSharedPreferences("kadr", MODE_PRIVATE)
        loadPrefs()

        // TextureView pozwala nałożyć filtr kolorów na podgląd na żywo
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        previewView.previewStreamState.observe(this) { state ->
            if (state == PreviewView.StreamState.STREAMING) applyStyle()
        }

        analysisExecutor = Executors.newSingleThreadExecutor()
        ioExecutor = Executors.newSingleThreadExecutor()

        btnFlash.setOnClickListener { cycleFlash() }
        btnHdr.setOnClickListener { toggleHdr() }
        btnSettings.setOnClickListener { showSettings() }
        btnDetect.setOnClickListener {
            detectMode = Mode.values()[(detectMode.ordinal + 1) % Mode.values().size]
            analyzer.mode = detectMode
            refreshUi()
        }
        btnStyle.setOnClickListener { cycleStyle() }
        btnZoom.setOnClickListener { applySuggestedZoom() }
        tabPhoto.setOnClickListener { setCapMode(Cap.PHOTO) }
        tabVideo.setOnClickListener { setCapMode(Cap.VIDEO) }
        btnShutter.setOnClickListener { if (cap == Cap.PHOTO) takePhoto() else toggleRecording() }
        btnSwitch.setOnClickListener { switchCamera() }
        thumb.setOnClickListener { openEditor() }

        analyzer.mode = detectMode
        setupGestures()
        refreshUi()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) bindCamera()
        else permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    override fun onDestroy() {
        super.onDestroy()
        recording?.stop()
        analysisExecutor.shutdown()
        ioExecutor.shutdown()
    }

    // ---------------------------------------------------------------- ustawienia

    private fun loadPrefs() {
        gridOn = prefs.getBoolean("grid", true)
        hintsOn = prefs.getBoolean("hints", true)
        mirrorSelfie = prefs.getBoolean("mirror", true)
        hdr = prefs.getBoolean("hdr", false)
        flashMode = prefs.getInt("flash", ImageCapture.FLASH_MODE_AUTO)
        val all = ColorStyle.values()
        style = all[prefs.getInt("style", 0).coerceIn(0, all.size - 1)]
    }

    private fun showSettings() {
        val items = arrayOf(
            "Siatka: " + onOff(gridOn),
            "Wskazówki kadru: " + onOff(hintsOn),
            "Lustrzane selfie: " + onOff(mirrorSelfie),
            "Styl kolorów: " + style.label,
            "Edytuj kolory ostatniego zdjęcia"
        )
        AlertDialog.Builder(this)
            .setTitle("Ustawienia")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        gridOn = !gridOn
                        prefs.edit().putBoolean("grid", gridOn).apply()
                        refreshUi()
                        showSettings()
                    }
                    1 -> {
                        hintsOn = !hintsOn
                        prefs.edit().putBoolean("hints", hintsOn).apply()
                        overlay.framing = null
                        refreshUi()
                        if (camera != null) bindCamera()
                        showSettings()
                    }
                    2 -> {
                        mirrorSelfie = !mirrorSelfie
                        prefs.edit().putBoolean("mirror", mirrorSelfie).apply()
                        showSettings()
                    }
                    3 -> {
                        cycleStyle()
                        showSettings()
                    }
                    4 -> openEditor()
                    else -> Unit
                }
            }
            .setNegativeButton("Zamknij", null)
            .show()
    }

    private fun onOff(v: Boolean) = if (v) "wł." else "wył."

    private fun openEditor() {
        val u = lastUri
        if (u == null) {
            toast("Najpierw zrób zdjęcie")
            return
        }
        startActivity(Intent(this, EditActivity::class.java).putExtra("uri", u.toString()))
    }

    // ---------------------------------------------------------------- UI

    private fun refreshUi() {
        tabPhoto.setTextColor(if (cap == Cap.PHOTO) 0xFFFFEB3B.toInt() else 0xFFFFFFFF.toInt())
        tabVideo.setTextColor(if (cap == Cap.VIDEO) 0xFFFFEB3B.toInt() else 0xFFFFFFFF.toInt())
        val shutterRes = when {
            cap == Cap.PHOTO -> R.drawable.shutter_photo
            recording != null -> R.drawable.shutter_recording
            else -> R.drawable.shutter_video
        }
        btnShutter.setBackgroundResource(shutterRes)
        btnFlash.text = when (flashMode) {
            ImageCapture.FLASH_MODE_AUTO -> "Flash: auto"
            ImageCapture.FLASH_MODE_ON -> "Flash: wł."
            else -> "Flash: wył."
        }
        btnHdr.text = "HDR: " + onOff(hdr)
        btnHdr.alpha = if (cap == Cap.PHOTO) 1f else 0.4f
        btnStyle.text = "Styl: " + style.label
        btnDetect.text = "Tryb: " + detectMode.label
        overlay.showGrid = gridOn

        val hintVis = if (hintsOn) View.VISIBLE else View.GONE
        hintText.visibility = hintVis
        btnDetect.visibility = hintVis
        btnZoom.visibility = hintVis

        val idle = recording == null
        btnSwitch.isEnabled = idle
        tabPhoto.isEnabled = idle
        tabVideo.isEnabled = idle
    }

    private fun cycleFlash() {
        flashMode = when (flashMode) {
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
            else -> ImageCapture.FLASH_MODE_AUTO
        }
        prefs.edit().putInt("flash", flashMode).apply()
        imageCapture?.flashMode = flashMode
        applyTorch()
        refreshUi()
    }

    private fun toggleHdr() {
        if (cap != Cap.PHOTO) {
            toast("HDR działa tylko dla zdjęć")
            return
        }
        hdr = !hdr
        prefs.edit().putBoolean("hdr", hdr).apply()
        refreshUi()
    }

    private fun cycleStyle() {
        val all = ColorStyle.values()
        style = all[(style.ordinal + 1) % all.size]
        prefs.edit().putInt("style", style.ordinal).apply()
        applyStyle()
        refreshUi()
    }

    private fun applyStyle() {
        val current = style
        val paint = if (current == ColorStyle.NORMAL) null else Paint().apply {
            colorFilter = ColorMatrixColorFilter(current.matrix())
        }
        for (i in 0 until previewView.childCount) {
            (previewView.getChildAt(i) as? TextureView)?.setLayerPaint(paint)
        }
    }

    private fun applyTorch() {
        // Latarka świeci w trybie wideo, gdy flash jest ustawiony na "wł."
        val on = cap == Cap.VIDEO && flashMode == ImageCapture.FLASH_MODE_ON
        camera?.cameraControl?.enableTorch(on)
    }

    // ---------------------------------------------------------------- gesty

    private fun setupGestures() {
        val scale = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val z = camera?.cameraInfo?.zoomState?.value ?: return true
                    camera?.cameraControl?.setZoomRatio(z.zoomRatio * detector.scaleFactor)
                    return true
                }
            })
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                focusAt(e.x, e.y)
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (abs(velocityX) > abs(velocityY) && abs(velocityX) > 800f) {
                    // przesunięcie w lewo = wideo, w prawo = zdjęcie
                    setCapMode(if (velocityX < 0) Cap.VIDEO else Cap.PHOTO)
                    return true
                }
                return false
            }
        })
        previewView.setOnTouchListener { v, event ->
            scale.onTouchEvent(event)
            if (!scale.isInProgress) gestures.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP) v.performClick()
            true
        }
    }

    private fun focusAt(x: Float, y: Float) {
        val c = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    // ---------------------------------------------------------------- aparat

    private fun hasAudioPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun setCapMode(newCap: Cap) {
        if (newCap == cap || recording != null) return
        cap = newCap
        if (cap == Cap.VIDEO && !hasAudioPermission()) {
            audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        refreshUi()
        bindCamera()
    }

    private fun switchCamera() {
        if (recording != null) return
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        bindCamera()
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()

            var selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            if (!provider.hasCamera(selector)) {
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                    CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                toast("Brak wybranego aparatu")
            }
            analyzer.mirrorX = lensFacing == CameraSelector.LENS_FACING_FRONT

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

            val base = mutableListOf<UseCase>(preview)
            if (cap == Cap.PHOTO) {
                val ic = ImageCapture.Builder()
                    .setResolutionSelector(previewSelector)
                    .setFlashMode(flashMode)
                    .build()
                imageCapture = ic
                videoCapture = null
                base.add(ic)
            } else {
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            Quality.HD,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    )
                    .build()
                val vc = VideoCapture.withOutput(recorder)
                videoCapture = vc
                imageCapture = null
                base.add(vc)
            }

            val analysis: ImageAnalysis? = if (hintsOn) {
                ImageAnalysis.Builder()
                    .setResolutionSelector(analysisSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(analysisExecutor, analyzer) }
            } else null

            provider.unbindAll()
            var bound: Camera? = null
            try {
                bound = provider.bindToLifecycle(
                    this, selector, *(base + listOfNotNull(analysis)).toTypedArray()
                )
            } catch (e: Exception) {
                try {
                    provider.unbindAll()
                    bound = provider.bindToLifecycle(this, selector, *base.toTypedArray())
                    if (analysis != null) toast("Wskazówki kadru niedostępne w tym trybie")
                } catch (e2: Exception) {
                    toast("Nie można uruchomić aparatu: " + e2.message)
                }
            }
            camera = bound

            camera?.cameraInfo?.let { info ->
                btnFlash.alpha = if (info.hasFlashUnit()) 1f else 0.4f
                info.zoomState.observe(this) { z ->
                    zoomText.text = "×" + String.format(Locale.getDefault(), "%.1f", z.zoomRatio)
                }
            }
            applyTorch()
            refreshUi()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onFraming(f: Framing) {
        if (!hintsOn) return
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

    // ---------------------------------------------------------------- zdjęcie

    private fun toMutable(b: Bitmap): Bitmap =
        if (b.isMutable) b else b.copy(Bitmap.Config.ARGB_8888, true).also { b.recycle() }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        if (busy) return
        busy = true
        val chosenStyle = style
        val useHdr = hdr
        val mirror = mirrorSelfie && lensFacing == CameraSelector.LENS_FACING_FRONT

        capture.takePicture(ioExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val src = image.toBitmap()
                    val m = Matrix()
                    m.postRotate(image.imageInfo.rotationDegrees.toFloat())
                    if (mirror) m.postScale(-1f, 1f)
                    var bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
                    if (bmp !== src) src.recycle()

                    if (useHdr) {
                        bmp = toMutable(bmp)
                        Hdr.apply(bmp)
                    }
                    if (chosenStyle != ColorStyle.NORMAL) {
                        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                        val paint = Paint()
                        paint.colorFilter = ColorMatrixColorFilter(chosenStyle.matrix())
                        Canvas(out).drawBitmap(bmp, 0f, 0f, paint)
                        bmp.recycle()
                        bmp = out
                    }

                    val uri = MediaSaver.saveJpeg(this@MainActivity, bmp)
                    val small = ThumbnailUtils.extractThumbnail(bmp, 160, 160)
                    runOnUiThread {
                        lastUri = uri
                        thumb.setImageBitmap(small)
                        toast("Zapisano w Zdjęcia/KadrAsystent")
                    }
                } catch (e: Throwable) {
                    toast("Nie udało się zapisać zdjęcia: " + e.message)
                } finally {
                    image.close()
                    busy = false
                }
            }

            override fun onError(exception: ImageCaptureException) {
                busy = false
                toast("Błąd aparatu: " + exception.message)
            }
        })
    }

    // ---------------------------------------------------------------- wideo

    @SuppressLint("MissingPermission")
    private fun toggleRecording() {
        val vc = videoCapture ?: return
        val active = recording
        if (active != null) {
            active.stop()
            return
        }
        val name = "VID_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues()
        values.put(MediaStore.Video.Media.DISPLAY_NAME, name)
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/KadrAsystent")
        val options = MediaStoreOutputOptions.Builder(
            contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()

        var pending = vc.output.prepareRecording(this, options)
        if (hasAudioPermission()) pending = pending.withAudioEnabled()

        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    recordText.text = "● 00:00"
                    recordText.visibility = View.VISIBLE
                    refreshUi()
                }
                is VideoRecordEvent.Status -> {
                    val sec = (event.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()
                    recordText.text = String.format(Locale.US, "● %02d:%02d", sec / 60, sec % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recordText.visibility = View.GONE
                    if (event.hasError()) toast("Błąd nagrywania (kod " + event.error + ")")
                    else toast("Zapisano wideo w Filmy/KadrAsystent")
                    refreshUi()
                }
                else -> Unit
            }
        }
        refreshUi()
    }

    private fun toast(msg: String) = runOnUiThread {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
