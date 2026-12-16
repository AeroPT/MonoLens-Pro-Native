# MonoLens Pro Native — Technical & Functional Specifications

Native Android application for professional black & white (**Monochrome**) photography, **designed and optimized specifically for Google Pixel smartphones** (Pixel 6 – 11 series and newer).  
Built with **Kotlin**, **Jetpack Compose**, **Camera2 API**, **OpenGL ES 3.0**, and **NDK C++20 + Vulkan 1.0 Compute**.  
Zero WebView, zero hybrid bridges, and zero MJPEG streaming overhead.  
Fully compliant with **16 KB memory pages** (Android 15 / 16) and **ARM64** architecture.

> **Target Devices:** Google Pixel smartphones (Camera2 Level-3 multi-lens `RAW_SENSOR`, Vulkan 1.0 Compute, ARM64; transparent fallback on other compatible Android 8.0+ devices).  
> **Application Identifier (Package ID):** `com.monolens.nativepro`  
> **Side-by-side installation:** Coexists alongside the classic build (`com.monolens.pro`) without conflicts.

---

## 1. Architecture & Technology Stack (Core Stack)

| Component | Specification |
|---|---|
| **Language & UI** | Kotlin 2.2.10 + Jetpack Compose (BOM 2024.06.00, Material 3) |
| **Camera Subsystem** | Native Android Camera2 API (Multi-lens pipeline, ZSL RAW Ring Buffer) |
| **Viewfinder Pipeline** | Native OpenGL ES 3.0 with custom GLSL ES shaders |
| **Super-Resolution Engine** | NDK C++20 + Vulkan 1.0 Compute (LK-R MFSR 1×/2×) |
| **Compute Shaders** | 7 GLSL 450 Compute Shaders compiled to SPIR-V via `glslc` |
| **16 KB Page Compatibility** | ELF `PT_LOAD` segments aligned to 16384 bytes (`-Wl,-z,max-page-size=16384`) + `useLegacyPackaging = true` |
| **Offscreen Processing** | `GL_TEXTURE_2D` FBO + 1×1 EGL Pbuffer (supports up to 50 MP) |
| **Storage & Export** | Android Scoped Storage via `MediaStore` (`DCIM/MonoLensPro`) + private app gallery |

---

## 2. Camera2 Multi-Lens Engine (`Camera2Controller`)

### 2.1. Zero-Copy GPU Viewfinder
- Direct sensor stream into `SurfaceTexture` (`GL_TEXTURE_EXTERNAL_OES`) at native frame rate.
- Real-time geometric transformation derived from `SurfaceTexture.getTransformMatrix()`, compensating for `SENSOR_ORIENTATION` and physical display rotation.
- Automatic mirroring for front-facing selfie cameras.

### 2.2. Multi-Lens Switching & Logarithmic Zoom Ruler (`LogarithmicZoomBar`)
- Dynamic detection and switching across all rear and front cameras (Ultra-wide, Main Wide, Telephoto / Periscope).
- **Logarithmic Sliding Ruler:**
  - Relative horizontal drag (`pxPerOctave`) with zero jump-on-touch.
  - Magnetic haptic detents (`VibrationEffect`) at native optical and clean in-sensor crop stops (e.g., `0.7×`, `1×`, `2×`, `5×`, `10×`).
  - Equivalent **35mm focal length** readout computed from physical sensor dimensions (`SENSOR_INFO_PHYSICAL_SIZE` and `LENS_INFO_AVAILABLE_FOCAL_LENGTHS`).
  - Tapping the readout toggles scale units between zoom factor (`×`) and focal length (`mm`); double-tapping resets to `1×`.
  - `DIG` indicator badge displayed whenever digital zoom exceeds clean sensor crop limits.

### 2.3. Advanced Focus Control
- **Three Focus Modes:**
  - `AF-C` (*Continuous Picture Autofocus*): continuous automatic focus.
  - `AF-S` (*Single Shot Autofocus*): focus lock with active trigger.
  - `MF` (*Manual Focus*): fine diopter distance slider (`LENS_FOCUS_DISTANCE`, from 0 to 10+ dpt).
