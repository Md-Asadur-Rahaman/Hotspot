# Hotspot — Offline Local Messenger (Android)

Hotspot is a native Kotlin / Jetpack Compose Android project for direct messaging between Android devices on the same Wi-Fi network or phone hotspot. It does not use a cloud messaging account. Version 3.4.0 adds a locally stored photo avatar and a persistent text/event outbox; it remains an engineering prototype until CI and two-device testing pass.

## Project structure

```text
Hotspot/
├── .github/workflows/build_signed_apk.yml
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/example/hotspot/
│   │   ├── MainActivity.kt
│   │   ├── data/          # Room entities/DAO, DataStore preferences, expiry worker
│   │   ├── media/         # QR pairing/scanning, CameraX capture, voice, file receiver
│   │   ├── networking/    # TCP host/client, NSD discovery, event protocol, alerts
│   │   └── security/      # AES-GCM, RSA-OAEP, biometric and PBKDF2 PIN helper
│   └── res/               # adaptive vector icon, theme and FileProvider paths
├── app/build.gradle.kts
├── build.gradle.kts
├── gradle.properties
└── settings.gradle.kts
```

## Implemented in this source tree

- Material 3 Compose app with Connect, Chat, Profile, Privacy and Camera tabs; light/dark theme.
- Profile username and emoji avatar settings persisted in DataStore; optional custom photo avatar is copied to app-private storage and restored after restart.
- Local TCP host/client transport, replacement connections after a host-side disconnect, NSD/mDNS peer discovery, and exponential-backoff reconnect with saved-peer discovery while the app process is alive.
- AES-256-GCM encrypted message frames and RSA-3072 / RSA-OAEP session-key wrapping.
- Room persistence for peers and messages, including status, reply, reaction, expiry, deletion and received-file path. Versioned 2→3→4→5 migrations add a durable outgoing event queue and saved peer photo-avatar paths; text messages remain queued until the peer returns a DELIVERED/SEEN receipt, while retry-safe control events are removed after socket write.
- QR pairing-code generation and CameraX + ML Kit QR scanning.
- Text messaging, reply selection, emoji reactions, typing state, delivered/seen receipts, multi-select delete-for-me/delete-for-everyone.
- Auto-delete timers (10 seconds, 1 minute, 1 hour) and delete-after-read for text messages when both peers are connected.
- CameraX photo capture, AAC voice-note recording, and file sharing for arbitrary document/media types up to 200 MB per transfer. The receiver validates sequence, size and SHA-256 digest; data travels inside the AES-GCM protected TCP channel.
- Biometric/device-credential prompt and PBKDF2-HMAC-SHA256 PIN verifier with retry lockout.
- Foreground notification anchor, optional sound/vibration connection cues, and GitHub Actions release lint/unit-test/build/artifact workflow.

## Important limitations — read before distributing

This is **not yet a complete or security-audited messenger**. In particular:

1. The current RSA key exchange is not authenticated. An active man-in-the-middle on the same network could substitute public keys. Do not use this prototype for highly sensitive conversations. A production release needs persistent device identities, QR/fingerprint verification, and a reviewed authenticated key exchange.
2. Auto-reconnect uses exponential backoff and saved-peer NSD discovery while the app process is alive. The foreground service currently maintains an ongoing notification; it does not own the TCP sockets or guarantee reconnect after Android kills the app process.
3. NSD discovery depends on the router/hotspot allowing client-to-client traffic. Some phone hotspots isolate clients. Manual IP and QR pairing are fallbacks.
4. The outbox retries text messages until a DELIVERED/SEEN receipt and retries control events after reconnect. It is not a full transactional acknowledgement protocol for every event: delete/reaction/profile controls can still be lost if the peer accepts a socket write and then fails before persisting the event. Large file transfers require an active connection and are not queued offline. TTL cleanup runs locally on both devices using the shared expiry timestamp, but OS scheduling is not exact to the second.
5. Custom photo avatars are compressed, size-limited, transferred in profile events, and saved to the peer contact record; this feature has protocol tests but still needs real-device interoperability testing. Received attachments are saved locally and can be opened, but media playback/gallery management is not a full messenger-grade media browser.
6. Room message records and queued event JSON are stored in the app's private database without database-level encryption. The app lock is a UI lock, not encryption at rest.
7. No two-device hardware test or Android Gradle build has been performed in this environment. CI must complete successfully and the app must be tested on at least two real phones before calling it release-ready.

