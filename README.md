# Madrassa — EduNoor

EduNoor is a calm, local-first Madrassa and parent portal built with
Android Java and platform SQLite. The current source is a working
foundation, not a claim that every planned Madrassa workflow is already
production-complete.

## Current local-first foundation

- **Solo Learning** — bundled, trilingual Wudu/Salah/Qur'an learning
  material with offline lesson audio and local progress UI.
- **Parent** — PBKDF2-backed local authentication, parent/child
  relationship checks, and a read-only view of authorized children and
  their stored fees/progress.
- **Ustadh** — local Madrassa authentication, tenant-scoped read-only
  operations views, academic programme setup, and explicit access
  context for domain writes.
- **Academic Core** — Course, AcademicUnit, Lesson, LearningMaterial,
  Assignment, Assessment, LearningProgress, Programme, enrollment,
  classes/groups, and relationship validation behind repository
  interfaces.
- **Islamic tools** — offline Qibla bearing, configurable prayer-time
  calculations, neutral local prayer reminders, Hijri/Gregorian
  calendar, and an optional home-screen calendar widget.
- **Localization** — Swahili (default), English, and Arabic with RTL
  layout support.
- **Data safety** — local SQLite migrations, disabled platform backup,
  parameterized queries, and domain-level tenant policies.

## Explicitly not claimed

- No Firebase, Supabase, cloud API, or invented cloud identity.
- No full Qur'an corpus is bundled; the current Solo library contains
  the checked-in educational lessons and their selected Quran passages.
- Bundled lesson audio is not independently certified as authentic
  Qur'an recitation.
- The current reminder is a neutral calculated-time prompt, not a
  synthesized or bundled authentic adhān recording.
- Password reset/OTP recovery, payment processing, server SMS, push
  notifications, and broad CRUD management remain future work unless
  the repository contains a real implementation.
- Parent and Ustadh dashboards intentionally present read-only local
  records; they do not show fake write success.

## Product principles

- Premium professional UX with Islamic identity and scholarly calm.
- Local-first data handling and no hidden cloud dependency.
- Secure parent access and explicit tenant authorization.
- Honest incomplete states instead of simulated production behavior.
- Preserve database data and migration history.
- Verify an installable APK on a second physical Android device before
  calling a stage device-verified.

## Development rule

Every major stage must produce an installable APK and be tested on a
second Android device before the next major stage is called complete.

## Neuro research (experimental only)

The isolated [training research tree](training/README.md) contains independently trained clip and sequence prototypes, a coordinated synthetic-only research runner with a shared validated manifest and checksum-verified evidence, and strict rights/validation gates. See the [Stage 3 evidence](training/NEURO_STAGE_3.md). The [Deepnote integration handoff](training/deepnote/INTEGRATION.md) includes a portable notebook; hosted access and real-data training are pending. No model is enabled in Android and no production claim is made.

## VoiceBox coordination

See [VoiceBox stage 1](docs/VOICEBOX_STAGE_1.md) for the existing offline voice paths, shared audio focus, notification/voice fallback, private real-data preflight and additional synthetic-only training evidence. No authentic audio or trained Android voice model is claimed.

## School subjects and the Quran

Open **Solo Learning → Masomo na Qur’ani**. The 17 subject areas contain 40
secondary-level enrichment lessons in Swahili, English and Arabic. Each lesson
includes an explanation, a connection to scripture, linked passages, a practice
question with a reasoned answer, and references for the academic material.
Search offline by topic, subject or a printed passage reference.
This collection is supplementary and does not represent full national syllabus
coverage. The worked accounting exercises use Tanzanian shillings.

The passage reader includes the 42 cited ayahs, with Tanzil Uthmani Arabic v1.1,
Ali Mohsen Al-Barwani’s Swahili translation v1.0.1 and Rowwad’s English
translation v1.0.21 via QuranEnc. It preserves each edition’s footnotes and
shows its credits, version, and publication terms. The learner can reveal either
translation per verse or set both to appear by default. Android Back returns to
the lesson. Opening original reference websites is optional.

Run `python3 tools/check_curriculum.py` to validate translations, source keys,
passage ranges and the SHA-256 of the reading pack. To refresh publisher assets,
use `python3 tools/import_curriculum_passages.py --help` with the original
downloads recorded in the pack. Retrieve the matching edition metadata from
`https://quranenc.com/api/v1/translations/list/en?localization=en` and the
corresponding `/sw` list. Review the new texts and versions before publishing.

**Verification, 7 December 2026.** The asset check covered 40 lessons, 42 ayahs
and 42 academic sources. All 84 translations and their notes agreed with the
publisher databases. Gradle debug and release assembly passed, as did all 10
unit tests and the 30 manual security checks. Android lint reported zero errors
and 87 warnings across the app. The signed preview was installed on an Android
9 emulator. Physical-device and independent subject-matter review are pending.

## 0.16 integration compatibility

See [VoiceBox compatibility](docs/engineering/VOICEBOX_0.16_COMPATIBILITY.md)
for the separately gated voice paths and the independent Neuro research
boundary. Build success alone is not production or rights approval.

## 0.17 Android preview

The home screen opens reading, Qur’an audio and Qibla directly. The learning directory
searches across sections. School actions still use the existing parent and Ustadh gates.
The reader accepts chapter and verse entries such as 2:255 or ٢:٢٥٥. The experimental
related-verse ranking files are retained outside Android assets pending source-use review.

The audio panel and Android media session share one service. Choose a reciter or a local
folder. Verse filenames follow 001001.mp3, recorded meanings follow en-001.mp3 or
sw-001.mp3. Streaming needs permission. Learning clips remain a separate source.
Live Qibla uses the device sensors with a low-accuracy warning. Dragging the dial switches
to manual orientation, which requires a known true-north reference. The city selects
the location used to calculate the bearing. Tap the phone compass action to retry.

Run bash ./gradlew :app:testDebugUnitTest :app:assembleDebug. The new CompassHeadingTest
and ReaderTransportTest cover angle wrap, manual rotation, repeat, skip, chapter boundaries
and verse lookup. See Android validation for actual results. A debug build does not
establish magnetic accuracy, real speaker output, online provider availability, or release
readiness. Verify on physical hardware before distribution.
