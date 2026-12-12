# Lightweight Offline Model Layout (Android 6.0+ / All ABIs)

The 658 MB Nemotron encoder has been removed and replaced with the lightweight **Shenava-Rizeh v1.0** Persian FastConformer-CTC model (~117 MB), keeping the entire AI stack compact (~162 MB total):

```
models/
├── shenava-fa/
│   ├── model.onnx             (~117 MB, PersianML/Shenava-Rizeh-v1.0-sherpa-onnx)
│   └── tokens.txt
├── vad/
│   └── silero_vad.onnx        (~1.8 MB, k2-fsa/sherpa-onnx / snakers4/silero-vad)
└── tiny-ava/
    ├── g2p_encoder.onnx       (mallahyari/tiny-ava / persian-g2p-tiny)
    ├── g2p_decoder.onnx
    ├── tiny-ava-v2.onnx       (~34.4 MB, mehdi-hf/tiny-ava)
    └── tiny-ava-v2.json       (Unified FA+EN IPA table; Voice ID 0 = Parisa)
```

Run `./scripts/prepare_offline_bundle.sh --bundle-apk` (or `.ps1 -BundleApk`) to download all remaining models and multi-ABI `libsherpa-onnx-jni.so` libraries directly into the project.
