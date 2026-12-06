# MoodTunes

A mood-driven Android music player. Built as a real Android Studio project (Java), ready to open and run.

## How it works

| Your requirement | How it's built |
|---|---|
| Ask my mood before opening, change color to match | `MoodSelectionActivity` is the launcher screen. Every mood button is colored with its own palette; whichever you tap themes the entire player (background gradient, text, accent color) via `MoodColors.java`. |
| Keep playing when I close the app / open another app | `MusicService` is a **foreground Service** with `START_STICKY`, started independently of the Activity. Closing or switching away from the app does not stop it. |
| Pause during a call, resume when the call ends | Uses Android's **audio focus** system (`AudioManager.OnAudioFocusChangeListener`) instead of call-state permissions. When the Phone app takes audio focus, we get `AUDIOFOCUS_LOSS_TRANSIENT` and pause; when it's given back, `AUDIOFOCUS_GAIN` resumes playback automatically — but only if you were actually playing before the call. |
| Play/resume from the notification bar without opening the app, even after a long time (an hour, a day) | The service shows a persistent **MediaStyle notification** with Previous / Play-Pause / Next buttons the whole time it's running, and those buttons work by sending intents straight to the service — the app doesn't need to be open. See the "Known Android limits" note below for the one real caveat here. |
| Standard controls | Play/pause, next/previous, seek bar with elapsed/total time, tap any song in the list to play it. |
| Shuffle & repeat, shuffling based on mood | Songs are pulled per-mood (see below), so shuffle only ever shuffles **within your current mood's songs** — not your whole library. Repeat cycles Off → Repeat All → Repeat One. |
| Different from other players | The mood-first flow and mood-clustered shuffle are the differentiator — most players ask "what to play," this one asks "how you feel" first and lets that drive both the visuals and what's in the shuffle pool. |

## One-time setup on your phone

MoodTunes reads songs from mood-named folders under your device's `Music` folder. Create these and drop mp3s into whichever ones you'll use:

```
/Music/Happy/
/Music/Sad/
/Music/Calm/
/Music/Energetic/
/Music/Romantic/
/Music/Angry/
```

Any folder with no songs will just show "No songs found" for that mood — everything else still works.

To add a 7th mood (e.g. "Focus"): add one line to `MoodColors.getAllMoods()` in `MoodColors.java` with a name, folder, and 3 colors, then create the matching `/Music/Focus/` folder.

## Opening the project

1. Android Studio → **Open** → select the `MoodTunes` folder (the one with `settings.gradle` in it).
2. Let Gradle sync (needs internet the first time, to download dependencies).
3. Run on a device or emulator with some mp3s already placed in the mood folders above.
4. On first launch it'll ask for storage/media and notification permissions — accept both, or the song list and notification will be empty.

## Known Android platform limits (not bugs)

- Some phone brands (Xiaomi, OnePlus, Samsung, etc.) have aggressive battery optimizers that can kill background services after very long idle periods. If playback stops unexpectedly after many hours, go to **Settings → Apps → MoodTunes → Battery** and disable battery optimization for it. This is a manufacturer-level restriction, not something any app-level code can fully override.
- If the service does get killed by the OS and later restarted, the current playlist is not persisted to disk yet — reopening the app reloads it. Adding local storage (e.g. SharedPreferences/Room) for "resume exactly where I left off after a phone restart" would be a natural next feature.

## Ideas to make it stand out further for a demo

- A small waveform or equalizer-bar animation while playing, tinted to the mood color.
- Long-press a mood to preview its palette before committing.
- A "mood history" screen showing what you've listened to per mood over the week.
