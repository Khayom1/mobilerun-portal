# Offline Tajik reply voice (optional, personal use)

The default and existing English Phonon/supported Android system voice path are unchanged.
In the main Skydive card's options, outside an active conversation, choose **Offline Tajik voice (experimental)**.
Only after selecting **Download and test** will the app fetch the voice (109 MiB) over an unmetered network.
If a preview is readable to you and the phone itself passes both speed thresholds, you may enable it.
Declining, canceling or failing the test leaves it disabled. An opted-in voice is lazily initialized on
the voice worker; if actual synthesis falls below the threshold it automatically disables itself.
No reply text goes to a voice provider. No model files are bundled in an APK or committed into Git.
Android's genuinely Tajik installed offline voices may be used otherwise; the app won't substitute a Russian voice
for confidently classified Tajik. Existing live microphone, ChatGPT audio, session/auth and text-entry behavior are not changed.

## Source, license and pin

- Original model and attribution: Meta/Facebook MMS-TTS VITS Tajik ISO 639-3 tgk, [checkpoint](https://huggingface.co/facebook/mms-tts-tgk/tree/df7cb4bd7ab732587045120cb502d5bda8d8c68c).
- The Android-compatible ONNX export is derived from MMS by Will Wade, [conversion source](https://github.com/willwade/mms-tts-multilingual-models-onnx), [pinned derivative repository](https://huggingface.co/willwade/mms-tts-multilingual-models-onnx/tree/4f49fc254f11ddb0e35fbf25b6e48b04463a6779/tgk).
- Original and derivative model are under [Creative Commons Attribution-NonCommercial 4.0](https://creativecommons.org/licenses/by-nc/4.0/) (not a commercial license). The experimental setting includes that disclosure before the user starts a download. It is intended only for personal noncommercial use.
- model.onnx: 114019332 B, SHA-256 `45cc7aecb4b7dae96a8ace8a72e09b00eaf311e2f1bb69f44da7013eb275cfeb`.
- tokens.txt: 449 B, SHA-256 `16f3918b85b7ba3c9346dd0934acc415697ed22dcc9d7793dc80034b2f8abf0d`.
- Runtime: same official sherpa-onnx v1.13.8 arm64 Android runtime as Tajik STT; no second runtime added. Apache 2.0 code/runtime license and model CC BY-NC apply separately.
- Storage: app-private no-backup folder, fixed revision, atomic installation after checking size and SHA-256.

## Measured desktop evidence, 2026-12-30

Used the above exact hash-verified files with sherpa-onnx/core 1.13.8 on cloud x86_64 CPU.
No GPU; 1 GiB address-space limit; two runs, one at a time. RTF = synthesis seconds / generated audio seconds.
These are **not Galaxy A35 measurements**.

| Threads | Load s | Short sample synth/audio/RTF | Medium sample synth/audio/RTF | Long sample synth/audio/RTF | Max RSS MiB |
| --- | ---: | --- | --- | --- | ---: |
| 2 | 2.086 | 0.838/1.185/.707 | 1.850/2.405/.769 | 2.952/3.746/.788 | 244.5 |
| 4 | 1.478 | 1.143/1.237/.924 | 1.939/2.420/.801 | 2.246/3.528/.637 | 244.1 |

A separate contended 2-thread run was much slower (RTF 1.65–2.03, load 4.47 s).
Consequently no device is assumed to be fast enough, and the isolated desktop cold start would itself fail the stringent user-facing gate.
The phone gate requires first synthesis and first model load together ≤2.2 s; every short synthesis ≤1.2 s and RTF ≤0.8.
Real conversation uses ≤24-character word-boundary chunks, conserving memory and beginning playback as soon as the first chunk is synthesized.
OS memory is checked before load; only two CPU threads used.
Standalone tests verified text routing, preservation of Tajik-specific letters, digit pronunciation, unsupported text handling, and the threshold arithmetic.

A separately tested actual original Tajik sentence `Ман метавонам бо забони тоҷикӣ ба шумо кӯмак кунам.` generated a non-silent 3.891-second 16kHz waveform.
The independent offline Tajik ASR transcribed that sentence word-for-word; a short greeting/name misrecognized the name.
This is evidence of intelligibility, not proof of a natural voice. Native speaker and physical handset acceptance still required.
