"""Experimental frame-level CTC sequence recognizer; no production speech model."""
from __future__ import annotations
import argparse
import json
from pathlib import Path
import numpy as np
from acoustic_baseline import (
    SEQUENCE_ENGINE, SPLITS, CALIBRATED_SPLITS, digest_file, read_audio, validate_manifest,
)

from confidence_gate import verify_exact_gate, exact_selective_metrics

BLANK = 0
VERSION = "context-log-band-ctc-mlp-v2"


def log_softmax(x):
    shifted = x - x.max(axis=1, keepdims=True)
    return shifted - np.log(np.exp(shifted).sum(axis=1, keepdims=True))


def ctc_loss_gradient(logits, target):
    """Exact log-domain CTC negative log likelihood and gradient of logits."""
    logits = np.asarray(logits, dtype=np.float64)
    target = np.asarray(target, dtype=np.int64)
    if logits.ndim != 2 or not np.isfinite(logits).all():
        raise ValueError("Expected finite frame logits")
    if target.ndim != 1 or len(target) == 0 or np.any(target <= 0) or np.any(target >= logits.shape[1]):
        raise ValueError("Invalid target IDs")
    frames, classes = logits.shape
    if frames < len(target) + np.sum(target[1:] == target[:-1]):
        raise ValueError("Too few frames for target and repeated tokens")
    ext = np.zeros(2 * len(target) + 1, dtype=np.int64)
    ext[1::2] = target
    states = len(ext)
    skips = np.zeros(states, dtype=bool)
    skips[2:] = (ext[2:] != 0) & (ext[2:] != ext[:-2])
    lp = log_softmax(logits)
    emission = lp[:, ext]
    alpha = np.full((frames, states), -np.inf)
    alpha[0, :2] = emission[0, :2]
    for t in range(1, frames):
        prev = alpha[t - 1]
        advance = np.full(states, -np.inf)
        advance[1:] = prev[:-1]
        skip = np.full(states, -np.inf)
        skip[2:] = np.where(skips[2:], prev[:-2], -np.inf)
        alpha[t] = emission[t] + np.logaddexp(np.logaddexp(prev, advance), skip)
    ll = np.logaddexp(alpha[-1, -1], alpha[-1, -2])
    if not np.isfinite(ll):
        raise ValueError("Impossible CTC alignment")
    beta = np.full_like(alpha, -np.inf)
    beta[-1, -2:] = 0
    for t in range(frames - 2, -1, -1):
        future = beta[t + 1] + emission[t + 1]
        advance = np.full(states, -np.inf)
        advance[:-1] = future[1:]
        skip = np.full(states, -np.inf)
        skip[:-2] = np.where(skips[2:], future[2:], -np.inf)
        beta[t] = np.logaddexp(np.logaddexp(future, advance), skip)
    occupancy = np.exp(alpha + beta - ll)
    posterior = np.zeros((frames, classes))
    for s, token in enumerate(ext):
        posterior[:, token] += occupancy[:, s]
    return float(-ll), np.exp(lp) - posterior


def greedy_decode(logits):
    result, prev = [], BLANK
    for token in np.argmax(logits, axis=1):
        if token != BLANK and token != prev:
            result.append(int(token))
        prev = token
    return result


def beam_decode(logits, width=16):
    """CTC prefix beam search, tracking blank/nonblank endings separately."""
    if width < 1:
        raise ValueError("Beam width must be positive")
    beams = {(): (0., -np.inf)}
    for row in log_softmax(logits):
        nxt = {}
        def add(prefix, idx, score):
            pair = list(nxt.get(prefix, (-np.inf, -np.inf)))
            pair[idx] = float(np.logaddexp(pair[idx], score))
            nxt[prefix] = tuple(pair)
        for prefix, (pb, pn) in beams.items():
            total = np.logaddexp(pb, pn)
            add(prefix, 0, total + row[BLANK])
            # Limit candidate tokens by frame evidence, keeping the prefix's
            # last token to preserve correct repeat/collapse handling.
            candidates = set(np.argsort(row)[-width:]) - {BLANK}
            if prefix:
                candidates.add(prefix[-1])
            for token in sorted(candidates):
                token = int(token)
                if prefix and token == prefix[-1]:
                    add(prefix, 1, pn + row[token])
                    add(prefix + (token,), 1, pb + row[token])
                else:
                    add(prefix + (token,), 1, total + row[token])
        beams = dict(sorted(nxt.items(), key=lambda item: (-np.logaddexp(*item[1]), item[0]))[:width])
    return list(max(beams, key=lambda prefix: np.logaddexp(*beams[prefix])))


def edit_distance(a, b):
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i]
        for j, y in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[-1] + 1, prev[j-1] + (x != y)))
        prev = cur
    return prev[-1]


