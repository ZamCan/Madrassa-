# Cinematic audio pack v1
The first native player accepts bundled assets only. Existing lesson audio is deliberately excluded. It supports one named human reciter, full-ayah tracks, sequential playback within a surah, seek, pause, repeat, translation selection and two neutral themes. It does not yet support phrase-level synchronization, curated images, multiple reciters, downloading, or background audio.

Install the existing checksum-verified corpus and translation manifests (see MushafReaderActivity), then supply:
- quran/cinematic/manifest.json: object with nonempty source, license, reciter, riwayah; kind must be human-recitation; tracks is an array.
- Each track: surah, ayah, asset (quran/cinematic/audio/SSSAAA.mp3), sha256 (64 hex chars).
- All audio paths must use the same canonical surah/ayah identifiers as the validated corpus.
- Verify rights, reciter identity, exact ayah mapping and audio contents independently before packaging; hashes establish integrity, not authenticity. No invented metadata or audio substitutions.
- Audio assets are checked on a worker thread before opening the Android MediaPlayer. Absent resources remain visibly unavailable. Full verse text is rendered from the validated corpus, not screenshots or generated text.

Release target 2026-12-08 (target, not a completion claim):
Dec 5: navigation and native player baseline, CI.
Dec 6: acquire and validate lawful Arabic/translation/reciter packs, curate images and reviewed phrase cues, complete integration.
Dec 7: regression testing, offline/device/RTL checks, correct blockers.
Dec 8: release only after verified coverage and installable APK/device checks. Do not label absent resources or untested modules ready.
