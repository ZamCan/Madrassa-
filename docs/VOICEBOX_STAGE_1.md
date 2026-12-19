# EduNoor VoiceBox and Neuro integration — 2026-12-19

VoiceBox is the coordination name used here for the **existing** Android
voice paths, not a new generative voice model or a second app. Repository
inspection found no existing class or repository named VoiceBox. The existing
adhan-reminder, lesson-audio and cinematic Quran implementations are retained.

## Runtime improvements

- Shared audio-focus lease: pause on interruption rather than duck speech or
  restart automatically; abandon focus on stop, error or release. Cinematic
  playback retains its validated-human-track-only manifest and integrity check;
  no audio is substituted for missing recordings. The player guards repeated
  starts during asynchronous checksum/prepare and reacquires focus after a
  manual resume.
- Educational audio: constrain playback to the existing numeric MP3 asset
  names, release audio and reset the lesson/library UI on completion,
  interruption, error or user stop. Existing audio is unchanged and remains
  explicitly uncertified as authentic recitation.
- Local neutral reminders: select a matching-language installed voice declared
  offline by Android TTS (Swahili, Arabic or English); no English fallback for
  Swahili, no network voice, synthesis of Quran or authentic adhan. Respect the
  spoken-reminder setting. Finish async broadcasts on TTS completion/errors or
  an eight-second overall deadline. Use the saved calculation parameters in
  scheduling and revalidation; persist them locally. Provide an opt-in neutral,
  low-importance text notification, including on Android 15+ where background
  audio focus may be denied. A user can deny notifications, and then reminders
  may be silent; requesting foreground-service/background playback is not part
  of this change. No new online endpoint or learner data collection.
- Existing one-reciter cinematic and local lesson paths remain separate from
  the research-only Neuro models. No generic TTS is allowed to replace Quran
  recitation or adhan.

## Network and training boundary

GitHub versioned source -> private Deepnote notebook -> three independent
Neuro research tracks -> private, checksum-verified candidate evidence ->
review-gated package (not yet implemented) -> eventual offline Android runtime.
VoiceBox playback uses its own local media/TTS paths. No model or private
voice data is pushed through sites or to the Android runtime.

The private real-data preflight now requires the independently frozen manifest
digest, invokes the common three-track provenance, rights, waveform and
speaker/group/hash separation validator, and reports aggregate split counts.
Each track requires at least 30 calibration speakers to even be potentially
eligible for the existing experimental confidence gate. This is not a
sufficient condition, a rights determination, a training run or release
approval. The report must stay private. Run only on independently reviewed
authorized data, never existing lesson assets or Quran Foundation material:

```sh
python training/real_data_preflight.py --manifest /private/manifest.jsonl \
  --audio-root /private/audio --expected-manifest-sha256 <reviewed-digest>
```

No such human corpus was supplied, so no real preflight or real-data training
was performed. Tests use temporary artificial fixtures or mocked metadata.
The source-pinned Deepnote notebook includes the new preflight tests and a
third reproducible synthetic-only training experiment.

## Local research evidence

Additional independent fixture/model seeds 61983/211, 35 sequence epochs,
100 clip epochs. Run ID `828534264cb24aab87e7e3add6f0f91b`.
Token clips 15/16, sequence 24/24 exact (12/12 repeated-token),
Tajweed event 16/16 on artificial tones only. All three gates failed
closed, accepting 0/56 test records. No checkpoint is checked into Git.
This **does not measure actual religious speech or learner ability**.

## Verification boundaries and next steps

- The previous main branch's Android and Neuro workflows passed. This
  change adds JVM unit cases for voice selection and file isolation and
  five Python preflight tests. All 40 Python tests passed locally and the four notebook cells completed all three synthetic runs. Current PR CI must pass before merge. The
  local workspace has Python/NumPy but no Android SDK or Java compiler.
- Deepnote MCP returned API v2 HTTP 403; browser sign-in was blocked pending
  Google security verification. No live project sync or hosted training
  confirmed. Import the pinned notebook only in an authorized workspace.
- On real hardware (including Android 15), verify installed/uninstalled
  Swahili, Arabic, English voices, airplane mode, reminder opt-in/denial,
  focus denial, interruption by phone/music, manual resume, clip completion,
  and TTS cleanup. Check notification and late-alarm behavior. Verify
  separately licensed authentic human audio, including accurate ayah mapping.
- ONNX conversion, model/runtime parity, independently cleared real data,
  human religious review, release signatures, and physical-device checks
  remain required. No deployed model, hosted app or production certification.
