package com.v2text.app.data

import android.content.Context
import com.v2text.app.core.Segment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Saved file / meeting transcripts (on the phone only), shared by the Transcribe screen and the meeting service. */
class TranscriptStore(context: Context) {
    data class Saved(val file: File, val title: String, val summary: String?, val segments: List<Segment>)

    val dir = File(context.filesDir, "transcripts").apply { mkdirs() }

    fun save(title: String, segments: List<Segment>, summary: String?, file: File? = null): File {
        val arr = JSONArray(); segments.forEach { arr.put(JSONObject().put("s", it.startMs).put("e", it.endMs).put("t", it.text)) }
        val f = file ?: File(dir, "${System.currentTimeMillis()}.json")
        val tmp = File(f.path + ".tmp")
        tmp.writeText(JSONObject().put("title", title).put("summary", summary ?: JSONObject.NULL).put("segments", arr).toString())
        tmp.renameTo(f)
        return f
    }

    fun load(f: File): Saved? = runCatching {
        val o = JSONObject(f.readText())
        val a = o.getJSONArray("segments")
        Saved(f, o.optString("title"), o.optString("summary").takeIf { it.isNotBlank() && it != "null" },
            (0 until a.length()).map { a.getJSONObject(it).let { j -> Segment(j.getLong("s"), j.getLong("e"), j.getString("t")) } })
    }.getOrNull()

    fun recent(limit: Int = 30): List<File> =
        dir.listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.lastModified() }?.take(limit).orEmpty()
}
