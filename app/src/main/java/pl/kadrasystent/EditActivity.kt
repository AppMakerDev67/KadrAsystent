package pl.kadrasystent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Edytor kolorów zrobionego zdjęcia. Zapisuje kopię – nie nadpisuje oryginału. */
class EditActivity : AppCompatActivity() {

    private lateinit var image: ImageView
    private lateinit var styleRow: LinearLayout
    private lateinit var sbBrightness: SeekBar
    private lateinit var sbContrast: SeekBar
    private lateinit var sbSaturation: SeekBar
    private lateinit var sbWarmth: SeekBar
    private lateinit var btnSave: TextView
    private lateinit var btnReset: TextView
    private lateinit var btnClose: TextView

    private var photoUri: Uri? = null
    private var chosenStyle = ColorStyle.NORMAL
    private val styleChips = mutableListOf<TextView>()

    private val seekListener = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            updatePreview()
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit)

        image = findViewById(R.id.image)
        styleRow = findViewById(R.id.styleRow)
        sbBrightness = findViewById(R.id.sbBrightness)
        sbContrast = findViewById(R.id.sbContrast)
        sbSaturation = findViewById(R.id.sbSaturation)
        sbWarmth = findViewById(R.id.sbWarmth)
        btnSave = findViewById(R.id.btnSave)
        btnReset = findViewById(R.id.btnReset)
        btnClose = findViewById(R.id.btnClose)

        val uriString = intent.getStringExtra("uri")
        if (uriString == null) {
            finish()
            return
        }
        val u = Uri.parse(uriString)
        photoUri = u

        for (s in ColorStyle.values()) {
            val chip = TextView(this)
            chip.text = s.label
            chip.textSize = 13f
            chip.gravity = Gravity.CENTER
            chip.setPadding(dp(14), dp(8), dp(14), dp(8))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(dp(4), 0, dp(4), 0)
            chip.layoutParams = lp
            chip.setOnClickListener {
                chosenStyle = s
                refreshStyleChips()
                updatePreview()
            }
            styleRow.addView(chip)
            styleChips.add(chip)
        }
        refreshStyleChips()

        sbBrightness.setOnSeekBarChangeListener(seekListener)
        sbContrast.setOnSeekBarChangeListener(seekListener)
        sbSaturation.setOnSeekBarChangeListener(seekListener)
        sbWarmth.setOnSeekBarChangeListener(seekListener)

        btnReset.setOnClickListener { resetAll() }
        btnSave.setOnClickListener { saveCopy() }
        btnClose.setOnClickListener { finish() }

        Thread {
            try {
                val bmp = decode(u, 2)
                runOnUiThread {
                    image.setImageBitmap(bmp)
                    updatePreview()
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    Toast.makeText(this, "Nie można otworzyć zdjęcia", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }.start()
    }

    private fun decode(uri: Uri, sample: Int): Bitmap {
        val source = ImageDecoder.createSource(contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (sample > 1) decoder.setTargetSampleSize(sample)
        }
    }

    private fun currentMatrix(): ColorMatrix {
        val m = ColorMatrix(chosenStyle.matrix())
        val brightness = (sbBrightness.progress - 100) * 0.6f
        val contrast = 1f + (sbContrast.progress - 100) / 200f
        val saturation = sbSaturation.progress / 100f
        val warmth = (sbWarmth.progress - 100) / 100f
        m.postConcat(ColorTools.saturation(saturation))
        m.postConcat(ColorTools.contrast(contrast, brightness))
        m.postConcat(ColorTools.scale(1f + 0.12f * warmth, 1f, 1f - 0.12f * warmth))
        return m
    }

    private fun updatePreview() {
        image.setColorFilter(ColorMatrixColorFilter(currentMatrix()))
    }

    private fun refreshStyleChips() {
        val all = ColorStyle.values()
        for (i in styleChips.indices) {
            val active = all[i] == chosenStyle
            styleChips[i].setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip)
            styleChips[i].setTextColor(if (active) Color.rgb(255, 235, 59) else Color.WHITE)
        }
    }

    private fun resetAll() {
        chosenStyle = ColorStyle.NORMAL
        sbBrightness.progress = 100
        sbContrast.progress = 100
        sbSaturation.progress = 100
        sbWarmth.progress = 100
        refreshStyleChips()
        updatePreview()
    }

    private fun saveCopy() {
        val u = photoUri ?: return
        val matrix = currentMatrix()
        btnSave.isEnabled = false
        Thread {
            try {
                val src = decode(u, 1)
                val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
                val paint = Paint()
                paint.colorFilter = ColorMatrixColorFilter(matrix)
                Canvas(out).drawBitmap(src, 0f, 0f, paint)
                src.recycle()
                MediaSaver.saveJpeg(this, out, "EDIT")
                runOnUiThread {
                    Toast.makeText(this, "Zapisano kopię w Zdjęcia/KadrAsystent", Toast.LENGTH_SHORT).show()
                    btnSave.isEnabled = true
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    Toast.makeText(this, "Nie udało się zapisać: ${e.message}", Toast.LENGTH_LONG).show()
                    btnSave.isEnabled = true
                }
            }
        }.start()
    }
}