def alignment_counts(reference, observed):
    """Minimum-edit token comparison; not time alignment or pronunciation grading."""
    rows=[[(i,0,0) for i in range(len(observed)+1)]]
    for i, token in enumerate(reference,1):
        row=[(0,i,0)]
        for j, other in enumerate(observed,1):
            ins,delete,sub=rows[-1][j-1]
            diag=(ins,delete,sub+int(token!=other))
            ins,delete,sub=row[-1]
            insertion=(ins+1,delete,sub)
            ins,delete,sub=rows[-1][j]
            deletion=(ins,delete+1,sub)
            row.append(min((diag,insertion,deletion),key=sum))
        rows.append(row)
    return dict(zip(("insertions","deletions","substitutions"),rows[-1][-1]))


def sequence_scores(records, params):
    """Score entire nonempty beam hypothesis using exact CTC path probability."""
    scores, exact = [], []
    for x, target in records:
        _, logits = forward(x,params)
        pred=beam_decode(logits)
        # Empty hypotheses are never accepted, even if the blank path is likely.
        score=float(np.exp(-ctc_loss_gradient(logits,pred)[0])) if pred else 0.
        scores.append(min(1.,score))
        exact.append(pred==target)
    return scores,exact


def frame_features(path):
    audio = read_audio(path)
    frames = np.lib.stride_tricks.sliding_window_view(audio, 400)[::160]
    spectrum = np.abs(np.fft.rfft(frames * np.hanning(400), n=512)) ** 2
    bands = np.array_split(spectrum[:, 1:], 32, axis=1)
    logbands = np.stack([np.log(np.mean(b, axis=1) + 1e-10) for b in bands], axis=1)
    base = np.column_stack((logbands, np.log(np.mean(frames**2, axis=1) + 1e-9)))
    padded=np.pad(base,((2,2),(0,0)),mode="edge")
    # Local context provides onset/offset information without imposing a known
    # alignment or using future tokens.
    return np.concatenate([padded[i:i+len(base)] for i in range(5)],axis=1)


def forward(x, params):
    w1, b1, w2, b2 = params
    h = np.tanh(x @ w1 + b1)
    return h, h @ w2 + b2


def evaluate(records, params, *, beam=False):
    total_error, total_tokens, exact, loss = 0, 0, 0, 0.
    repeats = [0, 0]
    edits = {"insertions":0,"deletions":0,"substitutions":0}
    for x, target in records:
        _, logits = forward(x, params)
        pred = beam_decode(logits) if beam else greedy_decode(logits)
        nll, _ = ctc_loss_gradient(logits, target)
        counts=alignment_counts(target,pred)
        for kind,count in counts.items():
            edits[kind]+=count
        total_error += sum(counts.values())
        total_tokens += len(target)
        exact += pred == target
        loss += nll
        if len(target) > 1 and any(a == b for a, b in zip(target, target[1:])):
            repeats[0] += pred == target
            repeats[1] += 1
    return {"clips": len(records), "reference_tokens": total_tokens,
            "token_error_rate": total_error / total_tokens,
            "sequence_exact_match": exact / len(records),
            "mean_ctc_nll": loss / len(records), "alignment_counts":edits,
            "repeated_token_exact": repeats[0], "repeated_token_clips": repeats[1]}


