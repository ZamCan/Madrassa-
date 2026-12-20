import {ServiceError} from './service.mjs';

const base = 'https://portal.keltap.co.tz/api/v1';

export function keltap(environment, fetcher = fetch) {
  const key = environment.KELTAP_API_KEY?.trim();
  const sender = environment.KELTAP_SENDER_NAME?.trim();
  const configured = Boolean(key && sender && sender.length <= 11);

  async function call(path, payload, idempotencyKey) {
    if (!configured) throw new ServiceError(503, 'sms_setup_required');
    const response = await fetcher(base + path, {
      method: payload ? 'POST' : 'GET',
      redirect: 'error',
      signal: AbortSignal.timeout(12_000),
      headers: {
        Authorization: 'Bearer ' + key,
        ...(payload ? {'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey} : {}),
      },
      ...(payload ? {body: JSON.stringify(payload)} : {}),
    });
    if ([400, 401, 403].includes(response.status)) throw new ServiceError(502, 'sms_provider_rejected');
    if (!response.ok) throw new ServiceError(502, 'sms_provider_failed');
    const reader = response.body?.getReader();
    if (!reader) throw new ServiceError(502, 'sms_response_invalid');
    const chunks = [];
    let size = 0;
    try {
      for (;;) {
        const {value, done} = await reader.read();
        if (done) break;
        size += value.byteLength;
        if (size > 512_000) {
          void reader.cancel().catch(() => {});
          throw new ServiceError(502, 'sms_response_invalid');
        }
        chunks.push(value);
      }
    } finally {
      reader.releaseLock();
    }
    const bytes = new Uint8Array(size);
    let offset = 0;
    for (const chunk of chunks) {
      bytes.set(chunk, offset);
      offset += chunk.byteLength;
    }
    let packet;
    try { packet = JSON.parse(new TextDecoder().decode(bytes)); }
    catch { throw new ServiceError(502, 'sms_response_invalid'); }
    if (packet?.success !== true) throw new ServiceError(502, 'sms_response_invalid');
    return packet.data;
  }

  return {
    name: 'keltap',
    configured,
    async send(phone, text, messageId) {
      if (!/^\+255[1-9]\d{8}$/.test(phone ?? '')) throw new ServiceError(400, 'sms_recipient_invalid');
      if (!/^message_[a-f0-9]{24}$/.test(messageId ?? '')) throw new ServiceError(500, 'sms_request_id_invalid');
      await call('/messages', {
        sender_name: sender,
        messages: [{receiver: phone.slice(1), content: text}],
      }, 'madrassa-' + messageId);
      // Keltap accepts the send without returning a message ID.
      return {id: null};
    },
    async check() {
      const balance = await call('/users/self/balance');
      if (typeof balance?.sms_balance !== 'number') throw new ServiceError(502, 'sms_response_invalid');
      let approvedSender = false;
      for (let page = 1; page <= 20; page++) {
        const result = await call('/sender-names?status=approved&limit=50&page=' + page);
        if (!Array.isArray(result?.data)) throw new ServiceError(502, 'sms_response_invalid');
        approvedSender = result.data.some(item => item.name === sender && item.status === 'approved' && item.is_disabled === false);
        if (approvedSender || !result.has_next_page) break;
      }
      return {approvedSender, smsBalance: balance.sms_balance};
    },
  };
}
