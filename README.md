# LookAlike Lens

"You look just like…" Find out how much, feature by feature.

LookAlike Lens is an Android app that compares two or more photos and tells you how alike the faces are. It gives an overall percentage and a breakdown by eyes, eyebrows, nose, lips, face shape, jawline, skin tone and eye colour. Everything runs on the phone. The app has no internet permission, so photos never leave the device.

**[Download the latest APK](https://github.com/er-shrey/LookAlike-Lens/releases/latest)**: `LookAlikeLens-x.y.z-arm64.apk` works on nearly every phone. Use the `armv7` file only on an older 32-bit phone. Requires Android 10 or newer.

<p>
  <img src="docs/screenshots/1-home.jpg" width="240" alt="Home screen with the five modes">
  <img src="docs/screenshots/2-face-match.jpg" width="240" alt="Face match: 93% between the Kelly twins, with a split view">
  <img src="docs/screenshots/3-features.jpg" width="240" alt="Feature-by-feature breakdown">
</p>
<p>
  <img src="docs/screenshots/4-parents.jpg" width="240" alt="Who do I look like: a child compared against two people">
  <img src="docs/screenshots/5-group.jpg" width="240" alt="Group match grid of every pair">
  <img src="docs/screenshots/6-body.jpg" width="240" alt="Body match with skeleton overlay">
</p>
<p>
  <img src="docs/screenshots/7-share-card.jpg" width="240" alt="Shareable result card">
</p>

## Modes

| Mode | What it does |
|---|---|
| **Face match** | Two faces → an overall % plus 8 features, with Split, Fade and Morph views of both faces lined up on top of each other. |
| **Who do I look like?** | A child against two parents → "62% Mum · 38% Dad" and which parent each feature comes from. |
| **Group match** | 3 to 5 people → a grid of every pair, the most alike pair, and a ranking. Tap any pair for its full breakdown. |
| **Then & now** | A childhood photo against a recent one of the same person. |
| **Body match** | Body proportions from full-length photos: shoulders against hips, leg and arm length, shoulder breadth, head and neck. Upper-body photos compare what is visible. |

Every result can be saved to `Pictures/LookAlike Lens` or shared as a card. When a photo has several people, the app asks which one to use. You can rename everyone.

## How it works

1. **Find the face.** [MediaPipe Face Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/face_landmarker) places 478 points on each face.
2. **Line faces up.** Eyes, nose tip and mouth corners are warped onto a shared template, so both faces sit on the same pixels. The overlay views use this too.
3. **Overall match.** A face-recognition model (InsightFace MobileFaceNet, `w600k_mbf`, run with ONNX Runtime) turns each face into 512 numbers. Their cosine similarity is mapped to a friendly percentage. The overall score is 85% this identity match and 15% the shape features.
4. **Feature breakdown.** Ratios measured from the landmarks (eye width and tilt, brow arch, nose width/length, lip fullness, face length, jaw width, chin) are compared against how much they usually differ between people. Skin tone and eye colour are compared in CIELAB colour space.
5. **Body.** [MediaPipe Pose Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker) finds 33 body points. Ratios between them are compared the same way.

Calibrated on public-domain NASA portraits: identical twins Mark and Scott Kelly score 87–96%, the same person in two photos 99%, and unrelated people 9–26%.

It is a fun estimate, not identity verification. Lighting, head angle, age and expression all move the numbers.

## Privacy

- No `INTERNET` permission (it is stripped from the merged manifest even if a library asks for it), no analytics, no accounts.
- Photos come in through the system Photo Picker, so the app only sees the photos you pick.
- Nothing is stored except result cards you choose to save.
- Only compare photos of people who are happy for you to do so.

## Build

Requirements: JDK 17+, Android SDK 36.

```bash
./gradlew :app:assembleRelease
```

The build writes one APK per CPU type to `app/build/outputs/apk/release/`: `arm64-v8a` (phones), `armeabi-v7a` (older 32-bit phones) and `x86_64` (emulators). Release builds are signed with the local debug key.

Unit tests:

```bash
./gradlew :app:testDebugUnitTest
```

`CalibrationTest` (instrumented) prints every pairwise score for photos you push to the app's `files/faces` folder. Use it to re-tune the scales in `MatchScale` and `FaceTraits`.

## Project layout

```
app/src/main/java/com/shrey/lookalike/
  ml/FaceEngine.kt    MediaPipe + ONNX Runtime wrappers, face alignment, embeddings
  ml/FaceTraits.kt    landmark measurements, feature scores, colour, % scale
  ml/BodyTraits.kt    pose ratios and body scores
  ml/Align.kt         least-squares similarity transform
  AppViewModel.kt     modes, slots, comparison results
  ui/                 Compose screens, overlay/morph view, share card
app/src/main/assets/  face_landmarker.task, pose_landmarker_lite.task, w600k_mbf.onnx
```

## Credits and licences

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The face-recognition model is licensed by InsightFace for **non-commercial use only**, so LookAlike Lens is shared for free.

Screenshots use public-domain NASA portraits of astronauts Mark Kelly, Scott Kelly, Sunita Williams, Peggy Whitson and Jeffrey Williams (Wikimedia Commons). They are not part of the app.
