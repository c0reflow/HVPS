# HVPS Android Hybrid Positioning Integration Specification

Reference implementation: `backend/positioning/visual_odometry.py` and `backend/positioning/hybrid_engine.py`.

## 1. OpenCV Initialization
- Bundle OpenCV Android SDK (4.x+) or `org.opencv:opencv` AAR.
- Call `OpenCVLoader.initLocal()` once in `Application.onCreate()` before invoking `MonocularVO`.

## 2. CameraX Frame Processing
- Use `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST` and `OUTPUT_IMAGE_FORMAT_YUV_420_888`.
- Extract only the Y-plane (`planes[0].buffer`) as a single-channel `Mat(height, width, CvType.CV_8UC1)` — zero color conversion overhead.
- Downscale to `<= 640x480` if larger; throttle VO to 10–15 Hz on low-end devices.

## 3. Sensor Inputs & Timestamp Synchronization
- Use `SystemClock.elapsedRealtimeNanos() / 1_000_000` (monotonic ms) for all sensor and VO timestamps. Reject non-monotonic events.
- `TYPE_STEP_DETECTOR`: triggers `onImuStep(headingDeg, stepLengthM = 0.7f, accelMag, gyroZ, tsMs)`.
- `TYPE_ROTATION_VECTOR`: compute true-north heading (apply `GeomagneticField` declination when GPS is available).
- `TYPE_GYROSCOPE`: `values[2]` (rad/s around Z) for complementary heading prediction (`0.9 * gyro + 0.1 * compass`).
- `TYPE_ACCELEROMETER`: magnitude `sqrt(x^2 + y^2 + z^2)` for stationary detection (`|mag - 9.81| < 0.35`).

## 4. Threading Model
- Run `MonocularVO.processFrame()` on a dedicated single-thread `ExecutorService`.
- Guard `HybridPositioningEngine` state with a lightweight lock or single-actor coroutine/executor; emit `PositionEstimate` to UI via `StateFlow`.

## 5. Coordinate Transformations
- Local tangent plane approximation:
  - `dLat = northMeters / 111320.0`
  - `dLon = eastMeters / (111320.0 * cos(toRadians(lat)))`

## 6. Known Limitations
- **Monocular scale ambiguity**: `MonocularVO` outputs unit-norm translation (`scaleKnown = false`). Never use unscaled VO translation as metric displacement; use step-based dead reckoning for metric distance and VO for rotation/motion-quality/tracking-loss detection.
- **Step length**: `0.7 m` is an assumption; uncertainty grows by `0.15 * stepLengthM` per step until re-anchored by `POST /v1/localize`.
