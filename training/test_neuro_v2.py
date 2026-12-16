"""Math, dataset and abstention tests, artificial data only."""
import itertools
import json
import tempfile
import unittest
from pathlib import Path
import numpy as np
from acoustic_baseline import SEQUENCE_ENGINE, validate_manifest, run
from confidence_gate import binomial_upper, verify_gate, probabilities, selective_metrics, fit_temperature
from sequence_ctc import ctc_loss_gradient, greedy_decode, beam_decode, edit_distance, log_softmax, train
from smoke_neuro_v2 import generate_sequences
from smoke_acoustic import generate

class CtcTests(unittest.TestCase):
    def test_ctc_probability_matches_exhaustive_paths(self):
        logits=np.array([[1.2,.1,.4], [.3,1.1,.2], [.5,.2,1.0], [.4,1.3,0.]])
        target=[1,1]
        nll,_=ctc_loss_gradient(logits,target)
        probs=np.exp(log_softmax(logits))
        total=0.
        for path in itertools.product(range(3),repeat=4):
            collapsed=[t for j,t in enumerate(path) if t and (j==0 or t!=path[j-1])]
            if collapsed==target:
                total+=np.prod([probs[i,t] for i,t in enumerate(path)])
        self.assertAlmostEqual(np.exp(-nll),total,12)

    def test_ctc_gradient_matches_finite_differences(self):
        logits=np.random.default_rng(9).normal(size=(5,3))
        _,gradient=ctc_loss_gradient(logits,[1,2])
        for i,j in np.ndindex(logits.shape):
            perturb=np.zeros_like(logits); perturb[i,j]=1e-5
            a=ctc_loss_gradient(logits+perturb,[1,2])[0]
            b=ctc_loss_gradient(logits-perturb,[1,2])[0]
            self.assertAlmostEqual((a-b)/2e-5,gradient[i,j],places=6)
        np.testing.assert_allclose(gradient.sum(axis=1),0,atol=1e-10)

    def test_repeats_require_blank(self):
        with self.assertRaisesRegex(ValueError,"Too few frames"):
            ctc_loss_gradient(np.zeros((2,3)),[1,1])
        logits=np.array([[0,8,0],[8,0,0],[0,8,0]])
        self.assertEqual(greedy_decode(logits),[1,1])
        self.assertEqual(beam_decode(logits),[1,1])

    def test_beam_matches_most_probable_collapsed_sequence(self):
        logits=np.array([[1.,.9,.8], [.7,.9,.2], [.2,.3,.7]])
        probs=np.exp(log_softmax(logits))
        groups={}
        for path in itertools.product(range(3),repeat=3):
            seq=tuple(t for j,t in enumerate(path) if t and (j==0 or t!=path[j-1]))
            groups[seq]=groups.get(seq,0)+np.prod([probs[i,t] for i,t in enumerate(path)])
        self.assertEqual(tuple(beam_decode(logits,width=64)),max(groups,key=groups.get))

    def test_edit_distance(self):
        self.assertEqual(edit_distance([1,2,3],[1,3,3,4]),2)


class ConfidenceTests(unittest.TestCase):
    def test_no_errors_still_have_uncertainty(self):
        self.assertAlmostEqual(binomial_upper(0,2),0.77639320225)
        self.assertAlmostEqual(binomial_upper(5,5),1.)
        self.assertLess(binomial_upper(0,40),.1)

    def test_insufficient_speakers_fail_closed(self):
        logits=np.array([[8.,0.]]*16)
        gate=verify_gate(logits,[0]*16,["a"]*8+["b"]*8,temperature=1.)
        self.assertFalse(gate["passed"])
        self.assertIsNone(gate["threshold"])
        metrics=selective_metrics(probabilities(logits,1.),[0]*16,["a"]*8+["b"]*8,gate["threshold"])
        self.assertEqual(metrics["accepted"],0)

    def test_many_independent_artificial_speakers_pass_candidate_only(self):
        logits=np.array([[8.,0.]]*40)
        gate=verify_gate(logits,[0]*40,[str(i) for i in range(40)],temperature=1.)
        self.assertTrue(gate["passed"])
        self.assertFalse(gate["release_eligible"])

    def test_wrong_high_confidence_is_one_failed_speaker(self):
        logits=np.array([[8.,0.]]*40)
        speakers=[str(i//2) for i in range(40)]
        truth=[1,1]+[0]*38
        result=selective_metrics(probabilities(logits,1.),truth,speakers,.95)
        self.assertEqual(result["accepted_errors"],2)
        self.assertEqual(result["accepted_speakers_with_error"],1)

    def test_temperature_only_improves_or_matches_validation_nll(self):
        result=fit_temperature(np.array([[4.,0.],[4.,0.],[1.,0.]]),[0,1,0])
        self.assertLessEqual(result["validation_nll_after"],result["validation_nll_before"]+1e-10)


class ManifestV2Tests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.root=Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def test_sequence_manifest(self):
        m=generate_sequences(self.root/"seq")
        records=validate_manifest(m,m.parent,synthetic=True,engines=(SEQUENCE_ENGINE,))
        self.assertEqual(len(records),96)
        self.assertTrue(any(c.tokens[0]==c.tokens[1] for c in records))

    def test_sequence_training_produces_candidate_without_test_evaluation(self):
        m=generate_sequences(self.root/"seq")
        result=train(m,m.parent,self.root/"sequence-run",synthetic=True,epochs=3)
        self.assertFalse(result["release_eligible"])
        self.assertIsNone(result["test"])
        self.assertLess(result["validation"]["mean_ctc_nll"],result["initial_validation"]["mean_ctc_nll"])
        with np.load(self.root/"sequence-run"/"candidate.npz",allow_pickle=False) as ckpt:
            self.assertEqual(ckpt["engine"].item(),SEQUENCE_ENGINE)
            self.assertTrue(ckpt["synthetic"].item())

    def test_group_leakage_blocked_even_if_speaker_and_hash_differ(self):
        m=generate_sequences(self.root/"seq")
        rows=[json.loads(x) for x in m.read_text().splitlines()]
        later=next(r for r in rows if r["split"]=="test")
        later["recording_group_id"]=rows[0]["recording_group_id"]
        m.write_text("".join(json.dumps(r)+"\n" for r in rows))
        with self.assertRaisesRegex(ValueError,"recording group leakage"):
            validate_manifest(m,m.parent,synthetic=True,engines=(SEQUENCE_ENGINE,))

    def test_calibration_missing_rejected(self):
        m=generate(self.root/"clip")
        with self.assertRaisesRegex(ValueError,"each split"):
            validate_manifest(m,m.parent,synthetic=True,require_calibration=True)

    def test_calibration_workflow_abstains(self):
        m=generate(self.root/"clip",calibrate=True)
        reports=run(m,m.parent,self.root/"run",synthetic=True,calibrate=True,
                    epochs=5,evaluate_test=True)
        for report in reports:
            self.assertIsNone(report["confidence_experiment"]["threshold"])
            self.assertEqual(report["confidence_experiment"]["test_selective"]["accepted"],0)

if __name__=="__main__":
    unittest.main()