## Build requirements

- Android Studio with JDK 17
- Android SDK Platform 36 and Build Tools 36.0.0
- Android Gradle Plugin 8.9.1 and Gradle 8.11.1 (the included `gradlew` launcher uses the pinned installed Gradle or downloads that exact version)
- **Android 9 / API 28 or newer**. The app is compiled and targeted against API 36. Android 9 (API 28) is the minimum. Newer Android versions are expected to support the API 28+ runtime surface, but each new Android release still requires compatibility testing; no future OS version can be guaranteed without testing.

Open the project folder in Android Studio and allow Gradle sync. For local build:

```bash
./gradlew :app:lintRelease :app:testReleaseUnitTest :app:assembleRelease
```

The APK, when the build succeeds, is written to:

```text
app/build/outputs/apk/release/app-release.apk
```

## Stable release signing

Create a permanent keystore locally and keep it private. Never commit the `.jks` file:

```bash
keytool -genkeypair -v -keystore hotspot-release.jks -alias hotspot -keyalg RSA -keysize 3072 -validity 10000
base64 -w 0 hotspot-release.jks
```

In GitHub → Settings → Secrets and variables → Actions, add:

- `ANDROID_KEYSTORE_BASE64` — base64 output of the keystore
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS` — for example `hotspot`
- `KEY_PASSWORD`

The workflow creates a temporary signing key if these secrets are absent, so CI can still produce a test APK. A temporary key is not suitable for updates: APKs signed with a different key cannot update an already-installed release. Configure the four secrets before distributing the app.

## GitHub setup

Create an empty GitHub repository, then run these commands from the project directory:

```bash
git init
git add .
git commit -m "Build Hotspot Android app"
git branch -M main
git remote add origin https://github.com/USERNAME/REPOSITORY.git
git push -u origin main
```

Open **Actions**. The workflow runs on pushes to `main`/`master`, pull requests and manual dispatch. After a successful run, download the `Hotspot-signed-release-apk` artifact.

## Android compatibility policy

- `minSdk = 28` keeps Android 9 as the oldest supported release.
- `compileSdk = 36` and `targetSdk = 36` use the stable Android 16 SDK baseline. Android 17 is API 37; Android 18 is currently API 38 Beta.
- API 36-targeted apps can run on later Android releases, but newer target-level behavior is not enabled. Upgrade the Android Gradle Plugin, Gradle, Kotlin plugin and SDK as a tested set before targeting a newer major release. No app can promise compatibility with every future OS version without rebuilding and testing against those releases.

## Network notes

Both phones must be connected to the same Wi-Fi/hotspot and must allow local network traffic. If one phone cannot reach the other, disable hotspot client isolation if the device exposes that setting, verify both devices are on the same subnet, and use the host phone's actual local IPv4 address. The app cannot bypass router-level client isolation.


## v3.4.0 updates

- Added compact JPEG profile-photo synchronization (256×256, bounded payload) and saved-contact avatar display.
- Added Room 4→5 migration for saved peer avatar paths.
- Removed destructive Room migration fallback from both app and expiry worker so existing messages/contacts are not silently erased during an unsupported schema upgrade.
- Added protocol round-trip and size-limit tests for profile photos.
- Re-locks the app when it returns from the background if chat lock is enabled.

## Security and runtime limitations

- The transport currently encrypts each TCP session with AES-256-GCM and RSA-OAEP key wrapping, but the exchanged RSA public key is not authenticated or pinned. This is not fully authenticated end-to-end encryption and is vulnerable to a first-connection man-in-the-middle attack. Do not use it for highly sensitive communication until identity verification/fingerprints are implemented and tested.
- The foreground service currently provides a notification anchor; the TCP listener and active socket are still owned by the Activity. Therefore, reconnect while the app process is killed is not guaranteed.
- Offline text and protocol events are stored in a local outbox and retried when a connection is established. Large file transfers are not yet durably queued while offline.
- Build and real-device tests must run in GitHub Actions/Android Studio; this environment cannot download Gradle because DNS/network access is unavailable.
