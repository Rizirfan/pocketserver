# Pock Drive

Apple Files–inspired private cloud Drive, built-in Document/Data/Audio Studio, and Cinema Movie Player in a single React Native + Expo + Kotlin + Rust Android app.

Replaces the legacy separate `Pock Client` and `Pock Reel` apps with one unified app:

- **Drive**: Browse folders, search, star, share, trash/restore, pin files offline (`Keep Offline`), create Markdown/text notes, paste clipboard, and accept Android `Share → Pock Drive` (`ACTION_SEND`).
- **Built-in Viewers & Editor**: View & edit `.txt`/`.md`/`.json`/`.csv`/code directly back to the server; view PDFs natively via Android `PdfRenderer`; inspect `.zip` archives; pinch-to-zoom images.
- **Audio Mini-Player & Full Player**: Background-capable Media3 `ExoPlayer` with interactive scrubber and `0.75×–2×` speed.
- **Movies Player**: Streams `/api/v1/movies` with Rust-parsed metadata badges, Continue Watching progress in SQLite WAL, landscape fullscreen toggle, and VLC hand-off.

## Checks & Build

```bash
npm install --legacy-peer-deps
npm run typecheck
npm test
cd rust && cargo test --offline && cd ..
npx expo prebuild --platform android --no-install
cd android && ./gradlew assembleRelease --no-daemon
```

Release APK output: `android/app/build/outputs/apk/release/app-release.apk` (ARM64, ~15.4 MB, v1.0.0).
