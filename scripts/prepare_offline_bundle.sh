#!/usr/bin/env bash
set -euo pipefail

# Development-machine script to download all lightweight offline AI models (Nemotron 658MB removed)
# and extract multi-ABI Sherpa-ONNX JNI libraries for Android 6.0+ (API 23+).
#
# Usage:
#   ./scripts/prepare_offline_bundle.sh                # Downloads into ./offline-bundle/models/
#   ./scripts/prepare_offline_bundle.sh --bundle-apk   # Also copies into app/src/main/assets/models/

BUNDLE_DIR="${BUNDLE_DIR:-offline-bundle}"
MODELS_DIR="$BUNDLE_DIR/models"
SHERPA_VERSION="${SHERPA_VERSION:-1.12.14}"

mkdir -p "$MODELS_DIR/shenava-fa" "$MODELS_DIR/vad" "$MODELS_DIR/tiny-ava"

download_file() {
  local url="$1"
  local dest="$2"
  if [ -s "$dest" ]; then
    echo "[SKIP] $dest already exists"
    return
  fi
  echo "[GET ] $url -> $dest"
  curl -fL --retry 3 --progress-bar "$url" -o "$dest.tmp"
  mv "$dest.tmp" "$dest"
}

echo "=== 1/4 Downloading Shenava-Rizeh v1.0 Persian CTC (~117 MB) ==="
SHENAVA_BASE="https://huggingface.co/PersianML/Shenava-Rizeh-v1.0-sherpa-onnx/resolve/main"
download_file "$SHENAVA_BASE/model.onnx?download=true" "$MODELS_DIR/shenava-fa/model.onnx"
download_file "$SHENAVA_BASE/tokens.txt?download=true" "$MODELS_DIR/shenava-fa/tokens.txt"

echo "=== 2/4 Downloading Silero VAD (~1.8 MB) ==="
download_file "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx" \
  "$MODELS_DIR/vad/silero_vad.onnx"

echo "=== 3/4 Downloading Tiny-Ava v2 & Persian G2P ONNX (~43 MB) ==="
TINY_AVA_GH="https://github.com/mallahyari/tiny-ava/raw/refs/heads/main/android-app/app/src/main/assets"
TINY_AVA_HF="https://huggingface.co/mehdi-hf/tiny-ava/resolve/main/onnx"
download_file "$TINY_AVA_GH/g2p_encoder.onnx" "$MODELS_DIR/tiny-ava/g2p_encoder.onnx"
download_file "$TINY_AVA_GH/g2p_decoder.onnx" "$MODELS_DIR/tiny-ava/g2p_decoder.onnx"
download_file "$TINY_AVA_HF/tiny-ava-v2.onnx?download=true" "$MODELS_DIR/tiny-ava/tiny-ava-v2.onnx"
download_file "$TINY_AVA_HF/tiny-ava-v2.json?download=true" "$MODELS_DIR/tiny-ava/tiny-ava-v2.json"

echo "=== 4/4 Extracting Sherpa-ONNX JNI libraries for all Android ABIs ==="
AAR_PATH="$BUNDLE_DIR/sherpa-onnx-${SHERPA_VERSION}.aar"
download_file "https://github.com/k2-fsa/sherpa-onnx/releases/download/v${SHERPA_VERSION}/sherpa-onnx-${SHERPA_VERSION}.aar" "$AAR_PATH"
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
  if unzip -l "$AAR_PATH" | grep -q "jni/${abi}/libsherpa-onnx-jni.so"; then
    mkdir -p "app/src/main/jniLibs/${abi}"
    unzip -p "$AAR_PATH" "jni/${abi}/libsherpa-onnx-jni.so" > "app/src/main/jniLibs/${abi}/libsherpa-onnx-jni.so"
    echo "[OK  ] Extracted app/src/main/jniLibs/${abi}/libsherpa-onnx-jni.so"
  fi
done

echo "=== Computing SHA-256 checksums ==="
(cd "$MODELS_DIR" && sha256sum shenava-fa/* vad/* tiny-ava/* > "../checksums.sha256")
cat "$BUNDLE_DIR/checksums.sha256"

if [[ "${1:-}" == "--bundle-apk" ]]; then
  echo "=== Copying models into app/src/main/assets/models/ ==="
  mkdir -p app/src/main/assets/models/shenava-fa app/src/main/assets/models/vad app/src/main/assets/models/tiny-ava
  cp -v "$MODELS_DIR"/shenava-fa/* app/src/main/assets/models/shenava-fa/
  cp -v "$MODELS_DIR"/vad/* app/src/main/assets/models/vad/
  cp -v "$MODELS_DIR"/tiny-ava/* app/src/main/assets/models/tiny-ava/
fi

echo "Done! Lightweight offline bundle ready at: $MODELS_DIR"
