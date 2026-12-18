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

    /** New save, or with [existing] = an earlier save's name: rewrite only its dots (the photo is unchanged). */
    fun save(ctx: Context, photo: Bitmap, info: JSONObject, existing: String? = null): String {
        val d = dir(ctx)
        val base = existing ?: run {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            "${stamp}_${info.getString("type")}"
        }
        info.put("image", "$base.jpg")
        // write, then force to storage (fsync) so a flat battery right after Save can't leave empty files
        if (existing == null) java.io.FileOutputStream(File(d, "$base.jpg")).use {
            photo.compress(Bitmap.CompressFormat.JPEG, 92, it); it.fd.sync()
        }
        val tmp = File(d, "$base.json.tmp")
        java.io.FileOutputStream(tmp).use { it.write(info.toString(1).toByteArray()); it.fd.sync() }
        tmp.renameTo(File(d, "$base.json"))
        return base
    }

    /** Saved .json files, newest first. */
    fun saved(ctx: Context): List<File> =
        dir(ctx).listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.name } ?: emptyList()

    fun count(ctx: Context) = dir(ctx).listFiles { f -> f.name.endsWith(".json") && f.length() > 0 }?.size ?: 0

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
