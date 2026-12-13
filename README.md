# BAZZ — Universal Wireless Audio Companion

**Your Audio. Your Control.**

A native Kotlin & Jetpack Compose wireless audio companion for **OnePlus Nord Buds 3R**, **OPPO Enco Air5**, and standard Bluetooth earbuds, designed in a sleek OLED dark companion interface with real official product imagery, interactive 3D GLB visualization, live Head Tracking sensors, 10-band Sound Studio, Touch Studio, and BLE Find My locating.

---

## Direct APK Download

[![Download BAZZ APK](https://img.shields.io/badge/Download%20APK-BAZZ%20v1.0-34C759?style=for-the-badge&logo=android&logoColor=white)](https://github.com/DDharm007/bazz/releases/latest/download/BAZZ.apk)
[![Build APK](https://github.com/DDharm007/bazz/actions/workflows/build-apk.yml/badge.svg)](https://github.com/DDharm007/bazz/actions/workflows/build-apk.yml)

👉 **[Direct Download: BAZZ.apk](https://github.com/DDharm007/bazz/releases/latest/download/BAZZ.apk)** · [All Releases](https://github.com/DDharm007/bazz/releases)

> **Note:** After pushing to GitHub, the **Build BAZZ APK** GitHub Action automatically compiles and publishes `BAZZ.apk` to the `latest` release (takes ~2–3 minutes on the first push). Once the green **Build APK** badge passes, clicking the button above downloads `BAZZ.apk` directly. In Google AI Studio, you can also download the APK anytime from **Settings → Export / APK**.

---

## Key Features

- **Real Product Imagery + Interactive 3D Models**: Official product renders for **OnePlus Nord Buds 3R** and **OPPO Enco Air5**, plus an instant toggle to interactive 3D GLB/Filament visualization with orbit, pinch-to-zoom, and 12 hardware animation states.
- **Quick Connect Status Card**: Floating dark status sheet showing the earbuds, charging case, and live Left / Right / Case battery rings.
- **Listening Mode & Audio Controls**: Segmented Transparency, Adaptive, Noise Cancellation, and optional Off listening modes (capability-gated per device), Personalized Volume, Conversational Awareness, real Android `DynamicsProcessing` Loud Sound Reduction, Automatic Ear Detection, Microphone Mode, and Sleep Auto-Pause.
- **Live Head Tracking**: Real-time Android Gyroscope & Rotation Vector head orientation avatar (`Pitch` / `Yaw`), live scrolling dual-trace horizontal/vertical angular velocity waveform, and interactive Nod ("Yes") / Shake ("No") gesture testing.
- **Sound Studio & Touch Studio**: 10-band Android AudioFX Equalizer with custom local Room presets, Bass Boost, Spatial Virtualizer, and customizable Left/Right tap, hold, and call gesture controls.
- **Find My Earbuds**: Live BLE RSSI Radar with EMA/median filtering, compass-assisted Nearby Finder, stereo-panned Bluetooth A2DP Left/Right/Both locate tones, phone-recorded Last-Known Location map, and chronological Activity History.
- **Local-First Privacy**: Zero mandatory accounts or cloud backends — all devices, presets, and activity history stay locally on your phone via Room and DataStore.

## Supported Devices

| Device | Product Photo & 3D GLB | Battery Telemetry | Listening Modes / ANC | AudioFX 10-Band EQ |
| :--- | :---: | :---: | :---: | :---: |
| **OnePlus Nord Buds 3R** | Included | HFP / GATT / BLE Fast Pair | No ANC hardware (hidden) | Supported |
| **OPPO Enco Air5** | Included | HFP / GATT / BLE Fast Pair | ANC, Transparency, Adaptive | Supported |
| **Generic Bluetooth Audio** | Universal 3D | HFP / GATT where exposed | Standard | Supported |

## Installing the APK

1. Download **`BAZZ.apk`** using the button above (on GitHub) or via **Settings → Export / APK** in AI Studio.
2. Open the downloaded file on your Android device (Android 7.0+ / API 24+).
3. Allow installation from your browser or file manager if prompted, then launch **Bazz**.
