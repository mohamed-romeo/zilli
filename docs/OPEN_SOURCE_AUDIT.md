# Open source audit

Inspected on Dec 2 2026 by cloning each repo (shallow) and reading the relevant source.

## Adopted as dependencies (binary libraries, not copied source)

| Library | License | Use |
|---|---|---|
| MediaPipe Tasks Vision 0.10.14 (com.google.mediapipe:tasks-vision) | Apache-2.0 | Face Landmarker, 478 landmarks incl. iris |
| face_landmarker.task model (storage.googleapis.com/mediapipe-models) | Apache-2.0 (MediaPipe) | Bundled in assets, runs offline |
| AndroidX CameraX 1.3.4, Compose BOM 2024.06.00, Room 2.6.1, Activity, Lifecycle | Apache-2.0 | Camera, UI, local DB |

## Studied from the master prompt's list

1. **google-ai-edge/mediapipe-samples** (Apache-2.0, last commit Dec 1 2026), face_landmarker/android. Read FaceLandmarkerHelper.kt. Same library and model we use. No source copied. Ideas compared: it flips the bitmap for the front camera (our regression is trained per user on unflipped frames so a flip is unnecessary), uses LIVE_STREAM mode (we use VIDEO mode synchronously on the analysis thread with keep-only-latest), and sets min detection/presence/tracking confidence (we now set these explicitly to 0.5, the same default). GPU delegate with CPU fallback: we already do this.
2. **EhsanulHaqueSiam/Gaze-Tracker-Android** (Flutter + Kotlin, last commit Jan 4 2026). README says MIT but the repo has no LICENSE file, so the license is unconfirmed. **No code copied.** Findings: its gaze is a fixed blend of iris position (20%) and head position (80%) rather than a learned regression; its blink detection is commented out in the source with a TODO saying the calculation is broken; it uses a Kalman filter for smoothing; settings include snap-to-button radius 120 px and dwell 1200 ms. Not reusable as is. Influence: we wrote our own blink detection (see below), kept our ridge regression (from the Zilli demo), kept exponential smoothing. Kalman filter and snap-to-button are possible later experiments, only worth doing after a real-device test.
3. **supabase-community/supabase-kt** (MIT, last commit Dec 1 2026). Cloned and license read. Not used yet: backend is phase 4 and on hold pending his decision. Will be used as a dependency (not copied) if he approves Supabase.

## Changed in the app because of this review

- Added blink detection (eye aspect ratio, threshold 0.16). During a blink the gaze point is held and blink frames are excluded from calibration. The threshold is a commonly cited value, not validated on this app, devices or users.
- Set MediaPipe confidence thresholds explicitly.
- Unit test for the blink ratio (synthetic landmarks only).

## v0.1.3 - search for a stronger gaze model (Dec 2 2026, second pass)

Goal after his v0.1.2 feedback ("not accurate at all", 9 points too few): find a ready-made, permissively licensed, on-device learned gaze model that runs on Android without a server.

| Project | License | Verdict |
|---|---|---|
| brownhci/WebGazer.js | NOASSERTION on GitHub (LICENSE file references GPLv3-style terms in places; unclear) | Not adopted: license risk plus it is browser JavaScript, not on-device Android |
| NIR-/EyeGestures (PolEye) | GPL-3.0 | Not adopted: copyleft incompatible with a closed app |
| L2CS-Net | MIT | Model and code are permissive, but it needs PyTorch; no maintained Android path, heavy weights, would blow the 25 MiB budget |
| GazeML | MIT | TensorFlow 1.x era, unmaintained, no Android export |
| hysts/pytorch_mpiigaze | MIT | PyTorch research code, MPIIGaze-trained; research-dataset terms and no mobile runtime |
| antoinelame/GazeTracking | MIT | Desktop OpenCV only, no iris landmarks, weaker than MediaPipe baseline we already have |
| louisarts/GazeTrack-Mobile-Eye-Tracking | MIT | A training pipeline, not a shipped model: needs the GazeCapture dataset (research-only terms) and our own GPU training run; no weights to ship |
| GazeCapture / MPIIGaze / ETH-XGaze datasets | research/non-commercial terms | Not usable to train a shippable commercial-style model |

Conclusion: there is no confirmed-permissive, ready-to-ship pretrained on-device gaze model for Android. The realistic strong option is a better per-user calibration on top of MediaPipe's learned outputs.

## What v0.1.3 does instead (all our own code, on MediaPipe Apache-2.0 outputs)

- 29 features per frame: iris horizontal, two vertical iris ratios, nose x/y, face width (head-pose compensation signals), 8 eye-look blendshapes, 15 face-transformation-matrix entries. Blendshapes and the face transform are outputs of MediaPipe's learned model (Apache-2.0), enabled via outputFaceBlendshapes and outputFacialTransformationMatrixes.
- Ridge regression over z-scored features with optional quadratic terms; linear vs quadratic and the ridge lambda are chosen by leave-one-point-out cross-validation at the end of calibration.
- Two calibration modes: full 25-point (5x5 serpentine, kept as the accuracy mode) and quick 9-point. 650 ms settle + 1100 ms sampling per point, blink frames excluded, needs 75% good points, rejects a fit whose CV error exceeds 30% of screen width.
- In-app accuracy check: after fitting, 5 new targets appear; the median of the smoothed gaze during each target is compared with the target position and reported as percent of screen width (median / mean / worst) with a verdict. Thresholds for the verdict wording (8% / 15%) are my own chosen values, not a clinical standard.
- Kalman filter replaces exponential smoothing for on-screen gaze; sticky targets and snap-to-nearest (within 4% of the screen's smaller side, my constant) reduce the effect of residual jitter.
- Everything still runs offline on-device; no network, no server.

## Honesty notes

- No real-device accuracy number exists yet. The in-app check produces the first real measurement on his phone.
- Quadratic regression on ~25 samples risks overfitting; cross-validation is the guard, and the app refuses to save a fit that fails it.
