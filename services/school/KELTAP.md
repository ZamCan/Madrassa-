# Keltap SMS for Madrassa

Madrassa uses Keltap's HTTPS API for individual and group SMS to Tanzania numbers. The same school access, active-parent selection and consent controls apply to both. The group queue sends one recipient per request so it can record each result separately and pause before later recipients. A single Keltap account is configured per deployment. Schools on that deployment share its SMS balance and sender.

## Connect your account

1. In the [Keltap portal](https://portal.keltap.co.tz/), finish verifying the account, request or select an approved sender name, and create a dedicated key in the API section. Check the sender is enabled and available to your account. Review bundle pricing and fund the SMS balance if you want to send paid messages. Longer SMS and non-ASCII text can consume more than one credit.
2. In your private backend environment file or secret settings, enter:
   ```dotenv
   MADRASSA_SMS_PROVIDER=keltap
   KELTAP_API_KEY=
   KELTAP_SENDER_NAME=
   ```
   Fill in the key and exact approved sender name. Keep the file out of source control. The Android installer and connection URL do not need these values. The default provider remains Twilio for existing deployments.
3. From this backend directory, run `node --env-file=.env check-keltap.mjs` on Node 22+. It checks the key, visible approved sender and SMS balance without sending or purchasing anything. A positive balance does not guarantee coverage for a particular message or recipient.
4. Add the same values to the deployed function's server-side environment. Deploy the updated school-service function and verify one intended recipient with consent before using group messaging. See [backend setup](README.md). The current deployment entrypoint is Appwrite. The Keltap transport uses standard fetch and can be reused when the Cloudflare Workers and Turso host is implemented.

## Delivery records

Madrassa retains a stable request ID and supplies Keltap's idempotency key. It records a confirmed API acknowledgment as accepted. Keltap's SMS send API omits the provider message ID. Staff can check actual delivery from the message report in the Keltap portal. Madrassa avoids matching phone or text heuristically and does not treat unsigned callbacks as receipt proof. An ambiguous timeout stays unconfirmed and is never automatically resent. Check the portal before initiating another send.

Keltap handles SMS in this release. WhatsApp has separate template approval and billing. Keltap OTP uses a distinct authentication integration. Brevo email and the Cloudflare/Turso migration require their own deployment work.

[Official Keltap API reference](https://docs.keltap.co.tz/)
