package io.github.grantrichter04.larvacounter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Shows the photo with a dot on each counted item.
 *  - tap a dot: remove it; tap elsewhere: add one
 *  - pinch to zoom, drag to move around when zoomed, double-tap to reset zoom
 * Points are in photo pixel coordinates.
 */
class DotView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var bitmap: Bitmap? = null
        set(v) { field = v; zoom = 1f; panX = 0f; panY = 0f; invalidate() }
    var points: MutableList<FloatArray> = ArrayList()
    /** points the model found, to draw added ones in a different colour */
    var autoCount = 0
    /** dish ring (cx, cy, r) in photo pixels, drawn faintly; null = none */
    var ring: FloatArray? = null
    var onEdit: ((Edit) -> Unit)? = null

    sealed class Edit {
        class Added(val p: FloatArray) : Edit()
        class Removed(val p: FloatArray, val index: Int, val wasAuto: Boolean) : Edit()
    }

    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private val m = Matrix()
    private val inv = Matrix()
    private val dpx = resources.displayMetrics.density

    private val autoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * dpx; color = Color.MAGENTA }
    private val ringAdded = Paint(autoPaint).apply { color = Color.rgb(0, 200, 255) }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * dpx; color = Color.argb(150, 255, 255, 255)
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f * dpx, 6f * dpx), 0f)
    }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun baseScale(b: Bitmap) = min(width / b.width.toFloat(), height / b.height.toFloat())

    private fun updateMatrix() {
        val b = bitmap ?: return
        val s = baseScale(b) * zoom
        val dw = b.width * s
        val dh = b.height * s
        // keep the photo on screen
        val maxPx = max(0f, (dw - width) / 2); val maxPy = max(0f, (dh - height) / 2)
        panX = panX.coerceIn(-maxPx, maxPx); panY = panY.coerceIn(-maxPy, maxPy)
        m.reset()
        m.postScale(s, s)
        m.postTranslate((width - dw) / 2 + panX, (height - dh) / 2 + panY)
        m.invert(inv)
    }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        updateMatrix()
        canvas.drawBitmap(b, m, bmpPaint)
        ring?.let { c ->
            val xy = floatArrayOf(c[0], c[1]); m.mapPoints(xy)
            canvas.drawCircle(xy[0], xy[1], c[2] * baseScale(b) * zoom, ringPaint)
        }
        val s = baseScale(b) * zoom
        // ring size: about an egg / larva head across, but never tiny on screen
        val r = max(5f * dpx, 9f * s * b.width / 1660f)
        val xy = FloatArray(2)
        points.forEachIndexed { i, p ->
            xy[0] = p[0]; xy[1] = p[1]; m.mapPoints(xy)
            canvas.drawCircle(xy[0], xy[1], r, if (i < autoCount) autoPaint else ringAdded)
        }
    }

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val old = zoom
            zoom = (zoom * d.scaleFactor).coerceIn(1f, 8f)
            // zoom about the fingers
            val f = zoom / old
            val cx = d.focusX - width / 2f; val cy = d.focusY - height / 2f
            panX = cx - (cx - panX) * f; panY = cy - (cy - panY) * f
            invalidate(); return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            panX -= dx; panY -= dy; invalidate(); return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoom = 1f; panX = 0f; panY = 0f; invalidate(); return true
        }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val b = bitmap ?: return false
            updateMatrix()
            val xy = floatArrayOf(e.x, e.y); inv.mapPoints(xy)
            if (xy[0] < 0 || xy[1] < 0 || xy[0] >= b.width || xy[1] >= b.height) return false
            // nearest dot within ~a fingertip on screen
            val s = baseScale(b) * zoom
            val tol = 18f * dpx / s
            var best = -1; var bestD = tol * tol
            points.forEachIndexed { i, p ->
                val d = (p[0] - xy[0]) * (p[0] - xy[0]) + (p[1] - xy[1]) * (p[1] - xy[1])
                if (d < bestD) { bestD = d; best = i }
            }
            if (best >= 0) {
                val p = points.removeAt(best)
                val wasAuto = best < autoCount
                if (wasAuto) autoCount--
                onEdit?.invoke(Edit.Removed(p, best, wasAuto))
            } else {
                val p = floatArrayOf(xy[0], xy[1])
                points.add(p)
                onEdit?.invoke(Edit.Added(p))
            }
            invalidate(); return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        if (!scaler.isInProgress) gestures.onTouchEvent(e)
        return true
    }
}
