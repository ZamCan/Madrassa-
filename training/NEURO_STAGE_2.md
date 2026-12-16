# EduNoor Neuro — stage 2: ordered recognition and selective prediction

**Scope:** offline research prototypes and artificial-tone experiments only.
No production Quranic speech, proficiency scoring, religious correction, Android
integration, or new external service. Continuation of the acoustic baseline
checkpoint (22631dab). The existing Android sequence alignment and ONNX runtime
dependency remain unchanged.

## Independent trainable tracks

- `recitation_token`: presegmented token-clip classification, with experimental
  temperature scaling and an independent speaker-based confidence gate.
- `recitation_sequence`: frame-level MLP with five-frame local context and
  Connectionist Temporal Classification (CTC). It learns ordered label sequences
  without supplied frame alignments, accounts for repeated tokens, and supports
  greedy and approximate prefix-beam decoding. It is not yet a validated ASR
  system or suitable for Quran memorization feedback.
- `tajweed_event`: independently trained presegmented event classifier, with the
  same confidence experiment but independent weights and evidence. Genuine
  rule-specific assessment needs reviewed legal readings, annotation guidelines
  and labelled correct/incorrect samples. Do not grade any learner.

CTC uses a log-domain forward/backward pass, validated against all possible
paths in a tiny example and finite-difference gradients. Checkpoints record
normalization, label IDs, feature version and weights; blank is reserved.
Model selection uses validation CTC likelihood, not the test set. Candidate
reports show token edit error, exact sequence match, repeated-token examples,
and optional test evaluation. Greedy and prefix-beam are reported separately.

## Data contract extension

The original rights, consent, provenance, hash and speaker-disjoint requirements
remain. Real records now also require `recording_group_id`: one stable ID shared
by all clips from a source recording. The validator rejects a group spread
across splits, even when audio hashes differ. This does *not* detect falsely
declared identities, edited near-duplicates or undeclared related recordings;
independent audit remains mandatory.

For CTC, set engine to `recitation_sequence` and replace the single label field
with `tokens`, an ordered non-empty list (1–128) of reviewed stable unit IDs.
The reserved `__blank__` ID may not occur in reference labels. Each split must
cover the training vocabulary; only data under the existing consent/rights
gates may be used. The current bounded waveform format remains 16 kHz mono
PCM16 WAV, 0.1–6 seconds; longer recitations need an independently verified
segmentation scheme with preserved verse/stop context.

For selective prediction, use `--calibrate` with a fourth, speaker- and
recording-group-disjoint `calibration` split. Validation chooses the model and
fits one temperature on a fixed grid. Calibration sees one preregistered
confidence threshold of 0.95: at least 30 accepted speakers and an exact
one-sided 95% binomial upper bound of at most 10% for any accepted error per
accepted speaker. This illustrative research gate assumes independent,
representative speaker groups. It is not a product accuracy requirement,
nor sufficient for a religious correction system. A failed gate yields no
threshold and no accepted predictions; no accepted cases means accuracy is
undefined, not 100%. A pass still does not confer release eligibility.
Optional test metrics never select a threshold or model. A real release needs
larger speaker groups, per-rule false-positive/negative limits, population and
device robustness, reviewed legal readings and scholarly approval.

## Reproduction

In the separate NumPy environment described in ACOUSTIC_BASELINE.md:

```sh
python -m unittest discover -s training -p 'test_*.py' -v
python training/smoke_neuro_v2.py --output /private/run/neuro-stage2-a --epochs 35
python training/smoke_neuro_v2.py --output /private/run/neuro-stage2-b --epochs 35 --fixture-seed 1837 --model-seed 17
```

For genuine rights-cleared sequence data only after independent audit:

```sh
python training/sequence_ctc.py --audited-real-data \
  --manifest /private/dataset/sequence.jsonl --audio-root /private/dataset/audio \
  --output /private/run/sequence-candidate --epochs 35
```

Clip classifier training remains in acoustic_baseline.py, optionally with
`--calibrate`. The baseline does not export ONNX yet and cannot be deployed as-is.
Use a fresh private output location; no recordings, model weights or real
manifests are included in Git.

## Local evidence (2026-12-16)

Python 3.12.16 / NumPy 2.3.5. 29/29 automated tests passed. Two frozen-form
synthetic CTC fixture runs, different generator and model seeds, 96 generated
clips each (48 train, 24 validation, 24 test; 6/3/3 artificial speaker groups,
60 reference tokens on test; 12 repeated-token test clips). These are artificial
tones associated with fabricated class IDs, not human speech. Both runs had
zero observed token edits and 24/24 exact sequences, including 12/12
repeated-token clips, using the final context model and both decoders.
An earlier smaller context-free development smoke run had 35% token error
with beam decoding and only 4/16 exact sequences. The development fixtures
were used during model iteration; they are not independent real-world accuracy
evidence. The second run regenerated fixtures using a different seed after the
final context model and procedure had been set.

Clip calibration experiment: 128 artificial clips, 64 per track; 16 each
train/validation/calibration/test. Both clip classifiers obtained 16/16 correct
on the artificial holdout, but only two artificial speaker IDs were available
on calibration. The exact 95% upper error bound given zero observed
speaker errors with n=2 was 77.64%. Both confidence gates correctly abstained
on every test case. No operational or religious classification is authorized.

## Dataset prospecting — not approved or downloaded

The following are pointers for a human source-rights audit, not training
permissions.

- [AQQD paper](https://doi.org/10.1016/j.dib.2026.112972) and [data listing](https://doi.org/10.7910/DVN/A8GM5Y):
  the paper describes 24,183 WAV files covering canonical readings from 309
  reciters and reports CC0. Many recordings were collected from third-party
  websites and video channels; verify the actual file-level rights, consent,
  annotations and redistribution terms. It describes variants of prescribed
  recitation, not a ground-truth dataset of learner errors.
- [Tadabur](https://huggingface.co/datasets/FaisaI/tadabur): dataset card
  describes over 1,400 hours, over 600 reciters, timestamps and CC BY-NC 4.0.
  Do not incorporate into a potentially commercial product-training corpus
  without separate permission and upstream audit.
- [Quran Lab Tajweed benchmark](https://huggingface.co/datasets/Quran-Lab/quran-tajweed-benchmark):
  describes a correct-recitation evaluation panel and private recordings of
  known errors; do not train on its test resources. Independent license,
  evaluation terms and source constraints must be reviewed before any use.

Quran Foundation material remains excluded from model training and evaluation.
No candidate above was imported or used in any run. First genuine pilot should
use explicitly permitted recordings and qualified annotations, with a frozen
source/taxonomy manifest. Establish separate correct-recitation, valid
Qira'at/waqf variants and reviewed mistake examples to measure false positives.
Do not silently merge ZamQ's independent research corpus.
