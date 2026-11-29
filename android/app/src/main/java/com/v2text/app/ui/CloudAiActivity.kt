package com.v2text.app.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.v2text.app.cloud.AiConfig
import com.v2text.app.cloud.AiProvider
import com.v2text.app.cloud.SttConfig
import com.v2text.app.cloud.SttProvider
import com.v2text.app.core.Languages
import com.v2text.app.core.Tone
import kotlinx.coroutines.launch

/**
 * "Local by default. Your own keys for the rest." Cloud speech and AI run only with the user's own
 * key, straight to the provider they chose: there is no v2Text server in between.
 */
class CloudAiActivity : BasePage() {
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root.p("Everything works offline and free on this phone. Optionally, add your own API key for a cloud " +
            "speech or AI provider (many have free tiers). Audio or text then goes straight from this phone to " +
            "that provider: there is no v2Text server.", 13f, 0.8f)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        render()
    }

    private fun render() {
        body.removeAllViews()
        val s = app.settings
        val master = body.card()
        master.toggle("Offline only (nothing leaves this phone)", s.offlineOnly) { on ->
            if (on) { s.offlineOnly = true; render() }
            else AlertDialog.Builder(this).setTitle("Allow cloud features?")
                .setMessage("When you turn on cloud speech or AI below, v2Text sends your recording (cloud speech) or the " +
                    "transcribed text (AI) directly to the provider you choose, using your own API key. Their privacy terms " +
                    "and any free-tier limits apply. Password fields and blocked apps are never processed.\n\n" +
                    "Local dictation keeps working exactly as before.")
                .setPositiveButton("I understand, allow") { _, _ -> s.offlineOnly = false; s.cloudConsent = true; render() }
                .setNegativeButton("Keep offline") { _, _ -> render() }.show()
        }
        if (s.offlineOnly) { master.p("Turn this off to set up cloud speech or AI with your own key.", 12f, 0.7f); return }

        // ---------------- cloud speech
        body.h2("Cloud speech, your key")
        val c = body.card()
        val sp = SttProvider.of(s.sttProvider)
        c.choice("Provider", SttProvider.entries.map { it.name to it.label }, sp.name) {
            if (it != s.sttProvider) { s.sttProvider = it; s.sttBase = ""; s.sttModel = ""; render() }
        }
        c.p(sp.note, 12f, 0.7f)
        val sBase = c.input("Base URL", s.sttBase.ifBlank { sp.defaultBase })
        val sModel = c.input("Model", s.sttModel.ifBlank { sp.defaultModel })
        val sKey = keyField(c, "stt_${sp.name}")
        val sStatus = c.p("", 13f, 0.8f)
        c.p("Send these languages to the cloud (others stay on the phone). Leave all off to use cloud only when the " +
            "Speech engine is set to Cloud.", 12f, 0.7f)
        Languages.PROFILES.filter { it.code != "auto" }.forEach { lp ->
            c.toggle(lp.label, lp.code in s.cloudLanguages) { on ->
                s.cloudLanguages = if (on) s.cloudLanguages + lp.code else s.cloudLanguages - lp.code
            }
        }
        val r1 = c.row()
        r1.smallButton("Save") { saveStt(sp, sBase, sModel, sKey); sStatus.text = "Saved." }
        r1.smallButton("Test connection") {
            saveStt(sp, sBase, sModel, sKey); sStatus.text = "Testing…"
            scope.launch {
                sStatus.text = runCatching { app.cloud.test(app.sttConfig()!!) }.getOrElse { "❌ ${it.message}" }
            }
        }

        // ---------------- AI
        body.h2("AI, your key")
        val a = body.card()
        a.toggle("Use AI to polish text in each app's tone", s.aiEnabled) { s.aiEnabled = it }
        a.toggle("Command Mode: select text, then tap the bubble and say what to change", s.commandMode) { s.commandMode = it }
        val ap = AiProvider.of(s.aiProvider)
        a.choice("Provider", AiProvider.entries.map { it.name to it.label }, ap.name) {
            if (it != s.aiProvider) { s.aiProvider = it; s.aiBase = ""; s.aiModel = ""; render() }
        }
        a.p(ap.note, 12f, 0.7f)
        val aBase = a.input("Base URL", s.aiBase.ifBlank { ap.defaultBase })
        val aModel = a.input("Model (tap 'Load models' to pick)", s.aiModel.ifBlank { ap.defaultModel })
        val aKey = if (ap.needsKey) keyField(a, "ai_${ap.name}") else null
        if (aBase.text.startsWith("http://")) a.p("⚠ http:// is unencrypted: use it only for a computer on your own Wi-Fi.", 12f, 0.8f)
        val aStatus = a.p("", 13f, 0.8f)
        val r2 = a.row()
        r2.smallButton("Save") { saveAi(ap, aBase, aModel, aKey); aStatus.text = "Saved." }
        r2.smallButton("Load models") {
            saveAi(ap, aBase, aModel, aKey); aStatus.text = "Loading models…"
            scope.launch {
                val list = runCatching { app.ai.models(app.aiConfig()) }.getOrElse { aStatus.text = "❌ ${it.message}"; return@launch }
                aStatus.text = "${list.size} models"
                if (list.isNotEmpty()) AlertDialog.Builder(this@CloudAiActivity).setTitle("Choose a model")
                    .setItems(list.toTypedArray()) { _, i -> aModel.setText(list[i]); s.aiModel = list[i] }.show()
            }
        }
        r2.smallButton("Test") {
            saveAi(ap, aBase, aModel, aKey); aStatus.text = "Testing…"
            scope.launch { aStatus.text = runCatching { app.ai.test(app.aiConfig()) }.getOrElse { "❌ ${it.message}" } }
        }

        // ---------------- tones
        body.h2("Each app gets the right tone")
        val t = body.card()
        t.p("Formal for email, Casual for chats, Raw for terminals. Applied by rules on the phone; with AI on, the AI " +
            "rewrites in that tone (numbers, names and IDs are protected).", 12f, 0.7f)
        t.choice("Default tone", Tone.entries.map { it to it.label }, s.defaultTone) { s.defaultTone = it }
        s.toneOverrides.forEach { (pkg, tone) ->
            val r = t.row()
            r.addView(TextView(this).apply { text = "${AppPicker.label(this@CloudAiActivity, pkg)}: ${tone.label}"; textSize = 14f },
                LinearLayout.LayoutParams(0, -2, 2f))
            r.smallButton("Remove") { s.toneOverrides = s.toneOverrides - pkg; render() }
        }
        t.button("Set a tone for an app…") {
            AppPicker.pick(this) { pkg, label ->
                AlertDialog.Builder(this).setTitle("Tone for $label").setItems(Tone.entries.map { it.label }.toTypedArray()) { _, i ->
                    s.toneOverrides = s.toneOverrides + (pkg to Tone.entries[i]); render()
                }.show()
            }
        }
    }

    private fun keyField(parent: LinearLayout, name: String): EditText {
        val has = app.secrets.get(name) != null
        return parent.input(if (has) "API key saved (type to replace)" else "API key").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            tag = name
        }
    }

    private fun saveKey(f: EditText?) { f ?: return; val v = f.text.toString().trim(); if (v.isNotEmpty()) { app.secrets.put(f.tag as String, v); f.setText("") ; f.hint = "API key saved (type to replace)" } }

    private fun saveStt(p: SttProvider, base: EditText, model: EditText, key: EditText) {
        app.settings.sttBase = base.text.toString().trim().takeIf { it != p.defaultBase } ?: ""
        app.settings.sttModel = model.text.toString().trim().takeIf { it != p.defaultModel } ?: ""
        saveKey(key)
    }

    private fun saveAi(p: AiProvider, base: EditText, model: EditText, key: EditText?) {
        app.settings.aiBase = base.text.toString().trim().takeIf { it != p.defaultBase } ?: ""
        app.settings.aiModel = model.text.toString().trim()
        saveKey(key)
    }
}