- **Tap-to-Focus & Real-Time Tracking (`VisualObjectTracker`):**
  - Mean-normalized SAD (*Sum of Absolute Differences*) algorithm on Y-plane (`160×120`) for lock and tracking.
  - Synchronized via frame number tracking in `CaptureCallback.onCaptureStarted`.
  - Continuous real-time updates to `CONTROL_AF_REGIONS` and `CONTROL_AE_REGIONS`.
  - Dynamic reticle: animated while seeking focus, solid emerald green upon locking sharp focus.
  - Tapping inside active reticle (~7% radius) unlocks tracking and resets to full-frame `AF-C`.
- **Optical Image Stabilization (OIS):** `LENS_OPTICAL_STABILIZATION_MODE_ON` enabled by default on supported sensors.

### 2.4. Exposure, Metering & Locks
- **Auto AE Mode:** Real step exposure compensation (`±2.0 EV`).
- **Full Manual Mode:** Direct control of Shutter Speed (`SENSOR_EXPOSURE_TIME`, 1/8000s up to multiple seconds) and ISO Sensitivity (`SENSOR_SENSITIVITY`, 50 to 6400+).
- **Live Metering Telemetry:** Real-time HUD readout of Shutter Speed, ISO Sensitivity, and Aperture (*f/stop*).
- **Exposure Lock (`AE-L`):** Instant toggle pill in viewfinder to freeze exposure.
- **Combined `AF + AE-L` Lock:** Long-press anywhere in viewfinder frame locks both focus and exposure on the selected area.

### 2.5. Intelligent ETTR (Expose To The Right) Mode
- Real-time highlight protection in Auto AE mode.
- Evaluates 99th percentile luminance (`p99`) on Y-plane and sensor raw clipping ratio.
- Dynamically trims EV offset (`-2.0 EV` to `+1.0 EV`) to avoid blown highlights while maximizing shadow signal-to-noise ratio (SNR).
- Red clipping warning dot indicator directly in viewfinder.

### 2.6. Capture Modes
- `FAST`: Instant GPU FBO snapshot at preview resolution (zero shutter lag).
- `STREAM_4K`: Real-time high-resolution stream snapshot.
- `SENSOR_MAX`: Full sensor resolution JPEG/Bayer still capture with precapture AF/AE convergence.
- `ZSL_RAW`: Zero Shutter Lag ring buffer capturing up to 6 continuous `RAW_SENSOR` frames paired by `SENSOR_TIMESTAMP` with `TotalCaptureResult` for deferred multi-frame fusion.
- **Output Format:** Toggle between `JPG P&B` (B&W JPEG) or `P&B + DNG` (B&W JPEG + scene-referred Bayer RAW via `DngCreator`).

---

## 3. NDK C++20 + Vulkan Compute LK-R MFSR 1×/2× Engine (`cpp/`, `VulkanMfsrEngine.kt`)

### 3.1. Native Compute Architecture
- Direct execution on GPU compute queues (e.g., Mali-G710 MP7 on Google Pixel 7).
- Zero-copy disk streaming of RAW frame files via `mmap()`.
- **7 Optimized SPIR-V Compute Shaders:**
  1. `raw_to_luma.comp`: Unpacks RAW16 to quad luma (`W/2 × H/2`) with Anscombe square-root photon shot noise variance stabilization.
  2. `pyramid_down.comp`: 3-level box-filter 2×2 pyramid generator.
  3. `lk_align.comp`: Coarse-to-fine hierarchical Lucas-Kanade optical flow (LK-R) on 16×16 quad tiles (32×32 RAW pixels) with 3×3 median coarse flow init, 2×2 Hessian texture regularization, and MAD-based motion/ghost confidence gating.
  4. `bayer_accum.comp`: Sub-pixel temporal merge with bilinear interpolation strictly within identical Bayer CFA subplanes (full color phase preservation).
  5. `bayer_resolve.comp`: Resolves 1× linear 16-bit Bayer output buffer compatible with Android's `DngCreator`.
  6. `mfsr_accum.comp`: Sub-pixel Bayer-to-RGB Super-Resolution reconstruction using strip-based Gaussian kernel splatting (9-tap in 1×, 16-tap in 2×) weighted by spatial distance, photometric Anscombe robustness, and alignment confidence.
  7. `mfsr_resolve.comp`: Per-strip application of White Balance gains, Color Correction Matrix (CCM), and sRGB tone curve -> packed `RGBA8888` pixels.

