"""Import the publisher's CSV files verbatim by field. Keep the source and version notices."""
import csv
import gzip
import hashlib
import json
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1] / 'app/src/main/assets/hadith'
root.mkdir(parents=True,exist_ok=True)
manifest = {}
for lang in ['sw', 'en', 'ar']:
    src = Path(sys.argv[1]) / (lang+'.csv')
    with src.open(encoding='utf-8', newline='') as f:
        rows = csv.reader(f)
        info = next(rows)[0]
        fields = next(rows)
        data = list(rows)
    assert 'https://hadeethenc.com/'+lang in info
    assert len(set(r[0] for r in data)) == len(data)
    assert all(len(r)==len(fields) and r[0].isdigit() and r[1] for r in data)
    assert all(row[fields.index('hadith_text')].strip() for row in data)
    dst = root/(lang+'.jsonl.gzip')
    with dst.open('wb') as raw, gzip.GzipFile(filename='',mode='wb',fileobj=raw,mtime=0) as writer:
        for item in [[info,fields], *data]:
            writer.write((json.dumps(item,ensure_ascii=False,separators=(',',':'))+'\n').encode())
    manifest[lang]=dict(notice=info, count=len(data), sha256=hashlib.sha256(dst.read_bytes()).hexdigest(),
                        original_sha256=hashlib.sha256(src.read_bytes()).hexdigest(),
                        source='https://hadeethenc.com/en/browse/download/'+lang+'/csv')
    print(lang,len(data),dst.stat().st_size)
(root/'manifest.json').write_text(json.dumps(manifest,indent=2,ensure_ascii=False)+'\n')

# AAPT expands .gz files and strips the suffix. Keep the .gzip name, bytes and
# runtime checksum contract in sync each time an edition is imported.
pack_path = root.parent / 'pack.json'
pack = json.loads(pack_path.read_text(encoding='utf-8'))
for lang, edition in manifest.items():
    pack.pop(f'hadith/{lang}.jsonl.gz', None)
    pack[f'hadith/{lang}.jsonl.gzip'] = edition['sha256']
pack_path.write_text(json.dumps(pack, indent=2, sort_keys=True) + '\n', encoding='utf-8')
