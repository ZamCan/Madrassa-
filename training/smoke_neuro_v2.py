"""Entirely artificial tone experiments; no human recordings or religious labels."""
import argparse
import json
import tempfile
from pathlib import Path
import wave
import numpy as np
from acoustic_baseline import RATE, SPLITS, CALIBRATED_SPLITS, SEQUENCE_ENGINE, digest_file, run
from sequence_ctc import train
from smoke_acoustic import generate as generate_clips

PATTERNS = ((0,1),(1,0),(0,0),(1,1),(0,1,0),(1,0,1),(0,0,1),(1,1,0))

def generate_sequences(root: Path, *, seed: int=729, calibrate: bool=False):
    root.mkdir(parents=True)
    rng=np.random.default_rng(seed)
    rows=[]
    for split in (CALIBRATED_SPLITS if calibrate else SPLITS):
        for sp in range(6 if split=="train" else 3):
            speaker=f"sequence-{split}-{sp}"
            for idx,pattern in enumerate(PATTERNS):
                rid=f"{speaker}-{idx}"
                def silence(seconds):
                    return rng.normal(0,.002,int(seconds*RATE))
                pieces=[silence(.045)]
                for token in pattern:
                    t=np.arange(int(rng.uniform(.095,.135)*RATE))/RATE
                    freq=(450 if token==0 else 1550)+sp*14+rng.uniform(-15,15)
                    tone=.23*np.sin(2*np.pi*freq*t+rng.uniform(0,6))
                    tone+=rng.normal(0,.008,len(t))
                    pieces.extend([tone,silence(rng.uniform(.045,.065))])
                sample=np.concatenate(pieces)
                path=root/(rid+".wav")
                with wave.open(str(path),"wb") as out:
                    out.setnchannels(1)
                    out.setsampwidth(2)
                    out.setframerate(RATE)
                    out.writeframes(np.clip(sample*32768,-32768,32767).astype("<i2").tobytes())
                rows.append({"record_id":rid,"engine":SEQUENCE_ENGINE,"split":split,
                             "speaker_id":speaker,"recording_group_id":rid,
                             "tokens":["tone_low" if t==0 else "tone_high" for t in pattern],
                             "audio":path.name,"sha256":digest_file(path),
                             "source":"generated tone sequences","license":"synthetic fixture",
                             "rights_evidence":"local generator","annotation_source":"tone pattern fixture",
                             "synthetic":True,"training_permitted":True,"evaluation_permitted":True,
                             "rights_reviewed":False,"consent_verified":False,"annotation_reviewed":False})
    manifest=root/"manifest.jsonl"
    manifest.write_text("".join(json.dumps(row)+"\n" for row in rows))
    return manifest

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--output",type=Path,required=True)
    p.add_argument("--epochs",type=int,default=35)
    p.add_argument("--fixture-seed",type=int,default=729)
    p.add_argument("--model-seed",type=int,default=42)
    a=p.parse_args()
    a.output.mkdir(parents=True,exist_ok=False)
    with tempfile.TemporaryDirectory() as tmp:
        root=Path(tmp)
        seq=generate_sequences(root/"sequences",seed=a.fixture_seed)
        clips=generate_clips(root/"clips",calibrate=True)
        result=train(seq,seq.parent,a.output/"sequence",synthetic=True,epochs=a.epochs,seed=a.model_seed,evaluate_test=True)
        classifiers=run(clips,clips.parent,a.output/"clips",synthetic=True,calibrate=True,evaluate_test=True)
    print(json.dumps({"sequence_initial":result["initial_validation"],
                      "sequence_test":result["test"], "sequence_test_beam":result["test_beam"], "sequence_best_epoch":result["best_epoch"],
                      "clip_gates":[{"engine":r["engine"],"test":r["test"],
                                     "confidence_experiment":r["confidence_experiment"]}
                                    for r in classifiers]},indent=2))
    print("Synthetic-only verification: no Quranic speech or religious assessment tested.")

if __name__=="__main__":
    main()