### 3.2. Dual Output & Memory Efficiency
- **Supported Scales:** `1×` (12.5 MP clean, denoised) and `2×` (50 MP super-resolved).
- **Simultaneous Dual Output:** Generates a calibrated `RAW16` Bayer (1×) `.dng` file alongside the final processed 12.5 MP or 50 MP image.
- **Adaptive Strip Processing:** Streams resolve strips directly into locked bitmap memory (`AndroidBitmap_lockPixels`) with inline rotation (`0°/90°/180°/270°`) and aspect ratio cropping.
- Peak RAM/VRAM usage bounded under **~220 MB** even when processing 50 MP outputs.
- **Automatic Fallback:** Seamless transparent fallback to `KotlinLinearBayerMergeEngine` if Vulkan Compute is unavailable.

---

## 4. OpenGL ES 3.0 Monochrome Shading Engine (`MonoShaders.kt`, `MonoGlRenderer.kt`, `OffscreenGpuProcessor.kt`)

### 4.1. 8 Physical Optical B&W Glass Filter Emulations
1. **Neutral:** Balanced panchromatic response for general lighting.
2. **Yellow:** Subtly darkens blue skies, enhances clouds and portraits.
3. **Orange:** Increases contrast between sky and architecture, cuts atmospheric haze.
4. **Red:** Dramatic near-black skies, stark architectural and landscape contrast.
5. **Green:** Differentiates foliage in landscapes and renders natural skin tones.
6. **Blue:** Enhances atmospheric mist and haze with a vintage orthochromatic look.
7. **Hoya R72 (IR):** Real-time 720nm infrared simulation in GLSL ES that crushes blue/cyan skies to near-black while lifting green foliage (*Wood Effect*).
8. **High-Key Art:** Fine-art style monochrome look with luminous soft-knee highlight expansion and deep black shadow anchors.

### 4.2. 16-bit Precision Tone LUT (`CurveMath.kt`)
- 1D Lookup Table with 1024 entries packed in RGBA8 format (16-bit interpolation precision).
- Fritsch-Carlson monotone cubic spline interpolation preventing tonal overshoot.
- **Real-Time Controlled Parameters:**
  - Black Point and White Point.
  - Gamma / Mid-tones (0.40 to 2.50).
  - Global Contrast (0% to 200%).
  - Output Levels for shadow and highlight compression.

### 4.3. Analog Film Texture & Vignette
- **Radial Optical Vignette:** Smooth, progressive perimeter light fall-off.
- **Analog Film Grain:** Deterministic, non-repetitive noise generator weighted by luminance to target mid-tones without clipping shadows or highlights.

### 4.4. Real-Time Viewfinder GPU Assists
- **Sobel Focus Peaking:**
  - 5 selectable colors: Emerald Green, Yellow, Red, White, Cyan.
  - Independent Contrast Sensitivity slider (*Threshold*: 10% to 100%).
  - Independent Highlight Visibility slider (*Alpha*/Opacity: 10% to 100%).
- **Exposure Zebras:**
  - Animated 45-degree diagonal stripes detecting highlight clipping ($\ge 96.5\%$).

### 4.5. Classic Photographic Aspect Ratios
- Supported Ratios: `4:3`, `3:2`, `1:1`, `16:9`, and `65:24 XPAN` (Hasselblad panoramic).
- OpenGL viewport masked with pure matte black pillarboxes/letterboxes.
- 100% parity across viewfinder framing, `FAST` snapshots, and saved images.

