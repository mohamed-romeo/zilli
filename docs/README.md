> Historical build note for v0.1.3 (2 December 2026). The current overview, architecture and build steps are in [`../README.md`](../README.md).

# Zilli (Dhilli) Android, v0.1.3

Build: JDK 17, Android SDK 34, Gradle 8.7, `gradle :app:assembleRelease` (signed, arm64-v8a + armeabi-v7a, ~22 MB). Tests: `gradle :app:testDebugUnitTest` (8 unit tests: regression, blink, smoothing, calibration).
Install: allow installs from this source on the phone, open the APK. Distributed via the user's private Google Drive folder only.

v0.1.3 (Dec 2 2026): stronger gaze pipeline. 29 features per frame (iris, vertical iris ratios, head-pose signals, MediaPipe eye-look blendshapes and face transform), ridge regression with cross-validation, 25-point calibration (quick 9-point kept), Kalman smoothing, snap-to-target, in-app accuracy check that reports measured error in percent of screen width. New UI per the approved Sawaed-style web design (Cairo font, cream background, six colored tiles, orange ring cursor).

Known limits: gaze accuracy still untested on real devices and users; the in-app accuracy check is the first real measurement. Verdict thresholds (8%/15%) are chosen, not clinical. No caregiver, push, reminders or suggestions yet (phase 4 on hold). No clinical results. Not a medical device or emergency system.
Structure: single module, packages core (gaze math, tracker, dwell, TTS), data (Room, prefs), ui (Compose screens). Manual dependency wiring, not Hilt. No R8 (sandbox constraint). See docs/OPEN_SOURCE_AUDIT.md for license review.
