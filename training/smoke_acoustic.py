"""Generate artificial tones only; exercise separate engine training paths."""
from __future__ import annotations

import argparse
import json
import tempfile
import wave
from pathlib import Path

import numpy as np

from acoustic_baseline import RATE, ENGINES, SPLITS, CALIBRATED_SPLITS, digest_file, run


def generate(root: Path, *, calibrate: bool = False, seed: int = 827) -> Path:
    root.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(seed)
    records = []
    for engine_index, engine in enumerate(ENGINES):
        for split in (CALIBRATED_SPLITS if calibrate else SPLITS):
            for speaker_index in range(2):
                speaker = f"synthetic-{split}-{speaker_index}"
                for class_index, label in enumerate(("tone_low", "tone_high")):
                    for clip_index in range(4):
                        record_id = f"{engine}-{speaker}-{label}-{clip_index}"
                        path = root / f"{record_id}.wav"
                        duration = rng.uniform(0.23, 0.33)
                        t = np.arange(int(RATE * duration)) / RATE
                        frequency = (350 + engine_index * 180 + class_index * 1050
                                     + speaker_index * 12 + rng.uniform(-10, 10))
                        samples = (0.2 * np.sin(2 * np.pi * frequency * t + rng.uniform(0, 6))
                                   + rng.normal(0, 0.012, len(t)))
                        with wave.open(str(path), "wb") as wav:
                            wav.setnchannels(1)
                            wav.setsampwidth(2)
                            wav.setframerate(RATE)
                            wav.writeframes(np.clip(samples * 32768, -32768, 32767).astype("<i2").tobytes())
                        records.append({
                            "record_id": record_id, "engine": engine, "split": split,
                            "speaker_id": speaker, "recording_group_id": record_id,
                            "label": label, "audio": path.name,
                            "sha256": digest_file(path), "source": "generated synthetic tones",
                            "license": "synthetic fixture; no human recordings",
                            "rights_evidence": "generated locally for pipeline testing",
                            "annotation_source": "synthetic tone generator; not religious labels",
                            "synthetic": True, "training_permitted": True,
                            "evaluation_permitted": True, "rights_reviewed": False,
                            "consent_verified": False, "annotation_reviewed": False,
                            "qualified_tajweed_review": False,
                        })
    manifest = root / "manifest.jsonl"
    manifest.write_text("".join(json.dumps(row) + "\n" for row in records), encoding="utf-8")
    return manifest


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        manifest = generate(root)
        reports = run(manifest, root, args.output, synthetic=True,
                      evaluate_test=True)
    for report in reports:
        print(f"{report['engine']}: synthetic-only; "
              f"split counts={report['split_counts']}; "
              f"test accuracy={report['test']['accuracy']:.3f}; "
              f"macro-F1={report['test']['macro_f1']:.3f}; "
              f"checkpoint={report['checkpoint_sha256']}")
    print("No Quran, speech, Tajweed or production model was trained.")


if __name__ == "__main__":
    main()
