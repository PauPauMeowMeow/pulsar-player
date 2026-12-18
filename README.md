# PULSAR

[![Build](https://github.com/PauPauMeowMeow/pulsar-player/actions/workflows/build.yml/badge.svg)](https://github.com/PauPauMeowMeow/pulsar-player/actions/workflows/build.yml)

PULSAR is an offline audio player for Android 10+ (API 29+), built with Kotlin, Jetpack Compose, libVLC 3.7.8, and TagLib. It has no `INTERNET` permission.

The app indexes music already stored on the device, shows embedded covers, and supports a persistent queue, shuffle, repeat modes, favorites, playlists, sleep timer, file organization, and artist editing. The interface follows the system language by default and can also be switched manually to English, Russian, German, or Spanish in Settings.

<img src="docs/screenshots/welcome.png" width="280" alt="First launch">

## First launch and import

- **Find music** requests Android audio access and scans MediaStore. This is the primary mode for an existing downloaded music collection.
- **Choose files** opens the Android document picker and adds individual documents manually, including less common extensions. Non-indexed documents are read-only inside PULSAR: they can be played, queued, favorited, and added to playlists, but cannot be renamed, moved, or retagged.
- If permission is denied, the app explains the consequence and offers the system app-settings screen.
- The compact language control in the welcome header is available before permission is granted or any music is found. The same language dialog is available near the top of Settings.

<img src="docs/screenshots/library.png" width="280" alt="Library">

## Language and accessibility

The default language is **System**. PULSAR uses the primary system language, including regional variants such as `es-MX` or `de-AT`; unsupported primary languages fall back to English rather than to a secondary system language. A manual choice persists across restarts. On Android 13+ it is stored through the platform per-app locale mechanism; on Android 10–12 it is stored privately by the app. PULSAR does not change the device locale.

The interface uses Android string resources for English, Russian, German, and Spanish, including plural forms and accessibility descriptions. User file names, artist names, album names, folders, codecs, PULSAR, and license or brand names are not translated.

Settings include **Reduce motion**, which stops decorative orbital animation and live indicators. The app also respects animator-disable/reduced-motion signals and power saver where the platform requires reduced activity.

[Language picker](docs/screenshots/language-picker.png)

## Library, folders, and playlists

The library supports search by file name, tag title, artist, album, and folder; sorting by name, artist, recency, or duration; sequential playback; and shuffled playback.

The **Folders** tab groups real file locations by storage volume. The **Playlists** tab contains Favorites and user collections. Favorites and playlists store references to tracks only: editing membership **does not modify files**. Links are reconciled across MediaStore/SAF identity changes where the identity can be established.

<img src="docs/screenshots/playlists.png" width="280" alt="Playlists">

## Rename and move files

Track actions include **Rename**, **Move**, **Edit artist**, and **Details**.

- Rename changes the display name without changing the extension.
- Move is restricted to `Music/` on the same storage volume. Existing folders can be selected, or a nested path can be entered; missing directories are represented through MediaStore.
- Validation covers blank names, invalid characters or path segments, UTF-8 byte length, collisions, extension preservation, and unsupported manually selected documents.
- Android may show a system write-consent prompt. If consent is denied, the file is not changed.

## Deleting tracks

**Delete from device** in the track menu permanently removes the audio file after an explicit confirmation dialog and the system delete-consent prompt. Deletion is available for indexed storage files only; manually selected documents are read-only. When a track is deleted, its references are removed from the queue, favorites, every playlist, and artist overrides. If consent is denied, nothing changes.

## Reordering playlist tracks

Inside a user playlist, hold a track and drag it to a new position. The new order is saved automatically when the track is released. Reordering is available while the search filter is empty and reorders the playlist itself, not just the visible list; Favorites follows the library order instead.

## Artist editing

[Artist editor](docs/screenshots/artist-dialog.png)

**Edit artist** is available for every track. By default the value is saved only as a persistent PULSAR override. This local display value:

- does not modify the audio file or its metadata;
- survives app restarts;
- can be reset to the scanned file value;
- is reconciled across supported MediaStore/SAF identity changes.

For indexed MP3, FLAC, M4A, Ogg, and Opus files, the dialog also offers an explicit **Also write the file tag** switch. When enabled, PULSAR uses TagLib to write the real `ARTIST` tag after the system write-consent flow when required. The write is serialized and safety-checked:

1. The original is copied into private temporary backup storage.
2. A separate staged copy is tagged and validated.
3. Audio duration, sample rate, channel count, embedded pictures, and unrelated metadata are compared before commit.
4. The original byte hash is rechecked before commit.
5. The staged bytes are committed without opening the destination in truncating mode.
6. The result is read back and verified; failure triggers an attempted verified rollback, while a failed rollback backup is retained inside app-private storage.

If the edited track is active, playback is paused and the decoder detaches from the file before the physical write. It does not auto-resume merely because the write finished. A successful physical write updates both the displayed artist and stored source artist in PULSAR and clears any obsolete local override. MediaStore can lag behind the real file tag; PULSAR temporarily pins the verified value and reconciles when the scanner catches up.

The complete runtime write path, including consent denial and later approval, has been verified for a synthetic MP3 on the isolated x86_64 emulator. In that verification the decoded audio hash and embedded cover bytes remained identical while the artist changed. FLAC, M4A, Ogg, and Opus use the same implementation but have not each been runtime-verified. No mid-commit power/storage fault injection or physical-device ARM/manufacturer validation has been performed.

## Playback

Starting a track in Library, Folders, or Playlists keeps the current list visible and shows the mini-player instead of automatically opening fullscreen playback. Tap the mini-player itself to open the full player. Swipe left/right on the mini-player to move exactly one track forward/backward in the current queue order, wrapping at either end; this deliberate swipe always selects the adjacent track and never uses the restart behavior of the previous button. After three seconds, the Previous button restarts the current track instead of selecting the preceding one.

The full player includes cover/orbital visualization, seek preview, shuffle, previous/next controls, repeat modes, favorites, queue management, and a sleep timer. Its title stays on exactly one line: an overflowing title scrolls as a marquee while motion is enabled and becomes a static ellipsized line when reduced motion is active.

- Swipe left/right on the artwork for next/previous track.
- Swipe down to collapse the player.
- **Queue** supports selection and removal, including duplicate queue entries.
- **Timer** stops playback after the selected number of minutes and can be cancelled.
- Playback continues in the background with media-session and notification controls.
- Queue position is persisted and restored after process death or force stop.

<img src="docs/screenshots/playing.png" width="280" alt="Player">

## Refresh rate and motion

PULSAR requests the highest refresh rate exposed for the current display resolution while the activity is focused and eligible. It does not pin a display mode, change device settings, or force a fixed frame rate. Android, power saver, reduced motion, and the display compositor can override or ignore this request, so 120 FPS is never guaranteed even on a 120 Hz device.

Animated artwork is rendered as retained geometry transformed by the compositor rather than reconstructed every frame. Decorative animation stops when paused, reduced motion is enabled, or the lifecycle is not resumed.


## Installation

Download the signed APKs from [GitHub Releases](https://github.com/PauPauMeowMeow/pulsar-player/releases). Every tag build publishes all four packages there with SHA-256 checksums. Locally built packages are in `dist/`:

- `dist/Pulsar-arm64-v8a-optimized.apk` — recommended smaller optimized APK for modern ARM64 phones;
- `dist/Pulsar-universal-optimized.apk` — optimized universal APK for other supported ABIs, including x86_64;
- `dist/Pulsar-arm64-v8a-debug.apk` — unminified ARM64 debug build for diagnosis;
- `dist/Pulsar-universal-debug.apk` — unminified universal debug build for diagnosis.

The optimized build is minified and resource-shrunk but is intentionally signed with the local debug certificate so it can update the earlier locally signed 1.0 and 1.1 installations directly. These packages are local sideload artifacts, not store-release builds or store signing artifacts. Allow installation from the chosen source in Android before installing. No package requests Internet access.

## Reproducible build on Windows

Requirements: Android SDK 36 with platform/build-tools and Android Studio JBR 21 or JDK 17/21. Run from the project root.

```powershell
$env:JAVA_HOME="$env:ProgramFiles\Android\Android Studio\jbr"
$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"

New-Item -ItemType Directory -Force dist | Out-Null

.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleOptimized --console=plain
Copy-Item app\build\outputs\apk\debug\app-debug.apk dist\Pulsar-universal-debug.apk
Copy-Item app\build\outputs\apk\optimized\app-optimized.apk dist\Pulsar-universal-optimized.apk

.\gradlew.bat :app:assembleDebug :app:assembleOptimized -PpulsarArm64=true --console=plain
Copy-Item app\build\outputs\apk\debug\app-debug.apk dist\Pulsar-arm64-v8a-debug.apk
Copy-Item app\build\outputs\apk\optimized\app-optimized.apk dist\Pulsar-arm64-v8a-optimized.apk
```

Without `-PpulsarArm64=true`, the build produces universal APKs. The ARM64 property adds `abiFilters += "arm64-v8a"` and omits libVLC native libraries for other ABIs, reducing APK size. `assembleOptimized` uses R8/resource shrinking with the local debug signing configuration; it is not a production signing pipeline.

## Verified coverage

Functional verification was performed on an isolated Pixel_3a emulator, Android API 36, x86_64 (`emulator-5580`), using original generated tonal files rather than downloaded music:

- MP3 320 kbps with embedded cover;
- AAC in M4A;
- ALAC in M4A;
- Ogg Vorbis;
- Opus;
- FLAC 24-bit / 96 kHz;
- PCM WAV 24-bit / 96 kHz.

The real UI was used to verify permission grant/denial/retry, indexing without duplicates, playback of each file, seeking, pause/resume, paused navigation without autoplay, shuffle, repeat, queue operations, favorites, timer behavior, background playback, and restoration after `force-stop`. Position progress was confirmed through `dumpsys media_session`; active decoding was confirmed through an active `AudioTrack` in `dumpsys audio`. This confirms playback in the test environment but is not a bit-perfect output verification.

File operations were also verified through the UI, including denied and later approved system write consent, renaming `Solstice.mp3` to `Sunrise.mp3`, moving it to `Music/PulsarMoved/`, preserving the file SHA-256, and retaining favorites/playlist references. Screenshots were captured on the emulator during verification.

Additional checks covered automatic track advancement, repeat-one, timer cancellation, skipping a damaged MP3, local artist override persistence/reset, physical MP3 artist-tag writing, decoder detachment, metadata preservation, audio-stream hash preservation, and embedded-cover preservation.

Not independently verified: every codec/device/firmware combination, bit-perfect output, Bluetooth or USB audio behavior, physical hardware audio focus interactions, manufacturer-specific MediaStore behavior, non-MP3 physical tag writes, mid-commit power/storage failure injection, ARM native execution, manual SAF import edge cases beyond the covered path, landscape orientation, or audible listening on the emulator.

## Licenses and components

- libVLC 3.7.8 — LGPL 2.1; text: `app/src/main/assets/licenses/libvlc-LGPL-2.1.txt`; upstream: https://www.videolan.org/vlc/libvlc.html
- TagLib binding for Android — Apache License 2.0; text: `app/src/main/assets/licenses/kyant-taglib-Apache-2.0.txt`
- TagLib — LGPL 2.1 or MPL 2.0; texts: `app/src/main/assets/licenses/taglib-LGPL-2.1.txt`, `app/src/main/assets/licenses/taglib-MPL-2.0.txt`; credits: `app/src/main/assets/licenses/taglib-credits.txt`
- Unbounded — SIL Open Font License; text: `app/src/main/assets/licenses/unbounded-OFL.txt`
- Manrope — SIL Open Font License; text: `app/src/main/assets/licenses/manrope-OFL.txt`
