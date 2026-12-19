Offline Android music player for local collections. No Internet permission.

## Which APK to install

- **Pulsar-arm64-v8a-optimized.apk** — recommended for modern ARM64 phones
- **Pulsar-universal-optimized.apk** — for other supported ABIs, including x86_64 emulators and devices
- `Pulsar-*-debug.apk` — unminified builds for diagnosis only, not recommended for daily use

Optimized builds are minified and resource-shrunk. From 1.3.1 all packages are signed with the stable PULSAR distribution key: they are sideload artifacts, not store releases. Builds signed with this key update earlier locally signed 1.x installations directly; builds 1.2/1.3 downloaded from GitHub Actions artifacts or Releases were signed with a temporary CI key and must be uninstalled first.

Verify integrity against `SHA256SUMS.txt` before installing.

## Features

- Offline playback of lossy, lossless, and Hi-Res files through libVLC: MP3, AAC, ALAC, Vorbis, Opus, FLAC, WAV, and more
- File explorer: physical rename and move inside `Music/` with system write consent
- Playlists and favorites as references — collections never copy or modify audio files
- Deleting tracks from the device with system delete consent; queue, favorites, and playlist references are cleaned up automatically
- Drag-and-drop track reordering inside playlists: hold a track and drag it to a new position
- Artist editing with optional verified TagLib writes for MP3, FLAC, M4A, Ogg, and Opus
- Queue, shuffle, repeat modes, sleep timer, background playback, media-session controls, position restore
- High-refresh-rate animated interface with reduced-motion support
- English, Russian, German, and Spanish interface, following the system language by default

Details and verification notes: see `README.md` in the repository.
