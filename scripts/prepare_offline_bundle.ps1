param(
    [switch]$BundleApk,
    [string]$SherpaVersion = "1.12.14",
    [string]$BundleDir = "offline-bundle"
)

$ErrorActionPreference = "Stop"
$ModelsDir = Join-Path $BundleDir "models"

New-Item -ItemType Directory -Force -Path (Join-Path $ModelsDir "shenava-fa") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $ModelsDir "vad") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $ModelsDir "tiny-ava") | Out-Null

function Get-FileIfMissing([string]$Url, [string]$Dest) {
    if ((Test-Path $Dest) -and ((Get-Item $Dest).Length -gt 0)) {
        Write-Host "[SKIP] $Dest already exists"
        return
    }
    Write-Host "[GET ] $Url -> $Dest"
    Invoke-WebRequest -Uri $Url -OutFile "$Dest.tmp" -UseBasicParsing
    Move-Item -Force "$Dest.tmp" $Dest
}

$ShenavaBase = "https://huggingface.co/PersianML/Shenava-Rizeh-v1.0-sherpa-onnx/resolve/main"
Get-FileIfMissing "$ShenavaBase/model.onnx?download=true" (Join-Path $ModelsDir "shenava-fa/model.onnx")
Get-FileIfMissing "$ShenavaBase/tokens.txt?download=true" (Join-Path $ModelsDir "shenava-fa/tokens.txt")

Get-FileIfMissing "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx" `
    (Join-Path $ModelsDir "vad/silero_vad.onnx")

$TinyAvaGh = "https://github.com/mallahyari/tiny-ava/raw/refs/heads/main/android-app/app/src/main/assets"
$TinyAvaHf = "https://huggingface.co/mehdi-hf/tiny-ava/resolve/main/onnx"
Get-FileIfMissing "$TinyAvaGh/g2p_encoder.onnx" (Join-Path $ModelsDir "tiny-ava/g2p_encoder.onnx")
Get-FileIfMissing "$TinyAvaGh/g2p_decoder.onnx" (Join-Path $ModelsDir "tiny-ava/g2p_decoder.onnx")
Get-FileIfMissing "$TinyAvaHf/tiny-ava-v2.onnx?download=true" (Join-Path $ModelsDir "tiny-ava/tiny-ava-v2.onnx")
Get-FileIfMissing "$TinyAvaHf/tiny-ava-v2.json?download=true" (Join-Path $ModelsDir "tiny-ava/tiny-ava-v2.json")

$AarPath = Join-Path $BundleDir "sherpa-onnx-$SherpaVersion.aar"
Get-FileIfMissing "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$SherpaVersion/sherpa-onnx-$SherpaVersion.aar" $AarPath

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $AarPath))
try {
    foreach ($abi in @("arm64-v8a", "armeabi-v7a", "x86", "x86_64")) {
        $entry = $zip.GetEntry("jni/$abi/libsherpa-onnx-jni.so")
        if ($null -ne $entry) {
            $abiDir = "app/src/main/jniLibs/$abi"
            New-Item -ItemType Directory -Force -Path $abiDir | Out-Null
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, "$abiDir/libsherpa-onnx-jni.so", $true)
            Write-Host "[OK  ] Extracted $abiDir/libsherpa-onnx-jni.so"
        }
    }
} finally {
    $zip.Dispose()
}

if ($BundleApk) {
    Copy-Item -Recurse -Force (Join-Path $ModelsDir "*") "app/src/main/assets/models/"
}

Write-Host "Done! Lightweight offline bundle ready at: $ModelsDir"
