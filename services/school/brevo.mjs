import {ServiceError} from './service.mjs';

export function brevo(env, fetcher = fetch) {
  const key = env.BREVO_API_KEY?.trim();
  const sender = env.BREVO_SENDER_EMAIL?.trim();
  return {
    configured: Boolean(key && sender),
    async send(to, subject, textContent) {
      const response = await fetcher('https://api.brevo.com/v3/smtp/email', {
        method: 'POST',
        redirect: 'error',
        signal: AbortSignal.timeout(12000),
        headers: {'api-key': key, 'Content-Type': 'application/json', Accept: 'application/json'},
        body: JSON.stringify({
          sender: {email: sender, name: env.BREVO_SENDER_NAME || 'Madrassa EduNoor'},
          to: [{email: to}], subject, textContent,
        }),
      });
      if (response.status >= 400 && response.status < 500) {
        throw new ServiceError(502, 'email_provider_rejected');
      }
      if (response.status !== 201) throw new ServiceError(502, 'email_provider_unknown');
      const result = await response.json();
      if (typeof result.messageId !== 'string' || !result.messageId || result.messageId.length > 255) {
        throw new ServiceError(502, 'email_provider_unknown');
      }
      return result.messageId;
    },
  };
}
