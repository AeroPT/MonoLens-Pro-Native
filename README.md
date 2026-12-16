# MonoLens Pro Native - Pixel Phones

Native Android monochrome camera application **built and optimized specifically for Google Pixel smartphones** (Pixel 6 – 11 series and newer with Camera2 Level-3 multi-lens `RAW_SENSOR` pipelines, Vulkan 1.0 Compute, and 16 KB memory page support on Android 15/16+). Developed in **Kotlin**, **Jetpack Compose**, **Camera2 API**, **OpenGL ES 3.0**, and **NDK C++20 + Vulkan 1.0 Compute** .

> **Target Devices:** Designed for **Google Pixel smartphones** (ARM64, Android 8.0+ / Android 15–16 16 KB page-size ready; compatible Camera2/Vulkan fallback supported on other ARM64 Android devices).  
> **Side-by-side installation:** Configured with `applicationId = "com.monolens.nativepro"`, allowing seamless installation alongside the legacy build (`com.monolens.pro`) on the same device without conflicts.  
> **Documentation:** Detailed functional and technical specifications are available in [**English (`specs.md`)**](specs.md) and [**Portuguese (`specs_pt.md`)**](specs_pt.md).  
> **Capture & MFSR User Guide:** Practical workflows for lenses, zoom, ZSL RAW vs. JPEG modes, and Vulkan LK-R processing in [**English (`CAPTURE_MODES_AND_MFSR_GUIDE.md`)**](CAPTURE_MODES_AND_MFSR_GUIDE.md) and [**Portuguese (`CAPTURE_MODES_AND_MFSR_GUIDE_pt.md`)**](CAPTURE_MODES_AND_MFSR_GUIDE_pt.md).

---

## Key Architecture & Features

### 1. Camera2 Multi-Lens Engine & Optical Controls (`Camera2Controller.kt`)
- **Zero-Copy GPU Viewfinder:** Streams camera sensor output directly into a `SurfaceTexture` (`GL_TEXTURE_EXTERNAL_OES`) at native frame rate with real-time geometric transformation derived from `SurfaceTexture.getTransformMatrix()` (`SENSOR_ORIENTATION` + display rotation inspection) and automatic front-camera mirroring.
- **Hardware-Adaptive Multi-Lens Switching:** Automatically discovers all physical rear and front camera sensors (Ultra-Wide, Main Wide, Telephoto, Periscope, Front).
- **Logarithmic Sliding Zoom Ruler (`LogarithmicZoomBar.kt`):**
  - Relative horizontal drag (`pxPerOctave`) with zero jump-on-touch.
  - Magnetic haptic detents (`VibrationEffect.EFFECT_TICK`) at optical and clean in-sensor crop boundaries (e.g. `0.7× · 1× · 2× · 5× · 10×`).
  - Equivalent **35mm focal length** readout computed dynamically from `SENSOR_INFO_PHYSICAL_SIZE` and `LENS_INFO_AVAILABLE_FOCAL_LENGTHS`. Tapping the readout toggles scale units between zoom factor (`×`) and millimeters (`mm`); double-tapping resets immediately to `1×`.
  - `DIG` badge indicator appears whenever digital zoom extends beyond clean sensor crop stops.
- **Advanced 3-Mode Focus System (`VisualObjectTracker.kt`, `FocusReticleOverlay.kt`):**
  - **AF-C:** Continuous picture autofocus.
  - **AF-S:** Single-shot focus lock with active trigger.
  - **MF:** Manual focus distance slider in diopters (`LENS_FOCUS_DISTANCE`, 0 to 10+ dpt).
  - **Tap-to-Focus & Real-Time Tracking:** Tapping the viewfinder triggers an active scan synchronized via `CaptureCallback.onCaptureStarted` (`frameNumber` tracking), locks a `160×120` mean-normalized SAD template on the Y-plane, and continuously tracks subject motion while updating `CONTROL_AF_REGIONS` and `CONTROL_AE_REGIONS`. Tapping inside the active reticle (~7% radius) unlocks tracking back to full-frame AF-C.
  - **Optical Stabilization:** `LENS_OPTICAL_STABILIZATION_MODE_ON` enabled across all supported sensors.
