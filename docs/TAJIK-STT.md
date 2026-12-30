# Optional local Tajik speech recognition

Normal live Skydive voice, screen transport, and wake recognition are unchanged. Local short
dictation is an **explicit alternate input method**, not background hotword detection or a
replacement live speech stream. Install the model from Assistant settings when no live
session is active, then use Tajik voice typing in the typed-input panel (mute the live
microphone first). The user starts each recording; visible Stop or about 700 ms of quiet
after speech ends it, with an eight-second maximum. Recordings are bounded RAM only and
are erased after recognition. No audio is uploaded by this feature. The editable
transcript can be returned to the typed field, or the user may explicitly enable
auto-send: one nonblank result in the same still-active session only, if measured decode
RTF is at most 0.5. The first load is separate from recognition time. Stopping/closing the
screen cancels work/releases the offline engine. No server context or ping guarantee.

## Runtime provenance

- [Official sherpa-onnx v1.13.8 static-ORT Android AAR](https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-static-link-onnxruntime-1.13.8.aar),
  unmodified, 38,691,998 bytes, SHA-256
  `b22c3fc1b6a45666d28892bb2f7694beeb77a8362d7ebd77c1a5431ec9435471`.
  Apache-2.0, includes ONNX Runtime 1.28.2 (MIT and third-party notices).
  The ARM64 JNI ELF has 0x4000 LOAD segment alignment, no separate ORT shared dependency.
  The optional feature is currently restricted to ARM64 Android 11+.
- A clean Gradle build fetches the pinned archive via `prepareSherpaRuntime` and verifies
  exact length and SHA before use. `scripts/fetch-sherpa-runtime.sh` can prefetch it for
  offline builds. It is not tracked in Git. No model or executable is downloaded on app
  startup. The executable runtime ships in the APK, with upstream licenses and ORT notices.
- Model: [krut42/voice-zipformer-tg-int8](https://huggingface.co/krut42/voice-zipformer-tg-int8)
  pinned revision `62d1f16560d27d0d1b303c7665680cd6f0781259`, Apache-2.0.
  Original Alpha Cephei Tajik Vosk non-streaming Zipformer2 v0.61; encoder and joiner int8
  quantized by krut42 (model card details). Training data attributed to
  [Peacockery/tajik-asr-corpus-v3](https://huggingface.co/datasets/Peacockery/tajik-asr-corpus-v3)
  (CC BY 4.0, per model card). Total 73,234,117 bytes (69.8 MiB). Four SHA-256/size
  records are fixed in TajikModelSpec. Download requires explicit user action, HTTPS,
  exact size/hash validation, and an atomic private no-backup directory publish.
  A partial, changed, or corrupt download is never loaded.

## Verified evidence (not a physical phone measurement)

Pinned four model files downloaded and all sizes and SHA-256 hashes independently verified.
Local Linux x64 sherpa-onnx 1.13.8 test, CPU + two inference threads, 16 kHz mono,
80-dim features, transducer greedy search. One initialization 4,144.8 ms;
process peak RSS 224,776 KiB. Test audio from
[Google FLEURS](https://huggingface.co/datasets/google/fleurs), Tajik validation row 1
(id 1612, CC BY 4.0), 6.480 s. Decode including feature feed: 617 ms, RTF 0.095.
Reference uses numeral “100”; transcription used the equivalent spoken word “сад”.
No audio sample/model bytes are committed. This measures an actual recognizer on a cloud
CPU, not handset latency. The quantized model card self-reports dev subset WER 16% and
two-thread RTF 0.11 Snapdragon 835 / 0.23 Kirin 710. Those measurements are not from
Samsung Galaxy A35. The app displays its own handset measurements. VAD, initialization,
recognition, local rendering, network and server processing are separate contributors;
a decode timing is not end-to-end assistant response time.
