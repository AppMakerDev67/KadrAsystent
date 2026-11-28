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
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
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
import androidx.camera.core.ZoomState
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
import kotlin.math.atan2
import kotlin.math.hypot

private val YELLOW = 0xFFFFEB3B.toInt()
private val GREEN = 0xFF69F0AE.toInt()
private val WHITE = 0xFFFFFFFF.toInt()
private const val DEFAULT_HINT = "Skanuj scenę przyciskiem po prawej albo narysuj własny kadr palcem"

class MainActivity : AppCompatActivity() {

    private enum class Cap { PHOTO, VIDEO }

    // widoki
    private lateinit var previewView: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var hintText: TextView
    private lateinit var recordText: TextView
    private lateinit var countdownText: TextView
    private lateinit var btnAspect: TextView
    private lateinit var btnFlash: ImageView
    private lateinit var btnHdr: TextView
    private lateinit var btnTimer: ImageView
    private lateinit var btnStyle: TextView
    private lateinit var btnEv: TextView
    private lateinit var btnMore: ImageView
    private lateinit var btnSwitch: ImageView
    private lateinit var pills: List<TextView>
    private lateinit var evPanel: LinearLayout
    private lateinit var evSeek: SeekBar
    private lateinit var evLabel: TextView
    private lateinit var modeRow: LinearLayout
    private lateinit var tabPhoto: TextView
    private lateinit var tabVideo: TextView
    private lateinit var btnShutter: View
    private lateinit var btnScan: ImageView
    private lateinit var thumb: ImageView
    private lateinit var prefs: SharedPreferences

    // aparat
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var cap = Cap.PHOTO
    private var currentZoom = 1f
    private var evLower = 0
    private var evStep = 1f

    // ustawienia
    private val ratios = floatArrayOf(0.75f, 0.8f, 1f, 0.5625f)
    private val ratioLabels = arrayOf("3:4", "4:5", "1:1", "9:16")
    private val zoomLevels = floatArrayOf(0.5f, 1f, 2f, 5f)
    private val zoomLabels = arrayOf(".5x", "1x", "2x", "5x")
    private var ratioIndex = 0
    private var timerSec = 0
    private var style = ColorStyle.NORMAL
    private var detectMode = Mode.GENERAL
    private var flashMode = ImageCapture.FLASH_MODE_AUTO
    private var hdr = false
    private var gridOn = true
    private var levelOn = true
    private var mirrorSelfie = true

    // asystent kadru
    private var assistOn = false
    private var drawingNow = false
    private var ownFrame: RectF? = null
    private var ownAnchor: FloatArray? = null
    private var ownSubject: RectF? = null
    private var smoothFrame: RectF? = null
    private var lastBoxes: List<RectF> = emptyList()
    private var zoomSuggestion: Float? = null
    private var ready = false
    private var downX = 0f
    private var downY = 0f
    private var drawStartX = 0f
    private var drawStartY = 0f

    // samowyzwalacz
    private val handler = Handler(Looper.getMainLooper())
    private var counting = false
    private var countdownLeft = 0
    private val tick = object : Runnable {
        override fun run() {
            if (countdownLeft > 0) {
                countdownText.text = countdownLeft.toString()
                countdownText.visibility = View.VISIBLE
                countdownLeft--
                handler.postDelayed(this, 1000L)
            } else {
                countdownText.visibility = View.GONE
                counting = false
                performShutter()
            }
        }
    }

    // poziomica
    private lateinit var sensorManager: SensorManager
    private var accel: Sensor? = null
    private val gravity = FloatArray(3)
    private var lastLevelUpdate = 0L
    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            for (i in 0..2) gravity[i] = gravity[i] * 0.85f + e.values[i] * 0.15f
            val now = SystemClock.elapsedRealtime()
            if (now - lastLevelUpdate < 50L) return
            lastLevelUpdate = now
            val roll = Math.toDegrees(atan2(gravity[0].toDouble(), gravity[1].toDouble())).toFloat()
            overlay.levelDeg = if (levelOn && gravity[1] > 6f && abs(roll) < 15f) roll else null
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    @Volatile
    private var busy = false

