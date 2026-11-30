# MonoLens Pro Native

Native Android monochrome camera application built with **Kotlin**, **Jetpack Compose**, **Camera2 API**, **OpenGL ES 3.0**, and **NDK C++20 + Vulkan Compute** — zero WebView, zero Capacitor bridge, and zero MJPEG streaming overhead.

> **Side-by-side installation:** Configured with `applicationId = "com.monolens.nativepro"`, allowing installation alongside the Capacitor build (`com.monolens.pro`) without conflicts.

---

## Core Architecture & Features

### 1. Camera2 Multi-Lens Engine (`Camera2Controller.kt`)
- **Zero-Copy GPU Viewfinder:** Streams directly into a `SurfaceTexture` (`GL_TEXTURE_EXTERNAL_OES`) at native frame rate with automatic orientation and front-camera mirroring compensation derived from `SurfaceTexture.getTransformMatrix()` (`SENSOR_ORIENTATION` + display rotation inspection).
- **Autofocus, Manual Focus & Visual Track Focus (`VisualObjectTracker.kt`, `FocusReticleOverlay.kt`):**
  - Supports **AF-C** (`CONTROL_AF_MODE_CONTINUOUS_PICTURE`), **AF-S** (`CONTROL_AF_MODE_AUTO`), and **MF** (`LENS_FOCUS_DISTANCE` in diopters).
  - **Tap-to-Focus + Real-Time Tracking:** Tapping the viewfinder triggers an active `CONTROL_AF_TRIGGER_START` scan synchronized via `CaptureCallback.onCaptureStarted` (`frameNumber` tracking), refreshes the `160×120` Y-plane mean-normalized SAD template once sharp focus locks, and continuously updates `CONTROL_AF_REGIONS` and `CONTROL_AE_REGIONS` as the subject moves. Tapping inside the active reticle (~7% radius) unlocks back to full-frame AF-C.
  - **Capture Stability & Convergence:** Enables `LENS_OPTICAL_STABILIZATION_MODE_ON` when supported, sets bounded preview `CONTROL_AE_TARGET_FPS_RANGE` (`<= 30 fps`), and runs AF/AE convergence (`CONTROL_AF_TRIGGER_START` + `CONTROL_AE_PRECAPTURE_TRIGGER_START`) prior to still capture (`SENSOR_MAX`, `STREAM_4K`, and `FAST`).
- **Logarithmic Zoom Dial & 35mm Equivalent Focal Readout (`LogarithmicZoomBar.kt`):**
  - **Logarithmic Sliding Ruler:** Relative horizontal drag (`pxPerOctave`) with zero jump-on-touch, magnetic detents at key focal stops, and throttled haptic ticks (`VibrationEffect.EFFECT_TICK`).
  - **Hardware-Adaptive Presets:** Dynamically exposes optical and in-sensor crop stops based on device capabilities — e.g. `0.7× · 1× · 2×` on standard dual-lens devices (`2×` 48mm central sensor crop), or `0.5× · 1× · 2× · 5× · 10×` on devices reporting a physical periscope telephoto lens.
  - **35mm Focal Equivalence & Digital Zone Indicator:** Computes base 35mm equivalent focal length from `SENSOR_INFO_PHYSICAL_SIZE` and `LENS_INFO_AVAILABLE_FOCAL_LENGTHS` (tapping the readout switches the ruler scale between `×` and `mm`; double-tapping resets to `1×`), displays a `DIG` badge beyond clean optical/in-sensor-crop boundaries, and extends zoom in the GL shader beyond `CONTROL_ZOOM_RATIO_RANGE.upper`.