- **Exposure, Telemetry & Locks:**
  - **Auto AE:** Hardware EV compensation (`±2.0 EV` in 1/3 or 1/2 EV steps).
  - **Manual Exposure:** Direct shutter speed control (`SENSOR_EXPOSURE_TIME`, 1/8000s up to multiple seconds) and ISO sensitivity (`SENSOR_SENSITIVITY`, 50 to 6400+).
  - **Live HUD Telemetry:** Continuous display of Shutter Speed, ISO, and Aperture (*f/stop*).
  - **AE-L:** Dedicated pill to lock/unlock Auto Exposure.
  - **Combined `AF + AE-L` Lock:** Long-pressing anywhere in the active viewfinder frame locks both focus and exposure on the selected point.
- **Intelligent ETTR (Expose To The Right):**
  - Continuous evaluation of Y-plane 99th percentile luminance (`p99`) and raw highlight saturation.
  - Dynamically trims EV offset (`-2.0 .. +1.0 EV`) in Auto mode to protect highlights before clipping while maximizing shadow signal-to-noise ratio (SNR).
  - Red warning clipping dot indicator in the viewfinder.
- **Hardware Volume Shutter:** Pressing Volume Up or Volume Down triggers silent capture with haptic feedback without invoking the Android system volume bar.
- **Capture Modes:**
  - `FAST`: Instant GPU FBO snapshot at viewfinder resolution (0ms shutter lag).
  - `STREAM_4K`: High-resolution real-time stream snapshot.
  - `SENSOR_MAX`: Full sensor resolution JPEG/Bayer still capture with precapture AF/AE convergence.
  - `ZSL_RAW`: Zero Shutter Lag ring buffer capturing up to 6 continuous `RAW_SENSOR` frames paired by `SENSOR_TIMESTAMP` with `TotalCaptureResult` for deferred multi-frame fusion.
  - **Output Formats:** `JPG P&B` (B&W JPEG) or `P&B + DNG` (B&W JPEG + scene-referred Bayer RAW via `DngCreator`).

---

### 2. NDK C++20 + Vulkan Compute LK-R MFSR 1×/2× Engine (`cpp/`, `VulkanMfsrEngine.kt`)
- **Zero-Copy Disk Streaming:** Mmaps RAW16 burst files directly into GPU-accessible memory (`mmap()`).
- **7 Optimized SPIR-V Compute Shaders (`glslc` compiled):**
  1. `raw_to_luma.comp`: Unpacks packed RAW16 into Anscombe square-root stabilized quad luma (`W/2 × H/2`).
  2. `pyramid_down.comp`: Builds a 3-level box-filter 2×2 pyramid.
  3. `lk_align.comp`: Coarse-to-fine hierarchical Lucas-Kanade optical flow (LK-R) on 16×16 quad tiles (32×32 RAW pixels) with 3×3 median coarse flow init, 2×2 Hessian regularized texture test, and MAD-based motion/ghost confidence gating.
  4. `bayer_accum.comp`: Bilinear accumulation strictly within identical Bayer CFA subplanes (full color phase preservation).
  5. `bayer_resolve.comp`: Resolves 1× linear 16-bit Bayer output buffer compatible with Android's `DngCreator`.
  6. `mfsr_accum.comp`: Sub-pixel Bayer-to-RGB Super-Resolution reconstruction using strip-based Gaussian kernel splatting (9-tap in 1×, 16-tap in 2×) weighted by spatial distance, photometric Anscombe robustness, and alignment confidence.
  7. `mfsr_resolve.comp`: Per-strip application of White Balance gains, Color Correction Matrix (CCM), and sRGB tone curve -> packed `RGBA8888` pixels.
- **Simultaneous Dual Output:**
  - Produces a calibrated `1×` scene-referred linear 16-bit Bayer `.dng` file matching `CameraCharacteristics` sensor dimensions.
  - Reconstructs a clean `1×` (12.5 MP) or super-resolved `2×` (50 MP) color/B&W image.
- **Adaptive Strip Processing:** Streams resolve strips directly into locked bitmap memory (`AndroidBitmap_lockPixels`) with inline rotation (`0°/90°/180°/270°`) and aspect-ratio crop, keeping peak RAM/VRAM below **~220 MB** even at 50 MP (`8160 × 6144`).
- **Transparent Fallback:** Automatically probes Vulkan compute queue capabilities off the main thread (`VulkanNativeBridge.nativeProbeDevice`) and falls back transparently to `KotlinLinearBayerMergeEngine` if Vulkan is unavailable.

---

