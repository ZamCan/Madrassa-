"""Check runtime pack paths, content digests and edition counts after Android packaging."""
from hashlib import sha256
import gzip
import json
import sys
from zipfile import ZipFile


def check(apk):
    with ZipFile(apk) as archive:
        if archive.testzip() or len(archive.namelist()) != len(set(archive.namelist())):
            raise ValueError("Corrupt or duplicate APK entry")
        manifest = json.loads(archive.read("assets/pack.json"))
        editions = json.loads(archive.read("assets/hadith/manifest.json"))
        for path, expected in manifest.items():
            if sha256(archive.read("assets/" + path)).hexdigest() != expected:
                raise ValueError(f"Pack mismatch in {path}")
        for language in ("sw", "en", "ar"):
            path = f"hadith/{language}.jsonl.gzip"
            meta = editions[language]
            if manifest[path] != meta["sha256"]:
                raise ValueError(f"Hadith checksum mismatch in {path}")
            with archive.open("assets/" + path) as compressed, gzip.GzipFile(fileobj=compressed) as entries:
                notice, fields = json.loads(next(entries))
                if meta["notice"] != notice or "hadith_text" not in fields:
                    raise ValueError(f"Hadith edition mismatch in {path}")
                count = 0
                for entry in entries:
                    row = json.loads(entry)
                    if len(row) != len(fields) or not row[fields.index("hadith_text")].strip():
                        raise ValueError(f"Invalid entry in {path}")
                    count += 1
                if count == 0 or meta["count"] != count:
                    raise ValueError(f"Hadith row count mismatch in {path}")
                print(language, count, "Hadith rows")
        print(len(manifest), "pack checksums verified in the assembled APK")


if __name__ == "__main__":
    check(sys.argv[1])