- **Exposure, Telemetry, AE-L, ETTR & RAW Bayer Output:**
  - **Auto AE** with **EV compensation** (`±2.0 EV` mapped to `CONTROL_AE_COMPENSATION_STEP`), **Manual** shutter speed (`SENSOR_EXPOSURE_TIME`) + **ISO** (`SENSOR_SENSITIVITY`), and **live metering telemetry** (`shutter · ISO · f/aperture`) displayed directly in the HUD.
  - **ETTR (Expose To The Right):** Toggleable Auto-AE highlight protection (`ETTR` pill in sub-HUD & Quick Settings) that evaluates live Y-plane p99 and raw clipping ratio to dynamically trim EV (`-2.0 .. +1.0 EV`) before highlights clip, paired with a live red clipping dot warning.
  - **AE Lock (`AE-L`) & Long-Press AE/AF Lock:** Tap the `AE-L` pill in Auto mode to lock/unlock `CONTROL_AE_LOCK`, or long-press anywhere in the active viewfinder frame to lock both Focus and Exposure (`AF + AE-L`).
  - **Capture Modes:** `ZSL_RAW` (**ZSL RAW Ring Buffer** capturing up to 6 `RAW_SENSOR` frames at 0ms shutter lag paired by `SENSOR_TIMESTAMP` with `TotalCaptureResult` for deferred Gallery multi-frame fusion via `VulkanMfsrMergeEngine` or automatic fallback to `KotlinLinearBayerMergeEngine`), `SENSOR_MAX` (full-sensor JPEG), `STREAM_4K`, and `FAST` (instant GPU FBO snapshot), with optional simultaneous **B&W JPEG + Bayer `RAW_SENSOR` (`.dng`)** via `DngCreator`.

### 2. Vulkan Compute Hierarchical LK-R MFSR `1×/2×` Engine (`cpp/`, `VulkanMfsrEngine.kt`)
- **Zero-Copy `mmap()` & SPIR-V Compute Shaders:** Compiled at build time via NDK `glslc` into embedded SPIR-V C++ headers (`raw_to_luma`, `pyramid_down`, `lk_align`, `bayer_accum`, `bayer_resolve`, `mfsr_accum`, `mfsr_resolve`).
- **3-Level Coarse-to-Fine Optical Flow (`lk_align.comp`):** Computes Anscombe-compressed quad luma (`W/2 × H/2`), builds a 3-level box pyramid, and solves iterative 2×2 Hessian Lucas-Kanade alignment on `16×16` quad tiles (`32×32` RAW pixels) with 3×3 median coarse initialization and MAD-based ghost/motion confidence rejection.
- **Dual Output (`1×` Bayer `.dng` + `1×` 12.5 MP or `2×` 50 MP MFSR):**
  - Simultaneously runs sub-pixel same-CFA-subplane bilinear accumulation (`bayer_accum` / `bayer_resolve`) to produce a scene-referred linear 16-bit Bayer `.dng` matching `CameraCharacteristics` sensor dimensions.
  - Runs adaptive strip-based LK-R sub-pixel kernel splatting (`mfsr_accum` / `mfsr_resolve`, 9-tap at `1×` or 16-tap at `2×`) directly into `AndroidBitmap_lockPixels` with inline upright rotation and aspect-ratio crop — keeping peak VRAM/RAM bounded under ~220 MB even at 50 MP (`8160 × 6144`).
- **Safe Automatic Fallback:** Probes Vulkan compute queue capabilities off the main thread (`VulkanNativeBridge.nativeProbeDevice`); if Vulkan is unavailable or fails, `VulkanMfsrMergeEngine` falls back transparently to `KotlinLinearBayerMergeEngine`.

