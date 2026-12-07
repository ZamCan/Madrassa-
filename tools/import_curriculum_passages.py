"""Build the offline lesson passages from Tanzil TXT-2 and two QuranEnc SQLite editions.

Pass the unpacked original downloads and both matching QuranEnc translations/list
responses (localization=en). All lesson text and verse notes are stored separately.
"""
import argparse
import hashlib
import json
import re
import sqlite3
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets/curriculum"
LANGUAGES = {"sw": "swahili_barawani", "en": "english_rwwad"}
ARABIC_URL = "https://tanzil.net/pub/download/index.php?quranType=uthmani&outType=txt-2&agree=true"
TERMS = "https://quranenc.com/en/home"
COUNTS = (
    7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,
    112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,
    54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,
    14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,
    29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,
    11,8,3,9,5,4,7,3,6,3,5,4,5,6
)
CANON = {(s, a) for s, n in enumerate(COUNTS, 1) for a in range(1, n + 1)}


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verses(ref):
    match = re.fullmatch(r"([1-9]\d*):([1-9]\d*)(?:-([1-9]\d*))?", ref)
    if not match:
        raise ValueError(f"Malformed passage {ref}")
    s, a, b = match.groups()
    s, a, b = int(s), int(a), int(b or a)
    if a > b or (s, a) not in CANON or (s, b) not in CANON:
        raise ValueError(f"Invalid passage {ref}")
    return [(s, n) for n in range(a, b + 1)]


def index_rows(rows):
    indexed = {}
    for surah, ayah, text, notes in rows:
        key = (surah, ayah)
        if key in indexed or not text.strip():
            raise ValueError(f"Invalid or duplicate row {key}")
        indexed[key] = {"text": text, "notes": notes or ""}
    if set(indexed) != CANON:
        raise ValueError("Source has incomplete or noncanonical verse numbering")
    return indexed


def build(args):
    raw = args.tanzil.read_text(encoding="utf-8")
    notice = raw[raw.index("# PLEASE DO NOT REMOVE"):].rstrip()
    version = re.search(r"Uthmani, Version ([\d.]+)\)", notice).group(1)
    lines = (line.split("|", 2) for line in raw.splitlines() if re.match(r"^\d+\|", line))
    arabic = index_rows((int(s), int(a), text, "") for s, a, text in lines)
    editions = {"ar": {"title": "Tanzil Project · Uthmani", "version": version,
                       "source": "https://tanzil.net", "download": ARABIC_URL,
                       "license": "https://tanzil.net/docs/Text_License",
                       "notice": notice, "sourceSha256": digest(args.tanzil)}}
    translations = {}
    for lang, key in LANGUAGES.items():
        path = getattr(args, lang)
        meta = json.loads(getattr(args, lang + "_list").read_text())["translations"]
        edition = next(item for item in meta if item["key"] == key and item["language_iso_code"] == lang)
        connection = sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True)
        try:
            translations[lang] = index_rows(connection.execute("SELECT sura, aya, translation, footnotes FROM translations"))
        finally:
            connection.close()
        editions[lang] = {"title": edition["title"], "version": edition["version"],
                          "description": edition["description"], "publisher": "QuranEnc.com",
                          "source": "https://quranenc.com/en/browse/" + key,
                          "download": edition["database_url"], "license": TERMS,
                          "sourceSha256": digest(path)}
    catalog = json.loads((ASSETS / "lessons.json").read_text())
    keys = {k for s in catalog["subjects"] for lesson in s["lessons"]
            for ref in lesson["passages"] for k in verses(ref)}
    rows = {f"{s}:{a}": {"ar": arabic[s, a]["text"], **{lang: data[s, a] for lang, data in translations.items()}}
            for s, a in sorted(keys)}
    pack = ASSETS / "passages.json"
    write_json(pack, {"editions": editions, "verses": rows})
    write_json(ASSETS / "manifest.json", {"version": 1, "asset": "curriculum/passages.json",
                                         "verseCount": len(rows), "sha256": digest(pack)})


def write_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for flag in ("tanzil", "sw", "en", "sw-list", "en-list"):
        parser.add_argument("--" + flag, type=Path, required=True)
    build(parser.parse_args())
