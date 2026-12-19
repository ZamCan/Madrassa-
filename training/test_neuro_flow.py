"""Cross-engine integration and confidence tests; no human audio."""
import json
from pathlib import Path
import tempfile
import unittest
import numpy as np

from acoustic_baseline import validate_manifest
from confidence_gate import verify_exact_gate, exact_selective_metrics
from neuro_flow import TRACKS, unified_fixture, run_synthetic, verify_bundle
from sequence_ctc import alignment_counts, edit_distance, sequence_scores

class FlowTests(unittest.TestCase):
    def test_unified_manifest_all_engines_and_cross_track_leak(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            m = unified_fixture(root, 91)
            records = validate_manifest(m, root, synthetic=True, engines=TRACKS,
                                        require_calibration=True)
            self.assertEqual({x.engine for x in records}, set(TRACKS))
            rows = [json.loads(x) for x in m.read_text().splitlines()]
            first = next(x for x in rows if x["engine"]=="tajweed_event" and x["split"]=="train")
            target = next(x for x in rows if x["engine"]=="recitation_sequence" and x["split"]=="test")
            target["speaker_id"] = first["speaker_id"]
            m.write_text("".join(json.dumps(x)+"\n" for x in rows))
            with self.assertRaisesRegex(ValueError, "Speaker leakage"):
                validate_manifest(m, root, synthetic=True, engines=TRACKS, require_calibration=True)

    def test_pipeline_rejects_tampered_checkpoint_and_keeps_release_closed(self):
        with tempfile.TemporaryDirectory() as d:
            output = Path(d) / "run"
            result = run_synthetic(output, fixture_seed=8, model_seed=9, epochs=2)
            self.assertEqual(set(result["tracks"]), set(TRACKS))
            self.assertFalse(result["release_eligible"])
            for track in result["tracks"].values():
                self.assertFalse(track["confidence_gate_passed"])
                self.assertEqual(track["accepted_test_records"], 0)
            self.assertEqual(json.loads((output/"flow.json").read_text()), result)
            with (output/"sequence"/"candidate.npz").open("ab") as f:
                f.write(b"tamper")
            with self.assertRaisesRegex(ValueError, "checksum"):
                verify_bundle(output, result["manifest_sha256"])
            with self.assertRaises(FileExistsError):
                run_synthetic(output, epochs=1)

    def test_alignment_counts_match_edit_distance(self):
        for ref, pred in [([1,1,2],[1,2]),([1,2],[3,2,1]),([], [1,2]),([1,2],[]),([],[])]:
            self.assertEqual(sum(alignment_counts(ref,pred).values()), edit_distance(ref,pred))
        self.assertEqual(alignment_counts([1,1,2],[1,2])["deletions"],1)

    def test_untrusted_sequence_gate_abstains(self):
        gate=verify_exact_gate([1.,1.],[True,True],["a","b"])
        self.assertFalse(gate["passed"])
        result=exact_selective_metrics([1.,1.],[True,False],["c","d"],gate["threshold"])
        self.assertEqual(result["accepted"],0)
        self.assertIsNone(result["accepted_clip_accuracy"])

    def test_sequence_blank_has_zero_confidence(self):
        params=[np.zeros((1,1)),np.zeros(1),np.zeros((1,2)),np.array([40.,0.])]
        scores, exact=sequence_scores([(np.zeros((4,1)),[1])],params)
        self.assertEqual(scores,[0.])
        self.assertEqual(exact,[False])

    def test_nonfinite_score_rejected(self):
        with self.assertRaises(ValueError):
            verify_exact_gate([float("nan")],[True],["a"])

if __name__ == "__main__":
    unittest.main()
