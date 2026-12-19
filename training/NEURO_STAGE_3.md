# EduNoor Neuro — coordinated research, 2026-12-19

Research only: no human audio or real religious labels, no trained weights in Git,
no deployed app model, and no cloud run claimed. This stage extends the isolated
Stage 2 experiments without changing the Android runtime, database or backend.

## Implemented and exercised

- A coordinated runner validates one manifest across all three tracks, including
  cross-engine speaker, original recording group and audio-hash leakage checks.
  Each track retains independent weights and evaluation; the same manifest
  checksum binds all three reports to the run. The independent clip fixture seed
  is now configurable.
- Sequence CTC supports a fourth, independent calibration split; whole decoded
  hypotheses are scored by summed CTC path probability (not a validated calibrated
  posterior). Empty decoded sequences have zero confidence. The same fixed
  threshold and accepted-speaker error bound as clip tracks applies independently.
  Derive token insertions/deletions/substitutions by minimum edit alignment;
  these are not timing, articulation or pronunciation assessments.
- Candidate checkpoint hashes and embedded engine/synthetic/feature metadata are
  verified before writing a coordinated research-only completion marker.
  Any failed gate must have a null threshold and zero accepted test records.
  A missing, tampered or inconsistent candidate cannot complete the flow.
  The envelope uses a source fingerprint, fixture/model seeds, shared manifest
  digest, independent metrics and explicit release-ineligible flags.
- Repaired the notebook's escaped line endings; it pins all research Python
  source and the NumPy requirement via Git blob digests. Notebook cells compile
  and execute locally; CI can run the same notebook without a Jupyter server.
- Corrected the single unescaped apostrophe in the default Swahili
  dashboard Quran-level label that blocked Android resource compilation in
  Actions run 47551098031. No change to UI architecture or other lesson content.

## Reproduce

Python 3.12; isolated environment with NumPy 2.3.5:
```sh
python -m pip install -r training/requirements-baseline.txt
python training/check_notebook.py
# Or a fresh private coordinated run:
python training/neuro_flow.py --output training/runs/unique-run --fixture-seed 2917 --model-seed 53 --epochs 35
```

The runner generates temporary artificial tone files, then removes those inputs.
Its private run folder contains candidate checkpoints and metrics; do not publish
checkpoints or treat the flow marker as a release registry. For subsequent source
changes renew the notebook source hash list after review.

## Local execution evidence

Python 3.12.16 / NumPy 2.3.5. All **35/35 automated tests passed**.
All four Python notebook cells executed successfully. Each coordinated run used
one unified, four-way split: 120 artificial sequence clips (48/24/24/24) and
128 artificial clip-classification samples (64 per track, 16 per split).
Neither test split selected a checkpoint or threshold.

| Independent track | Fixture 2917 / model 53 | Fixture 8471 / model 101 |
|---|---:|---:|
| Recitation token | 15/16 (93.75%) | 16/16 (100%) |
| CTC sequence | 24/24 exact, 0 token edits | 24/24 exact, 0 token edits |
| Repeated-token sequences | 12/12 | 12/12 |
| Tajweed event | 16/16 (100%) | 16/16 (100%) |
| Confidence acceptance (all three tracks) | 0/56 | 0/56 |

Both runs produced three separate, checksum-verified private checkpoints.
Synthetic fixtures have too few independent calibration groups to satisfy the
gate; **all three independent confidence gates abstained on every test record**.
A 93.75% clip result is not hidden or retuned. These numbers measure only
artificial-tone fixtures, not recitation accuracy, learner ability or Tajweed.

Source fingerprint:
`d24235a5d4ab9f53df870939d1fa9bb461760c5d996bf9527d6525da18c4f390`.

Local run IDs:
- `2165afb8cd7740d8a85a8042a896df31`
- `ab88f25792fa41608cb64284b6e9a2fc`

## External and production gates still closed

Deepnote MCP returned HTTP 403: workspace plan lacks API v2 on 2026-12-19.
The corrected, source-pinned notebook is a portable handoff, not evidence of
hosted execution. A workspace owner must enable the necessary access or import
and run it privately. No third-party site, data app, API endpoint or Android
model was connected. The shared envelope is an actual local inter-engine
research contract; it is not an online transport. Keep existing offline paths.

Before any real training, obtain explicit rights/consent, independently
review source and labels, document legal readings, freeze speaker-disjoint
evaluation and calibration, and keep Quran Foundation material out of training.
No candidate corpus was approved/downloaded here. A real deployment also
requires signed, reviewed ONNX export, parity and safety evaluation, APK
verification on a second device, and authorization/privacy checks. Missing
evidence must block release, not be substituted with synthetic scores.
