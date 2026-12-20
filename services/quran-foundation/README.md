# Amanah: Quran Foundation integration and religious-content release gates

Status: initial backend client and synthetic tests only. Android integration, live credentials, content sync, corpus validation, and scholarly review are not completed.

## Authoritative references
- https://api-docs.quran.foundation/docs/quickstart/manual-authentication/
- https://api-docs.quran.foundation/docs/quickstart/first-api-call/
- https://api-docs.quran.foundation/docs/tutorials/content-sync/getting-started/
- https://api-docs.quran.foundation/legal/developer-terms/
- https://api-docs.quran.foundation/docs/connected-apps/
- https://api-docs.quran.foundation/docs/tutorials/oidc/starter-with-npx/

## Runtime
Node 22+ on a trusted backend. Set QF_ENV (prelive by default), QF_CLIENT_ID, QF_CLIENT_SECRET, QF_CONTENT_SCOPES (approved scopes; legacy clients may require content). Never commit credentials or send them to Android. No public raw-data proxy. Prelive has chapters 1–2; production full-corpus checks are separate. The initial client only implements chapters; no fabricated fallback. Run node --test services/quran-foundation/client.test.mjs; these tests use synthetic responses, not Quran text.

## Source and rights requirements
- Keep Arabic canonical text immutable; preserve script, diacritics, verse keys, editions, and source attribution. Do not auto-translate scripture. UI and explanation are separate from scripture and named translations.
- Record source, edition/translator/reciter, resource identifier, verse reference, language, rights, retrieval/sync date and review status per item. Show Quran Foundation attribution and the individual source.
- Use Content Sync for supported offline resources; refresh backend and device copies at least every seven days when connectivity permits and promptly on reconnect. Never put Foundation raw data in public repositories, datasets or build-time content bundles. Respect the separate exceptions and conditions for fonts, Mushaf images and on-device recitation downloads.
- Foundation material must never enter model training, fine-tuning, evaluation or model-development corpora. Use permitted runtime retrieval only, under the source terms. Train ZamQ separately only on data whose rights explicitly allow the intended training use. Do not export retrieved material to external providers that retain/train on it; review provider and privacy obligations first.
- For external Hadith, tafsir, tajweed, fiqh and historical sources, verify edition and rights independently. Keep grading and scholarly attribution where available; do not infer authenticity or fabricate citations. Distinguish translation, quotation and explanation. Escalate disputed or sensitive rulings to qualified scholarly review.

## Android integration sequence
1. Retain native Java/Kotlin and SQLite, Solo entry independent of Quran ID; Madrassa branches into Parents and Ustadh. Optional Quran ID is separate from local tenant identity; minimal approved scopes and correct mobile OAuth/PKCE.
2. Add private backend read service with abuse controls and explicit client models, then authenticated resource inventory for Arabic, Swahili and English, tafsir and human recitations. No unsupported resource is labeled available.
3. Implement Content Sync staging, checksum/manifest validation as applicable, atomic publication, rollback and update scheduling. Validate complete chapter/verse keys against the approved source and independently verify display, Bismillah conventions and Mushaf page positioning.
4. Wire Solo reading modes, page viewer, direct audio, and cinematic playback to the same source identifiers. Use licensed imagery and verified verse timestamps, never synthetic Quran recitation or misleading illustrations; allow clean text-only viewing and seek/pause. Review imagery and context with qualified scholars.
5. Live recitation teaching must be tested against independent rights-cleared recordings; distinguish tentative recognition from validated tajweed findings, give meaningful repeat boundaries and abstain on low confidence. Do not claim scholarly certification or use Foundation data for model evaluation.
6. Ground knowledge answers in retrieved citations; if the source is missing say so. Quotes are exact sourced text, summaries are labeled and substantive religious claims require appropriate human/scholarly review. Add correction reporting.
7. Release gate: authenticated production smoke test, full permitted corpus completeness checks, source/rights audit, offline sync and reconnect tests, UI Arabic RTL/rendering review, audio alignment, tenant privacy tests, device install/build verification, and scholarly approval for religious teaching. No release-ready claim before evidence.

## Amanah Session
Official developer page: https://quran.com/developers — 10 December 2026, 13:00 UTC / 16:00 Tanzania. Bring questions on recitation coaching, imagery, translation presentation, offline content and scholarly review. Registration is not asserted.
