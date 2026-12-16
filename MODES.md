# MonoLens Pro Native — Capture Modes Guide

This document provides a comprehensive technical overview of the capture modes available in **MonoLens Pro Native**, detailing their capabilities, internal pipelines, pros, and cons.

---

## Summary Table

| Capture Mode | Target Resolution | Underlying Pipeline | Primary Use Case |
|---|---|---|---|
| **`FAST`** | Viewfinder Resolution | Instant GPU FBO Snapshot | Street photography, fast action, candid shots (0ms shutter lag) |
| **`STREAM_4K`** | High-Res Stream (Up to 4K) | Real-time Stream Snapshot + GPU Filter | Balanced snapshot with DNG support |
| **`SENSOR_MAX`** | Full Sensor Native Resolution | Direct Bayer/JPEG Still Capture + Precapture AF/AE | Landscapes, architecture, studio shots requiring maximum optical detail |
| **`ZSL_RAW`** | 12.5 MP (`1×`) or 50 MP (`2×`) | ZSL Ring Buffer + NDK C++ Vulkan MFSR (Multi-Frame Super-Resolution) | Low-light photography, zoomed/cropped shots, maximum dynamic range & SNR |

---

## 1. Fast Mode (`FAST`)

### How It Works
`FAST` grabs an instant freeze-frame snapshot directly from the active OpenGL ES live viewfinder stream without triggering precapture autofocus convergence (`AF_TRIGGER`) or still capture latency.

### Capabilities
- Zero shutter lag (0ms delay).
- Instant UI feedback and immediate save to app gallery.
- Full compatibility with real-time film simulation filters, tone curves, grain, and vignette.

### Pros & Cons
- **Pros:**
  - Unmatched shutter response speed; never miss a fleeting moment.
  - Excellent for street photography, children, pets, and dynamic candid moments.
- **Cons:**
  - Limited to live preview/stream resolution (does not tap full sensor native megapixel resolution).
  - Single-frame capture lacks multi-frame noise reduction.

---

## 2. Stream 4K Mode (`STREAM_4K`)

### How It Works
`STREAM_4K` captures a high-resolution snapshot directly from the active high-resolution stream (up to 4K resolution) provided by the Camera2 session, followed by GPU-accelerated film processing.

### Capabilities
- High-resolution real-time stream capture.
- Supports simultaneous RAW (`P&B + DNG`) capture when enabled.

### Pros & Cons
- **Pros:**
  - Higher resolution than standard viewfinder stream (`FAST`).
  - Good balance between shutter speed and output clarity.
- **Cons:**
  - Processed from stream output rather than direct full-sensor still capture pipeline.

---

## 3. Sensor Max Mode (`SENSOR_MAX`)

### How It Works
`SENSOR_MAX` executes a full-resolution still capture (`ImageFormat.JPEG` / `RAW_SENSOR`) at the physical maximum resolution of the active camera sensor (e.g. 12.5 MP on ISOCELL GN1 or full sensor Bayer data), preceded by precapture AF/AE convergence (`CONTROL_AF_TRIGGER`).

### Capabilities
- Maximum optical resolution of the camera sensor.
- Full EXIF metadata extraction and pristine single-frame dynamic range.
- Precise autofocus convergence for critical focus accuracy.

### Pros & Cons
- **Pros:**
  - Maximum optical detail and sharpness from a single exposure.
  - Zero multi-frame ghosting or alignment artifacts; ideal for static tripod shots, architecture, and landscapes.
- **Cons:**
  - Slightly higher shutter lag due to precapture AF/AE convergence.
  - Higher single-frame noise levels in challenging low-light environments.

---

## 4. ZSL RAW + Vulkan MFSR Mode (`ZSL_RAW`)

### How It Works
`ZSL_RAW` (*Zero Shutter Lag RAW*) utilizes a continuous ring buffer (`ZslRawRingBuffer.kt`) capturing up to 6 continuous `RAW_SENSOR` frames paired by `SENSOR_TIMESTAMP` with `TotalCaptureResult`. When the shutter is pressed, the burst is saved into a deferred queue and processed by the **NDK C++ + Vulkan 1.0 Compute MFSR Engine** (`vulkan_mfsr_engine.cpp`).

The pipeline executes:
1. **Raw to Luma Conversion (`raw_to_luma.comp`)**
2. **Pyramid Generation (`pyramid_down.comp`)**
3. **Coarse-to-Fine Hierarchical Lucas-Kanade Optical Flow (`lk_align.comp`)** with motion/ghost confidence gating.
4. **Sub-Pixel Bayer-to-RGB Super-Resolution Fusion (`mfsr_accum.comp`)** using Gaussian kernel splatting weighted by spatial distance and photometric robustness.
5. **Color Correction & Tone Curve Resolve (`mfsr_resolve.comp`)**.

### Capabilities
- Super-Resolution scale selection: `1×` (12.5 MP) or `2×` (50 MP).
- Massive Signal-to-Noise Ratio (SNR) improvement (~+9 dB / ~2.8× less luminance noise).
- Sub-pixel detail reconstruction on cropped/zoomed shots (mimicking Google's Super Res Zoom).
- Simultaneous dual output: super-resolved JPEG/B&W image + calibrated 16-bit linear DNG negatives (from 10/12-bit sensor RAW).

### Pros & Cons
- **Pros:**
  - Incredible low-light performance with virtually zero noise.
  - Reconstructs crisp high-frequency detail on telephoto/zoomed crops (1.2× – 3.0×).
  - Simultaneously produces professional 16-bit linear DNG negatives (from 10/12-bit sensor RAW).
- **Cons:**
  - Requires background processing time (~250–450 ms on Mali-G710 GPU).
  - Not suitable for extremely fast motion where inter-frame subject movement exceeds anti-ghosting thresholds.
