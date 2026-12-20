# Madrassa — EduNoor 0.14.3

This signed Android preview replaces ten blank lesson illustrations and supplies the missing sitting illustration. The existing garment placeholder was replaced too. The commissioned image sheet was split into 12 individual bundled assets. The art supports the written guidance and is illustrative. Prayer and ablution references remain accessible from their lessons.

The Solo Learning shelf now makes all four offline recitation lessons discoverable. The prayer walkthrough covers continuing after one rak‘ah, the standard obligatory prayer counts, the first and final sittings, and Arabic tashahhud. The Wudu, faith and clothing lessons use clearer guidance in Swahili, English and Arabic. The Arabic lesson no longer falls back to Swahili under Qur’an excerpts. Published Qur’an text and translation files retain their existing hashes.

## Verified in this build

- Android resources, Java compilation, APK packaging and v2/v3 signing passed.
- The signer is the same as on 0.14.2, so Android should allow updating that preview in place.
- Packaged asset verification resolved 14 referenced lesson images and 22 referenced audio tracks. The checks also covered Arabic Qur’an text, 604 page boundaries, both complete text translations, and exact source bytes.
- The 30 backend tests passed locally. Provider requests were simulated.

## Your setup before publication

1. Install on your Android phone and review the Solo Learning path, prayer and audio in airplane mode, light and dark themes, rotation, and enlarged text. Test sensor, alarm, and media controls separately. Physical device testing remains pending.
2. To send live SMS through the supported backend, configure Keltap's approved sender and server-side key using [Keltap setup](../../backend/KELTAP.md). Use the read-only check before a live delivery test.
3. Use your controlled production signing key and verify the publisher attribution and public privacy/support information before store submission.

## Remaining engineering and external content

The online host in this preview remains Appwrite. Cloudflare Workers and Turso migration and live Brevo email are separate engineering tasks. The Keltap integration supports SMS. Live delivery, service deployment, and provider account setup have not been verified.

The bundled learning library includes the full Arabic Qur’an, complete Swahili and English text translations, and four offline audio practice surahs. Full recordings, publisher books and Hadith entries still require initial internet access or authorized imported files. A licensed complete human-recorded Swahili tafsir pack is not included.