### 4.6. High-Resolution Offscreen Processing (`OffscreenGpuProcessor.kt`)
- 1×1 EGL Pbuffer backed by a `GL_TEXTURE_2D` Framebuffer Object (FBO).
- Handles up to 50 MP (8160×6144) still frames without triggering `EGL_MAX_PBUFFER_WIDTH` limits.
- Exact visual parity with live viewfinder shaders for still captures and gallery re-edits.

---

## 5. UI, Sensors & Assists (Jetpack Compose)

### 5.1. Top Viewfinder HUD
- Capture Mode & Output Format badge (e.g., `ZSL DNG`, `PRO JPG`, `4K`).
- AF Mode pill (`AF-C` / `AF-S`).
- Active Assist indicator (`PEAK / Z`).
- Self-timer countdown badge (`3s` / `10s`).
- Quick Settings drawer button with smooth 90° rotation animation.
- Floating capture/processing indicator overlaid cleanly on top of the preview without resizing the top HUD or shifting viewfinder framing.
- Dynamic margins avoiding the front camera punch-hole cutout.

### 5.2. Secondary Sub-HUD
- Collapsible Luma Scope / Histogram widget.
- ETTR status pill with live EV compensation trim readout.
- Live exposure telemetry (Shutter · ISO · Aperture).
- Quick AE Lock (`AE-L`) toggle button.

### 5.3. Quick Settings Drawer (`QuickSettingsPanel`)
- **Capture Engine Selector:** `FAST`, `4K`, `PRO` (`SENSOR_MAX`), `ZSL RAW`.
- **MFSR Scale Selector:** `1× (12MP)` | `2× (50MP)`.
- **ZSL Auto-Merge Toggle:** Automatic burst merge toggle + live Vulkan GPU device label.
- **Output Format:** `JPG P&B` or `P&B + DNG`.
- **Aspect Ratio:** `4:3`, `3:2`, `1:1`, `16:9`, `XPAN`.
- **Self-Timer:** `OFF`, `3s`, `10s`.
- **Framing Grids:** `OFF`, Rule of Thirds (`3×3`), `4×4`, Golden Ratio (`PHI`), Diagonals (`DIAG`).
- **Digital Horizon Level:** `OFF`, Classic Bar, Sony Alpha, Hasselblad X2D.
- **Level Stroke Weight:** `Thin`, `Medium`, `Bold`.
- **Scope Mode:** Disabled, Luma Histogram (`HIST`), Luma Waveform (`WAVE`).
- **Viewfinder Tool Tiles:** ETTR (*On/Off*), GPS Geotagging, Auto-Export, Language (`PT/EN`).

### 5.4. 2-Axis Digital Horizon Level (`HorizontalLevelView` & `LevelSensor`)
- High-frequency sampling (`SENSOR_DELAY_GAME`) combining accelerometer and rotation vector.
- Measures Roll and Pitch simultaneously.
- **3 Visual Display Styles:**
  - *Classic Bar:* horizontal reference bar with floating spirit indicator.
  - *Sony Alpha:* circular reticle with rotating roll wings and pitch bar.
  - *Hasselblad X2D:* dual spirit bubble tracks along bottom and right frame margins.
- Turns emerald green when within precise level tolerance ($\pm 0.75^\circ$).

### 5.5. Real-Time Luma Scopes (`HistogramView`)
- 64-bin post-LUT luminance histogram.
- 48×24 screen-oriented Luma Waveform with 25%, 50%, and 75% IRE guide lines and red highlight clipping columns.
- Tap toggles expand/collapse; long-press switches between `HIST` and `WAVE`.

### 5.6. Physical Volume Shutter Button
- Pressing Volume Up or Volume Down triggers capture silently with haptic feedback, without invoking Android's system volume slider.

