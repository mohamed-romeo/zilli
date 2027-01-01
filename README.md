# Zilli (Dhilli)

An Android app that lets a person who cannot use their hands make spoken requests by **looking** at large tiles on a screen. The camera tracks where the person is looking, a tile fills up while the gaze stays on it, and the request is spoken out loud in Arabic.

Zilli is built for people with severe motor impairment — mainly cervical spinal-cord injury (quadriplegia), and also ALS, some forms of cerebral palsy, muscular dystrophy and some strokes with preserved vision.

**Status: research prototype.** It is not a medical device, not an emergency system, and it has never been tested with a patient. Everything in it was developed and measured on the developer's own phone and a 10" tablet. See [Honest limitations](#known-limitations) before reading the rest.

---

## Screenshots

![The communication board - still from the project film](docs/screenshots/board.png)

![Calibration - still from the project film](docs/screenshots/calibration.png)

*Both pictures are stills from the project film, not captures of the app running on a device. The app is an Android build with no public demo, so there is no live screenshot of it here.*

`Root.kt` holds the whole navigation: splash, onboarding, camera permission, home, calibration, calibration test, communication board, history, settings, phrases, more, alternate request, help, about, caregiver.

The board is the screen that matters: one status line, six large tiles kept away from the screen edges (the edges are where gaze error is worst), and one bottom row of controls (emergency, repeat, quick fix, more).

---

## What it does

