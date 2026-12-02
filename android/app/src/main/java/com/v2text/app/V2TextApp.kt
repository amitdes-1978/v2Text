package com.v2text.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.v2text.app.data.HistoryDb
import com.v2text.app.data.Settings
import com.v2text.app.engine.AndroidRecognizerEngine
import com.v2text.app.engine.ModelManager
import com.v2text.app.engine.SpeechEngine
import com.v2text.app.engine.WhisperEngine
import java.io.File

class V2TextApp : Application() {
    lateinit var settings: Settings; private set
    lateinit var db: HistoryDb; private set
    lateinit var models: ModelManager; private set
    lateinit var controller: DictationController; private set
    val transcripts by lazy { com.v2text.app.data.TranscriptStore(this) }

    val whisper by lazy {
        WhisperEngine({ settings.model?.let { File(models.dir, it) } }, { settings.threads }, { settings.beamSize }, { settings.fastWindow })
    }
    val android by lazy { AndroidRecognizerEngine(this) }
    val parakeet by lazy { com.v2text.app.engine.ParakeetEngine({ settings.parakeetModel?.let { File(models.dir, it) } }, { settings.threads }) }
    lateinit var secrets: com.v2text.app.cloud.SecretStore
    val cloud by lazy { com.v2text.app.cloud.CloudSttEngine { sttConfig() } }
    val ai by lazy { com.v2text.app.cloud.AiFormatter { if (settings.aiEnabled && cloudAllowed()) aiConfig() else null } }

    /** Cloud features may run only when the user switched Offline-only off AND agreed to the notice. */
    fun cloudAllowed() = !settings.offlineOnly && settings.cloudConsent

    fun sttConfig(): com.v2text.app.cloud.SttConfig? {
        if (!cloudAllowed()) return null
        val p = com.v2text.app.cloud.SttProvider.of(settings.sttProvider)
        return com.v2text.app.cloud.SttConfig(p, settings.sttBase.ifBlank { p.defaultBase }, settings.sttModel.ifBlank { p.defaultModel },
            secrets.get("stt_${p.name}") ?: "")
    }

    fun aiConfig(): com.v2text.app.cloud.AiConfig {
        val p = com.v2text.app.cloud.AiProvider.of(settings.aiProvider)
        return com.v2text.app.cloud.AiConfig(p, settings.aiBase.ifBlank { p.defaultBase }, settings.aiModel.ifBlank { p.defaultModel },
            secrets.get("ai_${p.name}") ?: "")
    }

    /** Test hook: lets unit tests run the real pipeline with a fake engine. */
    var engineOverride: SpeechEngine? = null

    fun engine(): SpeechEngine = engineOverride ?: when (settings.engine) {
        "android" -> android
        "parakeet" -> parakeet
        "cloud" -> cloud
        else -> whisper
    }

    /**
     * Engine for the current language: if cloud speech is enabled only for some languages (e.g. Hindi and
     * Gujarati), those go to the cloud and everything else to the chosen local engine.
     */
    fun engineFor(lang: String): SpeechEngine {
        engineOverride?.let { return it }
        val langs = settings.cloudLanguages
        if (settings.engine != "cloud" && langs.isNotEmpty() && lang in langs && sttConfig() != null) return cloud
        if (settings.engine == "parakeet" && lang in com.v2text.app.engine.ParakeetEngine.UNSUPPORTED) return whisper
        return engine()
    }

    /** Why dictation can't work right now (shown before recording starts), or null when ready. */
    fun engineProblem(): String? = if (engineOverride != null) null else when (settings.engine) {
        "android" -> if (android.isAvailable()) null else "This phone has no on-device recognizer. Switch to Whisper in v2Text."
        "parakeet" -> com.v2text.app.engine.WhisperNative.unavailableReason
            ?: if (settings.parakeetModel?.let { File(models.dir, it).exists() } != true)
                "No Parakeet model yet. Open v2Text → Speech engine → Parakeet → Download." else null
        "cloud" -> when {
            settings.offlineOnly -> "Cloud speech is selected but Offline-only is on. Open v2Text → Cloud & AI."
            !settings.cloudConsent -> "Cloud speech needs your consent first. Open v2Text → Cloud & AI."
            sttConfig()?.key.isNullOrBlank() -> "Add your cloud speech API key in v2Text → Cloud & AI."
            else -> null
        }
        else -> com.v2text.app.engine.WhisperNative.unavailableReason
            ?: if (settings.model?.let { File(models.dir, it).exists() } != true)
                "No Whisper model yet. Open v2Text → Speech engine → Download \"base\"." else null
    }

    override fun onCreate() {
        super.onCreate()
        CrashReport.installUncaughtHandler(this)
        settings = Settings(this)
        secrets = com.v2text.app.cloud.KeystoreSecretStore(this)
        db = HistoryDb(this)
        models = ModelManager(this)
        controller = DictationController(this)
        if (settings.model == null) settings.model = models.installed().firstOrNull()?.name
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_BUBBLE, "Dictation bubble", NotificationManager.IMPORTANCE_LOW)
            .apply { description = "Shown while the v2Text bubble is active (required for microphone use)" })
        nm.createNotificationChannel(NotificationChannel(CH_RESULT, "Dictation results", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = "Failed insertions and retry actions" })
        controller.purgeExpiredAudio()
    }

    companion object {
        const val CH_BUBBLE = "bubble"
        const val CH_RESULT = "result"
    }
}
