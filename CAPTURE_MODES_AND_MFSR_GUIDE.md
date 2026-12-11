[English](CAPTURE_MODES_AND_MFSR_GUIDE.md) | [Português (PT)](CAPTURE_MODES_AND_MFSR_GUIDE_pt.md)

# Capture Modes, Zoom & Vulkan MFSR Guide

This guide explains how physical and virtual focal lengths work on the **Google Pixel 7** inside the application, the architectural differences between **ZSL RAW Burst** and **Single-Frame JPEG** modes, and how to get the most out of the **Vulkan LK-R (Multi-Frame Super-Resolution)** engine for maximum sharpness and minimal noise.

---

## 1. How Lenses and Zoom Work at the Hardware Level

The Pixel 7 features two physical rear cameras, while the application's computational pipeline unlocks additional focal lengths without the quality degradation typical of a simple digital crop:

* **0.7x (~16 mm):** Physical Ultra-Wide lens (12 MP, f/2.2, fixed focus). Ideal for architecture and wide landscapes in good lighting.
* **1.0x (~24 mm):** Physical Main lens (Samsung ISOCELL GN1 50 MP sensor with 12.5 MP binned output, f/1.9, Optical Image Stabilization [OIS] + Laser AF). Delivers the highest light gathering and widest dynamic range.
* **1.5x (~36 mm) — Virtual Street/Reportage Lens:** Center crop on the main sensor. In a single-frame capture, the effective sampling area drops to ~5.5 MP. **With the Vulkan MFSR engine active**, sub-pixel detail is reconstructed back into high resolution.
* **2.0x (~48 mm) — Virtual Portrait/Detail Lens:** Tighter center crop on the main sensor, similarly reconstructed by the multi-frame engine.

> **Important Note on the RAW Pipeline:** On the Pixel 7, even when zooming to `1.5x` or `2.0x` in the viewfinder, the Camera2 HAL delivers the **full, uncropped Bayer RAW matrix (`4080 × 3072` px)** straight from the sensor and stores the chosen framing in the crop metadata (`SCALER_CROP_REGION` / DNG crop tags). This allows you to recover the full 24 mm field of view later or process the cropped area with full sub-pixel reconstruction.

---

## 2. ZSL RAW Burst vs. JPEG Modes: When to Use Each and Why They Differ

Understanding the structural difference between **ZSL RAW** and **JPEG / Single-Frame** modes is key to getting the best results in the field:

### Why They Differ Under the Hood

* **Single-Frame JPEG Modes (`Fast GPU`, `High-Res GPU`, `Max Sensor`):**
  * **Pipeline:** Captures a **single exposure** processed by the device's ISP (*Image Signal Processor*) into a rasterized YUV/RGB stream, which is then developed by your OpenGL shader (Curves, Levels, Film emulation).
  * **Zoom Behavior:** At `1.5x` or `2.0x`, the HAL crops that single frame and applies standard spatial upscaling before it reaches your shader — meaning no new optical detail is created and sensor noise is magnified.
  * **Bit Depth:** 8-bit per channel output (for JPEG). Highlights and deep shadows are baked in at capture time.

* **ZSL RAW Burst (`Vulkan LK-R`):**
  * **Pipeline:** Continuously buffers a ring of **unprocessed 10/16-bit linear Bayer RAW frames** pulled straight from the sensor *before* demosaicing, artificial ISP sharpening, or destructive spatial noise reduction.
  * **Zoom Behavior:** Leverages natural hand micro-shake across 6 frames to perform sub-pixel registration and drizzle-style reconstruction (`Vulkan LK-R`), recovering true high-frequency detail lost in `1.5x` or `2.0x` crops.
  * **Bit Depth:** 16-bit floating-point linear accumulation (`RGBA16F`), yielding massive dynamic range, clean shadows, and a linear color DNG digital negative alongside the monochrome render.

### Quick Decision Matrix: Which Mode Should You Choose?