### 5.7. Fluid Orientation Awareness
- Smooth icon rotation (0°, 90°, 180°, 270°) via `OrientationEventListener` with hysteresis, keeping Camera2 preview continuous without Activity re-creation.

---

## 6. Controls Drawer & Film Recipes (`ControlsDrawer` & `CurvesEditor`)

- **Curves Tab:** Interactive cubic spline curve editor with smooth relative point dragging, live coordinate readout, presets, and quick Shadows/Contrast sliders.
- **Exposure Tab:** Auto EV (`±2.0 EV`) or full Manual Shutter Speed + ISO controls.
- **Levels Tab:** Input Black Point, Input White Point, Mid-tones (Gamma), and Global Contrast sliders (double-tap any row to reset).
- **Film Tab:**
  - Instant switching between the 7 optical glass B&W filters (including Hoya R72 IR).
  - Factory-calibrated classic black & white film stock presets plus custom user recipes (create, save, delete) persisted in `SharedPreferences`.
  - Continuous sliders for Film Grain and Optical Vignette.
- **Transparent Live-Preview Mode:** While dragging curve points or any adjustment slider, the drawer and bottom dock fade smoothly to transparent so tonal changes can be evaluated in real time across the full viewfinder.

---

## 7. Native Gallery & Deferred ZSL Burst Queue (`GalleryScreen` & `GalleryEditorSheet`)

### 7.1. Photo Browser
- 3-column thumbnail grid with total photo count and dedicated caching.
- Full-screen viewer with fluid `HorizontalPager`, pinch-to-zoom, and double-tap zoom up to 5× with smooth panning.
- "B&W / Original DNG" instant comparison toggle pill.
- Detailed EXIF metadata sheet: Camera Model, Lens, ISO, Shutter, Aperture, 35mm equivalent focal length, formatted GPS coordinates, Filter Parameters, and MFSR scale.

### 7.2. Deferred ZSL RAW Burst Queue
- **Burst Lifecycle Statuses:** `PENDING`, `PROCESSING`, `READY`, `FAILED`.
- Per-photo banner with MFSR scale selector (`1× 12MP` / `2× 50MP`) and single-burst "Process" button with real-time percentage progress.
- Header "Process Queue (N)" button for sequential batch background fusion.
- Automatic cleanup of temporary frame files (`~150 MB` per burst) immediately upon successful fusion into final JPEG and DNG.

### 7.3. Non-Destructive Re-Editing (`GalleryEditorSheet`)
- Re-open any saved photo to adjust optical filters, spline curves, grain, and vignette.
- Saves a new GPU-processed copy while preserving all original EXIF and GPS tags.

### 7.4. Export & External Handoff
- Single photo export to Android's public library (`DCIM/MonoLensPro`).
- Multi-selection batch export dialog with choice of:
  - "B&W Only (JPG)"
  - "RAW Only (DNG)"
  - "Both (JPG + DNG)"
- **Auto-Export:** Automatically copies each capture to `DCIM/MonoLensPro` upon shooting.
- **Direct Snapseed Integration:**
  - One-tap intent handoff of JPG or DNG files to Snapseed via native `FileProvider`.
- Batch deletion with safety confirmation dialog.

---

## 8. Metadata, Storage & Compatibility

- **Comprehensive EXIF Metadata:** Writes `Make`, `Model`, `Software`, `DateTimeOriginal`, `ISO`, `ExposureTime`, `FNumber`, `FocalLength`, `FocalLengthIn35mmFilm`, `ImageDescription`, `UserComment`, `Orientation`, and complete GPS tags (`Latitude`, `Longitude`, `Altitude`, `Timestamp`).
- **Android Scoped Storage:** Full `MediaStore` support on Android 10+ (API 29 to 34+).
- **Instant Internationalization (i18n):** One-tap toggle between Portuguese (`PT`) and English (`EN`).
- **ProGuard / R8 Rules:** Complete preservation of JNI native bridge classes (`VulkanNativeBridge` and `VulkanProgressCallback`).