### 3. OpenGL ES 3.0 Monochrome Pipeline (`MonoShaders.kt`, `MonoGlRenderer.kt`, `OffscreenGpuProcessor.kt`)
- **6 Optical B&W Channel Filters:** Neutral, Yellow, Orange, Red, Green, and Blue channel mixing (`BwFilters.kt`).
- **16-bit Precision Tone LUT (`CurveMath.kt`):** Evaluates Fritsch-Carlson monotone cubic spline curves, Black/White Point, Gamma (Mid-tone), Contrast, Exposure Gain, and Output Levels into a `1024×1` `RGBA8`-packed 16-bit 1D LUT texture.
- **Classic Photographic Aspect Ratios (`4:3`, `3:2`, `1:1`, `16:9`, `65:24 XPAN`):** Renders an exact aspect-matched OpenGL ES `glViewport` with pure matte black masking outside the active frame, aligning grids, tap-to-focus coordinates, `FAST` FBO snapshots, and `OffscreenGpuProcessor` high-res crops 1:1.
- **Film Texture:** Radial optical vignette and deterministic luminance-weighted mid-tone grain.
- **Live GPU Assists:** Real-time Sobel **Focus Peaking** with smooth edge ramping, 5 selectable colors, and independent **Contrast Sensitivity** (`uPeakThreshold`, `10%–100%`) and **Highlight Visibility** (`uPeakAlpha`, `10%–100%`) sliders, plus highlight clipping **Zebras** (`>= 96.5%`).
- **50 MP FBO Export Parity:** Full-sensor stills, `2×` MFSR 50 MP outputs, and non-destructive gallery re-edits render on a `1×1` EGL Pbuffer backed by a `GL_TEXTURE_2D` FBO (validating `GL_MAX_TEXTURE_SIZE`), avoiding `EGL_MAX_PBUFFER_WIDTH` hardware caps while matching the live GLSL ES 3.0 shader and 16-bit LUT pipeline 1:1.

### 4. Jetpack Compose UI, Assists, Orientation & Native Gallery
- **Viewfinder Top HUD & Quick Settings Drawer (`QuickSettingsPanel.kt`, `CameraScreen.kt`):** Zero-scroll monochrome status bar (`Output · DNG`, `AF-C/AF-S`, `PEAK/Z`, active timer, Quick Settings trigger via tap or swipe-down gesture), sub-HUD row with collapsible Scope (`HIST` / `WAVE`), clickable `ETTR` pill with live EV trim, and live exposure telemetry + `AE-L` toggle, plus pull-down Quick Settings for Capture Mode (including **`1× (12MP) | 2× (50MP)` MFSR scale selector**, **ZSL Auto-Merge** toggle, and live Vulkan GPU device readout), Format (`JPG P&B` / `P&B + DNG`), Aspect Ratio (`4:3` / `3:2` / `1:1` / `16:9` / `XPAN`), Timer (`OFF/3s/10s`), Framing Grid (`OFF/3×3/4×4/PHI/DIAG`), Digital Level style & stroke weight, Scope mode (`OFF/HIST/WAVE`), **ETTR**, GPS Geotagging, **Auto-Export**, and `PT/EN` language.
- **Landscape Orientation Awareness & Hardware Volume Shutter (`LevelSensor.kt`, `MainActivity.kt`):** Tracks physical device orientation (`0°/90°/180°/270°`) via `OrientationEventListener` with hysteresis—without tearing down Camera2 or recreating the Activity—rotating HUD icons smoothly, orienting horizontal levels for eyes-level shooting, and writing upright JPEG/DNG/FAST outputs. Pressing **Volume Up** or **Volume Down** in the viewfinder triggers the shutter silently without invoking the system volume bar.
- **2-Axis Digital Horizon Level (`LevelSensor.kt`, `HorizontalLevelView.kt`):** Tracks both Roll and Pitch at `SENSOR_DELAY_GAME` with 3 selectable displays — **Classic Bar**, **Sony α** (circular ring with rotating Roll wings + floating Pitch bar), and **Hasselblad** (X2D-style dual spirit-level bubble tracks along the bottom & right margins of the active frame) — plus 3 selectable line weights (**Thin / Medium / Bold**), highlighting in emerald when level.
- **Collapsible Live Luma Scopes (`HistogramView.kt`):** 64-bin real-time **Luminance Histogram (`HIST`)** and 48×24 screen-oriented **Luma Waveform (`WAVE`)** with 25/50/75% IRE guides and red raw highlight-clipping column markers. Tap to collapse/expand, or long-press the scope widget to switch between `HIST` and `WAVE`.
- **Full EXIF Preservation, GPS Geotagging & Optional Auto-Export (`ExifHelper.kt`, `LocationHelper.kt`, `MediaExporter.kt`):** Writes full camera/optical EXIF tags (`Make`, `Model`, `Software`, `DateTimeOriginal`, `ISO`, `ExposureTime`, `FNumber`, `FocalLength`, `FocalLengthIn35mmFilm`, `ImageDescription`, `UserComment`, upright `ORIENTATION_NORMAL`) and **GPS coordinates** (`GPSLatitude`, `GPSLongitude`, `GPSAltitude`, `GPSTimeStamp`, plus Camera2 `JPEG_GPS_LOCATION` and `DngCreator.setLocation`) onto every captured JPEG, DNG, re-edited copy, and `MediaStore` export (`DATE_TAKEN`). When **Auto-Export** is enabled, every new capture is also copied immediately to `Pictures/MonoLensPro`.
- **Composition & Presets:** 4 framing grids (`3×3`, `4×4`, `Phi`, `Diagonals`), self-timer (`3s` / `10s`), built-in & custom Film Recipes persisted via `SharedPreferences`, and instant **EN / PT** localization (`AppStrings.kt`).
- **Native Gallery & Deferred ZSL Burst Queue (`GalleryScreen.kt`, `GalleryEditorSheet.kt`, `BurstPipeline.kt`):** Horizontal swipe (`HorizontalPager`) + pinch/pan image viewer, EXIF metadata sheet (ISO, shutter speed, focal length/aperture, GPS coordinates, and MFSR scale), non-destructive GPU re-editor saving edited copies with preserved EXIF/GPS, multi-select batch delete/export to `Pictures/MonoLensPro` (`B&W JPG`, `RAW/DNG`, or both), direct **Snapseed** handoff via `FileProvider`, and a **Deferred ZSL RAW Queue** (`PENDING -> PROCESSING -> READY`) with per-photo `1× (12MP) | 2× (50MP)` scale override or batch `"Process Queue"` multi-frame LK-R fusion (writing 12.5 MP / 50 MP B&W JPG + scene-referred merged 16-bit DNG and automatically reclaiming temporary `.raw` burst files).