### 3. OpenGL ES 3.0 Monochrome Shading Engine (`MonoShaders.kt`, `MonoGlRenderer.kt`, `OffscreenGpuProcessor.kt`)
- **8 Physical Optical B&W Glass Filters (`BwFilters.kt`):**
  - **Neutral:** Balanced panchromatic response for natural tonal distribution.
  - **Yellow:** Subtly darkens skies, increases cloud separation, and flatters portraits.
  - **Orange:** Increases contrast between sky and architecture, cuts through atmospheric haze.
  - **Red:** Dramatic near-black skies, high-impact architectural clarity and landscape contrast.
  - **Green:** Accentuates foliage and delivers natural, smooth portrait skin tones.
  - **Blue:** Enhances mist and atmospheric haze with a vintage orthochromatic aesthetic.
  - **Hoya R72 (IR):** 720nm infrared look computed directly in OpenGL ES, crushing blue/cyan skies to black while illuminating chlorophyll foliage (*Wood Effect*).
  - **High-Key Art:** Fine-art style monochrome look with luminous soft-knee highlight expansion and rich deep black shadow anchors.
- **16-bit Precision Tone LUT (`CurveMath.kt`):**
  - Evaluates Fritsch-Carlson monotone cubic spline curves into a `1024×1` `RGBA8` 1D texture.
  - Real-time adjustment of Black Point, White Point, Mid-tones / Gamma (0.40 to 2.50), Global Contrast (0% to 200%), and Output Levels (shadow/highlight compression).
- **Analog Texture & Vignette:**
  - **Radial Optical Vignette:** Progressive perimeter fall-off.
  - **Analog Film Grain:** Deterministic noise generator weighted by luminance to prioritize mid-tones without dirtying deep blacks or blowing out whites.
- **Classic Photographic Aspect Ratios:**
  - `4:3`, `3:2`, `1:1`, `16:9`, and `65:24 XPAN` (Hasselblad panoramic).
  - Masked in OpenGL with matte black letterboxes/pillarboxes for 100% parity across viewfinder, `FAST` snapshots, and saved images.
- **50 MP FBO Offscreen Processing:** Full-sensor stills, `2×` MFSR 50 MP outputs, and non-destructive gallery re-edits render on a `1×1` EGL Pbuffer backed by a `GL_TEXTURE_2D` FBO (validating `GL_MAX_TEXTURE_SIZE`), avoiding `EGL_MAX_PBUFFER_WIDTH` limits while matching live viewfinder shaders 1:1.

---

### 4. Live GPU Viewfinder Assists & Scopes
- **Sobel Focus Peaking:**
  - 5 selectable colors: Emerald Green, Yellow, Red, White, Cyan.
  - Independent **Contrast Sensitivity** slider (*Threshold*: 10% to 100%).
  - Independent **Highlight Visibility** slider (*Alpha*/Opacity: 10% to 100%).
- **Exposure Zebras:** Animated 45-degree diagonal stripes detecting highlight clipping ($\ge 96.5\%$).
- **Real-Time Luma Scopes (`HistogramView.kt`):**
  - 64-bin real-time Luminance Histogram (`HIST`).
  - 48×24 screen-oriented Luma Waveform (`WAVE`) with 25%, 50%, and 75% IRE guide lines and red highlight clipping column markers.
  - Tap toggles expand/collapse; long-press switches between `HIST` and `WAVE`.
- **2-Axis Digital Horizon Level (`LevelSensor.kt`, `HorizontalLevelView.kt`):**
  - Samples at `SENSOR_DELAY_GAME` combining accelerometer and rotation vector to measure Roll and Pitch simultaneously.
  - **3 Display Styles:** Classic Bar, Sony Alpha (circular ring + roll wings + floating pitch bar), Hasselblad X2D (dual perimeter spirit bubble tracks).
  - **3 Line Weights:** Thin, Medium, Bold.
  - Highlights in emerald green when within precise level threshold ($\pm 0.75^\circ$).
- **4 Composition Framing Grids:** Rule of Thirds (`3×3`), `4×4`, Golden Ratio (`PHI`), and Diagonals (`DIAG`).

---

