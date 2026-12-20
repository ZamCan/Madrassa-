// Server-only Quran Foundation client. No data persistence or public proxy.
import { Buffer } from 'node:buffer';
const HOSTS = Object.freeze({
  prelive: ['https://prelive-oauth2.quran.foundation','https://apis-prelive.quran.foundation'],
  production: ['https://oauth2.quran.foundation','https://apis.quran.foundation']
});
export const ATTRIBUTION = 'Quran data provided by Quran Foundation.';
export function createQuranClient({env = process.env, request = globalThis.fetch, now = Date.now} = {}) {
  const mode = env.QF_ENV || 'prelive';
  if (!Object.hasOwn(HOSTS, mode)) throw new Error('Invalid QF_ENV');
  const [auth, api] = HOSTS[mode];
  const id = env.QF_CLIENT_ID, secret = env.QF_CLIENT_SECRET;
  if (!id || !secret) throw new Error('Quran Foundation server credentials missing');
  const scope = env.QF_CONTENT_SCOPES || 'content.quran.read';
  let token, expires = 0, pending;
  async function tokenForRequest() {
    if (token && now() < expires) return token;
    if (!pending) pending = (async () => {
      const response = await request(auth + '/oauth2/token', {
        method: 'POST', redirect: 'error', signal: AbortSignal.timeout(15000),
        headers: {Authorization: 'Basic ' + Buffer.from(id + ':' + secret).toString('base64'),
          'Content-Type': 'application/x-www-form-urlencoded'},
        body: new URLSearchParams({grant_type:'client_credentials',scope})
      });
      if (!response.ok) throw new Error('QF authentication HTTP ' + response.status);
      const value = await response.json();
      if (typeof value.access_token !== 'string' || !value.access_token ||
          !Number.isFinite(value.expires_in) || value.expires_in <= 0)
        throw new Error('Invalid QF token response');
      token = value.access_token;
      expires = now() + Math.max(0, value.expires_in * 1000 - 30000);
      return token;
    })().finally(() => { pending = undefined; });
    return pending;
  }
  async function get(path) {
    for (let attempt = 0; attempt < 2; attempt++) {
      const used = await tokenForRequest();
      const response = await request(api + '/content/api/v4' + path, {
        redirect: 'error', signal: AbortSignal.timeout(15000),
        headers: {'x-auth-token':used,'x-client-id':id,Accept:'application/json'}
      });
      if (response.status === 401 && attempt === 0) {
        if (token === used) { token = undefined; expires = 0; }
        continue;
      }
      if (!response.ok) throw new Error('QF content HTTP ' + response.status);
      return response.json();
    }
    throw new Error('QF request failed');
  }
  async function chapters() {
    const data = await get('/chapters');
    if (!Array.isArray(data.chapters)) throw new Error('Missing QF chapters');
    return { source: ATTRIBUTION, environment: mode, chapters: data.chapters };
  }
  return Object.freeze({chapters});
}
