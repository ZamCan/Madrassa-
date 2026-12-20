# Madrassa — EduNoor 0.13.0 readiness

21 November 2026 · Android 8.0+ · application ID `com.zamcan.madrassa` · code 8

This report supersedes earlier release-status statements. The implementation is
an expanded local-first preview. **The requested “only simple manual tasks remain”
condition has not been reached.** The remaining production services below require
engineering and end-to-end verification.

## Delivered in this candidate

| Area | Current implementation | Practical boundary |
| --- | --- | --- |
| Credentials | Shared stacked labels, comfortable input surfaces, vector-drawn eye/selector controls, inline errors, autofill, password state protection, responsive headers and keyboard access | Android visual/accessibility checks still needed |
| Local administration | Head-authorized staff and parent creation, enrollment, programmes, student levels, archive/restore, CSV export | Needs an existing active school and head identity |
| Password changes | Own-password verification and hashing in a transaction, first-login change, head-issued parent reset | No remote teacher/head recovery |
| Attendance and fees | Class/date/identity guards, pending fee reports and confirmation, finite-amount checks | Local records; no actual payment transfer |
| Qur’an | Published Tanzil 1.1 Arabic plus exact original QuranEnc Swahili/English CSVs; 114 surahs and 6,236 ayat in each edition | Typeset text view, not a scanned page facsimile |
| Lesson extracts | 31 Qur’an lesson extracts regenerated directly from the bundled publisher files, including translation notes | Other practical guides remain app-authored summaries with direct references |
| MP3 | Arabic verse playback/progression, English publisher chapter audio, explicit downloads, local files, cancel/resume by skipping complete files | Reader foreground playback; full audio not shipped inside APK |
| Tafsir | QuranEnc SW and Quran.com English resource 169, validated references, cached raw response, refresh and source | Unopened commentary needs internet; Android TTS is not a human recording |
| Hadith | HadeethEnc complete returned records, native AR/SW/EN rendering, seven-category catalogue, pagination and unchanged JSON cache | Public API runtime integration compiled, but live requests not exercised on a phone |
| Original books | HadeethEnc AR 7 volumes / EN 8 volumes, original PDF downloads through Android DownloadManager; native pages, zoom, page jump, reading position; local PDF import | PDFs download on user request; not bundled. SW published text is available through the hadith reader, not an invented SW PDF |
| Source pages | Actual publisher HTTPS pages inside the app, retained source identity, zoom/reload, restricted navigation | Internet/WebView needed; JavaScript disabled, so some publisher widgets may not work |
| Worship tools | Live Qibla, regional prayer settings, chronological events, recorded Arabic opening takbirs, adhan service stop controls | Must test permissions, sensor calibration, screen-off alarms and OEM behaviour |

## Test evidence

- API 35 Android resource compilation/link, Java source compilation with ECJ,
  dex generation with D8: passed for the candidate.
- Android apksig: v2 and v3 signatures verified. Signed with the existing preview
  key; this is not a Play production signing identity.
- `manual/checks/DomainChecks.java`: **25 assertions passed** for attendance,
  fee validation/locks/tenant rules, admission and parent provisioning/hashing.
- `manual/security-check/SecurityCheck.java`: **30 passed, 0 failed**, including
  tenant authorization, parent relationships, academic links, programme setup,
  prayer reminders and password policy. The stale enrollment constructor in
  the test was updated to pass its required tenant context.
- Original publisher translation parser and corpus/resource integrity checked
  separately during packaging; the receipt accompanies the delivery.
- No emulator or physical Android device was available. No on-device claims are
  made for layout, TalkBack, streaming, DownloadManager, SQLite migration,
  sensor accuracy, alarms or hardware buttons.
- The public HadeethEnc API schema was checked against its official developer
  documentation. API requests from the build host were unavailable; runtime
  network and downloaded-PDF behaviour require Android verification.

## Simple manual setup and acceptance

1. Install the preview APK on Android 8.0 or later. An upgrade requires the same
   application ID and signing certificate as the installed copy. Preserve school
   data before considering an uninstall; no production backup/restore exists.
2. Grant location and notifications when requested. Enable precise alarms in
   Android settings for prayer reminders. Select the region/calculation method
   and compare the offsets with the local mosque schedule.
3. Calibrate the phone compass away from magnetic interference. Confirm the
   indicator moves with the phone and check permissions-denied behaviour.
4. Open a source or download chosen audio/PDF material once online; test again
   in airplane mode. Downloaded/cached items remain available, unopened items do
   not. Install any desired Android offline voices separately.
5. Exercise login, initial password change, reset instructions, RTL, large text,
   keyboard, errors, rotate/background/resume, Arabic rendering and PDF zoom.
6. Test adhan notification stop, audio focus, lock-screen/background timing and
   foreground side-button handling on real phones. Side buttons are not globally
   intercepted while the app is backgrounded.
7. Have a qualified reviewer check practical guide summaries, source mapping and
   formal Swahili before public distribution. Retain all publisher notices.
8. Prepare a secure production signing key, store metadata, permissions/privacy
   disclosures and any required store verification. Preview key material is not
   included in the source package.

## Remaining engineering — not simple manual implementation

- Trusted administrative activation of pending school registrations and issuing
  head identities. No server/admin authority is connected, and the app does not
  silently approve its own registrations.
- Cross-device school/parent synchronization, conflict handling, authoritative
  server authorization, remote account recovery/OTP and session revocation.
- Server-sent bulk SMS, delivery receipts and billing; current SMS actions draft
  messages in the phone application for the user to send.
- Reliable production backup/restore and full recovery/migration device coverage.
- Native Qur’an media foreground/background service and lock-screen controls
  for continuous playback after leaving the reader.
- Complete, authorized human-recorded Swahili translation/tafsir media and a
  verified full offline scholarly corpus. Installed TTS is not represented as a
  human reciter or scholar. Learning summaries have not all become full books.
- Physical-device and accessibility verification, performance tuning and fixes
  revealed by those tests; API/PDF runtime tests are still necessary.

There is no implemented payment gateway, and this release does not claim one.
The source has not been pushed or published from this environment.

## Source preservation

- Tanzil Arabic: https://tanzil.net/docs/Text_License — Uthmani 1.1; original
  copyright/terms retained in `quran-uthmani.txt`.
- QuranEnc: https://quranenc.com/en/browse/swahili_barawani — original
  Barwani v1.0.1-csv.1 file; English Rowwad v1.0.20-csv.1 retained alongside it.
- Tafsir: https://quranenc.com/en/browse/swahili_abubakr and
  https://api.quran.com/api/v4/tafsirs/169/by_ayah/1:1 .
- HadeethEnc: https://hadeethenc.com/sw/home — published download terms, source
  identity and original files; https://github.com/islamhouse-dev/hadith-api —
  official API documentation. Raw responses are retained, including any version
  fields. An API v1 endpoint is not claimed to be a translation edition number;
  records without edition metadata remain attributable to the live source.
- Original HadeethEnc book example, verified publisher link:
  https://hadeethenc.com/downloads/pdf/Hadeethenc_en/Hadeethenc_en_part1.pdf .
  Original PDF bytes and embedded publication notices are preserved.
- Sunnah.com: https://sunnah.com/about — source pages are viewed at the publisher,
  not scraped or republished as a complete collection.

No Qur’an/Hadith text or source page is generated by an AI. Decorative artwork
is separate from religious source text. Original publications remain unchanged;
native controls provide navigation and reading presentation.
