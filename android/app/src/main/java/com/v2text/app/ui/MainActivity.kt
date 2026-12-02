package com.v2text.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.v2text.app.core.Languages
import com.v2text.app.engine.ModelManager
import com.v2text.app.engine.WhisperNative
import com.v2text.app.service.BubbleService
import com.v2text.app.service.V2TextAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : BasePage() {
    private lateinit var setupBox: LinearLayout
    private lateinit var crashBox: LinearLayout
    private lateinit var statsBox: LinearLayout
    private lateinit var engineBox: LinearLayout
    private lateinit var bubbleBtn: android.widget.Button
    private lateinit var progress: TextView
    @Volatile private var cancelDownload = false
    private var downloading: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        crashBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(crashBox)
        root.p("Private voice typing. Speech is recognised on this phone; nothing is uploaded.", 14f, 0.8f)

        statsBox = root.card()

        root.h2("1 · Setup")
        setupBox = root.card()

        root.h2("2 · Speech engine")
        engineBox = root.card()
        progress = root.p("", 13f, 0.8f)

        root.h2("3 · Language")
        val langCard = root.card()
        langCard.choice("Speak in", Languages.PROFILES.map { it.code to it.label }, app.settings.language) {
            app.settings.language = it
        }
        langCard.toggle("Use the text before the cursor (better names & sentence flow)", app.settings.useContext) {
            app.settings.useContext = it
        }
        langCard.p("Off by default. When on, v2Text reads up to 200 characters before the cursor in the field you're " +
            "dictating into, only at that moment, to guide recognition and continue your sentence. It never leaves " +
            "the phone and is never read from password fields or blocked apps.", 12f, 0.7f)
        langCard.p("Use one language per dictation for best results. Hinglish and Gujarati accuracy varies by engine " +
            "and model: measure it on the Benchmark screen.", 12f, 0.7f)

        root.h2("4 · Dictate")
        val dict = root.card()
        bubbleBtn = dict.button("Start bubble") { toggleBubble() }
        dict.button("Bubble lost? Bring it back") { BubbleService.resetPosition(this); toast("Bubble moved back to the right edge") }
        dict.p("Tap the bubble to start, tap again to stop. Or hold it while you speak. Drag it to move it. " +
            "Works over WhatsApp, Gmail, Samsung Notes and other apps, alongside your normal keyboard.", 12f, 0.7f)
        dict.p("Try it here:", 13f, 0.8f)
        dict.input("Tap here, then use the bubble…", multiLine = true)

        root.h2("More")
        val more = root.card()
        more.button("Transcribe files & meetings") { startActivity(Intent(this, TranscribeActivity::class.java)) }
        more.button("Cloud & AI (your keys) · tones · Command Mode") { startActivity(Intent(this, CloudAiActivity::class.java)) }
        more.button("Voice shortcuts") { startActivity(Intent(this, ShortcutsActivity::class.java)) }
        more.button("History, retry & copy") { startActivity(Intent(this, HistoryActivity::class.java)) }
        more.button("Dictionary & snippets") { startActivity(Intent(this, DictionaryActivity::class.java)) }
        more.button("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) }
        more.button("Benchmark (WER / CER)") { startActivity(Intent(this, BenchmarkActivity::class.java)) }
        root.p("\nv2Text ${packageManager.getPackageInfo(packageName, 0).versionName} · whisper.cpp (MIT) · " +
            "Internet is used only when you choose to download a speech model.", 11f, 0.6f)
    }

    override fun onResume() {
        super.onResume()
        renderCrash()
        renderStats()
        renderSetup()
        renderEngine()
        bubbleBtn.text = if (BubbleService.running) "Stop bubble" else "Start bubble"
    }

    private fun renderStats() {
        statsBox.removeAllViews()
        val st = app.db.usage()
        if (st.words == 0) { statsBox.p("Your stats appear here after your first dictation.", 13f, 0.7f); return }
        val r = statsBox.row()
        fun stat(v: String, label: String) = r.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = v; textSize = 22f; setTypeface(typeface, android.graphics.Typeface.BOLD) })
            addView(TextView(context).apply { text = label; textSize = 12f; alpha = 0.7f })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        stat("%,d".format(st.words), "words")
        stat(st.wpm.toString(), "words / min")
        stat("${st.minutesSaved}", "min saved")
        statsBox.p("${st.sessions} dictations · vs typing at 40 words/min", 11f, 0.6f)
    }

    private fun renderCrash() {
        crashBox.removeAllViews()
        val report = try { com.v2text.app.CrashReport.unseenExit(this) } catch (_: Throwable) { null } ?: return
        val c = crashBox.card()
        c.p("⚠ v2Text stopped unexpectedly last time", 16f)
        c.p(report.lineSequence().drop(2).firstOrNull() ?: "", 13f, 0.8f)
        c.p("Please tap Copy crash report and paste it to the developer (it contains no audio or transcripts).", 12f, 0.7f)
        val r = c.row()
        r.smallButton("Copy crash report") {
            app.controller.copyToClipboard(report); toast("Crash report copied")
        }
        r.smallButton("Dismiss") { com.v2text.app.CrashReport.markSeen(this); crashBox.removeAllViews() }
    }

    // ---------------------------------------------------------------- setup checklist
    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun accessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        val me = ComponentName(this, V2TextAccessibilityService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(me, ignoreCase = true) }
    }

    private fun renderSetup() {
        setupBox.removeAllViews()
        fun item(ok: Boolean, title: String, why: String, action: String, onClick: () -> Unit) {
            setupBox.p((if (ok) "✅ " else "⬜ ") + title, 15f)
            if (!ok) { setupBox.p(why, 12f, 0.7f); setupBox.button(action, onClick) }
        }
        item(has(Manifest.permission.RECORD_AUDIO), "Microphone",
            "Used only while the bubble is red (recording).", "Allow microphone") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
        item(has(Manifest.permission.POST_NOTIFICATIONS), "Notifications",
            "Android requires a notification while the bubble can use the mic; also used for Retry / Insert actions.",
            "Allow notifications") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2) }
        item(Settings.canDrawOverlays(this), "Display over other apps",
            "Needed to show the floating dictation bubble on top of other apps.", "Open setting") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        item(accessibilityOn(), "Type into other apps (Accessibility)",
            "v2Text uses Accessibility ONLY to put your dictated text into the field you are typing in. It never reads " +
                "other screen content and never touches password fields.\n\nIf the switch is greyed out (\"Restricted " +
                "setting\"): open App info → ⋮ menu (top right) → \"Allow restricted settings\", then try again.",
            "Open Accessibility settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        if (!accessibilityOn()) setupBox.button("Open App info (for restricted settings)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        setupBox.p("Samsung tip: Settings → Battery → Background usage limits → add v2Text to \"Never sleeping apps\" " +
            "so the bubble isn't closed.", 12f, 0.7f)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderSetup()
    }

    private fun toggleBubble() {
        if (BubbleService.running) { BubbleService.stop(this); bubbleBtn.text = "Start bubble"; return }
        when {
            !has(Manifest.permission.RECORD_AUDIO) -> toast("Allow the microphone first (Setup)")
            !Settings.canDrawOverlays(this) -> toast("Allow 'Display over other apps' first (Setup)")
            app.settings.engine == "whisper" && app.settings.model == null -> toast("Download or import a Whisper model first")
            else -> {
                if (!accessibilityOn()) toast("Accessibility is off: results will be copied to the clipboard instead of typed")
                BubbleService.start(this); bubbleBtn.text = "Stop bubble"
            }
        }
    }

    // ---------------------------------------------------------------- engine + models
    private fun renderEngine() {
        val s = app.settings
        engineBox.removeAllViews()
        engineBox.choice("Engine", listOf("whisper" to "Whisper · on-device, 99 languages",
            "parakeet" to "Parakeet (NVIDIA) · on-device, fastest, English + European",
            "android" to "Phone's own recognizer · on-device", "cloud" to "Cloud speech · your own key"),
            s.engine) { if (it != s.engine) { s.engine = it; app.whisper.release(); app.parakeet.release(); renderEngine() } }

        if (s.engine == "parakeet") { renderParakeet(); return }
        if (s.engine == "cloud") {
            val cfg = app.sttConfig()
            engineBox.p(when {
                s.offlineOnly -> "⚠ Offline-only is on. Open Cloud & AI to allow cloud speech."
                cfg == null || cfg.key.isBlank() -> "⚠ Add your provider and API key in Cloud & AI."
                else -> "✅ ${cfg.provider.label} · ${cfg.model}"
            }, 14f)
            engineBox.p("Audio is sent straight to your provider with your key. Free tiers (e.g. Groq) have limits. " +
                "Tip: keep Whisper as the engine and send only Hindi/Gujarati to the cloud (Cloud & AI → languages).", 12f, 0.7f)
            engineBox.button("Open Cloud & AI (your keys)") { startActivity(Intent(this, CloudAiActivity::class.java)) }
            return
        }
        if (s.cloudLanguages.isNotEmpty() && app.sttConfig() != null)
            engineBox.p("☁ ${s.cloudLanguages.joinToString { Languages.get(it).label }} go to cloud speech; everything else stays on the phone.", 12f, 0.8f)

        if (s.engine == "whisper") {
            WhisperNative.unavailableReason?.let { engineBox.p("⚠ $it", 13f) }
            engineBox.p("Model in use: ${s.model ?: "none"}", 14f)
            val installed = app.models.installed().map { it.name }.toSet()
            if (s.model == null) engineBox.p("👉 To start, tap Download under \"★ $RECOMMENDED\" below (Wi-Fi recommended). " +
                "Progress is shown in this box.", 14f)
            (progress.parent as? LinearLayout)?.removeView(progress)
            engineBox.addView(progress)
            if (downloading != null) engineBox.button("Cancel download") { cancelDownload = true }
            app.models.catalog.forEach { m -> modelRow(m, m.fileName in installed) }
            app.models.installedWhisper().filter { f -> app.models.catalog.none { it.fileName == f.name } }.forEach { f ->
                val r = engineBox.row()
                r.addView(TextView(this).apply { text = "${f.name}  (${f.length() / 1_048_576} MiB, imported)"; textSize = 13f },
                    LinearLayout.LayoutParams(0, -2, 2f))
                r.smallButton(if (s.model == f.name) "In use" else "Use") { s.model = f.name; app.whisper.release(); renderEngine() }
                r.smallButton("Delete") { confirmDelete(f) }
            }
            engineBox.button("Import a model file (ggml-*.bin)…") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 10)
            }
            engineBox.p("Start with base. Try small for better Hindi/Gujarati if speed is acceptable. " +
                "Downloads come from huggingface.co (whisper.cpp's official model host).", 12f, 0.7f)
        } else {
            val ok = app.android.isAvailable()
            engineBox.p(if (ok) "✅ On-device recognizer present" else "⚠ This phone reports no on-device recognizer. Use Whisper.", 14f)
            if (ok) {
                val status = engineBox.p("", 13f, 0.8f)
                engineBox.button("Check language availability") {
                    val loc = Languages.get(s.language).androidLocale
                    status.text = "Checking $loc…"
                    scope.launch {
                        val r = app.android.checkSupport(loc)
                        status.text = if (r.error != null) "Could not query languages (error ${r.error})."
                        else "Installed: ${r.installed.joinToString().ifEmpty { "none" }}\nDownloadable: " +
                            "${r.supported.joinToString().ifEmpty { "none" }}\nPending: ${r.pending.joinToString().ifEmpty { "none" }}"
                    }
                }
                engineBox.button("Download language pack for ${Languages.get(s.language).androidLocale}") {
                    app.android.requestModelDownload(Languages.get(s.language).androidLocale)
                }
                engineBox.p("This engine is provided by your phone (Google/Samsung). v2Text feeds it its own recording so " +
                    "audio can be kept for retry. Benchmark it before relying on it.", 12f, 0.7f)
            }
        }
    }

    private var parakeetList: List<ModelManager.ModelInfo>? = null

    private fun renderParakeet() {
        val s = app.settings
        WhisperNative.unavailableReason?.let { engineBox.p("⚠ $it", 13f) }
        engineBox.p("Model in use: ${s.parakeetModel ?: "none"}", 14f)
        engineBox.p("Parakeet is very fast and accurate for English (incl. Indian English) and 24 European languages. " +
            "It can't do Hindi or Gujarati: those automatically use Whisper (if installed) or cloud speech.", 12f, 0.7f)
        (progress.parent as? LinearLayout)?.removeView(progress)
        engineBox.addView(progress)
        if (downloading != null) engineBox.button("Cancel download") { cancelDownload = true }
        val installed = app.models.installedParakeet().map { it.name }.toSet()
        val list = parakeetList
        if (list == null) {
            engineBox.p("Loading the model list from huggingface.co…", 13f, 0.8f)
            scope.launch {
                parakeetList = withContext(Dispatchers.IO) { runCatching { app.models.parakeetCatalog() }.getOrElse { emptyList() } }
                if (parakeetList.isNullOrEmpty()) progress.text = "Couldn't load the Parakeet model list (no internet?)."
                renderEngine()
            }
        } else list.forEach { modelRow(it, it.fileName in installed, parakeet = true) }
        app.models.installedParakeet().filter { f -> list.orEmpty().none { it.fileName == f.name } }.forEach { f ->
            modelRow(ModelManager.ModelInfo(f.name, "${f.length() / 1_048_576} MiB · installed", null, explicitFile = f.name), true, parakeet = true)
        }
    }

    private fun modelRow(m: ModelManager.ModelInfo, installed: Boolean, parakeet: Boolean = false) {
        val s = app.settings
        val inUse = if (parakeet) s.parakeetModel == m.fileName else s.model == m.fileName
        // Name and description on their own full-width lines; buttons underneath (no truncation on phones)
        engineBox.p((if (!parakeet && m.name == RECOMMENDED) "★ " else "") + m.name + (if (inUse) "   ✅ in use" else
            if (installed) "   ✓ installed" else ""), 16f).apply { setPadding(0, dp(10), 0, 0) }
        engineBox.p(m.note + if (!parakeet && m.name == RECOMMENDED) " · recommended for best accuracy" else "", 12f, 0.7f)
        val r = engineBox.row()
        if (installed) {
            r.smallButton(if (inUse) "In use" else "Use") {
                if (parakeet) { s.parakeetModel = m.fileName; app.parakeet.release() } else { s.model = m.fileName; app.whisper.release() }
                renderEngine()
            }
            r.smallButton("Delete") { app.models.file(m.fileName)?.let(::confirmDelete) }
        } else r.smallButton(if (downloading == m.fileName) "Downloading…" else "Download") { confirmDownload(m) }
            .apply { isEnabled = downloading == null }
    }

    private fun confirmDelete(f: java.io.File) = alert("Delete ${f.name}?", "You can download it again later.", "Delete") {
        if (app.settings.model == f.name) { app.whisper.release(); app.settings.model = null }
        if (app.settings.parakeetModel == f.name) { app.parakeet.release(); app.settings.parakeetModel = null }
        app.models.delete(f); renderEngine()
    }

    private fun confirmDownload(m: ModelManager.ModelInfo) {
        progress.text = "Checking size of ${m.fileName}…"
        scope.launch {
            val size = withContext(Dispatchers.IO) { runCatching { app.models.remoteSize(m) }.getOrDefault(-1L) }
            val sz = if (size > 0) "${size / 1_048_576} MiB" else "unknown size"
            progress.text = ""
            alert("Download ${m.fileName}?", "$sz from huggingface.co. Use Wi-Fi. This is the only time v2Text uses the " +
                "internet. ${if (m.sha1 != null) "The file is checked against its published SHA-1." else
                    "No published checksum: the file is checked by loading it."}", "Download") { download(m) }
        }
    }

    private fun download(m: ModelManager.ModelInfo) {
        cancelDownload = false
        downloading = m.fileName
        progress.text = "Downloading ${m.fileName}…"
        renderEngine()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    app.models.download(m, { done, total ->
                        runOnUiThread {
                            progress.text = "Downloading ${m.fileName}: ${done / 1_048_576} / " +
                                (if (total > 0) "${total / 1_048_576} MiB" else "? MiB")
                        }
                    }, { cancelDownload || isDestroyed })
                }
            }
            downloading = null
            result.onSuccess { f ->
                if (f.name.contains("parakeet")) { if (app.settings.parakeetModel == null) app.settings.parakeetModel = f.name }
                else if (app.settings.model == null) app.settings.model = f.name
                progress.text = "✅ ${f.name} installed and selected. Dictations that failed earlier can be " +
                    "re-transcribed from History → Retry."
            }.onFailure {
                progress.text = if (cancelDownload) "Download cancelled." else
                    "❌ Download failed: ${it.message}. Check the internet connection and try again."
            }
            renderEngine()
        }
    }

    @Deprecated("Platform API; fine without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != 10 || resultCode != RESULT_OK) return
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        progress.text = "Importing ${name ?: "model"}…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { app.models.import(uri, name) } }
            r.onSuccess { f -> if (app.settings.model == null) app.settings.model = f.name; progress.text = "✅ Imported ${f.name}" }
                .onFailure { progress.text = "❌ ${it.message}" }
            renderEngine()
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object { const val RECOMMENDED = "small-q5_1" }
}
