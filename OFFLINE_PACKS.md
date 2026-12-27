# Mira Agent: offline model packs (planned, not yet wired into code)

Status: links found from sherpa-onnx docs and releases. NOT yet tested by download or build.

## Speech to text (hear the user)
- Whisper tiny, multilingual, int8 (Bengali, Hindi, English in one model)
  - Source: sherpa-onnx ASR models, tag `asr-models`, file `sherpa-onnx-whisper-tiny.tar.bz2` (name to confirm)
  - Size: about 100 MB (third-party Live Translator pack lists ~98 MB for the same model)
- Bengali only, streaming Zipformer (optional, may be more accurate for Bengali)
  - `sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09` (Bengali), tag `asr-models`

## Text to speech (Mira speaks)
- Kokoro multi-lang v1.1, int8 (English and Hindi voices, male and female)
  - Source: tag `tts-models`, file `kokoro-int8-multi-lang-v1_1.tar.bz2`
  - Size: about 166 MB (third-party pack lists this model at ~166 MB) + espeak data ~17 MB
- Bengali TTS: NOT found in sherpa-onnx's list I checked. Bengali speech output stays on phone TTS until a model is found.

## Voice check (already in app)
- `speaker.onnx` (3D-Speaker CAM++), about 28 MB

## Rough total
- Whisper ~100 MB + Kokoro ~185 MB + speaker ~28 MB + OCR ~20 MB = about 330 MB
- APK will be large, as you agreed. Build time on GitHub Actions goes up.

## Open checks before coding
1. Exact file names and sizes (download once in the build and print the sha256).
2. Which Kokoro speaker IDs are female for English and Hindi.
3. sherpa-onnx Kotlin API names for OfflineRecognizer and OfflineTts in the version we use.
