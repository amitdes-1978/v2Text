# v2Text 0.3.0 vs Vowen

Vowen's feature list comes from its public website (vowen.ai, screen recording reviewed 29 Nov 2026) and directory
listings. v2Text is an original implementation: no Vowen code, design assets or binaries were used.

| Vowen | v2Text Android 0.3.0 | Notes |
|---|---|---|
| Dictation in any app (hold to talk, hands-free) | ✅ Floating bubble: tap / hold / drag | Same model as Wispr Flow on Android |
| "You see your words as you talk" | ✅ Live text panel; phrases transcribed at pauses | Also shortens the wait at the end |
| Each app gets the right tone (Formal / Casual / Raw) | ✅ Per-app tones (defaults + your overrides) | Rules on the phone; AI rewrite with your key |
| Learns the words you use | ✅ Dictionary (terms, aliases) used as recognizer hints | Manual add; no automatic learning yet |
| Command Mode (select text, say what to change) | ✅ Select text → tap bubble → speak the instruction | Needs an AI key; selection is never overwritten on failure |
| Voice shortcuts (open an app / page / folder) | ✅ Apps and web pages | Folders don't apply on Android |
| Filler words gone · Expansions | ✅ Fillers, stutters, self-corrections · Snippets | |
| Local: Parakeet, Nemotron, Whisper | ✅ Parakeet v3 and Whisper (tiny → large-v3-turbo) on-device | Nemotron not included |
| Cloud speech, your key (Groq, OpenAI, Sarvam, …) | ✅ Groq, OpenAI, **Sarvam** (Indian languages), any OpenAI-compatible | Route only Hindi/Gujarati to cloud if you like |
| AI, your key (OpenAI, Anthropic, Gemini, Groq, DeepSeek, OpenRouter, Cerebras, Ollama, LM Studio, …) | ✅ All of these (Anthropic via its official SDK) | Numbers/names/IDs are masked from the AI and verified afterwards |
| No server in between | ✅ Requests go straight from the phone to your provider | Keys encrypted with the Android Keystore |
| Music pauses while you talk | ✅ | |
| Meeting notes (both sides of a call, live, ask anything) | ✅ In-room meeting recording, live transcript, AI summary, ask anything | Android doesn't allow recording the other side of phone calls |
| Transcribe audio/video files → TXT, Markdown, PDF, SRT, VTT | ✅ | Speaker labels not yet |
| Phone app with stats | ✅ Words, words/min, minutes saved | |
| Free to talk; $49 once for Pro | **Free, all features**; optional providers bill you directly | No v2Text account or payment |
| Notch pill, mouse buttons, keyboard layouts, MCP for coding agents, cloud sync | — | Desktop-only features |

## Free-of-cost model
* Everything runs on the phone by default: Whisper/Parakeet, formatting, tones, shortcuts, file and meeting transcription.
* Cloud speech and AI are opt-in, behind an "Offline only" master switch (on by default) and a consent notice. They use
  **your own** API key; several providers have free tiers (limits change; check the provider).
* Distribution is free (GitHub releases / sideloading). There is no v2Text server to pay for.
