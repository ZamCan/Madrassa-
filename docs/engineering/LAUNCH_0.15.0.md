# Madrassa 0.15.0 launch candidate

Target: Wednesday, 25 November 2026, Tanzania time. The first public release should be based on the signed candidate after the phone checks below. Enable live school messaging only after the school pilot is verified.

## Features in the candidate

- Qur’an reader using the complete Tanzil Uthmani text and original metadata. The page layout uses 604 page boundaries. English and Kiswahili title choices use the original bundled translations. Verse playback uses the documented reciter library, with saved/offline tracks and continuous online playback. Copyright and source notes remain in the app.
- The learning shelf links to the King Fahd Complex’s official Madinah Mushaf page and to the publisher pages for An Introduction to Tajweed and At-Tibyan. At-Tibyan is available through the English publisher-book shelf as an explicit download with the original PDF rendered locally. The original Hadith volumes remain available from HadeethEnc. Availability and reuse restrictions differ by publisher. New books are delivered through the publishers' own sites.
- Hifz supports any selected ayah. Long-press the ayah, choose Hifz, hide or reveal the text, record privately and compare playback with the reference recitation. Recording requires microphone consent, ends when leaving the screen, and is deleted when the activity closes. The app does not assign pronunciation or Tajwid grades.
- The Qibla dial uses native drawing, live true-north sensor input and separate bearing/heading calculations. The saved calculation location also drives the opt-in mosque search. Users can select a nearby OpenStreetMap result or enter a name manually. The saved choice is local to the phone and is not a verified school registry.
- Daily Qur’an reminders use Android’s inexact alarms and require notification permission. Reboot, time changes, and package upgrades reschedule the next reminder.
- Ustadhs can message the primary guardian of a pupil in an assigned active class. The server derives the recipient and checks the class. Paid SMS still requires consent. School heads can send Brevo email to a verified, active Ustadh linked to their school. Email records have an independent history. An accepted status is the provider acknowledgment. An uncertain status is preserved without automated resending.

## Phone and pilot checks

1. Install over preview 0.14.3. Verify startup, the language switch, and data retention. Check dark theme, enlarged text and rotation on the dashboard and learning shelf.
2. In airplane mode, open Qur’an pages 1 and 604 and play a bundled verse. Then connect and test continuous playback, screen-lock playback, bookmarks and an original book download. Test microphone allow/deny, record/replay, and confirm leaving the screen stops recording.
3. Compare the live compass against a calibrated reference away from metal. Verify location selection, nearby mosque lookup and manual entry. Set and disable a Qur’an reminder and test it after restarting the phone.
4. In a dedicated pilot, connect a head, Ustadh and guardian, assign the Ustadh’s class and reject a cross-class send. Test in-app inbox, then one consented Keltap SMS and one staff Brevo email. Verify accepted vs. delivered with provider reports. Do not advertise the unverified services at launch.
5. Confirm publisher attribution and store privacy/support details. Retain the preview key internally and use the production signing path under your control for public releases.

## Service setup

The implemented APIs run on the existing Appwrite-hosted service with Appwrite TablesDB or D1 storage. Set `BREVO_API_KEY`, `BREVO_SENDER_EMAIL` and optionally `BREVO_SENDER_NAME` in server secret settings. Enable transactional delivery and verify the sender in Brevo. Configure Keltap separately using [KELTAP.md](../../backend/KELTAP.md). API tokens belong in backend settings. A connected Brevo workspace is separate from credentials available to the deployed app.

A Cloudflare/Turso migration, shared verified mosque registry, automatic recitation assessment, full offline human Swahili recitation/tafsir audio collection and independent scholar review remain release scope beyond this candidate. No live email or SMS was sent by local tests. Physical device and provider acceptance remain pending.
