# Database and file storage options — 22 November 2026

Recommendation for the requested low-cost storage: **D1 for school records, R2 Standard for authorized media**, retaining on-device SQLite and downloads. Database rows and MP3/PDF objects have different storage and billing needs. Do not store audio/video in D1, Firestore documents or school snapshots. Do not duplicate all school records between several databases: choose one authoritative store.

| Service | Free allowance | Growth and tradeoff |
|---|---|---|
| Cloudflare D1 | 5 GB total per account, up to ten databases, **500 MB per database**; 5 million rows read/day, 100,000 rows written/day | Workers Paid starts at $5/month; D1 includes first 5 GB, then $0.75/GB-month. Free quotas halt operations at their limits. Other account apps share the allowances. |
| Cloudflare R2 Standard | 10 GB-month, 1 million Class A and 10 million Class B operations/month | $0.015/GB-month plus operation charges above allowances; direct R2 egress is free. Example: 100 GB held all month is roughly $1.35 for storage above the free allowance, before operations, compute and tax. |
| Firebase Firestore Standard | One free database/project: 1 GiB, 50,000 document reads/day, 20,000 writes/day, 20,000 deletes/day and 10 GiB outbound/month | Blaze charges by region, operations, storage and bandwidth. Useful Android ecosystem, but **Firebase Cloud Storage requires a billing-linked Blaze plan** even when qualifying usage is free. File storage pricing is separate from Firestore. |
| Supabase | 500 MB Postgres, 1 GB file storage, two active free projects; free projects can pause after one inactive week | Pro starts $25/month; first project included, additional projects start $10/month. Convenient auth/SQL/RLS, but a larger fixed starting cost. |

These are published rates checked on the date above, not a promised bill. Region, usage, operation counts and current plan determine cost. Mobile data cost to users is separate from provider egress pricing. Media still needs publisher redistribution permission. Add optional downloading and offline cache rather than force repeated streaming.

Official sources:
- https://developers.cloudflare.com/d1/platform/pricing/
- https://developers.cloudflare.com/d1/platform/limits/
- https://developers.cloudflare.com/r2/pricing/
- https://developers.cloudflare.com/workers/platform/pricing/
- https://firebase.google.com/docs/firestore/pricing
- https://firebase.google.com/docs/storage/faqs-storage-changes-announced-sept-2024
- https://supabase.com/pricing

## What this delivery actually implements

The 0.14.1 backend supports **Appwrite TablesDB or Cloudflare D1**, selected only through server configuration. All school rules, scoped membership, independent review, atomic revision checks and durable messaging use the same business service. The D1 adapter supports a Worker binding interface and a server-only Cloudflare REST transport. An Appwrite-hosted function can therefore use D1 instead of TablesDB without changing Android request/session behavior. Its function host and authentication are still Appwrite: **D1 does not itself provide account login, email recovery or a replacement function host**. The previously occupied Appwrite project slots are not bypassed by selecting D1.

No cloud resource was created, no paid plan was enabled, and no school data was copied. R2 and Firebase are recommendations for the user's choice, not falsely claimed live integrations. If a fully Cloudflare-hosted API plus Firebase Authentication is selected later, that requires an explicit authentication/host migration; adding two live record databases is unnecessary.

## Select D1 for a new deployment

1. Create a dedicated D1 database in the intended Cloudflare account and execute `d1-schema.sql` from the Cloudflare SQL console or CLI. Keep the database private. Use the exact migration, including indexes and revision constraints.
2. Set backend-only function variables:
   ```dotenv
   MADRASSA_STORE=d1
   CLOUDFLARE_ACCOUNT_ID=your_account_id
   MADRASSA_D1_DATABASE_ID=your_database_uuid
   MADRASSA_D1_API_TOKEN=your_scoped_server_token
   ```
   Grant the token only D1 read/write access in the selected account. Do not put it in a connection link, Android resource or source file. The Appwrite function still needs its own identity/users/execution scopes and environment. TablesDB row scopes are not needed for a D1-only store.
3. Deploy the backend using the existing authenticated-host procedure in README. Set up owner/reviewer accounts and run real end-to-end acceptance with test data. This private HTTP bridge adds Cloudflare control-plane rate limits and network latency; a larger deployment should move the API to Workers bindings after the host/auth decision. No automatic SQL retries are made for ambiguous writes.
4. Do not change `MADRASSA_STORE` on a deployment with existing records as though it were a live migration. Existing accounts, invites, memberships, messages and snapshots need a controlled export/import and verification. This candidate has no live Madrassa data to migrate. An invalid store configuration fails closed; it never silently writes elsewhere.

## Tests

Node 22.13+ supports the optional SQLite test runtime (Node 24 used here):
```sh
node --test test/*.test.mjs
MADRASSA_TEST_STORE=d1 node --test test/service.test.mjs
```
The normal run has 26 passing tests. The second run executes the existing 22 service scenarios against the **production D1 adapter and schema on real local SQLite**, not an in-memory map. Additional D1 checks cover atomic concurrent revision claims, parameter binding, tenant-bound cursor pagination, conflict mapping, response-size bounds and fail-closed selection. Network transport calls are mocked; these tests do not constitute a live D1 or Worker deployment test.
