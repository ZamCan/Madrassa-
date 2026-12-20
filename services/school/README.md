# Madrassa school service — 0.14

Implementation and local tests are complete for this candidate; **there is no deployed Madrassa service yet**. The connected Appwrite account currently has two existing free projects (CodeLab and UniShelf). Neither was reused or altered. Choose a dedicated project with available capacity, or a compatible self-hosted Appwrite 2.3+ instance. Creating a paid plan or deleting another app is not part of this delivery.

## Deploy to the chosen project

1. Create/select a dedicated Madrassa project. Enable email/password accounts and native verification/recovery email codes. Register Android package `com.zamcan.madrassa` with the signing certificate fingerprint. Use the actual production certificate for the store build. No recovery website is required: the app submits the native six-digit verification and recovery codes directly. Verify that email delivery works for the intended accounts.
2. Install the current Appwrite CLI and log in (`appwrite login`). From this `backend` directory run:
   ```sh
   python3 configure.py --project YOUR_DEDICATED_PROJECT_ID --endpoint https://YOUR_REGION.cloud.appwrite.io/v1
   appwrite client --endpoint https://YOUR_REGION.cloud.appwrite.io/v1
   appwrite client --project-id YOUR_DEDICATED_PROJECT_ID
   appwrite push tables --all
   ```
   Wait for every column and index to report available. The table **must stay private**: empty table permissions, row security enabled, empty row permissions. Apps access it only through the function. Never grant direct `users` or `any` access to the table.
3. Copy `.env.example` to a private `.env`. The two database/table IDs are already filled in. For optional real SMS, enter your provider's authorized Twilio SID, secret and sender in that file. These values belong only in function variables. Check account funding, Tanzania delivery rules, sender registration and recipient consent. No messages are sent by this setup process.
4. Deploy and activate:
   ```sh
   appwrite push functions --function-id school-service --with-variables --activate
   ```
   This explicitly synchronizes `.env`; later code-only pushes should omit `--with-variables` to preserve saved variables. Check runtime Node 22, `main.mjs` entrypoint, execution role `users`, generated-key scopes from the manifest and the scheduled trigger. There are no npm runtime dependencies. Do not add permanent Appwrite API keys to the APK. Verify the selected plan supports the configured cron schedule; adapt its frequency to the plan's quota. The worker reads the server execution record to authenticate scheduled invocations.
5. The helper prints a **public connection link containing no API key**. Paste it into School services → Connection in the app. It is a configuration string, not a hosted web page. The activity is not publicly exported.
6. Create/verify a school owner account in the app. Its email must match the local school's registration email. Submit the local registration with the local head password. Separately create/verify a reviewer account and assign the immutable user label `madrassa-admin` in Appwrite Console. The owner cannot approve their own school, even with the label. Approve using that reviewer, then the owner activates the local school and uploads its first snapshot.
7. Create parent/teacher invitations only for active local records after upload. Each recipient signs in with their own verified account and redeems the code. Never share the head account. Revocation blocks subsequent server reads, but cannot erase an already downloaded offline copy.

## Engines and limits

- HTTPS Appwrite REST, generated server key, verified caller JWT, independent review, server-owned membership, optimistic revision checks and tenant validation. The local head password and online account password are separate. Session/cache secrets use Android Keystore; local school SQLite records remain in the app sandbox.
- Full-school sync is explicit upload/download with conflict rejection; it does **not** silently merge edits made on two devices. Upload: activate → prove local password → upload. Download asks before replacing the selected local school. Existing local schools require a prior issuer binding; a new device may restore its own approved cloud school. Take an encrypted backup before replacing local edits.
- Cloud head password recovery updates only that head credential. A different cloud project cannot overwrite an already linked local school. Encrypted file backup recovery uses a separate passphrase and cannot recover a forgotten archive passphrase.
- Parent views contain linked children, fees and attendance; teachers see assigned classes. Parent fee reports become `PENDING`, not paid/confirmed money transfers. Locked fees are protected during snapshot updates. Teacher attendance rejects invalid dates and cross-class edits.
- In-app inbox is persistent. Optional Android polling runs at a minimum 15-minute interval with network access and notification permission, subject to OS scheduling. It is not instant push.
- Single-recipient and group messaging (1–100 selected active parents). Durable groups continue in the server schedule, three jobs per invocation, one recipient per job per invocation. Owners can inspect, pause, resume or manually process the next recipient. Pausing cannot recall a submitted message. UI/history fetches are limited to the most recent 100 rows per kind. The background worker selects oldest pending jobs first.
- SMS submission is persisted before provider contact. Provider acceptance differs from delivery; refresh queries real provider state. Ambiguous submissions are `UNKNOWN`, never automatically retried. Check the provider before manually creating another message. `COMPLETED` for a group means every recipient was processed; inspect individual results for failures/unknown states. In-app availability does not mean read.
- Snapshot requests: 1.5 MB maximum; HTTP responses: 2 MB. Exported encrypted archive: 16 MiB plaintext maximum. Read-only cloud cache expires after seven days. No offline cloud mutations are queued. This is designed for modest school datasets; larger deployments need paginated record-level sync and retention controls.

## Verify before live use

Run `node --test test/*.test.mjs` with Node 22+. All transport/provider tests use fakes; they send no real SMS. On the actual project verify email OTP, independent school approval, first upload/download, stale revision rejection, parent/teacher scope, invitation revoke, local head recovery, one consented SMS and provider delivery refresh. Verify group processing continues with the app closed and that pause prevents later recipients. Use test school data until these gates pass.

The app build and 22 backend tests passed locally. No live backend, real email/SMS delivery, scheduled execution or physical Android result is claimed. Do not log body payloads, JWTs, cookies, provider secrets or school records. Plan private server retention/deletion and a published privacy contact before public school deployment.

Official references checked 21 November 2026:
- https://appwrite.io/docs/products/functions/develop — execution headers and generated keys
- https://appwrite.io/docs/references/cloud/models/execution — scheduled execution status
- https://appwrite.io/docs/tooling/command-line — CLI deployment
- https://appwrite.io/blog/post/announcing-verification-and-recovery-codes — native email codes

## Alternative school-record store (0.14.1)

Read [database options and D1 setup](DATABASE_OPTIONS.md). `MADRASSA_STORE=appwrite` is the default. A new deployment may select `d1` with server-only Cloudflare credentials and the supplied SQL schema. Both stores run the same business rules. D1 selection replaces record storage only: Appwrite still hosts this function and authenticates its callers. There is no silent fallback, cross-provider double-write or automatic data migration. R2/Firebase are not deployed by this package.

For Tanzania SMS, see [Keltap setup](KELTAP.md). The existing school queue can select Keltap through backend variables.