- **A communication board** of six large tiles (thirst, tired, need help, change my position, call someone, I'm fine). Looking at one for the dwell time speaks it through the phone's Arabic text-to-speech.
- **Categories of phrases** that the user or a caregiver can edit (add, delete, enable), plus an **alternate request** path and an **emergency (SOS)** tile that sounds a loud alarm and notifies a caregiver.
- **Repeat** (speak the last phrase again) and **Quick fix** (re-calibrate the mapping in about 7 seconds after the phone or the person moved).
- **History** of everything that was requested, with a "most requested" list and search.
- **Caregiver alerts** to a small web page (patient code, alert type, device name only).
- **Settings**: dwell time, grace time, confirm step, haptics, speech rate and pitch, grid columns, dark theme, smoothing, gesture mode, lost-face alarm, repositioning reminder, alerts on/off, calibration reset.

The whole interface is Arabic and right-to-left, because that is the language the person using it speaks.

---

## Stack

One path, no parallel filters: **camera frame → face/iris landmarks → feature vector → per-user regression → screen point → smoothing → dwell selection**.

1. **Frames.** Either the phone's front camera (CameraX, `ImageAnalysis`, keep-only-latest on a single analysis thread) or an **external USB UVC webcam** for a fixed rig. USB frames arrive as NV21 and are converted to ARGB with integer maths. Frames live in memory only.
2. **Landmarks.** MediaPipe Tasks Vision `FaceLandmarker` 0.10.14, with the `face_landmarker.task` model bundled in `assets/`, so it runs offline. GPU delegate with CPU fallback, `RunningMode.VIDEO`, explicit 0.5 detection/presence/tracking confidence.
3. **Features.** A 48-value vector per frame: iris position ratios inside the eye, eye aspect ratio, nose position, face width, MediaPipe's eye-look blendshapes and the face-transformation matrix entries (yaw, pitch, roll, and a roll-invariant vertical iris measure).
4. **Mapping.** A per-user **ridge regression** over z-scored features, then an affine stretch **anchored at the measured centre look** (`GazeModel.predict` = screen centre + gain × (raw − p0)). Because the map is anchored on the centre, stretching it to reach the screen edges cannot move the centre.
5. **Smoothing.** One Euro filter by default (a Kalman filter is kept as an option), plus an optional moving average. Frames where the eyes are blinking (eye aspect ratio below 0.16) hold the last point and are excluded from calibration.
6. **Selection.** `DwellSelector` requires the gaze to stay on one target for the dwell time (default 1 s, configurable up to several seconds), with a 350 ms grace period and a 2.5 s cooldown after a selection so a request cannot fire twice. `TargetHysteresis` makes a different tile take over only after 250 ms on it, so jitter across a tile border does not restart the timer.
7. **Output.** Android `TextToSpeech`, preferring `ar-EG`, then `ar`, then `ar-SA`, with a clear message when no Arabic voice is installed.

**Drift handling.** The engine knows the face position, head angle and phone tilt that were valid at calibration time. If the face moves, the head leaves the calibrated range, the phone tilts more than 5° from its calibration angle, or the gyroscope reports motion, the gaze point is held and the app asks for a quick fix instead of guessing.

---

## How to run it

```
JDK 17
Android Gradle Plugin 8.5.2, Kotlin 1.9.24, KSP 1.9.24-1.0.20
compileSdk / targetSdk 34, minSdk 26
Gradle 8.7 (no wrapper is committed — use a local Gradle 8.7)
ABIs: arm64-v8a, armeabi-v7a
```

```bash
gradle :app:assembleRelease        # signed release APK
gradle :app:testDebugUnitTest      # unit tests
```

Signing is read from `~/keys/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). **No signing key and no keystore password is in this repository** — without that file the release build comes out unsigned.

### Signing, in full

The release build reads `~/keys/keystore.properties` with four keys: `storeFile`,
`storePassword`, `keyAlias`, `keyPassword`. If the file is absent the release variant is
simply left unsigned — nothing in the repository depends on it. The signing key is not in
this repository and never was: it lives in a private folder on the owner's Drive, and
losing it would block updates to the installed app, because Android refuses an APK signed
by a different key.

### What the tests actually check

`app/src/test/java/app/zilli/CoreTest.kt` (14 tests) covers the maths and the selection
logic with no Android dependency: the regression recovers a known mapping and round-trips
through serialisation, a centre look lands on the centre after anchoring, held-out error
stays small, the vertical iris measure is invariant to head roll, a fit with too few
samples is refused, the smoother reduces noise, the dwell selector respects time, grace,
reliability and cooldown, the eye-aspect ratio separates open from closed eyes, hit-testing
picks the tile under the gaze and is not mirrored, and every calibration point falls inside
the screen. `BenchTest.kt` (5 tests) runs a synthetic head and phone against the model:
head tilt, phone movement detected from the motion sensor, model error with and without the
quick fix, and hysteresis across a tile border.

They are JVM tests, not instrumented tests: they run on a laptop with
`gradle :app:testDebugUnitTest` and never touch a camera.

### Tests

19 JVM unit tests, no device needed: the regression fit recovers a known mapping and serialises/parses, the centre look lands on the centre after anchoring, held-out error stays small, the vertical iris measure is roll-invariant, the fit refuses too few samples, the smoother reduces noise, dwell timing/grace/reliability/cooldown, eye-aspect-ratio open vs closed, hit-testing picks the tile under the gaze (and is not mirrored), every calibration point lands inside the screen; plus a synthetic benchmark for head tilt, phone movement detected from the motion sensor, model error with and without quick fix, and hysteresis across a tile border.

---

## Known limitations

- **No patient has ever used this.** No clinical validation, no user study, no safety review. It is not a medical device and must not be relied on for emergencies.
- **Accuracy numbers come from the developer alone.** On his phone, the app's own accuracy check reported about 9–11% of screen width (roughly 0.7 cm) in the 0.2.x builds. The 0.3.0 centre anchoring has not been measured yet.
- Right-edge accuracy when looking down is still unsolved.
- 32-bit tablet builds may drop to about 8–10 fps.
- Caregiver alerts need internet and are best effort; there is no acknowledgement flow yet.
- Arabic speech depends on a voice being installed on the phone.
- Only visible light is supported; the planned infrared rig (NoIR camera plus IR lamps) is not built or validated, and IR safety has to be measured before anyone puts emitters near a person's eyes.

---

## Calibration

Calibration is what makes a generic face model usable for one person on one screen.

- **Head-sway step:** the eyes stay on a single dot while the head turns and nods, so the model can separate iris movement caused by the eyes from iris movement caused by the head.
- **Grid:** 9, 25 or 49 points in serpentine order, with a settle time and a sampling window per point, blink frames excluded, and a fit rejected when its cross-validated error is too large.
- **Centre anchoring:** after the fit, the app measures where a look at the exact centre of the screen actually lands and re-anchors the map there. This fixed a real bug where the dot sat off-centre when the person looked straight ahead.
- **Accuracy check:** five still targets and three head-turned targets, reported as median / mean / worst error **as a percentage of screen width**, saved with the calibration.
- **Quick fix:** five dots, about 7 seconds, applies a shift to the existing map instead of a full recalibration.

The model is stored as a compact string (feature means and deviations, two weight vectors, centre anchor, gain, head pose baseline) — no images and no video are ever saved.

---

## Caregiver alerts

Alerts go to a **separate Supabase project** (nothing shared with any other app). The phone only inserts rows (`Cloud.kt`); the caregiver page at `zilli-caregiver.pages.dev` reads them through a restricted database function using a patient code (`ZILLI-XXXXXX`) generated once on the phone. An alert contains the patient code, the alert type, a short message and the device model — **no photos, no video and no gaze data**. Everything is best effort: with no internet the local alarm still works and the failure is shown in Settings.

The key in `Cloud.kt` is a Supabase **publishable** key. It is meant to sit in a client (it ships inside the APK), and every table is behind row-level security.

---

## Data and privacy

- Camera frames are never written to disk. The diagnostics screen keeps one small bitmap in memory while it is open, and the diagnostic log is only shared when the user taps "send log".
- The local database (Room) stores the text of requests and the phrase list.
- Preferences store settings, the calibration model, the last accuracy result and the patient code.
- `allowBackup="false"` in the manifest.

---

## Repository layout

```
app/src/main/java/app/zilli/
  MainActivity.kt, ZilliApp.kt        entry point, manual dependency wiring
  core/EyeTracker.kt                  CameraX + MediaPipe Face Landmarker, 48-feature vector
  core/GazeMath.kt                    ridge regression fit, centre anchoring, filters, EAR
  core/GazeEngine.kt                  the one tracking path: frame → point → selection
  core/DwellSelector.kt               dwell, grace, cooldown, target hysteresis
  core/DeviceMotion.kt                accelerometer/gyroscope drift detection
  core/UvcCamera.kt, UvcBridge.java   external USB webcam input (NV21 → bitmap)
  core/Alarm.kt, Speaker.kt           alarm tones, Arabic TTS
  core/Cloud.kt                       caregiver alerts
  core/DiagLog.kt, CrashLog.kt        diagnostics and crash capture
  data/Db.kt, Prefs.kt                Room database, settings and calibration storage
  ui/                                 Compose screens: board, calibration, settings, history…
app/src/main/java/com/jiangdg/        vendored Java sources for the USB camera library
app/src/main/jniLibs/                 prebuilt native libraries for the USB camera
app/src/main/assets/face_landmarker.task
app/src/test/java/app/zilli/          unit tests
docs/                                 open-source licence review, build notes
```

---

## Design decisions and why

- **Native Kotlin + Jetpack Compose, not Flutter or React Native.** The app needs per-frame camera access, a MediaPipe task, USB host APIs and a native text-to-speech engine. A cross-platform runtime would add a bridge in the middle of the one loop that must be fast, and the UI is a handful of large tiles, which Compose handles without a web view.
- **A learned face/iris model plus a per-user calibration, not a trained gaze network.** Before writing the tracking code I reviewed the available options: L2CS-Net and pytorch-mpiigaze are research code that need PyTorch on the device, GazeML is unmaintained TensorFlow 1.x, EyeGestures is GPL-3.0 (incompatible with a closed app), WebGazer's licence is unclear and it is browser JavaScript, and the public gaze datasets (GazeCapture, MPIIGaze, ETH-XGaze) are research-only. There is no confirmed-permissive, ready-to-ship on-device gaze model for Android, so the shipped path is MediaPipe's Apache-2.0 face model plus a small per-user regression fitted on the phone. The review is in `docs/OPEN_SOURCE_AUDIT.md`.
- **Anchor the map on the measured centre look.** An earlier build anchored the mapping on the average of the calibration targets, which sits below the middle of the screen, so looking straight ahead put the dot off-centre. Measuring the centre look and using it as the map's zero point fixed that by construction.
- **Dwell, not blink-click.** A deliberate dwell with hysteresis and a cooldown is much harder to trigger by accident than a blink or a fixed gaze threshold, and it needs no second interaction.
- **Offline first.** The core loop — camera, model, mapping, selection, speech — has no network dependency at all. The cloud is used only for caregiver alerts, and its failure never blocks a request.
- **Support an external USB camera.** The target use is a fixed rig (camera and screen on a stand) rather than a phone held in front of the face, so the app can switch its input to a UVC webcam. Visible light only: the app never turns on any infrared emitter.
- **One engine.** `GazeEngine` is the only place that maps features to a screen point. An earlier version had two filters and a manual offset on top, which made calibration errors impossible to reason about.

---

## Third-party components

MediaPipe Tasks Vision 0.10.14 and the `face_landmarker.task` model (Apache-2.0), AndroidX CameraX, Compose, Room, Kotlin coroutines (Apache-2.0). The USB camera support vendors the Java sources and prebuilt native libraries of `com.github.jiangdongguo.AndroidUSBCamera` (libuvc, libusb, libjpeg-turbo, UAC) — check that project's licence and the native libraries' licences before redistributing this repository. There is no licence file in this repository; it is published as a portfolio record of the work.

### Project links

- Explainer film and the project page: https://zilli-video.pages.dev
- Source of this repository: 0.3.0 (`Zilli-source-0.3.0-v2.zip`, 9 December 2026)
- The signed build it matches: `Zilli-0.3.0-build2.apk`, same day

Two of the project's pages are no longer online: the browser demo (`zilli-demo.pages.dev`) and the caregiver page (`zilli-caregiver.pages.dev`) no longer resolve. Only the film page above is live, so a dead link is not a broken project.

Version 0.3.0 (versionCode 30), December 2026.
