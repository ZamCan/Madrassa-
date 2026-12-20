#!/usr/bin/env python3
"""Check localized resources, exact corpus indexes, publisher extracts and optional APK bytes."""
from pathlib import Path
import csv
import hashlib
import json
import re
import sys
import xml.etree.ElementTree as ET
import zipfile

project = Path(__file__).resolve().parents[2]
base = project / 'app/src/main'
resources = {}
for locale in ['values', 'values-en', 'values-ar']:
    elements = list(ET.parse(base / 'res' / locale / 'strings.xml').getroot())
    keys = [(e.tag, e.get('name')) for e in elements]
    assert len(keys) == len(set(keys)), f'Duplicate resource in {locale}'
    resources[locale] = {e.get('name') for e in elements if e.tag == 'string'}
assert resources['values'] == resources['values-en'] == resources['values-ar']
# Shared Arabic names and numeric references deliberately fall back to base resources.
print('Localized string parity and duplicate checks passed')

verses = {}
for line in (base / 'assets/quran/quran-uthmani.txt').read_text().splitlines():
    if line and not line.startswith('#'):
        surah, ayah, text = line.split('|', 2)
        key = int(surah), int(ayah)
        assert key not in verses
        verses[key] = text
assert len(verses) == 6236 and len({s for s, a in verses}) == 114
metadata = ET.parse(base / 'assets/quran/quran-data.xml').getroot()
assert len(metadata.findall('pages/page')) == 604
translations = {}
for language in ['sw', 'en']:
    with (base / f'assets/quran/translations/{language}.csv').open(encoding='utf-8', newline='') as stream:
        rows = csv.reader(stream)
        info, header = next(rows), next(rows)
        assert info[0].startswith('Translation Info:') and header == ['id','sura','aya','translation','footnotes']
        translations[language] = {}
        for index, row in enumerate(rows, 1):
            assert int(row[0]) == index
            key = int(row[1]), int(row[2])
            assert key not in translations[language]
            translations[language][key] = row
    assert translations[language].keys() == verses.keys()

illustration_paths = {p.stem: p for p in (base / 'res/drawable-nodpi').iterdir() if p.is_file()}
lesson_art = set()
lesson_audio = set()
count = 0
for category in json.loads((base / 'assets/solo/content.json').read_text())['categories']:
    for lesson in category['lessons']:
        assert lesson['steps'], f"Empty lesson: {lesson['id']}"
        if lesson.get('icon'):
            lesson_art.add(lesson['icon'])
        for step in lesson['steps']:
            for name in ('title', 'body', 'guide'):
                if name != 'guide' or name in step:
                    languages = ('sw', 'en', 'ar')
                    if name == 'body' and step.get('arabic') and step.get('source_url', '').startswith('https://quran.com/'):
                        languages = ('sw', 'en')
                        assert 'ar' in step[name]
                    assert all(step[name].get(language, '').strip() for language in languages), (lesson['id'], name)
            if step.get('image'):
                lesson_art.add(step['image'])
            if step.get('audio'):
                lesson_audio.add(step['audio'])
            match = re.fullmatch(r'https://quran.com/(\d+)/(\d+)', step.get('source_url', ''))
            if match:
                key = tuple(map(int, match.groups()))
                assert step['arabic'] == verses[key]
                for language in ['sw', 'en']:
                    row = translations[language][key]
                    assert step['body'][language] == row[3] + ('\n\n' + row[4] if row[4] else '')
                count += 1
print(f'114 surahs, 6236 Arabic verses, 604 page boundaries, two complete translations, {count} exact extracts passed')

for name in lesson_art:
    assert name in illustration_paths, f'Missing lesson art: {name}'
    assert illustration_paths[name].stat().st_size > 4096, f'Unexpectedly small lesson art: {name}'
for name in lesson_audio:
    assert (base / 'assets/solo/audio' / name).is_file(), f'Missing lesson audio: {name}'
print(f'{len(lesson_art)} lesson illustrations and {len(lesson_audio)} lesson audio references resolved')

manifest = json.loads((project / 'docs/engineering/PUBLISHER_ASSET_HASHES.json').read_text())
for entry in manifest['files']:
    raw = (base / 'assets' / entry['asset']).read_bytes()
    assert len(raw) == entry['bytes']
    assert hashlib.sha256(raw).hexdigest() == entry['sha256']
print('Publisher asset hash manifest passed')

if len(sys.argv) > 1:
    apk_path = Path(sys.argv[1])
    with zipfile.ZipFile(apk_path) as apk:
        assert apk.testzip() is None
        for entry in manifest['files']:
            assert apk.read('assets/' + entry['asset']) == (base / 'assets' / entry['asset']).read_bytes()
        for name in lesson_art:
            assert any(path.endswith('/' + illustration_paths[name].name) for path in apk.namelist()), name
        for name in lesson_audio:
            assert 'assets/solo/audio/' + name in apk.namelist(), name
        assert 'classes.dex' in apk.namelist()
    print('APK archive integrity and exact publisher bytes passed')
    print('APK SHA256: ' + hashlib.sha256(apk_path.read_bytes()).hexdigest())
