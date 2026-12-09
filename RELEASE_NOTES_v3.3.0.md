# MonoLens Pro Native v3.3.0 (`versionCode = 9`)

This release focuses on **RAW (`.dng`)** export reliability and gallery visibility, immediate RAW availability during ZSL/MFSR captures, and eliminating silent JPEG fallbacks.

## Key Changes

### 1. Android Storage & Indexing (`MediaExporter.kt`)
* **Moved output directory to `DCIM/MonoLensPro`:** Changed export path from `Pictures/MonoLensPro` to `DCIM/MonoLensPro` so gallery apps (including Google Photos) recognize `.dng` files as camera captures.
* **Non-empty file validation:** Added `sourceFile.exists() && sourceFile.isFile && sourceFile.length() > 0L` validation before writing to `MediaStore`.
* **Complete timestamp metadata:** Explicitly writes `DATE_TAKEN`, `DATE_ADDED`, and `DATE_MODIFIED` in `ContentValues` to preserve chronological ordering in galleries.
* **Immediate media indexing:** Calls `resolver.notifyChange(savedUri, null)` and `MediaScannerConnection.scanFile(...)` after clearing `IS_PENDING = 0` so `.dng` files appear right away.

### 2. DNG Capture & Availability (`Camera2Controller.kt`, `MonoCameraViewModel.kt`)
* **Validation in `DngCreator`:** `captureFullSensorStill` now validates that the generated `.dng` file exists and has a non-zero size (`length() > 0L`).
* **DNG support in `STREAM_4K`:** Extended RAW requests to `STREAM_4K` (`wantRaw = wantDng && (mode == CaptureMode.SENSOR_MAX || mode == CaptureMode.STREAM_4K)`).
* **Immediate ZSL RAW availability:** Attaches `anchor.dng` immediately as `dngTempFile` in `saveNewPhoto` during ZSL RAW bursts, allowing users to export the base RAW file before background MFSR fusion finishes.

### 3. Explicit Export & Gallery UI (`MonoCameraViewModel.kt`, `GalleryScreen.kt`, `MainActivity.kt`, `AppStrings.kt`)
* **No silent JPEG fallback (`exportSingle`):** Accepts an explicit target format (`"bw"`, `"dng"`, or `"color"`). If no real `.dng` file is available, it displays `"Nenhum ficheiro RAW (.dng) disponível para esta foto."` (`noDngAvailable`) instead of silently exporting a color JPEG.
* **Strict DNG batch export (`exportBatch`):** For `mode == "dng"`, filters strictly for valid `.dng` files and shows `"Nenhuma das fotos selecionadas tem ficheiro RAW (.dng)."` (`noDngSelected`) when none of the selected photos include a DNG.
* **Gallery & viewer indicators:**
  * Thumbnail badges: **RAW DNG** (yellow) and **ORIG JPG** (sky blue).
  * Viewer action bar: **Exportar DNG** or **Exportar Cor**.
  * Batch export dialog count: Counts only valid `.dng` files, ignoring color JPEGs.
* **Localization (`PT` / `EN`):** Updated strings to reference `DCIM/MonoLensPro` along with the new warnings and actions.

### 4. Version & Build (`app/build.gradle.kts`)
* Updated to `versionName = "3.3.0"` and `versionCode = 9`, with clean Gradle build verification.
