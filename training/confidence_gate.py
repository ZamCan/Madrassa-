"""Experimental validation temperature scaling and speaker-level abstention gate.

The fixed acceptance threshold is checked on independent calibration speakers.
Bounds quantify any accepted classification error per accepted speaker under
independent, representative speakers. No release or scholarly approval implied.
"""
from __future__ import annotations
import math
import numpy as np


def probabilities(logits, temperature):
    scores = np.asarray(logits, dtype=float) / temperature
    scores -= scores.max(axis=1, keepdims=True)
    e = np.exp(scores)
    return e/e.sum(axis=1, keepdims=True)


def fit_temperature(validation_logits, truth):
    """Select temperature on validation only; never inspect calibration/test labels."""
    grid = np.exp(np.linspace(np.log(.25), np.log(4.), 41))
    truth = np.asarray(truth, dtype=int)
    def nll(t):
        p = probabilities(validation_logits, t)
        return float(-np.log(np.maximum(p[np.arange(len(truth)), truth], 1e-15)).mean())
    temp = float(min(grid, key=nll))
    return {"temperature": temp, "validation_nll_before": nll(1.),
            "validation_nll_after": nll(temp)}


def binomial_upper(errors, n, alpha=.05):
    """One-sided exact binomial bound; independent accepted-speaker units."""
    if not 0 <= errors <= n or n < 1 or not 0 < alpha < 1:
        raise ValueError("Invalid bound arguments")
    if errors == n:
        return 1.
    if errors == 0:
        return 1-alpha**(1/n)
    def cdf(p):
        terms = np.array([math.lgamma(n+1)-math.lgamma(k+1)-math.lgamma(n-k+1)
                          +k*math.log(p)+(n-k)*math.log1p(-p)
                          for k in range(errors+1)])
        return float(np.exp(terms).sum())
    low, high = 0.,1.
    for _ in range(60):
        mid=(low+high)/2
        if cdf(mid)>alpha:
            low=mid
        else:
            high=mid
    return high


def selective_metrics(prob, truth, speakers, threshold):
    """No row-level independence assumption; aggregate errors by speaker."""
    truth=np.asarray(truth)
    prob=np.asarray(prob)
    if prob.ndim != 2 or len(prob) != len(truth) or not np.isfinite(prob).all():
        raise ValueError("Invalid probability records")
    return exact_selective_metrics(prob.max(1), prob.argmax(1)==truth, speakers, threshold)


def exact_selective_metrics(scores, exact, speakers, threshold):
    """Apply an unchanged threshold to whole-record confidence and correctness."""
    scores=np.asarray(scores,dtype=float)
    exact=np.asarray(exact,dtype=bool)
    speakers=np.asarray(speakers)
    if (scores.ndim!=1 or exact.shape!=scores.shape or speakers.shape!=scores.shape
        or not len(scores) or not np.isfinite(scores).all()
        or np.any((scores<0)|(scores>1))):
        raise ValueError("Invalid exact-match confidence records")
    if threshold is not None and not .5 <= threshold <= 1:
        raise ValueError("Invalid threshold")
    accept=np.zeros(len(scores),dtype=bool) if threshold is None else scores>=threshold
    wrong=~exact
    accepted_speakers=np.unique(speakers[accept])
    failed=sum(bool(np.any(wrong & accept & (speakers==s))) for s in accepted_speakers)
    n=len(accepted_speakers)
    return {"samples":int(len(scores)), "accepted":int(accept.sum()),
            "coverage":float(accept.mean()),"accepted_errors":int((wrong&accept).sum()),
            "accepted_clip_accuracy":float(1-wrong[accept].mean()) if accept.any() else None,
            "accepted_speakers":n,"accepted_speakers_with_error":failed,
            "speaker_error_upper_95":binomial_upper(failed,n) if n else None}


def verify_exact_gate(scores, exact, speakers, *, proposed_threshold=.95,
                      max_speaker_error=.10, min_speakers=30):
    """Frozen speaker-level exact-match gate, separate from model selection."""
    if not .5 <= proposed_threshold <= 1 or not 0 < max_speaker_error < 1 or min_speakers < 1:
        raise ValueError("Invalid gate policy")
    report=exact_selective_metrics(scores,exact,speakers,proposed_threshold)
    passed=(report["accepted_speakers"]>=min_speakers
            and report["speaker_error_upper_95"] is not None
            and report["speaker_error_upper_95"]<=max_speaker_error)
    return {"passed":bool(passed),"threshold":proposed_threshold if passed else None,
            "proposed_threshold":proposed_threshold,"max_speaker_error":max_speaker_error,
            "min_accepted_speakers":min_speakers,"calibration":report,
            "release_eligible":False}


def verify_gate(logits, truth, speakers, *, temperature, proposed_threshold=.95,
                max_speaker_error=.10, min_speakers=30):
    """Evaluate a preregistered threshold once; fail closed when evidence is weak."""
    prob=probabilities(logits,temperature)
    return verify_exact_gate(prob.max(1),prob.argmax(1)==np.asarray(truth),speakers,
                             proposed_threshold=proposed_threshold,
                             max_speaker_error=max_speaker_error,min_speakers=min_speakers)
