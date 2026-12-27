# AGENTS.md

Single-module Android app `:app` (`com.sxm.livetranslate`, Kotlin, ViewBinding + XML, no Compose). No backend: the app talks directly to Alibaba Bailian's realtime WebSocket model. Detailed architecture/protocol notes live in `README.md`, `CODEBUDDY.md`, and `docs/` — read those before changing protocol or session lifecycle code.

## Build & verify

Run Gradle through the wrapper only (Gradle 8.13 pinned; repo uses Aliyun/Tencent mirrors and `FAIL_ON_PROJECT_REPOS`, so do not add project-level repos).

```powershell
.\gradlew.bat assembleDebug      # APK: app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat lintDebug
```

- Git Bash: `sh ./gradlew assembleDebug` (same wrapper).
- `assembleRelease` minifies/shrinks; if `keystore.properties` is absent it still produces a **minified but unsigned** APK. Signing reads `storeFile/storePassword/keyAlias/keyPassword` from `keystore.properties`.
- Unit tests live in `app/src/test/java` and run on plain JVM via MockWebServer: `.\gradlew.bat testDebugUnitTest`. `LiveTranslateClient` exposes injectable `base64Encode` / `base64Decode` / `elapsedRealtime` / `urlBuilder` so tests avoid Android framework calls; `org.json:json` is a test dependency providing the real JSON implementation on JVM.
- Protocol tests cover URL building, handshake order, `session.update` fields, event/timeline offsets, error/transport failures, send gating, and finish waiting. Reconnect state machine and SRT export still have no unit tests.
- Machine-specific setup: `gradle.properties` `org.gradle.java.home` points at Android Studio's JBR 21 (system JDK 18 fails AGP 8.11) and `local.properties` sets `sdk.dir` (gitignored). Escape Windows drive colons (`C\:/...`) or Android lint fails with `PropertyEscape`; lint caches property inputs, so use `lintDebug --rerun-tasks` after changing them.
- Emulator microphone is virtual silence: you can validate UI/Service/DB/protocol handshake there, but speech/translation quality needs a real device and real API key.

## Docs pipeline

Source of truth is `docs/*.md`; `README.md` holds protocol findings. If you edit docs:

```powershell
node tools/build-online.mjs                                      # re-renders Mermaid -> docs-online/ (needs Node + Edge/Chrome + npx)
powershell -NoProfile -ExecutionPolicy Bypass -File site\build.ps1  # rebuilds site/index.html
```

- New doc files must be added to `site/docs.json` (`id`/`file`/`title`).
- Keep `site/build.ps1` pure ASCII; Chinese titles/file names belong in UTF-8 `docs.json` (Windows PowerShell 5.1 encoding quirk).

## Architecture you must respect

- `LiveTranslateClient` (`LiveTranslateClient.kt`) is protocol codec only: URL, `session.update`, audio/image append, `session.finish`, event parsing. It must not touch DB, UI, or reconnect logic. Read its comments before editing.
- `service/TranslateManager` is a process-wide singleton and true session owner: holds client, mic, player, WAV writer, DB, reconnection, switching, and exposes `StateFlow<UiState>` / `StateFlow<List<SegmentUi>>`. UI only observes.
- `service/TranslateService` is only the foreground-service/lifecycle container. `SessionViewModel` is a thin proxy; `stop()` intentionally avoids `viewModelScope` so rotation/activity death does not kill a session.
- Threading: mic thread only calls `sendAudio` (silently drops when disconnected); WebSocket callbacks post to main thread; disk writes use a single-thread executor; CameraX analysis thread only calls `sendImage`.
- Data: SQLite tables `sessions` and `segments` with cascading delete (`data/SessionStore`), two WAV tracks `<ts>_mic.wav` (16 kHz) and `<ts>_translated.wav` (24 kHz) under `getExternalFilesDir()/recordings/`. `start_ms/end_ms` are native-track times (prefer server `audio_start_ms`/`audio_end_ms`); `audio_start_ms/audio_end_ms` are translated-track offsets computed from downlink bytes (`TRANSLATED_BYTES_PER_MS = 48`). DB upgrades use in-place `ALTER TABLE` migrations; preserve history.

## Protocol hard constraints

Handshake order is strict: wait `session.created` → send `session.update` → wait `session.updated` → only then stream audio. End with `session.finish` and wait for `session.finished` before closing, or the server truncates pending translations.

1. Audio output requires explicit `voice` (default `Chelsie` is rejected with 400); voice is fixed to `Tina` — voice cloning was removed because it produced nothing in testing.
2. **Never send a second `session.update` after audio streaming starts** (server closes with `1007 session already started...`). Bilingual mode's `TranslateManager.switchDirection()` must finish the old session and reconnect; the flush gap stays in the native WAV but has no subtitles.
3. `sendAudio` must only send when `state == ACTIVE`, otherwise mic audio during finish/reconnect corrupts callbacks and kills the session.
4. Image assist requires `session.input_modalities = ["audio","video"]` in `session.update`, then `input_image_buffer.append` with Base64 JPEG, ≤2/s; this app does 1 fps, long edge ≤640, q60, rear camera, foreground-only. The setting takes effect on next connection.
5. Reconnect only on transport failure: backoff 1s/2s/4s, max 3 (`MAX_RECONNECT`), reusing the same session/WAVs; pass bytes already written to offset the new client's timeline. `freezeSegments()` freezes old subtitles before reconnect/direction switch so published list is `frozen + live`.

When editing `app/proguard-rules.pro`, keep the Tink (`com.google.crypto.tink.**`) and security-crypto keeps; stripping them crashes encrypted storage in release builds.

## Security / repo hygiene

- Never commit or log API keys or signing material: `keystore.properties`, `*.jks`, `*.keystore`, `*.pem` are gitignored (`release-key.*` files are present locally — do not stage them).
- API key is stored in `EncryptedSharedPreferences` (Keystore; legacy plaintext prefs auto-migrate and are cleared). Keystore unavailability falls back to plaintext; preserve that fallback behavior unless intentionally changing security design.
- Legal/compliance texts live in `app/src/main/assets/legal/` and `store-materials/`; `compliance/*` handles consent, about/legal screens, and local data wipe.
