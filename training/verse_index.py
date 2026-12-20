"""Reproducible, non-generative retrieval index for the installed Quran editions.
No microphone data, tafsir, grades, or generated religious text.
"""
import collections
import csv
import hashlib
import json
import math
import random
import re
import struct
import sys
import unicodedata
from pathlib import Path

import torch
import torch.nn.functional as F

ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/assets/quran'
FILES = [ROOT / f for f in ('quran-uthmani.txt', 'translations/en.csv', 'translations/sw.csv')]
SEED = 2711
DIM = 112


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def words(s):
    text = ''.join(c for c in unicodedata.normalize("NFD", s.casefold())
                   if unicodedata.category(c) not in ('Mn', 'Lm') and c != 'ـ')
    return re.findall(r'[^\W\d_]+', text.replace('ٱ', 'ا'))


def records():
    rows = {}
    for line in FILES[0].read_text().splitlines():
        if not line or line.startswith('#'):
            continue
        s, a, text = line.split('|', 2)
        rows[s, a] = [words(text)]
    for path in FILES[1:]:
        with path.open(newline='') as f:
            reader = csv.reader(f)
            next(reader)
            next(reader)
            for _, s, a, text, _ in reader:
                rows[s, a].append(words(text))
    assert len(rows) == 6236 and all(len(v) == 3 and all(v) for v in rows.values())
    return list(rows.values())


def split(rows):
    # Components prevent identical passages on any side from crossing a boundary.
    parent = list(range(len(rows)))
    def find(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i
    seen = {}
    for i, row in enumerate(rows):
        for l, tokens in enumerate(row):
            j = seen.setdefault((l, tuple(tokens)), i)
            parent[find(i)] = find(j)
    groups = [find(i) for i in range(len(rows))]
    ids = sorted(set(groups))
    random.Random(SEED).shuffle(ids)
    a, b = int(.8 * len(ids)), int(.9 * len(ids))
    sets = [set(ids[:a]), set(ids[a:b]), set(ids[b:])]
    return groups, [[i for i, g in enumerate(groups) if g in bucket] for bucket in sets]


def main(out):
    torch.set_num_threads(2)
    torch.manual_seed(SEED)
    out.mkdir(parents=True, exist_ok=True)
    rows = records()
    groups, (train, dev, test) = split(rows)
    counts = collections.Counter((l, w) for i in train for l in range(3) for w in set(rows[i][l]))
    vocab = {t: i+1 for i, t in enumerate(sorted(counts))}
    data = []
    for l in range(3):
        tokens = [[vocab.get((l, w), 0) for w in row[l]] for row in rows]
        data.append(torch.nn.utils.rnn.pad_sequence([torch.tensor(t) for t in tokens], batch_first=True))
    encoder = torch.nn.Embedding(len(vocab)+1, DIM, padding_idx=0, sparse=True)
    idf = torch.tensor([0.] + [math.log(1 + len(train)/counts[t])**.6 for t in vocab])
    opt = torch.optim.SparseAdam(encoder.parameters(), lr=.085)
    def encode(l, ix, mask=False):
        x = data[l][ix]
        x = x[:, :(x != 0).sum(1).max().item()+1] if mask else x
        # trim only trailing padding, retaining all words after unseen terms in evaluation
        if mask:
            x = x.masked_fill(torch.rand(x.shape) < .06, 0)
        return F.normalize(torch.nn.functional.embedding_bag(x, encoder.weight, mode="sum",
                           per_sample_weights=idf[x], padding_idx=0, sparse=True), dim=1)
    @torch.no_grad()
    def evaluate(pool):
        vectors = [encode(l, pool) for l in range(3)]
        metrics = {}
        for l, lang in enumerate(('en','sw'), 1):
            sim = vectors[l] @ vectors[0].T
            ranks = 1 + (sim > sim.diag()[:,None]).sum(1)
            # Exact reference, ties broken in canonical order. Unknown queries always miss.
            indices = torch.arange(len(pool))
            ranks += ((sim == sim.diag()[:,None]) & (indices[None,:] < indices[:,None])).sum(1)
            present = (vectors[l].norm(dim=1) > 0) & (vectors[0].norm(dim=1) > 0)
            metrics[lang] = {f'r@{k}': ((ranks <= k) & present).float().mean().item() for k in (1,5)}
            metrics[lang]['mrr'] = (present / ranks.float()).mean().item()
        return metrics
    history = []
    best = -1
    for epoch in range(1,33):
        order = torch.tensor(train)[torch.randperm(len(train))]
        total = 0
        for ix in order.split(192):
            z = [encode(l, ix, True) for l in range(3)]
            group = torch.tensor([groups[i] for i in ix.tolist()])
            labels = (group[None,:] == group[:,None]).float()
            labels /= labels.sum(1, keepdim=True)
            loss = 0.
            for a,b in [(0,1),(0,2),(1,2)]:
                logits = z[a] @ z[b].T * 23
                loss += (F.cross_entropy(logits, labels) + F.cross_entropy(logits.T, labels)) / 6
            opt.zero_grad()
            loss.backward()
            opt.step()
            total += loss.item() * len(ix)
        scores = evaluate(dev)
        quality = sum(v['mrr'] for v in scores.values()) / 2
        history.append(dict(epoch=epoch, loss=total/len(train), validation=scores))
        print(epoch, round(total/len(train),4), round(quality,4),flush=True)
        if quality > best:
            best = quality
            best_epoch = epoch
            torch.save(dict(encoder=encoder.state_dict(), vocabulary=vocab, idf=idf,
                            seed=SEED, epoch=epoch), out/'retrieval.pt')
    encoder.load_state_dict(torch.load(out/'retrieval.pt',map_location='cpu',weights_only=True)['encoder'])
    test_scores = evaluate(test)
    with torch.no_grad():
        vec = F.normalize(sum(encode(l, slice(None)) for l in range(3)), dim=1)
        # Export reference numbers only. Require two shared Arabic words or one uncommon one.
        idx = bytearray(b'ENR1')
        for offset in range(0,len(rows),128):
            vals, ids = (vec[offset:offset+128] @ vec.T).topk(32)
            for i, (scores, matches) in enumerate(zip(vals.tolist(),ids.tolist()),offset):
                hits = []
                for score, j in zip(scores,matches):
                    common = set(rows[i][0]).intersection(rows[j][0])
                    if i==j or groups[i]==groups[j] or score<.52 or not common:
                        continue
                    if len(common)<2 and min(counts[0,w] for w in common)>90:
                        continue
                    hits.append(j+1)
                    if len(hits)==3:
                        break
                idx.extend(struct.pack('>HHH', *(hits+[0]*(3-len(hits)))))
    (out/'related.bin').write_bytes(idx)
    report = dict(task="English or Kiswahili translation to Arabic verse retrieval, test pool only",
                  corpus={str(p.relative_to(ROOT)):digest(p) for p in FILES},
                  torch=torch.__version__, seed=SEED, train=len(train), validation=len(dev), test=len(test),
                  best_epoch=best_epoch, test_metrics=test_scores, history=history,
                  index_sha256=digest(out/'related.bin'), weights_sha256=digest(out/'retrieval.pt'),
                  indexed=sum(any(idx[i:i+6]) for i in range(4,len(idx),6)))
    (out/'report.json').write_text(json.dumps(report,indent=2)+'\n')
    print(report['test_metrics'], report['indexed'])


if __name__ == '__main__':
    main(Path(sys.argv[1]))
