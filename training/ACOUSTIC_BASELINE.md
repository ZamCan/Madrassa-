# EduNoor Neuro — independent acoustic training baseline

Status: **synthetic pipeline verified only; no real model trained or released**.
Continuation of `engine/neuro-foundation` (766200e0), which adds Android ONNX
Runtime and bounded deterministic token-sequence alignment. This baseline is a
separate offline research tool; the app, existing Java alignment, Torch
requirements, SQLite, and UI are unchanged. ZamQ remains a separate programme.

## Engine boundaries

| Experimental track | Input | Label | Not yet supported |
| --- | --- | --- | --- |
| `recitation_token` | Presegmented audio clip | Reviewed token/phonetic-unit class ID | Continuous ASR, forced alignment, trusted recognition |
| `tajweed_event` | Presegmented audio clip | Independently reviewed Tajweed event class ID | Automatic correction, rule validation or scholarly certification |

Each track fits its own small softmax classifier over deterministic log-band
energy features. These are sanity baselines before a stronger acoustic model
(e.g. CTC for continuous recitation). A classifier prediction does not establish
that a learner pronounced a Quranic word correctly, and the existing sequence
alignment only compares recognized text tokens to an expected sequence.
Prediction confidence is not calibrated; do not integrate these candidate
checkpoints into learner-facing decisions, grading, or religious explanations.
No model weight, audio recording, or corpus is checked into Git.

## Reproduce the smoke test

Use a separate Python environment for this baseline (tested on Python 3.12.16,
NumPy 2.3.5; Python 3.11 compatibility has not been tested here). From repo root:

```sh
python -m venv training/.venv-baseline
# macOS/Linux
. training/.venv-baseline/bin/activate
# Windows PowerShell: training\.venv-baseline\Scripts\Activate.ps1
python -m pip install -r training/requirements-baseline.txt
python -m unittest discover -s training -p 'test_acoustic_baseline.py' -v
python training/smoke_acoustic.py --output /private/location/edunoor-smoke-run
```

The generator uses artificial tones only, with no speech, scripture or religious
labels. It creates temporary, distinct WAV fixtures, then destroys them. Outputs
are a separate candidate NPZ (non-pickle arrays) and JSON metrics per track,
plus run metadata. Use a new private output directory on each run; never commit
private manifests, audio, or candidate weights.

## Prepare genuinely audited data (blocked until supplied)

For the current stage-2 recording-group contract, CTC sequence annotations and
optional independent calibration split, see [NEURO_STAGE_2.md](NEURO_STAGE_2.md).

Use private, access-controlled, independently rights-cleared audio.
Quran Foundation material is explicitly excluded from training **and**
evaluation; its permitted content may only be used at runtime under its terms.
Do not extract existing bundled lesson audio or translations as training data
without independently verified rights and appropriate labels. Protect speakers,
especially children; record consent and applicable guardian permission where
required. Keep names and personal details outside manifests, in an access-
controlled audit register. Do not infer speaker identity from filenames.

Normalize clips separately to 16 kHz, 16-bit mono PCM WAV, 0.1–6 seconds.
Version the dataset and record sample transformation/provenance in the audit
register. A private UTF-8 JSONL manifest requires, per clip:

| Field | Meaning |
| --- | --- |
| record_id | Unique opaque stable ID |
| engine | recitation_token or tajweed_event |
| split | train, validation or test |
| speaker_id | Stable pseudonymous globally unique speaker ID |
| recording_group_id | Original source recording ID, shared by all derived clips (required for real data) |
| label | Reviewed class ID from a versioned taxonomy, not a free-form religious claim |
| audio | Path relative to private audio root |
| sha256 | SHA-256 of exact WAV bytes |
| source | Independently audited source identifier |
| license | Exact licence and permitted uses, not a guessed label |
| rights_evidence | Private audit record reference supporting training **and** evaluation |
| annotation_source | Versioned reviewed annotation reference |
| synthetic | false for real, true only for generated fixtures |
| training_permitted, evaluation_permitted | Explicit verified rights for both uses |
| rights_reviewed, consent_verified, annotation_reviewed | True only following actual review |
| qualified_tajweed_review | Mandatory true for genuine Tajweed clips only |

The validator rejects malformed metadata, missing rights, known Quran Foundation
references, tampered or malformed audio, path escape, duplicate recordings within
a track, shared speaker IDs or exact audio hashes across splits, mixed real and
synthetic data, and missing label coverage per split. It is not a substitute for
licensing, annotation, speaker-identity or near-duplicate audits. Avoid leakage
by grouping original recordings, related segments and speakers before making
splits. Establish independent evaluation, including representative dialects,
recording conditions, microphones, ages and relevant mistakes under proper
consent. Keep test data frozen and untouched for final evaluation.

Training command (only after review; specify one engine or omit to train both):

```sh
python training/acoustic_baseline.py --audited-real-data \
  --manifest /private/dataset/manifest.jsonl \
  --audio-root /private/dataset/audio \
  --output /private/runs/recitation-v1 \
  --engine recitation_token --epochs 100 --seed 42
```

Run the same command with `--engine tajweed_event` and a distinct output path
for the second track. Train/validation examples are featurized in memory; this
small baseline is not a distributed deep-learning trainer. It selects candidate
weights using validation loss, exports per-engine accuracy, macro F1,
cross-entropy, labelled confusion matrix, split/speaker counts and checksums.
Use `--evaluate-test` only with a frozen configuration, not for tuning. Candidate
checkpoints are always marked non-release-eligible in the metrics.

## Verification recorded on 2026-12-16

Local Python 3.12.16 / NumPy 2.3.5; 14/14 unit tests passed. Artificial tones only,
96 clips total (48 per track), distinct synthetic speaker IDs across splits,
2 synthetic IDs per split, 16 clips per split per track.

| Synthetic track | Test accuracy | Macro F1 |
| --- | ---: | ---: |
| recitation_token | 1.000 | 1.000 |
| tajweed_event | 1.000 | 1.000 |

These numbers only establish the simplistic fixture is learnable and that
separate classifiers, manifests and checkpoints flow through the pipeline.
They are **not metrics of Quran recognition or Tajweed performance**. The
rights-cleared real dataset, vocabulary/rule taxonomy, larger model, calibration
and scholarly/device validation are all still outstanding. Android build and
second-device testing were not performed for this Python-only checkpoint.

Next: supply independently licensed and reviewed recordings, freeze labelled
speaker-disjoint splits, benchmark the real baseline, design a sequence model
and compare against the same split, then calibrate abstention using qualified
review. Only after evidence should a model be exported/validated for Android.