---

## Project Structure

```text
MonoLensProNative/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew / gradlew.bat
├── gradle/
│   └── wrapper/
│       └── gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── cpp/
        │   ├── CMakeLists.txt
        │   ├── spv_to_header.cmake
        │   ├── vulkan_mfsr_engine.{h,cpp}
        │   ├── vulkan_mfsr_jni.cpp
        │   └── shaders/
        │       ├── raw_to_luma.comp
        │       ├── pyramid_down.comp
        │       ├── lk_align.comp
        │       ├── bayer_accum.comp
        │       ├── bayer_resolve.comp
        │       ├── mfsr_accum.comp
        │       └── mfsr_resolve.comp
        ├── res/
        │   ├── drawable/ic_launcher_mono.xml
        │   ├── values/{strings.xml, themes.xml}
        │   └── xml/file_paths.xml
        └── java/com/monolens/nativepro/
            ├── MainActivity.kt
            ├── camera/
            │   ├── Camera2Controller.kt
            │   ├── VisualObjectTracker.kt
            │   └── ZslRawRingBuffer.kt
            ├── data/
            │   ├── GalleryRepository.kt
            │   └── PrefsStore.kt
            ├── gpu/
            │   ├── MonoGlRenderer.kt
            │   ├── MonoShaders.kt
            │   └── OffscreenGpuProcessor.kt
            ├── i18n/
            │   └── AppStrings.kt
            ├── math/
            │   └── CurveMath.kt
            ├── media/
            │   ├── ExifHelper.kt
            │   └── MediaExporter.kt
            ├── model/
            │   ├── BwFilters.kt
            │   └── MonoModels.kt
            ├── raw/
            │   ├── BurstPipeline.kt
            │   └── VulkanMfsrEngine.kt
            ├── sensors/
            │   ├── LevelSensor.kt
            │   └── LocationHelper.kt
            ├── ui/
            │   ├── components/
            │   │   ├── CaptureModeSheet.kt
            │   │   ├── ControlsDrawer.kt
            │   │   ├── CurvesEditor.kt
            │   │   ├── FocusReticleOverlay.kt
            │   │   ├── FramingGridOverlay.kt
            │   │   ├── HistogramView.kt
            │   │   ├── HorizontalLevelView.kt
            │   │   ├── LogarithmicZoomBar.kt
            │   │   ├── PeakingPopover.kt
            │   │   └── QuickSettingsPanel.kt
            │   ├── screens/
            │   │   ├── CameraScreen.kt
            │   │   ├── GalleryEditorSheet.kt
            │   │   └── GalleryScreen.kt
            │   └── theme/
            │       └── Theme.kt
            └── viewmodel/
                └── MonoCameraViewModel.kt
```

