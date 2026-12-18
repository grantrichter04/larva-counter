package io.github.grantrichter04.larvacounter

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Saved counts live in the app's own folder on the phone:
 *   Android/data/io.github.grantrichter04.larvacounter/files/counts/
 * It stays out of the Gallery (and its cloud backup) and survives app updates,
 * but is deleted if the app is uninstalled, so copy it off (USB or Export) now and then.
 * Each count = <time>_<type>.jpg (the photo) + <time>_<type>.json (the dots).
 */
object Storage {
    fun dir(ctx: Context): File = File(ctx.getExternalFilesDir(null), "counts").apply { mkdirs() }

    fun save(ctx: Context, photo: Bitmap, info: JSONObject): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val base = "${stamp}_${info.getString("type")}"
        info.put("image", "$base.jpg")
        val d = dir(ctx)
        File(d, "$base.jpg").outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        File(d, "$base.json").writeText(info.toString(1))
        return base
    }

    fun count(ctx: Context) = dir(ctx).listFiles { f -> f.name.endsWith(".json") }?.size ?: 0

    /** Zip everything saved into the app cache, for the share sheet. */
    fun exportZip(ctx: Context): Pair<File, Int> {
        val items = dir(ctx).listFiles()?.sortedBy { it.name } ?: emptyList()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val zip = File(ctx.cacheDir, "larva_counter_$stamp.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            for (f in items) {
                z.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        return zip to items.count { it.name.endsWith(".json") }
    }

    fun pointsJson(pts: List<FloatArray>) = JSONArray().apply {
        pts.forEach { put(JSONArray().put(Math.round(it[0] * 10) / 10.0).put(Math.round(it[1] * 10) / 10.0)) }
    }
}
