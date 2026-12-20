# EduNoor 0.16: VoiceBox integration checkpoint

This companion change is based on the 0.16 integration candidate, not a replacement
of its reader, Hifz, school, and academic implementation. PR #9 is already merged
and its post-merge Android and Neuro checks passed. PR #10 is a separate
integration candidate; its successful build is not evidence of rights, device
acceptance, or production readiness.

## Compatibility changes

- Retain the 0.16 published reader and translations. Cinematic audio requires
  an explicit human-recitation manifest, named reciter, riwayah, source,
  license, canonical verse path, and SHA-256. Missing/invalid packs leave the
  reader usable and audio unavailable. A content hash is not religious or
  rights certification.
- Remove the incorrect fallback that labeled existing, independently
  uncertified lesson clips as the selected named reciter. Preserve access to
  those original assets through a separately labeled educational library
  and existing lessons; provide a direct button to the new full audio reader.
  Named reciter audio remains available from chosen/downloaded sources only
  under the existing consent and provenance rules.
- Preserve 0.16 media service/background controls, but require manual Play
  after transient interruption; never automatically restart speech when audio
  focus is regained. Installed offline voices must report installed features.
- Restore a localized neutral notification at validated prayer times. Keep
  the new regional calculation and rolling schedule and separate recorded
  opening service. Text fallback does not imply authentic full adhan and
  requires enabled system notifications; speech is not synthesized as adhan.

## Separate tracks and release gates

- Neuro: the original three acoustic research tracks, confidence gates,
  synthetic notebook and private real-data preflight stay unchanged. No
  model weights, student recordings, or real Quran speech training were
  added here; Deepnote hosted execution has not been verified.
- Hifz: on-device Android speech recognition is a practice aid,
  not a validated Neuro model, Tajweed adjudication or religious certification.
- Quran Foundation material remains runtime-only; no training/evaluation.
  The independent 0.16 textual retrieval index is derived from named Tanzil
  and QuranEnc editions; the source list alone does not establish permission
  for its machine-learning method. Independently verify the permitted use
  of each source and the derived index before approving the combined release,
  and do not run further index training outside the approved scope.
- Validate publisher and audio permissions (including optional remote
  reciters and the recorded opening); source labels and hash checks are not
  a substitute for review. No external data or providers are contacted by this
  change.
- Before public release, check physical devices (offline and connected),
  named reciter absence, cache integrity, interruptions and notification
  denial, private recording lifecycle, school/tenant authorization and
  owner-controlled production signing. Local app behavior stays independent
  of the hosted training platform.

The companion PR must pass its own Android checks and the final integration
candidate must be revalidated.