    private var lastUri: Uri? = null
    private lateinit var analysisExecutor: ExecutorService
    private lateinit var ioExecutor: ExecutorService
    private val analyzer = FramingAnalyzer { d -> onDetection(d) }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.CAMERA] == true) bindCamera()
            else hintText.text = "Aplikacja potrzebuje zgody na użycie aparatu"
        }

    private val audioLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // ================================================================ cykl życia

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.overlay)
        hintText = findViewById(R.id.hintText)
        recordText = findViewById(R.id.recordText)
        countdownText = findViewById(R.id.countdownText)
        btnAspect = findViewById(R.id.btnAspect)
        btnFlash = findViewById(R.id.btnFlash)
        btnHdr = findViewById(R.id.btnHdr)
        btnTimer = findViewById(R.id.btnTimer)
        btnStyle = findViewById(R.id.btnStyle)
        btnEv = findViewById(R.id.btnEv)
        btnMore = findViewById(R.id.btnMore)
        btnSwitch = findViewById(R.id.btnSwitch)
        pills = listOf(
            findViewById<TextView>(R.id.z05),
            findViewById<TextView>(R.id.z1),
            findViewById<TextView>(R.id.z2),
            findViewById<TextView>(R.id.z5)
        )
        evPanel = findViewById(R.id.evPanel)
        evSeek = findViewById(R.id.evSeek)
        evLabel = findViewById(R.id.evLabel)
        modeRow = findViewById(R.id.modeRow)
        tabPhoto = findViewById(R.id.tabPhoto)
        tabVideo = findViewById(R.id.tabVideo)
        btnShutter = findViewById(R.id.btnShutter)
        btnScan = findViewById(R.id.btnScan)
        thumb = findViewById(R.id.thumb)

        prefs = getSharedPreferences("kadr", MODE_PRIVATE)
        loadPrefs()

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        // TextureView pozwala nałożyć filtr kolorów na podgląd na żywo
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        previewView.previewStreamState.observe(this) { state ->
            if (state == PreviewView.StreamState.STREAMING) applyStyle()
        }

        analysisExecutor = Executors.newSingleThreadExecutor()
        ioExecutor = Executors.newSingleThreadExecutor()
        analyzer.mode = detectMode

        btnAspect.setOnClickListener {
            ratioIndex = (ratioIndex + 1) % ratios.size
            prefs.edit().putInt("ratio", ratioIndex).apply()
            smoothFrame = null
            refreshUi()
        }
        btnFlash.setOnClickListener { cycleFlash() }
        btnHdr.setOnClickListener { toggleHdr() }
        btnTimer.setOnClickListener { cycleTimer() }
        btnStyle.setOnClickListener { cycleStyle() }
        btnEv.setOnClickListener {
            evPanel.visibility = if (evPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        btnMore.setOnClickListener { showSettings() }
        btnSwitch.setOnClickListener { switchCamera() }
        for (i in pills.indices) {
            pills[i].setOnClickListener { setZoomLevel(zoomLevels[i]) }
        }
        hintText.setOnClickListener { applySuggestedZoom() }
        btnShutter.setOnClickListener { onShutterClick() }
        btnScan.setOnClickListener { onScanClick() }
        thumb.setOnClickListener { openEditor() }

        evSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val idx = progress + evLower
                camera?.cameraControl?.setExposureCompensationIndex(idx)
                val ev = idx * evStep
                evLabel.text = if (idx == 0) "±0" else String.format(Locale.getDefault(), "%+.1f", ev)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        setupViewfinderTouch()
        setupModeRow()
        hintText.text = DEFAULT_HINT
        refreshUi()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) bindCamera()
        else permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    override fun onResume() {
        super.onResume()
        accel?.let { sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI) }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(sensorListener)
        cancelCountdown()
    }

    override fun onDestroy() {
        super.onDestroy()
        recording?.stop()
        analysisExecutor.shutdown()
        ioExecutor.shutdown()
    }

    // ================================================================ ustawienia

    private fun loadPrefs() {
        gridOn = prefs.getBoolean("grid", true)
        levelOn = prefs.getBoolean("level", true)
        mirrorSelfie = prefs.getBoolean("mirror", true)
        hdr = prefs.getBoolean("hdr", false)
        flashMode = prefs.getInt("flash", ImageCapture.FLASH_MODE_AUTO)
        ratioIndex = prefs.getInt("ratio", 0).coerceIn(0, ratios.size - 1)
        val all = ColorStyle.values()
        style = all[prefs.getInt("style", 0).coerceIn(0, all.size - 1)]
    }

    private fun onOff(v: Boolean) = if (v) "wł." else "wył."

    private fun showSettings() {
        val items = arrayOf(
            "Siatka: " + onOff(gridOn),
            "Poziomica: " + onOff(levelOn),
            "Lustrzane selfie: " + onOff(mirrorSelfie),
            "Wykrywanie: " + detectMode.label,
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
                        levelOn = !levelOn
                        prefs.edit().putBoolean("level", levelOn).apply()
                        if (!levelOn) overlay.levelDeg = null
                        showSettings()
                    }
                    2 -> {
                        mirrorSelfie = !mirrorSelfie
                        prefs.edit().putBoolean("mirror", mirrorSelfie).apply()
                        showSettings()
                    }
                    3 -> {
                        detectMode = Mode.values()[(detectMode.ordinal + 1) % Mode.values().size]
                        analyzer.mode = detectMode
                        smoothFrame = null
                        showSettings()
                    }
                    4 -> {
                        cycleStyle()
                        showSettings()
                    }
                    5 -> openEditor()
                    else -> Unit
                }
            }
            .setNegativeButton("Zamknij", null)
            .show()
    }

    private fun openEditor() {
        val u = lastUri
        if (u == null) {
            toast("Najpierw zrób zdjęcie")
            return
        }
        startActivity(Intent(this, EditActivity::class.java).putExtra("uri", u.toString()))
    }

    // ================================================================ interfejs

    private fun effectiveRatio(): Float =
        if (cap == Cap.PHOTO) ratios[ratioIndex] else FrameLogic.VIEW_ASPECT

    private fun refreshUi() {
        tabPhoto.setTextColor(if (cap == Cap.PHOTO) YELLOW else WHITE)
        tabVideo.setTextColor(if (cap == Cap.VIDEO) YELLOW else WHITE)
        updateShutter()

        btnFlash.setImageResource(
            when (flashMode) {
                ImageCapture.FLASH_MODE_AUTO -> R.drawable.ic_flash_auto
                ImageCapture.FLASH_MODE_ON -> R.drawable.ic_flash_on
                else -> R.drawable.ic_flash_off
            }
        )
        btnFlash.setColorFilter(if (flashMode == ImageCapture.FLASH_MODE_OFF) WHITE else YELLOW)

        val hdrActive = hdr && cap == Cap.PHOTO
        btnHdr.setBackgroundResource(if (hdrActive) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnHdr.setTextColor(if (hdrActive) YELLOW else WHITE)
        btnHdr.alpha = if (cap == Cap.PHOTO) 1f else 0.4f

        val styleActive = style != ColorStyle.NORMAL
        btnStyle.setBackgroundResource(if (styleActive) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnStyle.setTextColor(if (styleActive) YELLOW else WHITE)

        btnAspect.text = ratioLabels[ratioIndex] + " ▾"
        btnAspect.alpha = if (cap == Cap.PHOTO) 1f else 0.4f
        btnTimer.setColorFilter(if (timerSec > 0) YELLOW else WHITE)

        overlay.showGrid = gridOn
        overlay.cropRect = FrameLogic.cropRect(effectiveRatio())

        val idle = recording == null
        btnSwitch.isEnabled = idle
        tabPhoto.isEnabled = idle
        tabVideo.isEnabled = idle
        updateAssistUi()
    }

    private fun updateShutter() {
        val res = when {
            cap == Cap.PHOTO && ready -> R.drawable.shutter_photo_ready
            cap == Cap.PHOTO -> R.drawable.shutter_photo
            recording != null -> R.drawable.shutter_recording
            else -> R.drawable.shutter_video
        }
        btnShutter.setBackgroundResource(res)
    }

    private fun updateAssistUi() {
        val on = assistOn || ownFrame != null
        analyzer.active = on || drawingNow
        btnScan.setImageResource(if (on) R.drawable.ic_close else R.drawable.ic_scan)
        btnScan.setBackgroundResource(if (on) R.drawable.bg_round_active else R.drawable.bg_round)
        btnScan.setColorFilter(if (on) YELLOW else WHITE)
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
        toast(if (hdr) "HDR włączony (programowy)" else "HDR wyłączony")
        refreshUi()
    }

    private fun cycleTimer() {
        timerSec = when (timerSec) {
            0 -> 3
            3 -> 10
            else -> 0
        }
        toast(if (timerSec == 0) "Samowyzwalacz wyłączony" else "Samowyzwalacz: $timerSec s")
        refreshUi()
    }

    private fun cycleStyle() {
        val all = ColorStyle.values()
        style = all[(style.ordinal + 1) % all.size]
        prefs.edit().putInt("style", style.ordinal).apply()
        toast("Styl: " + style.label)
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

    // ================================================================ zoom

    private fun setZoomLevel(level: Float) {
        val z = camera?.cameraInfo?.zoomState?.value ?: return
        camera?.cameraControl?.setZoomRatio(level.coerceIn(z.minZoomRatio, z.maxZoomRatio))
    }

    private fun updatePills(z: ZoomState) {
        var active = 0
        for (i in zoomLevels.indices) {
            val lvl = zoomLevels[i]
            val available = lvl >= z.minZoomRatio - 0.01f && lvl <= z.maxZoomRatio + 0.01f
            pills[i].visibility = if (available) View.VISIBLE else View.GONE
            if (available && lvl <= z.zoomRatio + 0.05f) active = i
        }
        for (i in zoomLevels.indices) {
            val isActive = i == active
            val exact = abs(z.zoomRatio - zoomLevels[i]) < 0.05f
            pills[i].text = if (isActive && !exact) FrameLogic.fmt(z.zoomRatio) + "×" else zoomLabels[i]
            pills[i].setBackgroundResource(if (isActive) R.drawable.bg_chip_active else R.drawable.bg_chip)
            pills[i].setTextColor(if (isActive) YELLOW else WHITE)
        }
    }

    private fun applySuggestedZoom() {
        val factor = zoomSuggestion ?: return
        val z = camera?.cameraInfo?.zoomState?.value ?: return
        val target = (z.zoomRatio * factor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
        camera?.cameraControl?.setZoomRatio(target)
    }

    // ================================================================ gesty

    private fun setupModeRow() {
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                setCapMode(if (e.x < modeRow.width / 2f) Cap.PHOTO else Cap.VIDEO)
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (abs(velocityX) > abs(velocityY) && abs(velocityX) > 600f) {
                    // przesunięcie w lewo = wideo, w prawo = zdjęcie
                    setCapMode(if (velocityX < 0) Cap.VIDEO else Cap.PHOTO)
                    return true
                }
                return false
            }
        })
        modeRow.setOnTouchListener { _, event -> gestures.onTouchEvent(event) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupViewfinderTouch() {
        val scale = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val z = camera?.cameraInfo?.zoomState?.value ?: return true
                    camera?.cameraControl?.setZoomRatio(z.zoomRatio * detector.scaleFactor)
                    return true
                }
            })

        previewView.setOnTouchListener { v, event ->
            scale.onTouchEvent(event)
            if (scale.isInProgress || event.pointerCount > 1) {
                if (drawingNow) cancelDrawing()
            } else {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!drawingNow && hypot(event.x - downX, event.y - downY) > 36f) startDrawing()
                        if (drawingNow) updateDrawing(event.x, event.y)
                    }
                    MotionEvent.ACTION_UP -> {
                        if (drawingNow) {
                            finishDrawing(event.x, event.y)
                        } else {
                            focusAt(event.x, event.y)
                            v.performClick()
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> if (drawingNow) cancelDrawing()
                    else -> Unit
                }
            }
            true
        }
    }

    private fun focusAt(x: Float, y: Float) {
        val c = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    // ================================================================ asystent kadru

    private fun onScanClick() {
        if (assistOn || ownFrame != null) {
            clearAssist()
        } else {
            assistOn = true
            hintText.text = "Skanuję scenę…"
            updateAssistUi()
        }
    }

    private fun clearAssist() {
        assistOn = false
        ownFrame = null
        ownAnchor = null
        ownSubject = null
        smoothFrame = null
        zoomSuggestion = null
        overlay.framing = null
        setReady(false)
        hintText.setTextColor(YELLOW)
        hintText.text = DEFAULT_HINT
        updateAssistUi()
    }

    private fun setReady(good: Boolean) {
        if (good != ready) {
            ready = good
            updateShutter()
        }
    }

    private fun normX(x: Float): Float = (x / previewView.width.toFloat()).coerceIn(0f, 1f)
    private fun normY(y: Float): Float = (y / previewView.height.toFloat()).coerceIn(0f, 1f)

    private fun startDrawing() {
        drawingNow = true
        drawStartX = normX(downX)
        drawStartY = normY(downY)
        analyzer.active = true
        hintText.setTextColor(YELLOW)
        hintText.text = "Rozciągnij kadr. Zablokuje się po puszczeniu palca."
    }

    private fun updateDrawing(x: Float, y: Float) {
        val ex = normX(x)
        val ey = normY(y)
        overlay.drawing = RectF(
            minOf(drawStartX, ex), minOf(drawStartY, ey),
            maxOf(drawStartX, ex), maxOf(drawStartY, ey)
        )
    }

    private fun cancelDrawing() {
        drawingNow = false
        overlay.drawing = null
        updateAssistUi()
    }

    private fun finishDrawing(x: Float, y: Float) {
        val ex = normX(x)
        val ey = normY(y)
        val l = minOf(drawStartX, ex)
        val t = minOf(drawStartY, ey)
        val r = maxOf(drawStartX, ex)
        val b = maxOf(drawStartY, ey)
        drawingNow = false
        overlay.drawing = null

        if (r - l < 0.08f || b - t < 0.06f) {
            hintText.text = "Kadr za mały – spróbuj jeszcze raz"
            updateAssistUi()
            return
        }

        // dopasuj kadr do wybranych proporcji zdjęcia
        val a = FrameLogic.VIEW_ASPECT / effectiveRatio()
        var w = (r - l).coerceAtMost(1f)
        var h = w * a
        if (h > 1f) {
            h = 1f
            w = h / a
        }
        val cx = ((l + r) / 2f).coerceIn(w / 2f, 1f - w / 2f)
        val cy = ((t + b) / 2f).coerceIn(h / 2f, 1f - h / 2f)
        val frame = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        ownFrame = frame
        assistOn = false

        // zakotwicz kadr przy największym obiekcie wewnątrz, żeby go śledzić
        var anchorBox: RectF? = null
        for (box in lastBoxes) {
            if (frame.contains(box.centerX(), box.centerY())) {
                val cur = anchorBox
                if (cur == null || box.width() * box.height() > cur.width() * cur.height()) anchorBox = box
            }
        }
        val ab = anchorBox
        if (ab != null && ab.width() > 0.02f && ab.height() > 0.02f) {
            ownSubject = RectF(ab)
            ownAnchor = floatArrayOf(
                (frame.left - ab.centerX()) / ab.width(),
                (frame.top - ab.centerY()) / ab.height(),
                (frame.right - ab.centerX()) / ab.width(),
                (frame.bottom - ab.centerY()) / ab.height()
            )
        } else {
            ownSubject = null
            ownAnchor = null
        }
        updateAssistUi()
        showFraming(FrameLogic.guide(frame, ownSubject, FrameLogic.cropRect(effectiveRatio()), ownAnchor != null))
    }

    private fun onDetection(det: Detection) {
        lastBoxes = det.boxes
        if (!assistOn && ownFrame == null) return
        val crop = FrameLogic.cropRect(effectiveRatio())
        val f = if (ownFrame != null) trackOwn(det, crop) else autoScan(det, crop)
        showFraming(f)
    }

    private fun autoScan(det: Detection, crop: RectF): Framing {
        val subject = det.subject
        if (subject == null) {
            smoothFrame = null
            return Framing(null, null, "Szukam kadru… skieruj aparat na temat zdjęcia", null, false, false)
        }
        val target = FrameLogic.autoFrame(subject, detectMode, effectiveRatio())
        val prev = smoothFrame
        val fr = if (prev == null) target else FrameLogic.lerp(prev, target, 0.5f)
        smoothFrame = fr
        return FrameLogic.guide(fr, subject, crop, true)
    }

    private fun trackOwn(det: Detection, crop: RectF): Framing {
        val current = ownFrame ?: return Framing(null, null, DEFAULT_HINT, null, false, false)
        val anchor = ownAnchor
        val prevSubject = ownSubject
        var tracking = false
        var frame = current

        if (anchor != null && prevSubject != null && det.boxes.isNotEmpty()) {
            var best: RectF? = null
            var bestDist = Float.MAX_VALUE
            for (box in det.boxes) {
                val d = hypot(box.centerX() - prevSubject.centerX(), box.centerY() - prevSubject.centerY())
                if (d < bestDist) {
                    bestDist = d
                    best = box
                }
            }
            val bb = best
            if (bb != null && bestDist < 0.3f && bb.width() > 0.02f && bb.height() > 0.02f) {
                ownSubject = RectF(bb)
                val target = RectF(
                    bb.centerX() + anchor[0] * bb.width(),
                    bb.centerY() + anchor[1] * bb.height(),
                    bb.centerX() + anchor[2] * bb.width(),
                    bb.centerY() + anchor[3] * bb.height()
                )
                frame = FrameLogic.lerp(current, target, 0.5f)
                tracking = true
            }
        }
        ownFrame = frame
        return FrameLogic.guide(frame, ownSubject, crop, tracking)
    }

    private fun showFraming(f: Framing) {
        overlay.framing = f
        zoomSuggestion = f.zoomFactor
        hintText.text = f.message
        hintText.setTextColor(if (f.good) GREEN else YELLOW)
        setReady(f.good)
    }

    // ================================================================ aparat

    private fun hasAudioPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun setCapMode(newCap: Cap) {
        if (newCap == cap || recording != null) return
        cap = newCap
        if (cap == Cap.VIDEO && !hasAudioPermission()) {
            audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        smoothFrame = null
        refreshUi()
        bindCamera()
    }

    private fun switchCamera() {
        if (recording != null) return
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        detectMode = if (lensFacing == CameraSelector.LENS_FACING_FRONT) Mode.PORTRAIT else Mode.GENERAL
        analyzer.mode = detectMode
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

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(analysisSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }

            provider.unbindAll()
            var bound: Camera? = null
            try {
                bound = provider.bindToLifecycle(this, selector, *(base + listOf(analysis)).toTypedArray())
            } catch (e: Exception) {
                try {
                    provider.unbindAll()
                    bound = provider.bindToLifecycle(this, selector, *base.toTypedArray())
                    toast("Asystent kadru niedostępny w tym trybie")
                } catch (e2: Exception) {
                    toast("Nie można uruchomić aparatu: " + e2.message)
                }
            }
            camera = bound

            camera?.cameraInfo?.let { info ->
                btnFlash.alpha = if (info.hasFlashUnit()) 1f else 0.4f
                info.zoomState.observe(this) { z ->
                    currentZoom = z.zoomRatio
                    updatePills(z)
                }
                val es = info.exposureState
                if (es.isExposureCompensationSupported) {
                    val range = es.exposureCompensationRange
                    evLower = range.lower
                    evStep = es.exposureCompensationStep.toFloat()
                    evSeek.max = range.upper - range.lower
                    evSeek.progress = -range.lower
                    btnEv.alpha = 1f
                } else {
                    btnEv.alpha = 0.4f
                }
            }
            applyTorch()
            refreshUi()
        }, ContextCompat.getMainExecutor(this))
    }

    // ================================================================ spust

    private fun onShutterClick() {
        if (counting) {
            cancelCountdown()
            return
        }
        if (cap == Cap.VIDEO && recording != null) {
            performShutter()
            return
        }
        if (timerSec > 0) {
            counting = true
            countdownLeft = timerSec
            handler.post(tick)
        } else {
            performShutter()
        }
    }

    private fun cancelCountdown() {
        handler.removeCallbacks(tick)
        counting = false
        countdownText.visibility = View.GONE
    }

    private fun performShutter() {
        if (cap == Cap.PHOTO) takePhoto() else toggleRecording()
    }

    // ================================================================ zdjęcie

    private fun toMutable(b: Bitmap): Bitmap =
        if (b.isMutable) b else b.copy(Bitmap.Config.ARGB_8888, true).also { b.recycle() }

    private fun cropToRatio(b: Bitmap, ratio: Float): Bitmap {
        val cur = b.width.toFloat() / b.height.toFloat()
        if (abs(cur - ratio) < 0.01f) return b
        val nw: Int
        val nh: Int
        if (cur > ratio) {
            nh = b.height
            nw = (b.height * ratio).toInt()
        } else {
            nw = b.width
            nh = (b.width / ratio).toInt()
        }
        val x = (b.width - nw) / 2
        val y = (b.height - nh) / 2
        return Bitmap.createBitmap(b, x, y, nw, nh)
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        if (busy) return
        busy = true
        val chosenStyle = style
        val useHdr = hdr
        val ratio = ratios[ratioIndex]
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

                    val cropped = cropToRatio(bmp, ratio)
                    if (cropped !== bmp) {
                        bmp.recycle()
                        bmp = cropped
                    }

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

    // ================================================================ wideo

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
