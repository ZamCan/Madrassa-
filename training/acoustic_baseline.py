"""Offline, experimental clip classifiers for EduNoor Neuro.

Not ASR, forced alignment, or a pronunciation/Tajweed assessment system.
No download, cloud API, or Android runtime side effects.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import wave
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

from confidence_gate import fit_temperature, verify_gate, selective_metrics, probabilities

import numpy as np

ENGINES = ("recitation_token", "tajweed_event")
SPLITS = ("train", "validation", "test")
SEQUENCE_ENGINE = "recitation_sequence"
CALIBRATED_SPLITS = ("train", "validation", "calibration", "test")
RATE = 16000
MAX_SECONDS = 6
FEATURE_VERSION = "log-band-energy-v1"
IDENTIFIER = re.compile(r"^[A-Za-z0-9_.:-]{1,100}$")


@dataclass(frozen=True)
class Clip:
    record_id: str
    engine: str
    split: str
    speaker_id: str
    label: str
    audio: Path
    digest: str
    tokens: tuple[str, ...] = ()


def digest_file(path: Path) -> str:
    with path.open("rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def read_audio(path: Path) -> np.ndarray:
    """Require standardized, bounded mono PCM WAV; do not resample silently."""
    if path.stat().st_size > RATE * MAX_SECONDS * 2 + 4096:
        raise ValueError("WAV exceeds bounded clip size")
    try:
        with wave.open(str(path), "rb") as wav:
            count = wav.getnframes()
            if (wav.getnchannels(), wav.getsampwidth(), wav.getframerate(),
                    wav.getcomptype()) != (1, 2, RATE, "NONE"):
                raise ValueError("Expected 16 kHz mono PCM16 WAV")
            if not RATE // 10 <= count <= RATE * MAX_SECONDS:
                raise ValueError("Clip must be 0.1–6 seconds")
            frames = wav.readframes(count)
            if len(frames) != count * 2:
                raise ValueError("Truncated PCM data")
    except (wave.Error, EOFError) as exc:
        raise ValueError("Invalid PCM WAV") from exc
    return np.frombuffer(frames, dtype="<i2").astype(np.float64) / 32768.0


def validate_manifest(manifest: Path, audio_root: Path, *, synthetic: bool,
                      engines: Iterable[str] = ENGINES,
                      require_calibration: bool = False) -> list[Clip]:
    """Fail closed on missing provenance, rights, review, or split integrity.

    Metadata attests human verification; it cannot itself prove a licence
    or speaker identity. Independently review real data before any run.
    """
    root = audio_root.resolve(strict=True)
    selected = set(engines)
    supported = (*ENGINES, SEQUENCE_ENGINE)
    splits = CALIBRATED_SPLITS if require_calibration else SPLITS
    if not selected or not selected.issubset(supported):
        raise ValueError("Unknown or empty engine selection")
    clips: list[Clip] = []
    ids: set[str] = set()
    speakers: dict[str, str] = {}
    recordings: dict[str, str] = {}
    groups: dict[str, str] = {}
    engine_recordings: set[tuple[str, str]] = set()
    required_text = ("record_id", "engine", "split", "speaker_id",
                     "audio", "sha256", "source", "license",
                     "rights_evidence", "annotation_source")
    for line_no, line in enumerate(manifest.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        try:
            row = json.loads(line)
            if not isinstance(row, dict) or any(
                not isinstance(row.get(key), str) or not row[key].strip()
                for key in required_text
            ):
                raise ValueError("Missing required textual metadata")
            for key in ("record_id", "speaker_id"):
                if not IDENTIFIER.fullmatch(row[key]):
                    raise ValueError(f"Invalid {key}; use stable opaque IDs")
            engine, split = row["engine"], row["split"]
            if engine not in supported or split not in splits:
                raise ValueError("Unknown engine or split")
            tokens = ()
            if engine == SEQUENCE_ENGINE:
                raw = row.get("tokens")
                if not isinstance(raw, list) or not 1 <= len(raw) <= 128 or any(
                    not isinstance(token, str) or not IDENTIFIER.fullmatch(token)
                    or token == "__blank__" for token in raw
                ):
                    raise ValueError("Invalid sequence tokens; provide reviewed stable IDs")
                tokens = tuple(raw)
                label = "__sequence__"
            else:
                label = row.get("label")
                if not isinstance(label, str) or not IDENTIFIER.fullmatch(label):
                    raise ValueError("Invalid label; use stable opaque IDs")
            if row.get("synthetic") is not synthetic:
                raise ValueError("Synthetic and real corpora must never mix")
            # Known forbidden Foundation sources; independent rights review
            # is mandatory and this guard is not an exhaustive source verifier.
            sources = re.sub(r"[^a-z0-9]", "", " ".join(
                row[key].casefold() for key in
                ("source", "license", "rights_evidence", "annotation_source")
            ))
            if "quranfoundation" in sources or "qurancom" in sources:
                raise ValueError("Quran Foundation material is runtime-only")
            permissions = ["training_permitted", "evaluation_permitted"]
            if not synthetic:
                permissions += ["rights_reviewed", "consent_verified", "annotation_reviewed"]
            for permission in permissions:
                if row.get(permission) is not True:
                    raise ValueError(f"Gate not satisfied: {permission}")
            if not synthetic and engine == "tajweed_event" and row.get("qualified_tajweed_review") is not True:
                raise ValueError("Qualified Tajweed annotation review is required")
            if not re.fullmatch(r"[0-9a-f]{64}", row["sha256"]):
                raise ValueError("Missing or invalid SHA-256")
            group = row.get("recording_group_id")
            if not synthetic or group is not None:
                if not isinstance(group, str) or not IDENTIFIER.fullmatch(group):
                    raise ValueError("Missing or invalid original recording group ID")
                if groups.setdefault(group, split) != split:
                    raise ValueError("Original recording group leakage across splits")
            path = Path(row["audio"])
            if path.is_absolute():
                raise ValueError("Audio path must be relative to audio root")
            path = (root / path).resolve(strict=True)
            if not path.is_relative_to(root) or not path.is_file():
                raise ValueError("Audio path escapes audio root or is not a file")
            read_audio(path)
            sha = digest_file(path)
            if sha != row["sha256"]:
                raise ValueError("Recording checksum mismatch")
            if row["record_id"] in ids:
                raise ValueError("Duplicate record_id")
            ids.add(row["record_id"])
            if speakers.setdefault(row["speaker_id"], split) != split:
                raise ValueError("Speaker leakage across splits")
            if recordings.setdefault(sha, split) != split:
                raise ValueError("Identical audio leakage across splits")
            if (engine, sha) in engine_recordings:
                raise ValueError("Recording duplicated within engine")
            engine_recordings.add((engine, sha))
            if engine in selected:
                clips.append(Clip(row["record_id"], engine, split, row["speaker_id"],
                                  label, path, sha, tokens))
        except (ValueError, KeyError, OSError, TypeError) as exc:
            raise ValueError(f"Manifest row {line_no}: {exc}") from exc
    for engine in selected:
        by_split = {
            s: {label for c in clips if c.engine == engine and c.split == s
                for label in (c.tokens if engine == SEQUENCE_ENGINE else (c.label,))}
            for s in splits
        }
        if len(by_split["train"]) < 2:
            raise ValueError(f"{engine}: train needs at least two classes")
        if any(by_split[s] != by_split["train"] for s in splits):
            raise ValueError(f"{engine}: each split must contain all training labels")
    return clips


def features(path: Path) -> np.ndarray:
    """Simple, deterministic log-band-energy baseline for presegmented clips."""
    samples = read_audio(path)
    frame, stride = 400, 160  # 25 ms, 10 ms step at 16 kHz
    windows = np.lib.stride_tricks.sliding_window_view(samples, frame)[::stride]
    spectrum = np.abs(np.fft.rfft(windows * np.hanning(frame), n=512)) ** 2
    bands = np.array_split(spectrum[:, 1:], 32, axis=1)
    log_energy = np.stack([np.log(np.mean(b, axis=1) + 1e-10) for b in bands], axis=1)
    return np.concatenate((log_energy.mean(axis=0), log_energy.std(axis=0),
                           [np.log(np.sqrt(np.mean(samples**2)) + 1e-8),
                            len(samples) / RATE]))


def softmax(logits: np.ndarray) -> np.ndarray:
    logits = logits - logits.max(axis=1, keepdims=True)
    exp = np.exp(logits)
    return exp / exp.sum(axis=1, keepdims=True)


def metrics(prob: np.ndarray, truth: np.ndarray, labels: list[str]) -> dict:
    pred = prob.argmax(axis=1)
    k = len(labels)
    matrix = np.zeros((k, k), dtype=int)
    np.add.at(matrix, (truth, pred), 1)
    f1 = []
    for i in range(k):
        tp = matrix[i, i]
        denominator = matrix[i, :].sum() + matrix[:, i].sum()
        f1.append(float(2 * tp / denominator) if denominator else 0.0)
    return {"samples": int(len(truth)), "accuracy": float(np.mean(pred == truth)),
            "macro_f1": sum(f1) / k,
            "cross_entropy": float(-np.log(np.maximum(prob[np.arange(len(truth)), truth], 1e-12)).mean()),
            "labels": labels, "confusion_matrix": matrix.tolist()}


def fit_engine(clips: list[Clip], engine: str, output: Path, *, synthetic: bool,
               manifest_sha: str, epochs: int, learning_rate: float, seed: int,
               evaluate_test: bool, calibrate: bool = False) -> dict:
    """Fit one independent multiclass linear head; select on validation only."""
    chosen = [c for c in clips if c.engine == engine]
    labels = sorted({c.label for c in chosen if c.split == "train"})
    classes = {label: i for i, label in enumerate(labels)}

    def arrays(split: str) -> tuple[np.ndarray, np.ndarray]:
        records = [c for c in chosen if c.split == split]
        vectors = []
        for clip in records:
            if digest_file(clip.audio) != clip.digest:
                raise ValueError(f"Recording changed after validation: {clip.record_id}")
            vectors.append(features(clip.audio))
        return np.stack(vectors), np.array(
            [classes[c.label] for c in records], dtype=np.int64)

    x, y = arrays("train")
    v, vy = arrays("validation")
    center, scale = x.mean(axis=0), np.maximum(x.std(axis=0), 1e-6)
    x, v = (x - center) / scale, (v - center) / scale
    rng = np.random.default_rng(seed)
    weights = rng.normal(0, 0.01, size=(x.shape[1], len(labels)))
    bias = np.zeros(len(labels))
    target = np.eye(len(labels))[y]
    best_loss = float("inf")
    best = None
    for epoch in range(1, epochs + 1):
        error = (softmax(x @ weights + bias) - target) / len(x)
        weights -= learning_rate * (x.T @ error + 1e-4 * weights)
        bias -= learning_rate * error.sum(axis=0)
        validation = metrics(softmax(v @ weights + bias), vy, labels)
        if validation["cross_entropy"] < best_loss:
            best_loss = validation["cross_entropy"]
            best = (weights.copy(), bias.copy(), epoch)
    if best is None or not np.isfinite(best_loss):
        raise ValueError("Training failed to produce finite validation loss")
    weights, bias, best_epoch = best
    folder = output / engine
    folder.mkdir()
    checkpoint = folder / "candidate.npz"
    np.savez_compressed(checkpoint, weights=weights, bias=bias, center=center,
                        scale=scale, labels=np.array(labels), engine=np.array(engine),
                        feature_version=np.array(FEATURE_VERSION),
                        synthetic=np.array(synthetic))
    reporting_splits = CALIBRATED_SPLITS if calibrate else SPLITS
    report = {
        "engine": engine, "synthetic_only": synthetic, "release_eligible": False,
        "task": "presegmented clip classification; not ASR or pronunciation assessment",
        "manifest_sha256": manifest_sha, "feature_version": FEATURE_VERSION,
        "checkpoint_sha256": digest_file(checkpoint),
        "seed": seed, "epochs": epochs, "best_epoch": best_epoch,
        "learning_rate": learning_rate, "numpy_version": np.__version__,
        "split_counts": {s: sum(c.split == s for c in chosen) for s in reporting_splits},
        "speaker_counts": {s: len({c.speaker_id for c in chosen if c.split == s})
                           for s in reporting_splits},
        "train": metrics(softmax(x @ weights + bias), y, labels),
        "validation": metrics(softmax(v @ weights + bias), vy, labels),
        "test": None,
        "limitations": ["No independently validated production confidence or correction threshold",
                        "No independent scholarly or device validation",
                        "Manifest metadata requires independent rights and annotation audit"],
    }
    if calibrate:
        temperature = fit_temperature(v @ weights + bias, vy)
        cal_x, cal_y = arrays("calibration")
        cal_logits = ((cal_x-center)/scale) @ weights + bias
        cal_speakers = [c.speaker_id for c in chosen if c.split == "calibration"]
        gate = verify_gate(cal_logits, cal_y, cal_speakers,
                           temperature=temperature["temperature"])
        report["confidence_experiment"] = {**temperature, **gate}
    if evaluate_test:
        t, ty = arrays("test")
        test_logits = ((t - center) / scale) @ weights + bias
        report["test"] = metrics(softmax(test_logits), ty, labels)
        if calibrate:
            report["confidence_experiment"]["test_selective"] = selective_metrics(
                probabilities(test_logits, temperature["temperature"]), ty,
                [c.speaker_id for c in chosen if c.split == "test"], gate["threshold"])
    (folder / "metrics.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    return report


def run(manifest: Path, audio_root: Path, output: Path, *, synthetic: bool,
        engines: Iterable[str] = ENGINES, epochs: int = 100,
        learning_rate: float = 0.1, seed: int = 42,
        evaluate_test: bool = False, calibrate: bool = False) -> list[dict]:
    if not 1 <= epochs <= 10000 or not 0 < learning_rate <= 1:
        raise ValueError("Invalid training configuration")
    engines = tuple(dict.fromkeys(engines))
    if not engines or not set(engines).issubset(ENGINES):
        raise ValueError("Use sequence_ctc.py for sequence recognition")
    clips = validate_manifest(manifest, audio_root, synthetic=synthetic, engines=engines,
                              require_calibration=calibrate)
    if output.exists():
        raise ValueError("Output already exists; use a new run directory")
    output.mkdir(parents=True)
    manifest_sha = digest_file(manifest)
    reports = [fit_engine(clips, engine, output, synthetic=synthetic,
                          manifest_sha=manifest_sha, epochs=epochs,
                          learning_rate=learning_rate, seed=seed,
                          evaluate_test=evaluate_test, calibrate=calibrate) for engine in engines]
    (output / "run.json").write_text(json.dumps(reports, indent=2) + "\n", encoding="utf-8")
    return reports


def main() -> None:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--manifest", type=Path, required=True)
    p.add_argument("--audio-root", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--engine", choices=ENGINES, action="append")
    mode = p.add_mutually_exclusive_group(required=True)
    mode.add_argument("--synthetic", action="store_true")
    mode.add_argument("--audited-real-data", action="store_true",
                      help="assert independent rights, consent and annotation audit is complete")
    p.add_argument("--epochs", type=int, default=100)
    p.add_argument("--learning-rate", type=float, default=0.1)
    p.add_argument("--seed", type=int, default=42)
    p.add_argument("--calibrate", action="store_true", help="require independent calibration speakers")
    p.add_argument("--evaluate-test", action="store_true",
                   help="reserve for frozen evaluation, not repeated tuning")
    args = p.parse_args()
    reports = run(args.manifest, args.audio_root, args.output,
                  synthetic=args.synthetic, engines=args.engine or ENGINES,
                  epochs=args.epochs, learning_rate=args.learning_rate,
                  seed=args.seed, evaluate_test=args.evaluate_test, calibrate=args.calibrate)
    print(json.dumps(reports, indent=2))


if __name__ == "__main__":
    main()