### 5. Controls Drawer & Film Recipes (`ControlsDrawer.kt`, `CurvesEditor.kt`)
- **4 Quick Tabs (`Curves`, `Exposure`, `Levels`, `Film`):**
  - **Curves:** Smooth relative-drag cubic spline curve editor (with live coordinate readout, presets, and Shadows/Contrast quick sliders).
  - **Exposure:** Auto EV (`±2.0 EV`) or Manual Shutter Speed + ISO controls.
  - **Levels:** Input Black Point, Input White Point, Mid-tones (Gamma), and Global Contrast sliders (double-tap any row to reset).
  - **Film:** Instant selection of the 7 optical B&W glass filters (including Hoya R72 IR), built-in and custom Film Recipes (persisted in `SharedPreferences`), Film Grain, and Optical Vignette sliders.
- **Transparent Live-Preview Mode:** While dragging curve points or any adjustment slider, the drawer and bottom dock automatically fade to transparent so changes can be judged directly across the full live viewfinder in real time.

---

### 6. Viewfinder Top HUD & Quick Settings Drawer (`QuickSettingsPanel.kt`)
- **Zero-Scroll Top HUD:** Output Mode & Format badge, AF Mode (`AF-C`/`AF-S`), Assist indicator (`PEAK/Z`), active self-timer badge (`3s`/`10s`), and Quick Settings trigger with 90° rotation animation.
- **Floating Capture Indicator:** Still capture/processing status pill floats over the preview rather than expanding the top HUD, preventing any viewfinder resize or framing shift on shutter press.
- **Sub-HUD Row:** Collapsible Scope, clickable `ETTR` status pill with live EV trim, exposure telemetry (`Shutter · ISO · f/stop`), and `AE-L` toggle.
- **Pull-Down Quick Settings Drawer:**
  - **Capture Mode:** `FAST`, `STREAM_4K`, `SENSOR_MAX`, `ZSL_RAW`.
  - **MFSR Resolution:** `1× (12MP)` | `2× (50MP)`.
  - **ZSL Auto-Merge:** Automatic burst merge toggle with live Vulkan GPU device label (e.g., `Mali-G710 (Vulkan 1.3)`).
  - **Format:** `JPG P&B` or `P&B + DNG`.
  - **Aspect Ratio:** `4:3`, `3:2`, `1:1`, `16:9`, `XPAN`.
  - **Self-Timer:** `OFF`, `3s`, `10s`.
  - **Framing Grid:** `OFF`, `3×3`, `4×4`, `PHI`, `DIAG`.
  - **Digital Level & Weight:** Style selection + Thin / Medium / Bold line weight.
  - **Scopes:** `OFF`, `HIST`, `WAVE`.
  - **Tool Tiles:** `ETTR`, `GPS`, `Auto-Export`, `Language (PT/EN)`.

---

### 7. Native Gallery & Deferred ZSL Burst Queue (`GalleryScreen.kt`, `GalleryEditorSheet.kt`)
- **Photo Browser:** 3-column thumbnail grid with total photo count and dedicated caching.
- **Full-Screen Viewer:** Fluid `HorizontalPager`, pinch-to-zoom, and double-tap zoom up to 5× with smooth panning.
- **Comparison Pill:** Instant "P&B / Original DNG" toggle.
- **EXIF Inspector:** Detailed metadata sheet displaying Camera Model, Lens, ISO, Shutter, Aperture, 35mm equivalent focal length, formatted GPS coordinates, Filter Parameters, and MFSR scale.
- **Deferred ZSL RAW Burst Queue:**
  - Status tracking: `PENDING`, `PROCESSING`, `READY`, `FAILED`.
  - Per-photo banner with MFSR scale selector (`1× 12MP` / `2× 50MP`) and single-burst "Process" button with real-time percentage progress.
  - Header "Process Queue (N)" button for sequential batch background fusion.
  - Automatic cleanup of temporary frame files (`~150 MB` per burst) immediately upon successful fusion into final JPEG and DNG.
- **Non-Destructive GPU Re-Editor:** Re-open any saved photo to adjust optical filters, spline curves, grain, and vignette, saving a new GPU-rendered copy with preserved EXIF/GPS tags.
- **Export & External Handoff:**
  - Single photo export to Android's public library (`DCIM/MonoLensPro`).
  - Multi-selection batch export dialog ("B&W Only", "RAW Only", or "Both").
  - **Auto-Export:** Automatically copies each capture to `DCIM/MonoLensPro` upon shooting.
  - **Snapseed Direct Integration:** One-tap intent handoff of JPG or DNG files to Snapseed via native `FileProvider`.
  - Batch deletion with safety confirmation dialog.

---

## Project Structure

