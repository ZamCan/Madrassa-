"""Coordinated, private, offline-only synthetic research runs for all three tracks."""
from __future__ import annotations

import argparse
import hashlib
import json
import tempfile
from pathlib import Path
from uuid import uuid4

import numpy as np

from acoustic_baseline import ENGINES, SEQUENCE_ENGINE, digest_file, run, validate_manifest
from sequence_ctc import train
from smoke_acoustic import generate as generate_clips
from smoke_neuro_v2 import generate_sequences

TRACKS = (*ENGINES, SEQUENCE_ENGINE)
SOURCE_FILES = (
    "acoustic_baseline.py", "confidence_gate.py", "sequence_ctc.py",
    "smoke_acoustic.py", "smoke_neuro_v2.py", "neuro_flow.py",
    "requirements-baseline.txt",
)
SCHEMA = "edunoor.neuro.synthetic-flow.v1"


def source_fingerprint():
    root = Path(__file__).resolve().parent
    hashes = {name: digest_file(root / name) for name in SOURCE_FILES}
    canonical = json.dumps(hashes, sort_keys=True, separators=(",", ":")).encode()
    return hashlib.sha256(canonical).hexdigest()


def unified_fixture(root: Path, seed: int):
    """One global manifest enforces source/speaker/hash split integrity across tracks."""
    manifests = (
        generate_clips(root / "clips", calibrate=True, seed=seed),
        generate_sequences(root / "sequences", seed=seed + 1, calibrate=True),
    )
    combined = root / "manifest.jsonl"
    with combined.open("x", encoding="utf-8") as out:
        for manifest in manifests:
            for line in manifest.read_text(encoding="utf-8").splitlines():
                row = json.loads(line)
                row["audio"] = str((manifest.parent / row["audio"]).relative_to(root))
                out.write(json.dumps(row, sort_keys=True) + "\n")
    validate_manifest(combined, root, synthetic=True, engines=TRACKS,
                      require_calibration=True)
    return combined


def verify_bundle(output: Path, expected_manifest: str):
    """Verify all three private candidate artifacts before marking a run complete."""
    summaries = {}
    for engine in TRACKS:
        folder = output / ("sequence" if engine == SEQUENCE_ENGINE else f"clips/{engine}")
        report_path, checkpoint = folder / "metrics.json", folder / "candidate.npz"
        for p in (report_path, checkpoint):
            if p.is_symlink() or not p.is_file() or not p.resolve().is_relative_to(output.resolve()):
                raise ValueError("Missing or invalid candidate artifact")
        report = json.loads(report_path.read_text(encoding="utf-8"))
        if (report.get("engine") != engine or report.get("manifest_sha256") != expected_manifest
                or report.get("synthetic_only") is not True
                or report.get("release_eligible") is not False):
            raise ValueError("Engine report identity, manifest or research scope mismatch")
        if digest_file(checkpoint) != report.get("checkpoint_sha256"):
            raise ValueError("Candidate checkpoint checksum mismatch")
        with np.load(checkpoint, allow_pickle=False) as model:
            if (model["engine"].item() != engine or model["synthetic"].item() is not True
                    or model["feature_version"].item() != report.get("feature_version")):
                raise ValueError("Checkpoint metadata mismatch")
        gate = report["confidence_experiment"]
        if gate["release_eligible"] is not False:
            raise ValueError("Synthetic gate cannot authorize release")
        selective = gate["test_selective"]
        if not gate["passed"] and (gate["threshold"] is not None or selective["accepted"] != 0):
            raise ValueError("Failed confidence gate did not abstain")
        test = report["test_beam"] if engine == SEQUENCE_ENGINE else report["test"]
        summary = {"checkpoint_sha256": report["checkpoint_sha256"],
                   "confidence_gate_passed": gate["passed"],
                   "accepted_test_records": selective["accepted"],
                   "test_records": selective["samples"],
                   "release_eligible": False}
        if engine == SEQUENCE_ENGINE:
            summary.update({k: test[k] for k in (
                "sequence_exact_match", "token_error_rate", "alignment_counts",
                "repeated_token_exact", "repeated_token_clips")})
        else:
            summary.update({k: test[k] for k in ("accuracy", "macro_f1")})
        summaries[engine] = summary
    return summaries


def run_synthetic(output: Path, *, fixture_seed=2917, model_seed=53, epochs=35):
    if np.__version__ != "2.3.5":
        raise ValueError("Install pinned NumPy 2.3.5 before running")
    output.mkdir(parents=True, exist_ok=False)
    source = source_fingerprint()
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        manifest = unified_fixture(root, fixture_seed)
        manifest_sha = digest_file(manifest)
        # Independent model weights; shared validated source and split boundary.
        run(manifest, root, output / "clips", synthetic=True, calibrate=True,
            seed=model_seed, evaluate_test=True)
        train(manifest, root, output / "sequence", synthetic=True, calibrate=True,
              epochs=epochs, seed=model_seed, evaluate_test=True)
        if digest_file(manifest) != manifest_sha or source_fingerprint() != source:
            raise ValueError("Source or manifest changed during run")
        summaries = verify_bundle(output, manifest_sha)
    result = {"schema": SCHEMA, "run_id": uuid4().hex, "source_sha256": source,
              "manifest_sha256": manifest_sha, "fixture_seed": fixture_seed,
              "model_seed": model_seed, "sequence_epochs": epochs, "clip_epochs": 100,
              "tracks": summaries, "numpy_version": np.__version__,
              "synthetic_only": True, "release_eligible": False,
              "status": "complete_research_only"}
    # No success marker on an incomplete or tampered run. Never upload candidates.
    temp = output / ".flow.tmp"
    temp.write_text(json.dumps(result, indent=2, sort_keys=True, allow_nan=False) + "\n")
    temp.replace(output / "flow.json")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--fixture-seed", type=int, default=2917)
    parser.add_argument("--model-seed", type=int, default=53)
    parser.add_argument("--epochs", type=int, default=35)
    args = parser.parse_args()
    print(json.dumps(run_synthetic(args.output, fixture_seed=args.fixture_seed,
                                   model_seed=args.model_seed, epochs=args.epochs), indent=2))


if __name__ == "__main__":
    main()
