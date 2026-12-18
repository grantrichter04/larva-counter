package io.github.grantrichter04.larvacounter

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.util.AttributeSet
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Camera screen with a ring to line the dish up in. The saved photo covers exactly
 * what was on screen, so the ring's position in the photo is known: it's returned
 * as fractions of the photo width (centre x, centre y, radius).
 */
class CameraActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var ring: RingOverlay
    private var capture: ImageCapture? = null

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else { Toast.makeText(this, "Camera permission is needed", Toast.LENGTH_LONG).show(); finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)
        preview = findViewById(R.id.preview)
        ring = findViewById(R.id.ring)
        findViewById<Button>(R.id.cancel).setOnClickListener { finish() }
        findViewById<Button>(R.id.shutter).setOnClickListener { shoot(it) }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            preview.post { start() }
        } else askCamera.launch(Manifest.permission.CAMERA)
    }

    private fun start() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val pv = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            val ic = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .build()
            capture = ic
            // viewPort = what the preview shows, so the captured photo is cropped to match the screen
            val group = UseCaseGroup.Builder().addUseCase(pv).addUseCase(ic)
            preview.viewPort?.let { group.setViewPort(it) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, group.build())
        }, ContextCompat.getMainExecutor(this))
    }

    private fun shoot(button: View) {
        val ic = capture ?: return
        button.isEnabled = false
        ic.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val bmp = toUprightCropped(image)
                    val out = File(cacheDir, "capture.jpg")
                    out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    // ring position as fractions of the photo (same as fractions of the preview view)
                    val (cx, cy, r) = ring.circle()
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_FILE, out.absolutePath)
                        .putExtra(EXTRA_RING, floatArrayOf(cx / ring.width, cy / ring.height, r / ring.width)))
                    finish()
                } catch (e: Exception) {
                    Toast.makeText(this@CameraActivity, "Capture failed: ${e.message}", Toast.LENGTH_LONG).show()
                    button.isEnabled = true
                } finally { image.close() }
            }
            override fun onError(e: ImageCaptureException) {
                Toast.makeText(this@CameraActivity, "Capture failed: ${e.message}", Toast.LENGTH_LONG).show()
                button.isEnabled = true
            }
        })
    }

    /** Crop to the on-screen area, turn upright, shrink so the long side is at most 2212. */
    private fun toUprightCropped(image: ImageProxy): Bitmap {
        val full = image.toBitmap()
        val c = image.cropRect
        val m = Matrix()
        val s = MainActivity.TARGET_LONG.toFloat() / max(c.width(), c.height())
        if (s < 1f) m.postScale(s, s)
        m.postRotate(image.imageInfo.rotationDegrees.toFloat())
        val out = Bitmap.createBitmap(full, c.left, c.top, c.width(), c.height(), m, true)
        if (out !== full) full.recycle()
        return out
    }

    companion object {
        const val EXTRA_FILE = "file"
        const val EXTRA_RING = "ring"
    }
}

/** Dims everything outside a centred circle and draws the circle's edge. */
class RingOverlay @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val dim = Paint().apply { color = Color.argb(140, 0, 0, 0) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 3f * resources.displayMetrics.density
    }
    private val path = Path()

    /** centre x, centre y, radius in view pixels: 92% of the narrow side, centred */
    fun circle(): Triple<Float, Float, Float> = Triple(width / 2f, height / 2f, 0.46f * min(width, height))

    override fun onDraw(canvas: Canvas) {
        val (cx, cy, r) = circle()
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        path.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.drawPath(path, dim)
        canvas.drawCircle(cx, cy, r, edge)
    }
}
