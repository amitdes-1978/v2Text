Fixes from testing 0.3.0 on a Galaxy A52s. **Installs over 0.3.0; your models and settings are kept.**

### Fixed
- **Text not typed into the box (it went to the clipboard instead).** v2Text asked Android for the "active window", which
  is the window you're touching, and when you tap the bubble that's the bubble itself. It now searches every window for
  the one with the text cursor, and retries once if focus is still moving. If it still can't find a field, the reason
  and the window list are recorded in the crash log for diagnosis.
- **Slow processing (~19 s purple for ~6 s of speech).** Whisper always processed a full 30-second window, even for a
  5-second sentence, and live text did that twice. New **Fast mode** (on by default; Settings → Whisper engine) sizes the
  window to your speech. Measured on emulated arm64 (A52s CPU features) with an 11-second clip: **75 s vs 289.5 s, about
  3.9× faster**. Shorter sentences gain more. Emulation is much slower than the phone, so expect a similar ratio, not these
  absolute times.
- **Groq / cloud keys "not saved".** Keys were saved only when you tapped Save or Test. Every field now saves
  automatically when you leave the screen or switch provider. Pasted keys are cleaned of spaces, line breaks and quotes,
  and the screen shows "✅ API key saved" or "⚠ No API key yet". There's also a "How to get a free key" button for Groq, Sarvam and Gemini.
- The panel now says **Processing…** instead of staying on "Listening…".

**SHA-256** `c7c22cddef99e3e02ee6e3aca09de06806e29e6b727f6c99c1240c048a8c1950`  `v2Text-0.3.1-debug.apk`
