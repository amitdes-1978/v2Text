package com.v2text.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.v2text.app.audio.AudioDecoder
import com.v2text.app.audio.PcmFile
import com.v2text.app.audio.StreamRecorder
import com.v2text.app.core.Languages
import com.v2text.app.core.Segment
import com.v2text.app.core.Subtitles
import com.v2text.app.engine.ChunkTranscriber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Vowen-style "Transcribe files" and "Meeting notes", adapted to Android:
 *  - any audio/video file → timestamped transcript → TXT / Markdown / SRT / VTT / PDF
 *  - in-room meeting recording with live transcript (Android does not let apps record the other side of
 *    phone calls), then AI summary and "ask anything" if an AI key is set up.
 * Transcripts are saved on the phone under Recent.
 */
class TranscribeActivity : BasePage() {
    private lateinit var status: TextView
    private lateinit var transcriptView: TextView
    private lateinit var recordBtn: android.widget.Button
    private lateinit var resultBox: LinearLayout
    private lateinit var recentBox: LinearLayout
    private var segments = mutableListOf<Segment>()
    private var title = ""
    private var summary: String? = null
    @Volatile private var cancel = false
    private var recorder: StreamRecorder? = null
    private var liveJob: Job? = null
    private var pendingExport: String? = null
    private val dir by lazy { File(filesDir, "transcripts").apply { mkdirs() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root.p("Transcripts use the speech engine and language chosen on the main screen.", 12f, 0.7f)
        root.button("Transcribe an audio or video file…") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*")), REQ_FILE)
        }
        recordBtn = root.button("● Record a talk or meeting") { toggleMeeting() }
        root.p("Records through the phone's mic and keeps going with the screen locked or in other apps (stop it here or " +
            "from the notification). The transcript is saved under Recent. Put the phone near the speaker.", 12f, 0.7f)
        root.p("Phone / WhatsApp / Zoom calls: Android doesn't let any app record a call on the same phone. Use your " +
            "phone's built-in call recording or the meeting app's own recording, then tap \"Transcribe an audio or " +
            "video file\" above. Or record on a second phone placed next to the speaker.", 12f, 0.7f)
        status = root.p("", 13f, 0.85f)
        resultBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(resultBox)
        transcriptView = root.p("", 15f)
        root.h2("Recent")
        recentBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(recentBox)
        renderRecent()
    }

    override fun onDestroy() { cancel = true; super.onDestroy() }   // background recordings keep running

    // ------------------------------------------------------------------ file
    private fun transcribeFile(uri: Uri) {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Audio file"
        startNew(name)
        cancel = false
        val pcm = PcmFile(File(cacheDir, "decode.pcm").apply { delete() })
        scope.launch {
            try {
                status.text = "Decoding $name…"
                withContext(Dispatchers.IO) {
                    AudioDecoder.decode(this@TranscribeActivity, uri, pcm, { p -> runOnUiThread { status.text = "Decoding $name… ${(p * 100).toInt()}%" } }, { cancel })
                }
                val total = pcm.samples
                val tr = transcriber()
                withContext(Dispatchers.Default) {
                    tr.run(pcm, 0, total, final = true, onSegments = { add(it, total) }, cancelled = { cancel })
                }
                finishTranscript("Done: ${fmt(total / 16000)} of audio.")
            } catch (e: Throwable) {
                status.text = "❌ ${e.message ?: e.javaClass.simpleName}"
            } finally { pcm.file.delete() }
        }
    }

    // ------------------------------------------------------------------ long recordings (background service)
    private var shownSaved: File? = null

