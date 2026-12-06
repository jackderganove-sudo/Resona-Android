# Notes for the ArchiveTune developer

Fixes from Resona (a fork of ArchiveTune) that also apply to ArchiveTune. Written in English so
they can be passed on as they are.

## Playback stops after half a second on Android 18 Beta 1 (background audio hardening)

**Symptom.** On a Pixel with Android 18 Beta 1, every song plays for about 0.5 s and then
pauses (ArchiveTune 16.1.0 / build 144 and Resona). OpenTune works on the same phone.

**Cause.** `logcat` and `dumpsys audio` show, right when playback starts:

```
W AudioSvc.Hardening: AudioHardening focus request for req 1 ignored for <package> (uid),
  android.media.AudioManager@…MusicService$$ExternalSyntheticLambda…, level: partial usage: 1 exemption: 2
W AudioSvc: Audio focus request blocked by hardening
```

Android 17 introduced *background audio hardening*
(<https://developer.android.com/about/versions/17/changes/bg-audio>), and on Android 18 Beta 1
it is enforced for apps that target API 37. `requestAudioFocus()` returns
`AUDIOFOCUS_REQUEST_FAILED` when the app has no foreground service yet (`level: partial` means
"no foreground service at all"). OpenTune targets API 36 and is not affected.

`MusicService` handles audio focus itself (`setAudioAttributes(…, handleAudioFocus = false)`). In
`onEvents`, for `EVENT_PLAY_WHEN_READY_CHANGED` it calls

1. `ensureAudioFocusForActivePlayback()`, which requests focus and **pauses on failure**, and
2. only afterwards `ensureForegroundPlaybackService()`.

So the request comes before the `mediaPlayback` foreground service is running, it is refused, the
player pauses, and because it is paused the foreground service never starts. This loop repeats on
every press of play.

**Fix (Resona commit "Playback on Android 18 Beta 1 …").**

1. Start the playback service first, then ask for audio focus:

   ```kotlin
   if (player.playWhenReady) ensureForegroundPlaybackService()
   if (player.playWhenReady && shouldKeepAudioEffectSessionOpen()) ensureAudioFocusForActivePlayback()
   ```

2. Do not pause when the refusal comes from the hardening. Keep playing and ask again once the
   foreground service runs:

   ```kotlin
   private fun ensureAudioFocusForActivePlayback(): Boolean {
       if (!player.playWhenReady) return true
       if (requestAudioFocus()) { audioFocusRetryJob?.cancel(); return true }
       if (mayBeBlockedByAudioHardening()) { scheduleAudioFocusRetry(); return true }
       pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
       return false
   }

   private fun mayBeBlockedByAudioHardening(): Boolean =
       Build.VERSION.SDK_INT >= 37 &&
           !(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && foregroundServiceType != 0) &&
           audioManager.mode == AudioManager.MODE_NORMAL   // a phone call still pauses at once

   private fun scheduleAudioFocusRetry() {
       if (audioFocusRetryJob?.isActive == true) return
       ensureForegroundPlaybackService()
       audioFocusRetryJob = scope.launch {
           repeat(10) {
               delay(200)
               if (!player.playWhenReady) return@launch
               if (requestAudioFocus()) return@launch
           }
           pauseForAudioFocusLoss(resumeWhenFocusReturns = true)   // still refused after 2 s
       }
   }
   ```

Older Android versions take the same path as before. Below API 37 the new branch is never used, and
the reordering only starts the service a few lines earlier.

**Verified on the Pixel (Android 18 Beta 1, 5 Dec 2026).** Cold start, then play in the mini
player:

- the unfixed build paused at 2.3 s and logged one `AudioHardening` line;
- the fixed build kept playing and logged none.

For testing, `adb shell cmd audio set-enable-hardening enable|throw` enforces the hardening on
Android 17 as well.

**Second trap: the app op.** On one install the system had set the app op `TAKE_AUDIO_FOCUS` to
`ignore`. ArchiveTune and a fresh install had `foreground`, and a reinstall resets app ops,
which may be why ArchiveTune Dev suddenly worked after a fresh install. With `ignore`, every focus
request fails silently, with or without a foreground service. Resona therefore keeps playing
without focus when the refusal comes outside a call (API ≥ 37, `audioManager.mode ==
MODE_NORMAL`), after the 2 s retry. Check it with `adb shell cmd appops get <package>
TAKE_AUDIO_FOCUS`. To repair it, set the mode to `foreground`; note that `default` also refuses.

## AI top mixes show the raw model answer instead of mixes

**Cause.** `RefreshLibraryTopMixesUseCase.parseGeneratedMixes` runs `JSONObject(…)` on the answer.
For anything but clean JSON it throws, and `org.json` puts the entire input into the exception
message (`Unterminated object at character … of {…}`). That message is appended to "Failed to
build top mixes". Common triggers:

- an answer cut off at the token limit. The prompt allows 5 mixes × 50 songs plus 3–5
  recommendations per song with `maxTokens = 4096`, and on Gemini the thinking tokens also count;
- Gemini answers with several `parts`, while only `parts[0]` is read;
- a Markdown code block or a reasoning block (`<think>`) that contains braces.

**Fix in Resona.**

- Ask for JSON output: `response_format: {"type":"json_object"}` for OpenAI-compatible providers,
  retried once without it if a custom endpoint rejects it, and `responseMimeType:
  "application/json"` for Gemini.
- Read all non-thought Gemini parts and detect `MAX_TOKENS`.
- Number the candidates (`"n": 1…80`) instead of sending 11-character ids, cap the
  recommendations at 15 per mix and allow 8192 tokens.
- A tolerant parser (`ai/AiMixResponseParser.kt`, pure Kotlin with unit tests) that:
  - removes code blocks, `<think>` blocks and extra text;
  - repairs a truncated answer back to its last complete mix;
  - accepts other key names (`playlists`, `songIds`, `tracks`, `suggestions` and so on) and
    strings in the form "Title - Artist";
  - falls back to reading the text line by line.
- Error messages never contain the raw answer. Only the provider's own messages, or a clear
  "no mix could be read", are shown.
