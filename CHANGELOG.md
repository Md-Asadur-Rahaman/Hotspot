# Changelog

## 3.5.0 (versionCode 8)

- Added Messenger-style chat bubbles, circular profile avatars, swipe-to-reply previews, sender-name typing state, Seen eye indicator, and long-press multi-select deletion.
- Added in-chat audio/video playback using Media3.
- Added same-LAN WebRTC audio/video calls with queued SDP/ICE signaling over the local encrypted TCP session.
- Added call foreground-service permissions/types and a bounded call WakeLock.
- Improved file cleanup on message expiry and explicit deletion.
- Added Debug APK workflow and kept Release workflow manual-only.
- Full Android Gradle build and real-device two-phone tests remain pending.

## 3.3.0 (versionCode 6)

- Added a local custom photo avatar picker with a 5 MB limit, image validation, app-private storage, and downsampled display.
- Added Room outbox table and non-destructive migrations from database v2 to v4.
- Persist outgoing text events before socket send and retain them until a DELIVERED/SEEN receipt arrives.
- Queue retry-safe control events when a connection is unavailable; replay after a client or host connection is established.
- Make replayed text events idempotent so duplicate frames do not resurrect deleted messages or regress a seen state.
- Add exponential-backoff reconnect and saved-peer NSD discovery while the app process is alive.
- Added codec tests for delivery receipts and profile events.
- Retained Android 9 (API 28) minimum support and the existing feature modules.

## Known limitations

- No authenticated first-contact key exchange / QR fingerprint pinning yet.
- No database-at-rest encryption.
- File transfers are not queued while offline.
- A foreground service does not yet own the TCP listener; reconnect after process death is not guaranteed.
- Custom photo avatars are local-only; peers still receive the emoji avatar in profile events.
- Full Gradle build, lint, unit-test execution, and two-device validation remain pending because this build environment cannot resolve the Gradle distribution host.


## 3.4.0
- Synced bounded custom profile-photo avatars to saved contacts.
- Added Room schema migration for peer avatar paths.
- Removed destructive database migration fallback to protect existing local data.
- Added profile-photo protocol round-trip and oversized-payload tests.
- Added app-resume re-lock behavior when chat lock is enabled.

## Hotspot chat/media/calling update

- Added compact sender/receiver chat bubbles, profile avatars, swipe reply previews, multi-message selection and deletion, named typing state, and a Seen eye indicator.
- Added in-chat Media3 audio/video playback.
- Added local WebRTC audio/video calling with SDP/ICE signaling over the existing encrypted TCP transport.
- Added active-call foreground service and a time-bounded partial WakeLock; microphone/camera foreground-service permissions and types are declared.
- Improved message expiry cleanup so expired attachment files are removed with their database rows; explicit message deletion now removes referenced local media files as well.
- Added codec unit tests for named typing and WebRTC offer messages.
- Added a Debug-only GitHub Actions workflow that requires no release signing secrets; release automation is manual-only to avoid duplicate push builds.

Validation note: XML and YAML parsing and Kotlin parser-level checks were run in the editing environment. A full Android Gradle build and two-device runtime test were not run because the Gradle distribution host could not be resolved from this environment.