def train(manifest: Path, audio_root: Path, output: Path, *, synthetic: bool,
          epochs: int = 35, seed: int = 42, learning_rate: float = .005,
          evaluate_test: bool = False, calibrate: bool = False):
    if output.exists():
        raise ValueError("Output already exists; use a new run directory")
    if not 1 <= epochs <= 1000 or not 0 < learning_rate <= .2:
        raise ValueError("Invalid training configuration")
    clips = validate_manifest(manifest, audio_root, synthetic=synthetic,
                              engines=(SEQUENCE_ENGINE,), require_calibration=calibrate)
    labels = ["__blank__"] + sorted({t for c in clips if c.split == "train" for t in c.tokens})
    label_ids = {label: i for i, label in enumerate(labels)}

    def data(split):
        items = []
        for clip in clips:
            if clip.split != split:
                continue
            if digest_file(clip.audio) != clip.digest:
                raise ValueError("Recording changed since validation")
            x = frame_features(clip.audio)
            target = [label_ids[t] for t in clip.tokens]
            if len(x) < len(target) + sum(a == b for a,b in zip(target,target[1:])):
                raise ValueError("Recording too short for labelled sequence")
            items.append((x,target))
        return items
    train_data, validation_data = data("train"), data("validation")
    train_frames = np.concatenate([x for x,_ in train_data], axis=0)
    center = train_frames.mean(0)
    scale = np.maximum(train_frames.std(0), 1e-5)
    def norm(items):
        return [((x-center)/scale, y) for x,y in items]
    train_data, validation_data = norm(train_data), norm(validation_data)
    rng = np.random.default_rng(seed)
    dim, hidden, size = train_frames.shape[1], 32, len(labels)
    params = [rng.normal(0, 1/np.sqrt(dim), (dim, hidden)),
              np.zeros(hidden), rng.normal(0, 1/np.sqrt(hidden), (hidden, size)),
              np.zeros(size)]
    # Adam, per-utterance gradient normalized by frame count.
    m, v = [np.zeros_like(p) for p in params], [np.zeros_like(p) for p in params]
    step = 0
    initial = evaluate(validation_data, params)
    best, best_epoch, best_nll = None, 0, float("inf")
    history = []
    for epoch in range(1, epochs+1):
        for idx in rng.permutation(len(train_data)):
            x,target = train_data[idx]
            h,logits = forward(x,params)
            _,dy = ctc_loss_gradient(logits,target)
            dy /= len(x)
            dh = (dy @ params[2].T) * (1-h*h)
            grads = [x.T @ dh, dh.sum(0), h.T @ dy, dy.sum(0)]
            step += 1
            for i,(p,g) in enumerate(zip(params,grads)):
                m[i] = .9*m[i] + .1*g
                v[i] = .999*v[i] + .001*g*g
                p -= learning_rate*(m[i]/(1-.9**step))/(np.sqrt(v[i]/(1-.999**step))+1e-8)
        val = evaluate(validation_data, params)
        history.append({"epoch":epoch, **val})
        if val["mean_ctc_nll"] < best_nll:
            best_nll, best_epoch = val["mean_ctc_nll"], epoch
            best = [p.copy() for p in params]
    if best is None or not np.isfinite(best_nll):
        raise ValueError("No finite checkpoint")
    output.mkdir(parents=True, exist_ok=False)
    checkpoint = output / "candidate.npz"
    np.savez_compressed(checkpoint, w1=best[0], b1=best[1], w2=best[2], b2=best[3],
                        center=center, scale=scale, labels=np.array(labels),
                        feature_version=np.array(VERSION), synthetic=np.array(synthetic),
                        engine=np.array(SEQUENCE_ENGINE))
    report = {
        "engine": SEQUENCE_ENGINE, "synthetic_only": synthetic,
        "release_eligible":False, "feature_version":VERSION,
        "manifest_sha256":digest_file(manifest), "checkpoint_sha256":digest_file(checkpoint),
        "seed": seed, "epochs": epochs, "learning_rate": learning_rate, "best_epoch": best_epoch,
        "vocabulary": labels, "initial_validation": initial,
        "validation": evaluate(validation_data,best),
        "validation_beam": evaluate(validation_data,best,beam=True),
        "train": evaluate(train_data,best), "test": None, "history": history,
        "limitations": ["Experimental frame MLP/CTC with greedy/prefix beam decoding, no acoustic language model",
                        "No calibrated confidence, independent real-recitation or device validation"],
        "speakers":{s:len({c.speaker_id for c in clips if c.split==s}) for s in (CALIBRATED_SPLITS if calibrate else SPLITS)},
    }
    if calibrate:
        cal_data=norm(data("calibration"))
        scores,exact=sequence_scores(cal_data,best)
        speakers=[c.speaker_id for c in clips if c.split=="calibration"]
        gate=verify_exact_gate(scores,exact,speakers)
        report["confidence_experiment"]={**gate,"score":"whole-hypothesis CTC probability; not calibrated posterior"}
    if evaluate_test:
        test_data=norm(data("test"))
        report["test"]=evaluate(test_data,best)
        report["test_beam"]=evaluate(test_data,best,beam=True)
        if calibrate:
            scores,exact=sequence_scores(test_data,best)
            speakers=[c.speaker_id for c in clips if c.split=="test"]
            report["confidence_experiment"]["test_selective"]=exact_selective_metrics(
                scores,exact,speakers,gate["threshold"])
    (output/"metrics.json").write_text(json.dumps(report,indent=2)+"\n")
    return report


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest",type=Path,required=True)
    parser.add_argument("--audio-root",type=Path,required=True)
    parser.add_argument("--output",type=Path,required=True)
    mode=parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--synthetic",action="store_true")
    mode.add_argument("--audited-real-data",action="store_true")
    parser.add_argument("--epochs",type=int,default=35)
    parser.add_argument("--seed",type=int,default=42)
    parser.add_argument("--learning-rate",type=float,default=.005)
    parser.add_argument("--evaluate-test",action="store_true")
    a=parser.parse_args()
    result=train(a.manifest,a.audio_root,a.output,synthetic=a.synthetic,
                 epochs=a.epochs,seed=a.seed,learning_rate=a.learning_rate,
                 evaluate_test=a.evaluate_test,calibrate=a.calibrate)
    print(json.dumps({k:v for k,v in result.items() if k!="history"},indent=2))

if __name__=="__main__":
    main()
