# Madrassa communications integration — approved architecture (2026-11-22)

## Decisions
- Brevo is **email only**, restricted to Ustadh/teacher and Madrassa administration accounts. Do not expose email delivery to parent/student user interfaces.
- Keltap is the **SMS provider**, prioritized for parent/guardian communications and also available to authorized Ustadh and Madrassa staff.
- In-app messaging and Firebase Cloud Messaging (FCM) notifications complement SMS; neither is proof that an SMS was delivered.
- Cloudflare Workers are the server-side communication gateway; Turso stores tenant-scoped message records, recipient preferences and prepaid credit ledgers. Never embed provider API credentials in Android.
- At least three independent Madrassas must be supported, with strict tenant isolation and no cross-tenant balance consumption.
- Prepaid top-ups should allow small amounts, including TZS 1,000 **only if Keltap confirms the minimum**. Never hardcode an unverified SMS unit price.

## Roles and UX
- Parent: child-specific inbox, attendance/absence, fee reminders, receipts, urgent notices, notification preferences and in-app reply to the institution. SMS is an outbound delivery channel, not automatically a two-way chat.
- Ustadh: compose parent messages to students under their assigned classes; read authorized parent replies; receive email for staff-only notifications.
- Madrassa admin: approved bulk announcements, template management, sender-ID configuration, credit balance, recharge history, delivery reports and permissions.
- Platform admin: provider health and tenant configuration without access to unrelated tenant message bodies by default.

## Backend contracts
- POST /v1/messages: tenant-scoped, authenticated, idempotency key required, recipient IDs not arbitrary bulk phone numbers; server resolves opted-in verified numbers. Validate role/class/child relationship.
- GET /v1/messages?cursor=: tenant-scoped pagination and authorization.
- POST /v1/messages/:id/reply: in-app reply with participant authorization.
- GET /v1/sms/balance: tenant's ledger balance, explicitly distinguish local ledger from provider's actual balance.
- POST /v1/sms/topup-intent: authorized admin only; record pending top-up; reconcile against verified payment/provider confirmation before crediting.
- POST /v1/webhooks/keltap and /v1/webhooks/brevo: verify provider authentication/signature using documented scheme before processing; reject unknown events and duplicates.
- Delivery worker: durable queue, bounded retry/backoff, provider response mapping, dead-letter handling, no repeat charge for retried idempotent requests; uncertain provider outcomes require reconciliation before resend.

## Minimum data model
tenants(id); tenant_memberships(tenant_id,user_id,role);
parent_student_links(tenant_id,parent_id,student_id,verified_at);
message_threads(id,tenant_id,student_id,created_at);
messages(id,tenant_id,thread_id,sender_id,channel,template_key,body,status,idempotency_key,created_at);
message_recipients(message_id,recipient_id,phone_snapshot_masked,delivery_status,provider_message_id);
notification_preferences(tenant_id,user_id,channel,category,consent_at);
sms_wallets(tenant_id,balance_units,updated_at);
sms_ledger(id,tenant_id,message_id,delta_units,kind,external_reference,created_at);
provider_events(id,tenant_id,provider,event_key,payload_hash,received_at);
All tenant-owned records require tenant-scoped queries and authorization checks; enforce unique(tenant_id,idempotency_key), unique(provider,event_key), and transactional wallet debits.

## Safety and operational rules
- Store KELTAP_API_KEY, BREVO_API_KEY, webhook credentials and DB tokens as server secrets.
- Confirm Keltap API endpoints, sender ID, message segments, SMS unit pricing, minimum top-up, network delivery and callbacks from official documentation/account before enabling live sends.
- Enforce consent, opt-out and retention policies; urgent operational messages and marketing must have separate categories.
- Rate-limit and audit sends; limit bulk sends by role and tenant budget; preview recipient count and estimated cost before confirmation.
- Do not claim read receipts for SMS or inbound SMS replies unless explicitly supported by Keltap.
- Encrypt sensitive content in transit and restrict log access; redact phone numbers and message bodies in diagnostics.

## Acceptance tests
1. Parent receives attendance SMS and sees matching in-app notification for the correct child.
2. Parent of another student/tenant cannot read the thread or receive its messages.
3. Ustadh cannot message parents outside assigned classes.
4. Brevo emails are available only to authorized staff/admin.
5. Duplicate request and duplicate webhook do not double-debit.
6. Insufficient balance blocks paid send without losing the draft.
7. Invalid provider credentials, timeout and ambiguous send outcome are surfaced and reconciled safely.
8. TZS 1,000 top-up is only offered if provider accepts it.
9. Four Tanzanian networks are tested with consented test numbers.
10. Build, instrumented tests and live delivery must pass before calling integration production-ready.

## Implementation status
Architecture documented in repository. This document alone does **not** mean APIs, Android UI, Turso migrations, Cloudflare deployments, secrets or live delivery are implemented. Next engineering action: inspect existing app modules and implement these contracts in the existing architecture without replacing working features.
