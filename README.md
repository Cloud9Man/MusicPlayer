# Sonora — Android music player

Sonora is a native Kotlin and Jetpack Compose music player. Its default look uses Pixel-style Material 3 and Android wallpaper colors. The app scans only folders the user grants access to and stores its library and downloaded media inside app-private storage.

## Build and run

### Android Studio

1. Install Android Studio with its bundled JDK 17.
2. In **SDK Manager**, install Android SDK Platform **37.2** and Android Emulator.
3. Open `D:\Music Player` in Android Studio and wait for Gradle sync to finish.
4. Start a Pixel emulator from **Device Manager**, or connect an Android phone with USB debugging enabled.
5. In the run-configuration dropdown, choose the **Android App** configuration named `app` and select the emulator or phone as the target.
   - If `app` is missing, open **Run → Edit Configurations… → + → Android App**, set **Module** to `app`, then save it.
   - Do not select **Application** or enter a Java main class; Sonora is an Android app and has no Java `main()` entry point.
6. Press **Run ▶**. On first launch, open **Library** or **Settings → Library → Add or scan a folder**, choose a music folder, and grant access.

### PowerShell

Run these commands from `D:\Music Player`:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\gradlew.bat assembleDebug
.\gradlew.bat installDebug
```

If Android Studio is installed in a different location, change `JAVA_HOME` to its bundled `jbr` folder.

The APK is written to `app\build\outputs\apk\debug\app-debug.apk`. `installDebug` installs it to a running emulator or connected device. To start an emulator, use **Android Studio → Device Manager** or `emulator -avd <device-name>` from an Android SDK command prompt. A software emulator is useful for UI work; use a physical phone and USB DAC to check hardware audio routing.

## What is in this build

- Background Media3 playback with queue, shuffle, repeat, seek, lock-screen controls, and a compact player.
- Library tabs for tracks, artists, albums, playlists, and folders. Scans show live progress, reuse cached metadata for unchanged files, and include nested folders by default. Albums open a release page with local credits and public background information; artist pages show a public profile/image when available plus locally owned albums, EPs, singles, and tracks.
- Audio settings for direct/unprocessed PCM, an editable parametric EQ (up to 64 bands with frequency, gain, Q, bell and shelf filters), presets, preamp, bass, balance, stereo width, mono, phase, limiter, and output volume.
- Fade in, fade out, and pause fades with three curves. Fade durations and audio processing are off by default.
- Pixel Material 3 by default, with a personalized album-grid home; style presets for Material Expressive, Namida, Frutiger Aero, Windows Aero, Fluent, Spotify, Apple Music, YouTube Music, Nothing, Winamp Classic, Retro, Vaporwave, Minimal, Y2K, Modern, and AMOLED. Presets adapt page layouts, surfaces, navigation icon treatment, card shapes, album framing, and motion as well as color. Choose Material, fluid, spring, fade, playful, or reduced transitions, and Material, theme, fire, bubble-wand, or vinyl progress bars. System/light/dark modes, dynamic color, accent swatches, text scale, adjustable card radius, navigation labels, parallax, blur, frosted surfaces, and vinyl artwork controls are available.
- Embedded cover extraction and local album/artist folder image lookup, online artwork search and downloads, plus lyrics lookup, timed-lyrics preference, local `.lrc` files, adjustable reading size, inline lyrics in Now Playing, and a separate lyrics focus mode.
- Now Playing includes an in-app metadata editor for title, artist, album artist, album, track/disc numbers, year, genre, composer, and comment. These edits are Sonora library overrides; this build does not rewrite tags inside the source audio file.
- Launcher identity presets change the displayed app name and icon. **Music** is the default, with Sonora and Vinyl Music alternatives.
- Now Playing track details for codec, bitrate, sample rate, bit depth, channels, duration, album, year, folder, and optional content URI.
- Android's share sheet for the current song. Telegram appears there if installed.
- Settings for folder filters, lyrics providers, import/export, queue history, haptics, Last.fm account preferences, Discord visibility, navigation order, and app identity.

## Audio and integrations

The **Direct, unprocessed output** switch bypasses Sonora's DSP for supported PCM buffers. If the optional DSP throws while handling a PCM block, Sonora logs the cause and copies that block unchanged; Media3 decoder fallback is also enabled. Android's normal audio path may still resample, change sample format, or apply device processing; Sonora does not open a USB DAC in exclusive mode or measure the samples arriving at it. The app therefore cannot certify bit-perfect playback.

The fade controls shape track edges and pause volume; they do not overlap two tracks. True crossfade needs an overlap-capable mixer. Format support depends on what Media3 can decode on the device. Track format values are reported by Android's extractor and may be absent for some files.

Lyrics use the public LRCLIB lookup. Album art uses iTunes Search; artist images use Wikipedia page thumbnails. Search results can be mismatched, so review them in Now Playing. Downloads are saved in Sonora's private files.

Normalization, Chromecast controls, listening parties, Discord Rich Presence, and Last.fm scrobbling have preference screens, but their processing/service adapters are not connected in this build. Discord webhooks do not provide user Rich Presence; the Android Discord Social SDK needs a native integration and configured application. Last.fm keys and usernames are saved locally, but tracks are not submitted. Telegram sharing uses Android's standard share sheet.

## Main source files

- `app/src/main/java/com/noize/sonora/PlaybackService.kt` — Media3 player and background session.
- `app/src/main/java/com/noize/sonora/ParametricEqProcessor.kt` — PCM copy path and DSP.
- `app/src/main/java/com/noize/sonora/LibraryRepository.kt` — folder scanner, track metadata, playlists, and favorites.
- `app/src/main/java/com/noize/sonora/OnlineMediaRepository.kt` — lyrics, album artwork, and artist image downloads.
- `app/src/main/java/com/noize/sonora/SonoraUi.kt` — Material 3 screens, settings, and player controls.
- `app/src/main/java/com/noize/sonora/PlayerSettings.kt` — persisted customization and DSP settings.