---

## Technical Specifications & Dependencies

| Property | Value |
|---|---|
| `namespace` / `applicationId` | `com.monolens.nativepro` |
| `minSdk` | `26` (Android 8.0) |
| `compileSdk` / `targetSdk` | `34` (Android 14) |
| Java / JVM Target | `17` |
| Native C++ / GPU Compute | `C++20` + `CMake` + `Vulkan 1.0 Compute` (`glslc` SPIR-V) |
| Android Gradle Plugin (baseline) | `8.2.2` (compatible with newer local AGP versions, e.g. `8.13.x`) |
| Gradle Wrapper (baseline) | `8.2.1` (`gradle-8.2.1-all.zip`) |
| Kotlin | `1.9.24` (`kotlinCompilerExtensionVersion = 1.5.14`) |
| Jetpack Compose BOM | `2024.06.00` (`foundation` / `HorizontalPager`, `material3`, `material-icons-extended`, `ui`) |
| AndroidX & Media | `core-ktx:1.13.1`, `lifecycle-*:2.8.2`, `activity-compose:1.9.0`, `exifinterface:1.3.7`, `coil-compose:2.6.0` |

---

## Building & Running in Android Studio

1. Clone or copy the `MonoLensProNative/` directory locally.
2. In Android Studio **SDK Manager → SDK Tools**, ensure **NDK (Side by side)** and **CMake** are installed (required to compile `monolens_vulkan` and its SPIR-V compute shaders).
3. Open **Android Studio** → **File → Open...** and select `MonoLensProNative`.
4. Allow Gradle Sync to fetch dependencies from `google()` and `mavenCentral()` and configure CMake.
5. Connect an Android device (USB debugging enabled) and click **Run ▶**, or build a debug APK from the CLI:
   - **Windows:** `gradlew.bat assembleDebug`
   - **macOS / Linux:** `./gradlew assembleDebug`

> **Sync & IDE Notes:**
> - If you have upgraded AGP/Gradle locally in Android Studio, copy only files under `app/src/` (including `app/src/main/cpp/`) and the `externalNativeBuild` block in `app/build.gradle.kts` when pulling source updates so your local plugin versions and `gradle-wrapper.properties` remain intact.
> - Dependency version warnings in `app/build.gradle.kts` (such as newer `compileSdk`, `core-ktx`, `lifecycle-*`, or `activity-compose` releases) are non-blocking Lint notices; those newer AndroidX artifacts require Kotlin `2.0+` and should not be bumped individually while building on Kotlin `1.9.24`.
> - Modern Android Studio K2 mode may flag *"Composable function call without Compose plugin"* in editor inspection on Kotlin `1.9.24` legacy Compose configs; the Gradle build compiles normally with `kotlinCompilerExtensionVersion = 1.5.14`.

---

## Permissions & Storage

- `android.permission.CAMERA` — required for Camera2 preview and still/RAW capture.
- `android.permission.ACCESS_FINE_LOCATION` / `android.permission.ACCESS_COARSE_LOCATION` — optional permissions for embedding GPS coordinates into JPEG EXIF, RAW DNG metadata, and app gallery tags.
- `android.permission.WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) — legacy gallery export on Android 8–9; Android 10+ (API 29+) writes directly via `MediaStore` (`Pictures/MonoLensPro`) with scoped storage.
- `<queries>` entry for `com.niksoftware.snapseed` — enables intent-based external editing through `androidx.core.content.FileProvider` (`${applicationId}.fileprovider`).
- **Internal App Gallery:** Captured images and metadata index (`gallery_index.json`) are stored privately under `context.filesDir/monolens_gallery/`.
