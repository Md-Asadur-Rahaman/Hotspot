# Changelog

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
