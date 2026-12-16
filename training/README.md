# Neuro foundation
Use Python 3.11 in an isolated virtual environment. Install with python -m pip install -r training/requirements-neuro.txt. Versions are initial pins pending compatibility and security checks. No models or recordings are included. Use licensed data, speaker-disjoint evaluation and qualified Tajweed annotations. Sequence alignment is not pronunciation assessment. Do not emit corrections without calibrated acoustic confidence. Android ONNX dependency resolves via Gradle; training packages stay outside the APK.


## Experimental acoustic tracks

See [ACOUSTIC_BASELINE.md](ACOUSTIC_BASELINE.md) for the independent recitation-token and Tajweed-event clip classifiers, the strict data intake gate, synthetic verification and the remaining real-training blockers. No actual Quran recitation or Tajweed speech corpus was trained; the candidate models must not be deployed.

## Stage 2

See [NEURO_STAGE_2.md](NEURO_STAGE_2.md) for ordered CTC sequence recognition, independent calibration speakers, fail-closed selective prediction, source-recording grouping, 29 passing tests and two reproducible synthetic CTC runs. Real recitation and Tajweed data remain gated by independent rights and annotation review.
