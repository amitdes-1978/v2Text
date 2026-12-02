Fixes from testing 0.3.1. **Installs over earlier versions; models and settings are kept.**

### Fixed
- **Bubble lost at the bottom of the screen.** It could be dragged under the navigation bar, where Android takes the
  touches, so it couldn't be grabbed again. It now always stays inside the visible screen and snaps to the nearest side
  when you let go. To rescue a bubble: **Bubble lost? Bring it back** on the main screen, or **Bring bubble back** in its
  notification.

### New
- **Long recordings keep going in the background.** Transcribe → **Record a talk or meeting** now runs as a background
  service: lock the screen or use other apps, and stop it from the screen or the notification. Audio streams to storage
  (hours are fine), phrases are transcribed along the way, and the transcript is saved under Recent.
- Guidance for calls: Android doesn't let apps record phone/VoIP calls on the same phone. Use the phone's built-in call
  recording or the meeting app's own recording, then **Transcribe an audio or video file**.

**SHA-256** `a99a8e32cedc395719871be58babc713a5491f0356a533602ffc220db5cd5527`  `v2Text-0.3.2-debug.apk`
