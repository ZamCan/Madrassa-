"""Standard-library unit tests; all WAVs are artificial fixtures."""
import json
import tempfile
import unittest
from pathlib import Path

import numpy as np

from acoustic_baseline import ENGINES, digest_file, run, validate_manifest
from smoke_acoustic import generate


class AcousticBaselineTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.manifest = generate(self.root / "audio")
        self.rows = [json.loads(x) for x in self.manifest.read_text().splitlines()]

    def tearDown(self):
        self.tmp.cleanup()

    def write(self):
        self.manifest.write_text("".join(json.dumps(x) + "\n" for x in self.rows))

    def validate(self, synthetic=True):
        return validate_manifest(self.manifest, self.manifest.parent, synthetic=synthetic)

    def rejected(self, pattern, synthetic=True):
        self.write()
        with self.assertRaisesRegex(ValueError, pattern):
            self.validate(synthetic=synthetic)

    def test_valid_fixture(self):
        self.assertEqual(len(self.validate()), 96)

    def test_independent_training_checkpoints_and_test_metrics(self):
        reports = run(self.manifest, self.manifest.parent, self.root / "run",
                      synthetic=True, evaluate_test=True)
        for report in reports:
            self.assertTrue(report["synthetic_only"])
            self.assertFalse(report["release_eligible"])
            self.assertGreaterEqual(report["test"]["accuracy"], 0.9)
            checkpoint = self.root / "run" / report["engine"] / "candidate.npz"
            self.assertEqual(digest_file(checkpoint), report["checkpoint_sha256"])
            with np.load(checkpoint, allow_pickle=False) as state:
                self.assertEqual(state["engine"].item(), report["engine"])
                self.assertTrue(state["synthetic"].item())
        self.assertEqual({r["engine"] for r in reports}, set(ENGINES))
        self.assertNotEqual(reports[0]["checkpoint_sha256"], reports[1]["checkpoint_sha256"])

    def test_test_split_not_scored_by_default(self):
        report = run(self.manifest, self.manifest.parent, self.root / "run",
                     synthetic=True, engines=("recitation_token",), epochs=3)[0]
        self.assertIsNone(report["test"])

    def test_training_rights_required(self):
        self.rows[0]["training_permitted"] = False
        self.rejected("training_permitted")

    def test_real_mode_rejects_synthetic(self):
        self.rejected("Synthetic and real", synthetic=False)

    def test_mixed_mode_rejected(self):
        self.rows[0]["synthetic"] = False
        self.rejected("Synthetic and real")

    def test_foundation_never_enters_corpus(self):
        self.rows[0]["source"] = "https://quran.foundation"
        self.rejected("runtime-only")

    def test_speaker_disjoint_across_engines(self):
        row = next(r for r in self.rows if r["engine"] == "tajweed_event" and r["split"] == "test")
        row["speaker_id"] = self.rows[0]["speaker_id"]
        self.rejected("Speaker leakage")

    def test_recording_leakage(self):
        row = next(r for r in self.rows if r["split"] == "test")
        row["audio"], row["sha256"] = self.rows[0]["audio"], self.rows[0]["sha256"]
        self.rejected("Identical audio leakage")

    def test_hash_required(self):
        self.rows[0]["sha256"] = "0" * 64
        self.rejected("checksum mismatch")

    def test_absolute_path_rejected(self):
        self.rows[0]["audio"] = str(self.manifest.parent / self.rows[0]["audio"])
        self.rejected("relative")

    def test_missing_real_rights_review(self):
        for row in self.rows:
            row["synthetic"] = False
        self.rejected("rights_reviewed", synthetic=False)

    def test_qualified_tajweed_review_required(self):
        for row in self.rows:
            row.update(synthetic=False, rights_reviewed=True, consent_verified=True,
                       annotation_reviewed=True)
        self.rejected("Qualified Tajweed", synthetic=False)

    def test_class_coverage(self):
        self.rows = [r for r in self.rows if not (r["engine"] == "tajweed_event"
                     and r["split"] == "validation" and r["label"] == "tone_low")]
        self.rejected("each split must contain all training labels")


if __name__ == "__main__":
    unittest.main()