```text
./
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew / gradlew.bat
├── specs.md                  <-- Complete specifications in English
├── specs_pt.md                       <-- Especificações completas em Português
├── CAPTURE_MODES_AND_MFSR_GUIDE.md   <-- Capture modes, zoom & Vulkan MFSR guide (EN)
├── CAPTURE_MODES_AND_MFSR_GUIDE_pt.md <-- Guia de modos de captura, zoom e MFSR (PT)
├── CAPTURE_MODES_AND_MFSR_GUIDE.md   <-- Capture modes, zoom & Vulkan MFSR guide (EN)
├── CAPTURE_MODES_AND_MFSR_GUIDE_pt.md <-- Guia de modos de captura, zoom e MFSR (PT)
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
| Native C++ / GPU Compute | `C++20` + `CMake` + `Vulkan 1.0 Compute` (`glslc` SPIR-V, 16 KB page-size aligned) |
| Android Gradle Plugin | `9.1.1` |
| Gradle Wrapper | `9.9.3` (`gradle-9.9.3-all.zip`) |
| Kotlin | `2.2.10` (AGP 9 built-in Kotlin + `org.jetbrains.kotlin.plugin.compose`) |
| Jetpack Compose BOM | `2024.06.00` (`foundation` / `HorizontalPager`, `material3`, `material-icons-extended`, `ui`) |
| AndroidX & Media | `core-ktx:1.13.1`, `lifecycle-*:2.8.2`, `activity-compose:1.9.0`, `exifinterface:1.3.7`, `coil-compose:2.6.0` |

---

## 16 KB Page-Size Architecture (Android 15 / 16)

To ensure strict compatibility with Android 15/16 devices utilizing 16 KB memory page sizes:
1. **ELF PT_LOAD Alignment:** `CMakeLists.txt` links `libmonolens_vulkan.so` with `-Wl,-z,max-page-size=16384` alongside `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`.
2. **APK ZIP Alignment:** `app/build.gradle.kts` specifies `packaging { jniLibs { useLegacyPackaging = true } }`, ensuring uncompressed shared libraries in the APK are aligned to 16 KB boundaries and pass all alignment verifications.
3. **C++ Zero-Copy Streaming:** `vulkan_mfsr_engine.cpp` uses standard POSIX `mmap()` offsets aligned to hardware page sizes rather than hardcoding 4 KB assumptions.

---

## Building & Running in Android Studio

1. Clone or copy this repository locally.
2. In Android Studio **SDK Manager → SDK Tools**, ensure **NDK (Side by side)** and **CMake** are installed.
3. Open **Android Studio** → **File → Open...** and select the project root directory.
4. Allow Gradle Sync to fetch dependencies from `google()` and `mavenCentral()` and configure CMake.
5. Connect an Android device (USB debugging enabled) and click **Run ▶**, or build a debug APK from the CLI:
   - **Windows:** `gradlew.bat assembleDebug`
   - **macOS / Linux:** `./gradlew assembleDebug`

> **Sync & IDE Notes:**
> - Requires **Android Studio** supporting AGP `9.1.1` / Gradle `9.9.3` and **JDK 17+** (tested with JDK 21 + NDK `28.2.13676358` / `25.1.8937393`).
> - When pulling updates, preserve `externalNativeBuild` (`CMakeLists.txt` + `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`) and `packaging { jniLibs { useLegacyPackaging = true } }` in `app/build.gradle.kts` to maintain 16 KB page-size alignment.

---

## Permissions & Storage

- `android.permission.CAMERA` — required for Camera2 preview and still/RAW capture.
- `android.permission.VIBRATE` — tactile haptic feedback on shutter release and logarithmic zoom detents.
- `android.permission.ACCESS_FINE_LOCATION` / `android.permission.ACCESS_COARSE_LOCATION` — optional permissions for embedding GPS coordinates into JPEG EXIF, RAW DNG metadata, and app gallery tags.
- `android.permission.WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) — legacy gallery export on Android 8–9; Android 10+ (API 29+) writes directly via `MediaStore` (`Pictures/MonoLensPro`) with scoped storage.
- `<queries>` entry for `com.niksoftware.snapseed` — enables intent-based external editing through `androidx.core.content.FileProvider` (`${applicationId}.fileprovider`).
- **Internal App Gallery:** Captured images and metadata index (`gallery_index.json`) are stored privately under `context.filesDir/monolens_gallery/`.


