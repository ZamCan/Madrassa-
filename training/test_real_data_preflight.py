"""Preflight contract tests use temporary artificial data or mocked clip metadata."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from types import SimpleNamespace

from acoustic_baseline import CALIBRATED_SPLITS, digest_file
from neuro_flow import TRACKS, unified_fixture
from real_data_preflight import preflight


class PreflightTests(unittest.TestCase):
    def test_synthetic_corpus_cannot_enter_real_data_preflight(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            manifest = unified_fixture(root, 8)
            with self.assertRaisesRegex(ValueError, "Synthetic and real"):
                preflight(manifest, root, digest_file(manifest))

    def test_frozen_digest_mismatch_blocks_before_validation(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            manifest = root / "manifest.jsonl"
            manifest.write_text("changed")
            with patch("real_data_preflight.validate_manifest") as validator:
                with self.assertRaisesRegex(ValueError, "digest mismatch"):
                    preflight(manifest, root, "0" * 64)
                validator.assert_not_called()

    def test_small_calibration_population_and_no_release(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            manifest = root / "manifest.jsonl"
            manifest.write_text("mocked metadata only")
            clips = [SimpleNamespace(engine=engine, split=split,
                                     speaker_id=f"private-id-{engine}-{split}-{n}")
                     for engine in TRACKS for split in CALIBRATED_SPLITS
                     for n in range(2)]
            with patch("real_data_preflight.validate_manifest", return_value=clips):
                report = preflight(manifest, root, digest_file(manifest))
            self.assertEqual(report["status"], "insufficient_calibration_population")
            self.assertFalse(report["trained"])
            self.assertFalse(report["release_eligible"])
            self.assertNotIn("speaker_id", str(report))
            self.assertNotIn("private-id-", str(report))

    def test_adequate_population_still_not_a_release_or_rights_verification(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            manifest = root / "manifest.jsonl"
            manifest.write_text("mocked metadata only")
            clips = [SimpleNamespace(engine=engine, split=split, speaker_id=str(n))
                     for engine in TRACKS for split in CALIBRATED_SPLITS
                     for n in range(30)]
            with patch("real_data_preflight.validate_manifest", return_value=clips):
                report = preflight(manifest, root, digest_file(manifest))
            self.assertEqual(report["status"], "metadata_checks_passed")
            self.assertFalse(report["release_eligible"])
            self.assertTrue(report["independent_review_still_required"])

    def test_concurrent_manifest_edit_blocks(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            manifest = root / "manifest.jsonl"
            manifest.write_text("before")
            expected = digest_file(manifest)
            def edit(*args, **kwargs):
                manifest.write_text("after")
                return []
            with patch("real_data_preflight.validate_manifest", side_effect=edit):
                with self.assertRaisesRegex(ValueError, "changed during validation"):
                    preflight(manifest, root, expected)


if __name__ == "__main__":
    unittest.main()