| Scenario | Recommended Mode | Why |
| :--- | :--- | :--- |
| **Using Zoom (`1.5x` / 36mm or `2.0x` / 48mm)** | **ZSL RAW Burst (Queue)** | Recovers resolution lost to cropping via Vulkan sub-pixel fusion (`2× 50MP`). |
| **Night / Low-Light Photography** | **ZSL RAW Burst (Queue)** | Stacking 6 linear RAW frames boosts SNR (~2.8x less luminance noise) without ISP smearing. |
| **High-Contrast Scenes / Deep Shadows** | **ZSL RAW Burst (Queue)** | Linear RAW + `ETTR` prevents blown highlights and eliminates 8-bit shadow banding. |
| **Fast Action / Moving Subjects** | **Fast (Instant GPU)** | 0 ms shutter latency straight from the live GPU framebuffer; avoids inter-frame motion blur. |
| **Casual Daylight Shots at `1.0x` (24mm)** | **High-Res GPU** or **Max Sensor** | Instant single-frame JPEG output with no deferred gallery merge required and smaller file footprint. |
| **Tripod Shooting at `1.0x` (Good Light)** | **Max Sensor (Camera2)** | Exact native focus and single-frame DNG/JPEG without needing multi-frame alignment. |

---

## 3. Capture Modes Overview

Tap the indicator in the top-left corner (e.g., `PRO MAX JPG`) to open the **CAPTURE MODE** menu:

1. **Fast (Instant GPU) — 0 ms:**
   * Instant zero-lag capture straight from the live GPU texture.
2. **High-Res GPU:**
   * High-resolution single-frame still processed on the GPU with a smooth freeze-frame preview transition.
3. **Max Sensor (Camera2) — 12.5 MP + Bayer RAW:**
   * Full single-frame sensor resolution via native Camera2, exact autofocus, GPU shader development, and optional single DNG saving (`B&W + DNG` toggle).
4. **ZSL RAW Burst (Queue) — Vulkan LK-R:**
   * Continuous RAW ring buffer for instant shutter release and deferred multi-frame merging in the gallery (saves battery and prevents thermal throttling during shooting sessions).

---

## 4. Step-by-Step Workflow (For Maximum Quality)

### Step A: In the Camera (Capture)
1. Open the **CAPTURE MODE** menu (top-left) and select **`ZSL RAW Burst (Queue)`**.
2. Pick your focal length on the bottom selector:
   * **`1.0x` (24 mm)** for wide, environmental framing.
   * **`1.5x` (36 mm)** for classic street photography with a natural perspective.
   * **`2.0x` (48 mm)** for tight framing and portraits.
3. Dial in your exposure (tap **`ETTR`** at the top to expose to the right without clipping highlights, preserving maximum shadow data) and press the shutter button. Capture is instantaneous.

### Step B: In the Gallery (Vulkan LK-R Merge)
When opening a queued burst in the gallery, the **`QUEUE • 6F`** panel appears at the bottom:

1. **Choose the Reconstruction Grid:**
   * **`1× (12MP)`:** Select this when shooting at **`1.0x` (24 mm)**. The engine aligns all 6 frames with sub-pixel precision and merges them into a 12.5 MP file with ultra-low noise and expanded dynamic range.
   * **`2× (50MP)`:** Select this **whenever shooting at `1.5x` (36 mm) or `2.0x` (48 mm)**. The **Vulkan LK-R** engine uses the micro-shifts between the 6 frames to reconstruct a high-density grid, restoring optical-grade sharpness to the digital zoom.
2. **Run the Merge:**
   * Tap the yellow **`Merge RAW (6F)`** button. The Mali-G710 GPU runs sub-pixel registration, local motion rejection (*anti-ghosting*), and linear accumulation in moments.

---

## 5. Export & Post-Processing

Once merged, you get two maximum-quality files ready to use:

* **Monochrome Version (B&W):** Developed with your live Curves, Levels, and Film emulation. Tap **`RE-EDIT`** to tweak parameters non-destructively at any time, or **`EXPORT B&W`** to save the final JPEG.
* **Merged Linear RAW (`EXPORT DNG`):** A color Bayer DNG digital negative containing the combined data of all 6 frames. Send it straight to **`SNAPSEED`** or Lightroom to manipulate RGB color channels (e.g., simulating orange/red contrast filters on skies prior to B&W conversion) or lift deep shadows without banding.

---

## 6. Practical Field Tips

* **Handheld Low-Light Shooting (e.g., 1/15s – 1/17s):** In `ZSL RAW Burst`, hold the phone steady for roughly half a second after pressing the shutter to ensure all 6 frames are captured cleanly. If a car or pedestrian crosses the frame, the photometric anti-ghosting weights automatically fall back to the sharp base frame in that region.
* **Storage Management:** Queued bundles (`QUEUE`) temporarily store raw burst frames until merged. After generating your final DNG/JPEG via `Merge RAW`, tap **`DELETE`** on raw bundles you no longer need to reclaim storage space.
