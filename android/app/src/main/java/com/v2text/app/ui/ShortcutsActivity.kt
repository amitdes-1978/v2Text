package com.v2text.app.ui

import android.app.AlertDialog
import android.os.Bundle
import android.widget.LinearLayout
import com.v2text.app.core.VoiceShortcut

/** Voice shortcuts: say a phrase (on its own) to open an app or a web page instead of typing it. */
class ShortcutsActivity : BasePage() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = app.settings
        root.toggle("Voice shortcuts on", s.shortcutsEnabled) { s.shortcutsEnabled = it }
        root.p("Tap the bubble and say just the phrase (\"standup notes\", or \"open standup notes\"). A shortcut fires " +
            "only when the whole dictation is the phrase, so normal sentences are never swallowed.", 12f, 0.75f)
        val r = root.row()
        r.smallButton("+ App shortcut") { addApp() }
        r.smallButton("+ Web shortcut") { addUrl() }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        render()
    }

    private fun render() {
        list.removeAllViews()
        val all = app.settings.shortcuts
        if (all.isEmpty()) list.p("\nNo shortcuts yet.", 14f, 0.7f)
        all.forEachIndexed { i, sc ->
            val c = list.card()
            c.p("“${sc.phrase}”", 16f)
            c.p(if (sc.kind == VoiceShortcut.Kind.APP) "Opens ${AppPicker.label(this, sc.target)}" else "Opens ${sc.target}", 12f, 0.7f)
            val row = c.row()
            row.smallButton(if (sc.enabled) "On" else "Off") { save(all.toMutableList().also { it[i] = sc.copy(enabled = !sc.enabled) }) }
            row.smallButton("Delete") { save(all.toMutableList().also { it.removeAt(i) }) }
        }
    }

    private fun save(v: List<VoiceShortcut>) { app.settings.shortcuts = v; render() }

    private fun askPhrase(title: String, initial: String, then: (String) -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val f = box.input("Phrase to say", initial)
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("Save") { _, _ -> f.text.toString().trim().takeIf { it.length >= 3 }?.let(then) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun addApp() = AppPicker.pick(this) { pkg, label ->
        askPhrase("Phrase to open $label", label) { phrase ->
            save(app.settings.shortcuts + VoiceShortcut(phrase, VoiceShortcut.Kind.APP, pkg))
        }
    }

    private fun addUrl() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val phrase = box.input("Phrase to say, e.g. standup notes")
        val url = box.input("Web address, e.g. https://…")
        AlertDialog.Builder(this).setTitle("Web shortcut").setView(box).setPositiveButton("Save") { _, _ ->
            val p = phrase.text.toString().trim(); var u = url.text.toString().trim()
            if (p.length >= 3 && u.isNotEmpty()) {
                if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
                save(app.settings.shortcuts + VoiceShortcut(p, VoiceShortcut.Kind.URL, u))
            }
        }.setNegativeButton("Cancel", null).show()
    }
}
