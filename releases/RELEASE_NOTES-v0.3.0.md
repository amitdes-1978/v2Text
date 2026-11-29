**Vowen-style features, still free.** Local by default; your own keys for the rest. Installs over earlier versions (same signing key).

> ⚠️ Pre-release. Built and tested with 80 automated tests, Android lint, and the native Whisper + Parakeet code run on emulated arm64 (A52s CPU features),
> but these features have **not yet been tried on a real phone**. Please report what works.

### New
- **Live text:** your words appear in a panel while you talk; finished phrases are transcribed at pauses.
- **Tones per app:** Formal (email), Casual (chats), Raw (terminals). Set your own per app in Cloud & AI.
- **Command Mode:** select text, tap the bubble, say "make it friendlier" / "turn this into bullet points" (needs an AI key).
- **Voice shortcuts:** say just "standup notes" or "open WhatsApp" to open a page or app.
- **Music pauses while you talk.**
- **Parakeet (NVIDIA) on-device:** very fast English (incl. Indian English) + 24 European languages. Hindi/Gujarati automatically use Whisper.
- **Whisper large-v3-turbo** option (most accurate; slow on the A52s).
- **Cloud speech with your own key:** Groq, OpenAI, **Sarvam** (Indian languages), or any OpenAI-compatible service.
  Optionally send only Hindi/Gujarati to the cloud and keep English on the phone.
- **AI with your own key:** Gemini, Groq, OpenRouter, OpenAI, Anthropic Claude, DeepSeek, Cerebras, Ollama / LM Studio on your PC.
  Numbers, times, amounts, vehicle numbers and dictionary terms are hidden from the AI and checked afterwards.
- **Transcribe files & meetings:** any audio/video file, or an in-room meeting with live transcript; export TXT, Markdown,
  PDF, SRT, VTT; AI summary and "ask anything".
- **Stats:** words dictated, words per minute, minutes saved.

### Privacy
"Offline only" is **on** by default. Turning it off shows exactly what leaves the phone. API keys are encrypted with
the Android Keystore. There is no v2Text server.

### Fixed
- A protected time like "4 pm." could swallow the sentence's full stop.
- "the first part and the second part" was wrongly turned into a numbered list.
- Network errors now show the provider's own message, e.g. "Invalid API Key".

APK is 10.6 MB (unused code removed with R8; no obfuscation).
Comparison: [docs/VOWEN_COMPARISON.md](../docs/VOWEN_COMPARISON.md) · Setup: [android/SETUP.md](../android/SETUP.md)

**SHA-256** `958755e5992ed80a206d6f092d0f101b512a9f6f814b38ac7c3f9f983e63d94a`  `v2Text-0.3.0-debug.apk`
