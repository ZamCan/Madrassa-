# Madrassa — EduNoor 0.14.1 / code 10

22 November 2026. This signed preview extends [0.14 readiness](RELEASE_READINESS_0.14.md); its content/device/production limitations remain applicable.

Implemented: a selectable D1 record store, private SQL schema/indexes, atomic revision updates, parameterized lookups, tenant/owner-scoped pagination, bounded server-only HTTP transport, explicit store selection and setup documentation. No automatic migration or fallback. Existing Android authentication and the function host remain Appwrite. No D1/R2/Firebase resources or paid plans were created. Backend choice is not yet a deployed service.

Also fixed a first-use Android Keystore race: simultaneous foreground and inbox clients now share a key-generation lock rather than independent instance locks.

Validation: 26 backend tests passed, plus the existing 22 service scenarios rerun through the production D1 adapter/schema against real local SQLite. D1 API transport is mocked. This establishes local adapter behavior, not live Cloudflare availability or permission success. The Android APK is rebuilt and apksig verified with the same preview certificate as 0.14; see the accompanying build receipt for hash and source packaging checks.

The database comparison is in `backend/DATABASE_OPTIONS.md`, with primary pricing links checked 22 November. Recommendation: D1 for records, R2 for large authorized files. Cloudflare D1 alone does not replace user authentication, email delivery or API hosting. Firebase login/Firestore hosting is not wired into this candidate. Separate provider costs and the user's selection remain explicit.

Unchanged gates: dedicated authenticated backend deployment; owner/reviewer setup; optional real SMS credentials; licensed complete Swahili recordings; physical-phone media, sensor, alarm, restore and visual testing; production signing and public privacy/support setup. No Gradle release task, device installation, live school upload, real message or external repository push was performed in this step.
