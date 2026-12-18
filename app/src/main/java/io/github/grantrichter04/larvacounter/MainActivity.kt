package io.github.grantrichter04.larvacounter

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    /** Per kind: model file, default threshold (chosen on held-out photos, 2026-12-18). */
    private enum class Kind(val label: String, val asset: String, val thresh: Float) {
        EGGS("eggs", "eggs.onnx", 0.5f),
        LARVAE("larvae", "larvae.onnx", 0.35f),
    }

    private lateinit var dots: DotView
    private lateinit var count: TextView
    private lateinit var status: TextView
    private lateinit var hint: TextView
    private lateinit var busy: ProgressBar
    private lateinit var sens: SeekBar

    private val worker = Executors.newSingleThreadExecutor()
    private val detectors = HashMap<Kind, Detector>()
    private var kind = Kind.EGGS
    private var photo: Bitmap? = null
    private var source = ""
    private var result: Detector.Result? = null
    private var autoPoints: List<FloatArray> = emptyList()
    private var thresh = Kind.EGGS.thresh
    private var runMs = 0L
    private val undo = ArrayList<DotView.Edit>()
    private var added = 0
    private var removed = 0
    /** dish ring in photo pixels (cx, cy, r) when the photo came from our camera screen */
    private var ring: FloatArray? = null
    private var settingSlider = false

    private val takePhoto = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data ?: return@registerForActivityResult
        if (res.resultCode != RESULT_OK) return@registerForActivityResult
        val f = data.getStringExtra(CameraActivity.EXTRA_FILE) ?: return@registerForActivityResult
        load(Uri.fromFile(File(f)), "camera", data.getFloatArrayExtra(CameraActivity.EXTRA_RING))
    }
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) load(uri, "gallery", null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        dots = findViewById(R.id.dots)
        count = findViewById(R.id.count)
        status = findViewById(R.id.status)
        hint = findViewById(R.id.hint)
        busy = findViewById(R.id.busy)
        sens = findViewById(R.id.sens)

        findViewById<RadioGroup>(R.id.kind).setOnCheckedChangeListener { _, id ->
            kind = if (id == R.id.larvae) Kind.LARVAE else Kind.EGGS
            setThresh(kind.thresh)
            if (photo != null) detect()
        }
        setThresh(kind.thresh)
        sens.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (settingSlider || !fromUser) return
                thresh = 0.85f - p / 100f
                showResult()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {
                if (added + removed > 0) toast("Sensitivity changed: your taps were cleared")
            }
        })

        findViewById<Button>(R.id.camera).setOnClickListener {
            takePhoto.launch(Intent(this, CameraActivity::class.java))
        }
        findViewById<Button>(R.id.gallery).setOnClickListener { pickPhoto.launch("image/*") }
        findViewById<Button>(R.id.undo).setOnClickListener { undoLast() }
        findViewById<Button>(R.id.done).setOnClickListener { save() }
        findViewById<Button>(R.id.export).setOnClickListener { export() }
        dots.onEdit = { e ->
            undo.add(e)
            if (e is DotView.Edit.Added) added++ else removed++
            updateCount()
        }
        updateStatus()
    }

    private fun setThresh(t: Float) {
        thresh = t
        settingSlider = true
        sens.progress = ((0.85f - t) * 100).roundToInt()
        settingSlider = false
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun setBusy(b: Boolean) { busy.visibility = if (b) View.VISIBLE else View.GONE }

    // ------------------------------------------------------------------ photo in
    private fun load(uri: Uri, src: String, ringFrac: FloatArray?) {
        setBusy(true)
        worker.execute {
            try {
                val b = readPhoto(uri)
                runOnUiThread {
                    photo = b; source = src
                    ring = ringFrac?.let { floatArrayOf(it[0] * b.width, it[1] * b.height, it[2] * b.width) }
                    dots.ring = ring
                    hint.visibility = View.GONE
                    dots.bitmap = b
                    detect()
                }
            } catch (e: Exception) {
                runOnUiThread { setBusy(false); toast("Couldn't open photo: ${e.message}") }
            }
        }
    }

    /** Decode, turn upright using the EXIF tag, resize so the long side is 2212 (as in training). */
    private fun readPhoto(uri: Uri): Bitmap {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / (sample * 2) >= TARGET_LONG) sample *= 2
        val raw = contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("not an image")
        val rot = contentResolver.openInputStream(uri)!!.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
        val s = TARGET_LONG.toFloat() / max(raw.width, raw.height)
        val m = Matrix().apply { if (s < 1f) postScale(s, s); postRotate(rot) }
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (out !== raw) raw.recycle()
        return out
    }

    // ------------------------------------------------------------------ count
    private fun detect() {
        val b = photo ?: return
        val k = kind
        setBusy(true)
        worker.execute {
            try {
                val d = detectors.getOrPut(k) { Detector(this, k.asset) }
                val t0 = SystemClock.elapsedRealtime()
                val r = d.run(b)
                val ms = SystemClock.elapsedRealtime() - t0
                runOnUiThread {
                    if (k == kind && b === photo) { result = r; runMs = ms; showResult() }
                    setBusy(false)
                }
            } catch (e: Exception) {
                runOnUiThread { setBusy(false); toast("Counting failed: ${e.message}") }
            }
        }
    }

    private fun showResult() {
        val r = result ?: return
        // ignore anything outside the dish ring (bench specks, lid, pen marks), with a little slack
        autoPoints = r.points(thresh).filter { p ->
            val c = ring ?: return@filter true
            val dx = p[0] - c[0]; val dy = p[1] - c[1]
            dx * dx + dy * dy <= (c[2] * 1.05f) * (c[2] * 1.05f)
        }
        dots.points = autoPoints.mapTo(ArrayList()) { it.copyOf() }
        dots.autoCount = autoPoints.size
        undo.clear(); added = 0; removed = 0
        dots.invalidate()
        updateCount()
    }

    private fun updateCount() {
        count.text = if (photo == null) "–" else dots.points.size.toString()
        val edits = if (added + removed > 0) " · you +$added −$removed" else ""
        status.text = if (photo == null) statusIdle() else "Model ${autoPoints.size} in ${runMs} ms$edits"
    }

    private fun undoLast() {
        val e = undo.removeLastOrNull() ?: return
        when (e) {
            is DotView.Edit.Added -> { dots.points.remove(e.p); added-- }
            is DotView.Edit.Removed -> {
                dots.points.add(e.index.coerceAtMost(dots.points.size), e.p)
                if (e.wasAuto) dots.autoCount++
                removed--
            }
        }
        dots.invalidate(); updateCount()
    }

    // ------------------------------------------------------------------ save / export
    private fun save() {
        val b = photo ?: return toast("Take a photo first")
        val info = JSONObject().apply {
            put("type", kind.label)
            put("time", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            put("app_version", packageManager.getPackageInfo(packageName, 0).versionName)
            put("model", kind.asset)
            put("threshold", thresh.toDouble())
            put("source", source)
            put("width", b.width); put("height", b.height)
            put("auto_count", autoPoints.size)
            put("count", dots.points.size)
            put("added", added); put("removed", removed)
            // about 1 in 10 photos is kept aside to test the next model fairly
            ring?.let { c -> put("ring", Storage.pointsJson(listOf(c)).getJSONArray(0).put(Math.round(c[2] * 10) / 10.0)) }
            put("split", if (Math.random() < 0.1) "test" else "train")
            put("points", Storage.pointsJson(dots.points))
            put("auto_points", Storage.pointsJson(autoPoints))
        }
        val n = dots.points.size
        setBusy(true)
        worker.execute {
            val msg = try { Storage.save(this, b, info); "Saved: $n ${kind.label}" } catch (e: Exception) { "Save failed: ${e.message}" }
            runOnUiThread {
                setBusy(false); toast(msg)
                if (msg.startsWith("Saved")) clear()
            }
        }
    }

    private fun clear() {
        photo = null; result = null; autoPoints = emptyList(); ring = null; dots.ring = null
        dots.points = ArrayList(); dots.autoCount = 0; dots.bitmap = null
        undo.clear(); added = 0; removed = 0
        hint.visibility = View.VISIBLE
        updateCount(); updateStatus()
    }

    private fun statusIdle(): String = savedCount.let { if (it < 0) "" else "$it saved on this phone" }
    private var savedCount = -1
    private fun updateStatus() {
        worker.execute {
            val n = try { Storage.count(this) } catch (e: Exception) { -1 }
            runOnUiThread { savedCount = n; updateCount() }
        }
    }

    private fun export() {
        setBusy(true)
        worker.execute {
            try {
                val (zip, n) = Storage.exportZip(this)
                runOnUiThread {
                    setBusy(false)
                    if (n == 0) return@runOnUiThread toast("Nothing saved yet")
                    val uri = FileProvider.getUriForFile(this, "$packageName.files", zip)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, zip.name)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(send, "Send $n saved counts"))
                }
            } catch (e: Exception) {
                runOnUiThread { setBusy(false); toast("Export failed: ${e.message}") }
            }
        }
    }

    companion object {
        const val TARGET_LONG = 2212
    }
}
