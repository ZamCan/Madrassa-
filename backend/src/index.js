import { handleRequest } from './app.js';

/**
 * Cloudflare Worker entry point.
 *
 * Secrets (TURSO_AUTH_TOKEN, AUTH_SECRET, KELTAP_WEBHOOK_SECRET,
 * BREVO_WEBHOOK_SECRET) must be supplied with `wrangler secret put`; they are
 * never committed to this repository or placed in [vars].
 */
export default {
  async fetch(request, env, ctx) {
    return handleRequest(request, env, ctx);
  },
};
