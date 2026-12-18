package io.github.grantrichter04.larvacounter

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.ComponentActivity
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/** List of saved counts, newest first. Tap one to reopen it on the main screen and fix its rings. */
class SavedActivity : ComponentActivity() {
    private class Row(val base: String, val title: String, val detail: String, val jpg: File)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rows = Storage.saved(this).mapNotNull { json ->
            try {
                val o = JSONObject(json.readText())
                val base = json.name.removeSuffix(".json")
                val time = o.optString("time").let { t ->
                    try { SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(TIME.parse(t)!!) } catch (_: Exception) { base }
                }
                val type = o.optString("type").replaceFirstChar { it.uppercase() }
                val edited = if (o.has("edited")) " · edited" else ""
                Row(base, "$time   $type ${o.optInt("count")}",
                    "model ${o.optInt("auto_count")} · you +${o.optInt("added")} −${o.optInt("removed")}$edited",
                    File(json.parentFile, "$base.jpg"))
            } catch (_: Exception) { null }
        }

        val dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(0x20, 0x21, 0x24))
            fitsSystemWindows = true
        }
        root.addView(TextView(this).apply {
            text = if (rows.isEmpty()) "Nothing saved yet" else "Saved counts (${rows.size}). Tap one to open and fix it."
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
        })
        val list = ListView(this)
        list.adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(i: Int) = rows[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, convert: View?, parent: ViewGroup): View {
                val r = rows[i]
                val row = (convert as? LinearLayout) ?: LinearLayout(this@SavedActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
                    addView(ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        layoutParams = LinearLayout.LayoutParams((64 * dp).toInt(), (64 * dp).toInt())
                    })
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((14 * dp).toInt(), 0, 0, 0)
                        addView(TextView(context).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f) })
                        addView(TextView(context).apply { setTextColor(Color.rgb(0xBB, 0xBB, 0xBB)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) })
                    })
                }
                val img = row.getChildAt(0) as ImageView
                val texts = row.getChildAt(1) as LinearLayout
                img.setImageBitmap(BitmapFactory.decodeFile(r.jpg.path, BitmapFactory.Options().apply { inSampleSize = 16 }))
                (texts.getChildAt(0) as TextView).text = r.title
                (texts.getChildAt(1) as TextView).text = r.detail
                return row
            }
        }
        list.setOnItemClickListener { _, _, i, _ ->
            setResult(RESULT_OK, Intent().putExtra(EXTRA_BASE, rows[i].base)); finish()
        }
        root.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    companion object {
        const val EXTRA_BASE = "base"
        val TIME = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
    }
}
