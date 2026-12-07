"""Offline integrity, coverage, localisation and reference checks for the Solo curriculum."""
import hashlib
import json
from urllib.parse import urlparse

from import_curriculum_passages import ASSETS, verses

LANGUAGES = {"sw", "en", "ar"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def document(name):
    return json.loads((ASSETS / name).read_text(encoding="utf-8"))


def localized(record, key):
    value = record[key]
    require(set(value) == LANGUAGES and all(text.strip() for text in value.values()), key)


def check():
    catalog, manifest, pack = (document(n) for n in ("lessons.json", "manifest.json", "passages.json"))
    require(manifest["asset"] == "curriculum/passages.json" and manifest["version"] == 1, "Manifest")
    digest = hashlib.sha256((ASSETS / "passages.json").read_bytes()).hexdigest()
    require(manifest["sha256"] == digest, "SHA-256 mismatch")
    require(set(pack["editions"]) == LANGUAGES, "Missing edition")
    for edition in pack["editions"].values():
        for field in ("source", "license", "download"):
            require(urlparse(edition[field]).scheme == "https", field)
        require(edition["title"] and edition["version"] and len(edition["sourceSha256"]) == 64, "Provenance")
    require("Tanzil" in pack["editions"]["ar"]["notice"], "Missing Tanzil notice")
    expected, used, subjects, lesson_ids = set(), set(), set(), set()
    for subject in catalog["subjects"]:
        require(subject["id"] not in subjects and subject["lessons"], "Duplicate or empty subject")
        subjects.add(subject["id"])
        localized(subject, "title")
        for lesson in subject["lessons"]:
            require(lesson["id"] not in lesson_ids, "Duplicate lesson")
            lesson_ids.add(lesson["id"])
            for field in ("title", "concept", "explanation", "connection", "question", "answer"):
                localized(lesson, field)
            require(lesson["passages"] and lesson["sources"], "Missing citation")
            used.update(lesson["sources"])
            for ref in lesson["passages"]:
                expected.update(f"{s}:{a}" for s, a in verses(ref))
    require(used == set(catalog["sources"]), "Missing or unused academic source")
    for source in catalog["sources"].values():
        require(source["name"].strip() and urlparse(source["url"]).scheme == "https", "Academic citation")
    require(expected == set(pack["verses"]) and len(expected) == manifest["verseCount"], "Passage coverage")
    for key, row in pack["verses"].items():
        require(row["ar"].strip(), key)
        for lang in ("sw", "en"):
            require(row[lang]["text"].strip() and isinstance(row[lang]["notes"], str), key)
    print(f"{len(subjects)} subjects, {len(lesson_ids)} lessons, {len(expected)} ayahs, {len(used)} academic sources verified.")


if __name__ == "__main__":
    check()
