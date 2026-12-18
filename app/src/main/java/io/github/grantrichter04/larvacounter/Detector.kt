package io.github.grantrichter04.larvacounter

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Runs one exported model (assets/<name>.onnx) on a photo.
 *
 * Matches larvae-screening/src/detector.py: resize so the long side is 1024,
 * RGB 0..1, pad right/bottom to a multiple of 8 by repeating the edge.
 * The model returns a "peaks" map: probability at local maxima, 0 elsewhere.
 */
class Detector(context: Context, assetName: String) {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession =
        env.createSession(context.assets.open(assetName).use { it.readBytes() }, OrtSession.SessionOptions())

    /** Peak map at model scale, kept so the sensitivity slider can re-threshold without re-running. */
    class Result(val peaks: FloatArray, val w: Int, val h: Int, val stride: Int, val scale: Float) {
        /** Points above [thresh], in the coordinates of the bitmap that was passed to [run]. */
        fun points(thresh: Float): MutableList<FloatArray> {
            val raw = ArrayList<FloatArray>()
            for (y in 0 until h) {
                val row = y * stride
                for (x in 0 until w) if (peaks[row + x] > thresh) raw.add(floatArrayOf(x.toFloat(), y.toFloat()))
            }
            // flat-topped peaks can give two neighbouring maxima: merge points within 3 px
            val out = ArrayList<FloatArray>()
            for (p in raw) {
                if (out.none { (it[0] - p[0]) * (it[0] - p[0]) + (it[1] - p[1]) * (it[1] - p[1]) < 9f }) out.add(p)
            }
            return out.mapTo(ArrayList()) { floatArrayOf(it[0] / scale, it[1] / scale) }
        }
    }

    fun run(photo: Bitmap): Result {
        val s = LONG.toFloat() / max(photo.width, photo.height)
        val w = (photo.width * s).roundToInt()
        val h = (photo.height * s).roundToInt()
        val small = Bitmap.createScaledBitmap(photo, w, h, true)
        val pw = (w + 7) / 8 * 8
        val ph = (h + 7) / 8 * 8
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== photo) small.recycle()

        val plane = pw * ph
        val data = FloatArray(3 * plane)
        for (y in 0 until ph) {
            val sy = minOf(y, h - 1)
            for (x in 0 until pw) {
                val c = px[sy * w + minOf(x, w - 1)]
                val i = y * pw + x
                data[i] = ((c shr 16) and 0xFF) / 255f
                data[plane + i] = ((c shr 8) and 0xFF) / 255f
                data[2 * plane + i] = (c and 0xFF) / 255f
            }
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, ph.toLong(), pw.toLong())).use { input ->
            session.run(mapOf("image" to input)).use { out ->
                val buf = (out[0] as OnnxTensor).floatBuffer
                val peaks = FloatArray(buf.remaining())
                buf.get(peaks)
                return Result(peaks, w, h, pw, s)
            }
        }
    }

    companion object {
        const val LONG = 1024
    }
}
