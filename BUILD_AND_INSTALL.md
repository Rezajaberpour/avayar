# Avayar (آوایار) — Persian Offline Intelligent Voice Assistant

## Architecture Overview
- **Zero-Network Guarantee**: `AndroidManifest.xml` explicitly removes `INTERNET` and `ACCESS_NETWORK_STATE`, and all cloud/network SDKs are excluded.
- **Wide Device Compatibility**: Configured with `minSdk = 23` (Android 6.0+) through Android 16+ across `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`.
- **Memory Management (`memory/MemoryManager.kt`)**: Adaptive ORT thread budgeting, memory pattern optimization, disabled greedy CPU arena allocation, `onTrimMemory` release hooks, bounded 18s audio capture, capped 40-message history, and a manual engine-memory release control.
- **Speech-to-Text (`asr/PersianAsrEngine.kt`)**: Lightweight `PersianML/Shenava-Rizeh-v1.0-sherpa-onnx` (~117 MB FastConformer-CTC, Apache-2.0) loaded via `sherpa-onnx` `OfflineRecognizer` (`modelType = "nemo_ctc"`) + `SileroVadModelConfig` at 16 kHz mono PCM16. The previous 658 MB Nemotron model was removed.
- **Text-to-Speech (`tts/PersianTtsEngine.kt`)**: Microsoft ONNX Runtime (`onnxruntime-android:1.22.0`) running `g2p_encoder.onnx`, `g2p_decoder.onnx`, and `tiny-ava-v2.onnx` supporting **Parisa (Voice ID 0)**, **Mana (Voice ID 2)**, and **Maya (Voice ID 3)** at 24 kHz mono PCM16 (`audio/AudioPlayer.kt`).
- **Copied Text Reader (`ui/TextReaderScreen.kt`)**: Dedicated **متن‌خوان** tab with large scrollable text field, live word/character/duration stats, clipboard paste, and voice selector (`Parisa`, `Mana`, `Maya`).
- **Command Processor (`command/PersianCommandProcessor.kt`)**: Local Persian/Arabic normalization, ZWNJ handling, and extensible handlers (`سلام`, `راهنما`, `توقف`, `تکرار کن`, `ساعت چنده`, `وضعیت دستگاه`).
- **About & Attribution (`ui/AboutLicensesScreen.kt`)**: Includes **سپاهان داده زرین**, **Powered by tiny-ava (Mehdi Allahyari / OncillaAI)**, and bundled open-source licenses (`LICENSES/` & `assets/licenses/`).

## Preparing the Offline Model Bundle (Development Machine)

Run the included script on your development PC (Linux/macOS or Windows PowerShell) to download all verified lightweight ONNX models (`Shenava-Rizeh v1.0`, `Silero VAD`, `Tiny-Ava v2` + `G2P`) and extract `libsherpa-onnx-jni.so` for all 4 ABIs:

```bash
# Linux / macOS: creates offline-bundle/models/ + extracts jniLibs
chmod +x scripts/prepare_offline_bundle.sh
./scripts/prepare_offline_bundle.sh

# Optional: also copy models directly into app/src/main/assets/models/ for a self-contained sideload APK
./scripts/prepare_offline_bundle.sh --bundle-apk
```

Windows PowerShell:
```powershell
.\scripts\prepare_offline_bundle.ps1
# Or with APK bundling:
.\scripts\prepare_offline_bundle.ps1 -BundleApk
```

### Direct Download, Internal Save & Auto-Connect on Phone
1. Build and install the APK (`./gradlew assembleDebug`).
2. Tap **دانلود مستقیم** inside the **مدل‌ها** tab to download each model in your system browser (zero `INTERNET` permission inside Avayar).
3. Tap **ذخیره فایل‌های دانلودشده** (to select downloaded files directly) or **اتصال خودکار پوشه مدل‌ها** (persists folder access so new browser downloads are automatically saved inside `filesDir/models/` and auto-connected on app resume).

## Build & Unit Test Commands
```bash
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
```
