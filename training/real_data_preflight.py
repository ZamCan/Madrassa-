"""Read-only, private preflight for the three Neuro research tracks.

Checks the frozen private manifest using the same validator as training.
Does not train, upload, establish rights, certify labels or authorize release.
"""
from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

from acoustic_baseline import CALIBRATED_SPLITS, digest_file, validate_manifest
from neuro_flow import TRACKS, source_fingerprint

MIN_CALIBRATION_SPEAKERS = 30  # Existing experimental confidence-gate minimum.


def preflight(manifest: Path, root: Path, expected_sha256: str) -> dict:
    if not re.fullmatch(r"[0-9a-f]{64}", expected_sha256):
        raise ValueError("Expected the independently frozen manifest SHA-256")
    if digest_file(manifest) != expected_sha256:
        raise ValueError("Frozen manifest digest mismatch")
    clips = validate_manifest(manifest, root, synthetic=False, engines=TRACKS,
                              require_calibration=True)
    # Protect against a manifest edit while validation was in flight.
    if digest_file(manifest) != expected_sha256:
        raise ValueError("Manifest changed during validation")
    tracks = {}
    for engine in TRACKS:
        counts = {}
        for split in CALIBRATED_SPLITS:
            subset = [c for c in clips if c.engine == engine and c.split == split]
            counts[split] = {"clips": len(subset),
                             "speakers": len({c.speaker_id for c in subset})}
        tracks[engine] = {"splits": counts,
                          "minimum_calibration_population_met":
                          counts["calibration"]["speakers"] >= MIN_CALIBRATION_SPEAKERS}
    sufficient = all(v["minimum_calibration_population_met"] for v in tracks.values())
    return {
        "schema": "edunoor.neuro.private-real-data-preflight.v1",
        "manifest_sha256": expected_sha256,
        "source_sha256": source_fingerprint(),
        "tracks": tracks,
        "status": "metadata_checks_passed" if sufficient else "insufficient_calibration_population",
        "minimum_calibration_speakers": MIN_CALIBRATION_SPEAKERS,
        "trained": False,
        "release_eligible": False,
        "independent_review_still_required": True,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--audio-root", required=True, type=Path)
    parser.add_argument("--expected-manifest-sha256", required=True)
    args = parser.parse_args()
    try:
        result = preflight(args.manifest, args.audio_root, args.expected_manifest_sha256)
    except (ValueError, OSError):
        # Do not print file paths, row contents, speaker IDs or stack traces.
        print(json.dumps({"status": "blocked", "trained": False, "release_eligible": False}))
        return 2
    print(json.dumps(result, indent=2, sort_keys=True))
    return 0 if result["status"] == "metadata_checks_passed" else 2


if __name__ == "__main__":
    raise SystemExit(main())