    private fun toggleMeeting() {
        if (com.v2text.app.service.MeetingService.isRecording) { com.v2text.app.service.MeetingService.stop(this); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        startNew("Recording")
        shownSaved = null
        com.v2text.app.service.MeetingService.start(this)   // must start from this visible screen (Android 14 rule)
        watchMeeting()
    }

    /** Mirror the background recording's live state on screen while this screen is open. */
    private fun watchMeeting() {
        liveJob?.cancel()
        liveJob = scope.launch {
            while (isActive) {
                val st = com.v2text.app.service.MeetingService.state
                if (st != null) {
                    recordBtn.text = if (st.recording) "■ Stop recording" else "● Record a talk or meeting"
                    status.text = if (st.recording) "${st.status} · transcribed to ${fmt(st.transcribedSec)} · you can lock the " +
                        "screen or switch apps" else st.status
                    if (st.segments.size != segments.size) {
                        title = st.title; segments = st.segments.toMutableList()
                        transcriptView.text = segments.joinToString("\n") { "[${fmt((it.startMs / 1000).toInt())}] ${it.text}" }
                    }
                    val saved = st.savedFile
                    if (!st.recording && saved != null && saved != shownSaved) {
                        shownSaved = saved
                        app.transcripts.load(saved)?.let { openSaved(it) }
                        renderRecent()
                    }
                    if (!st.recording && !st.status.startsWith("Finishing")) break
                }
                delay(1000)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val st = com.v2text.app.service.MeetingService.state
        if (st != null && (st.recording || st.status.startsWith("Finishing"))) watchMeeting()
    }

    // ------------------------------------------------------------------ shared
    private fun transcriber(): ChunkTranscriber {
        val s = app.settings
        return ChunkTranscriber(app.engineFor(s.language), Languages.get(s.language), s.dictionary.map { it.term }, s.boostQuiet)
    }

    private fun startNew(t: String) {
        title = t; segments = mutableListOf(); summary = null; savedFile = null
        resultBox.removeAllViews(); transcriptView.text = ""
    }

    private fun add(segs: List<Segment>, totalSamples: Int) = runOnUiThread {
        segments.addAll(segs)
        transcriptView.text = segments.joinToString("\n") { "[${fmt((it.startMs / 1000).toInt())}] ${it.text}" }
        val upTo = segs.lastOrNull()?.endMs ?: 0
        if (recorder == null) status.text = "Transcribing… ${fmt((upTo / 1000).toInt())} / ${fmt(totalSamples / 16000)}"
    }

    private fun finishTranscript(msg: String) {
        status.text = if (segments.isEmpty()) "No speech found." else msg
        if (segments.isNotEmpty()) { save(); renderActions(); renderRecent() }
    }

    private fun renderActions() {
        resultBox.removeAllViews()
        val c = resultBox.card()
        c.p(title, 16f)
        val r1 = c.row()
        r1.smallButton("Copy") { app.controller.copyToClipboard(Subtitles.txt(segments)); toast("Copied") }
        r1.smallButton("Share") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, Subtitles.markdown(title, segments, summary)), "Share transcript"))
        }
        val r2 = c.row()
        listOf("txt", "md", "srt", "vtt", "pdf").forEach { ext -> r2.smallButton(ext.uppercase()) { export(ext) } }
        if (app.ai.configured() != null) {
            val r3 = c.row()
            r3.smallButton(if (summary == null) "AI summary" else "Show summary") { summarize() }
            val q = c.input("Ask anything about this transcript…")
            c.button("Ask") {
                val question = q.text.toString().trim(); if (question.isEmpty()) return@button
                status.text = "Asking…"
                scope.launch {
                    val r = app.ai.ask(Subtitles.txt(segments), question)
                    status.text = ""
                    alert("Answer", r.text ?: "❌ ${r.note}", cancel = null)
                }
            }
        } else c.p("Add an AI key (Cloud & AI) for summaries and \"ask anything\".", 12f, 0.7f)
    }

    private fun summarize() {
        summary?.let { alert("Summary", it, cancel = null); return }
        status.text = "Summarising…"
        scope.launch {
            val r = app.ai.summarize(Subtitles.txt(segments))
            status.text = ""
            if (r.text != null) { summary = r.text; save(); alert("Summary", r.text, cancel = null) } else alert("Summary failed", r.note ?: "", cancel = null)
        }
    }

    private fun export(ext: String) {
        pendingExport = ext
        val mime = mapOf("txt" to "text/plain", "md" to "text/markdown", "srt" to "application/x-subrip",
            "vtt" to "text/vtt", "pdf" to "application/pdf").getValue(ext)
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
            .putExtra(Intent.EXTRA_TITLE, title.replace(Regex("[^A-Za-z0-9 ._-]"), "_") + "." + ext), REQ_EXPORT)
    }

    private fun writeExport(uri: Uri, ext: String) {
        contentResolver.openOutputStream(uri)?.use { os ->
            when (ext) {
                "txt" -> os.write(Subtitles.txt(segments).toByteArray())
                "md" -> os.write(Subtitles.markdown(title, segments, summary).toByteArray())
                "srt" -> os.write(Subtitles.srt(segments).toByteArray())
                "vtt" -> os.write(Subtitles.vtt(segments).toByteArray())
                "pdf" -> writePdf(os)
            }
        }
        toast("Saved ${ext.uppercase()}")
    }

    /** Simple A4 PDF: title, optional summary, timestamped transcript. */
    private fun writePdf(os: java.io.OutputStream) {
        val doc = PdfDocument()
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }
        val text = buildString {
            append(title).append("\n\n")
            summary?.let { append("Summary\n").append(it).append("\n\n") }
            segments.forEach { append("[").append(fmt((it.startMs / 1000).toInt())).append("] ").append(it.text).append("\n") }
        }
        val width = 595 - 2 * 48
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val pageH = 842 - 2 * 48
        var line = 0; var pageNo = 1
        while (line < layout.lineCount) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo++).create())
            val top = layout.getLineTop(line)
            var last = line
            while (last < layout.lineCount && layout.getLineBottom(last) - top <= pageH) last++
            page.canvas.save(); page.canvas.translate(48f, 48f - top); page.canvas.clipRect(0, top, width, top + pageH)
            layout.draw(page.canvas); page.canvas.restore()
            doc.finishPage(page)
            line = if (last == line) line + 1 else last
        }
        doc.writeTo(os); doc.close()
    }

    // ------------------------------------------------------------------ recent transcripts (on the phone)
    private var savedFile: File? = null

    private fun save() { savedFile = app.transcripts.save(title, segments, summary, savedFile) }

    private fun openSaved(t: com.v2text.app.data.TranscriptStore.Saved) {
        title = t.title; summary = t.summary; savedFile = t.file
        segments = t.segments.toMutableList()
        transcriptView.text = segments.joinToString("\n") { "[${fmt((it.startMs / 1000).toInt())}] ${it.text}" }
        renderActions()
    }

    private fun renderRecent() {
        recentBox.removeAllViews()
        val files = app.transcripts.recent()
        if (files.isEmpty()) recentBox.p("Nothing yet.", 13f, 0.6f)
        files.forEach { f ->
            val t = app.transcripts.load(f) ?: return@forEach
            val r = recentBox.row()
            r.addView(TextView(this).apply { text = t.title; textSize = 14f }, LinearLayout.LayoutParams(0, -2, 2f))
            r.smallButton("Open") { openSaved(t) }
            r.smallButton("Delete") { f.delete(); renderRecent() }
        }
    }

    @Deprecated("Platform API; fine without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_FILE -> transcribeFile(uri)
            REQ_EXPORT -> pendingExport?.let { writeExport(uri, it) }
        }
    }

    private fun fmt(sec: Int) = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object { private const val REQ_FILE = 31; private const val REQ_EXPORT = 32 }
}
