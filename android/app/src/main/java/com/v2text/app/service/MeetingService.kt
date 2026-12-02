package com.v2text.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import com.v2text.app.CrashReport
import com.v2text.app.R
import com.v2text.app.V2TextApp
import com.v2text.app.audio.PcmFile
import com.v2text.app.audio.StreamRecorder
import com.v2text.app.core.Languages
import com.v2text.app.core.Segment
import com.v2text.app.data.TranscriptStore
import com.v2text.app.engine.ChunkTranscriber
import com.v2text.app.ui.TranscribeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Long recordings (talks, in-room meetings) as a foreground service (type microphone), so recording continues with the
 * screen off or while other apps are open. Audio streams to a file (flat memory for hours); finished phrases are
 * transcribed along the way, and the rest when you stop. The transcript is saved under Transcribe → Recent.
 *
 * Android does not let apps record phone or VoIP calls on the same phone: during a call other apps receive silence.
 */
class MeetingService : Service() {
    data class State(val title: String, val startedAt: Long, val recording: Boolean, val recordedSec: Int,
                     val transcribedSec: Int, val segments: List<Segment>, val status: String, val savedFile: File?)

    private val app get() = application as V2TextApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var recorder: StreamRecorder? = null
    private var pcm: PcmFile? = null
    private var job: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val segments = mutableListOf<Segment>()
    private var title = ""
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_STOP -> stopRecording()
        }
        return START_NOT_STICKY
    }

    private fun notification(text: String, ongoing: Boolean): Notification {
        val open = PendingIntent.getActivity(this, 11, Intent(this, TranscribeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, V2TextApp.CH_BUBBLE).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(if (ongoing) "Recording: $title" else title).setContentText(text)
            .setContentIntent(open).setOngoing(ongoing).setOnlyAlertOnce(true)
        if (ongoing) b.addAction(Notification.Action.Builder(null, "Stop", PendingIntent.getService(this, 12,
            Intent(this, MeetingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)).build())
        return b.build()
    }

    private fun update(text: String, ongoing: Boolean = true) =
        getSystemService(NotificationManager::class.java).notify(NOTIF, notification(text, ongoing))

    private fun publish(status: String, recording: Boolean, transcribedSamples: Int, saved: File? = null) {
        state = State(title, startedAt, recording, (pcm?.samples ?: 0) / 16000, transcribedSamples / 16000,
            synchronized(segments) { segments.toList() }, status, saved)
    }

    private fun start() {
        if (recorder != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return }
        title = "Recording " + SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date())
        startedAt = System.currentTimeMillis()
        try {
            startForeground(NOTIF, notification("Starting…", true), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) { CrashReport.record(this, "meeting startForeground", e); stopSelf(); return }
        val dir = File(filesDir, "meetings").apply { mkdirs() }
        val file = PcmFile(File(dir, "$startedAt.pcm"))
        pcm = file
        val rec = StreamRecorder(file)
        try { rec.start() } catch (e: Exception) {
            publish("❌ ${e.message}", false, 0); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return
        }
        recorder = rec
        // Keep the CPU running for live transcription with the screen off (released when the transcript is saved).
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "v2text:meeting").apply { acquire(6 * 60 * 60 * 1000L) }
        synchronized(segments) { segments.clear() }
        val s = app.settings
        val tr = ChunkTranscriber(app.engineFor(s.language), Languages.get(s.language), s.dictionary.map { it.term }, s.boostQuiet)
        job = scope.launch {
            var done = 0
            try {
                while (isActive && recorder != null) {
                    delay(3000)
                    val avail = file.samples
                    val mins = avail / 16000 / 60; val secs = avail / 16000 % 60
                    publish("Recording %d:%02d".format(mins, secs), true, done)
                    update("%d:%02d recorded · transcribed to %d:%02d".format(mins, secs, done / 16000 / 60, done / 16000 % 60))
                    if (avail - done > 16000 * 10) done = tr.run(file, done, avail, final = false, onSegments = { add(it) })
                }
                publish("Finishing the transcript…", false, done); update("Finishing the transcript…")
                done = tr.run(file, done, file.samples, final = true, onSegments = { add(it) })
                val total = file.samples / 16000
                val saved = synchronized(segments) { if (segments.isEmpty()) null else TranscriptStore(this@MeetingService).save(title, segments, null) }
                val msg = if (saved != null) "Saved (%d:%02d). Tap to open.".format(total / 60, total % 60) else "No speech found."
                publish(msg, false, done, saved)
                stopForeground(STOP_FOREGROUND_DETACH); update(msg, ongoing = false)
                file.file.delete()
            } catch (e: Throwable) {
                CrashReport.record(this@MeetingService, "meeting", e)
                // keep whatever was transcribed; the raw audio file stays in filesDir/meetings for recovery
                val saved = synchronized(segments) { if (segments.isEmpty()) null else TranscriptStore(this@MeetingService).save(title, segments, null) }
                publish("❌ ${e.message ?: e.javaClass.simpleName}" + if (saved != null) " (partial transcript saved)" else "", false, done, saved)
                stopForeground(STOP_FOREGROUND_DETACH); update("Stopped with an error. Partial transcript saved if any.", ongoing = false)
            } finally {
                wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
                stopSelf()
            }
        }
    }

    private fun add(s: List<Segment>) { synchronized(segments) { segments.addAll(s) } }

    private fun stopRecording() { recorder?.stop(); recorder = null }

    override fun onDestroy() {
        recorder?.stop(); recorder = null
        wakeLock?.let { if (it.isHeld) it.release() }
        // don't cancel the scope while finishing: it ends itself and calls stopSelf()
        if (job?.isActive != true) scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.v2text.MEETING_START"
        const val ACTION_STOP = "com.v2text.MEETING_STOP"
        private const val NOTIF = 21

        /** Live state for the Transcribe screen (null = nothing recorded in this app session). */
        @Volatile var state: State? = null

        val isRecording get() = state?.recording == true

        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, MeetingService::class.java).setAction(ACTION_START))
        fun stop(ctx: Context) = ctx.startService(Intent(ctx, MeetingService::class.java).setAction(ACTION_STOP))
    }
}
