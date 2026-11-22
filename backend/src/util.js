const encoder = new TextEncoder();
const decoder = new TextDecoder();

export class HttpError extends Error {
  constructor(status, code, message, details = null) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export function json(data, status = 200, headers = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      'x-content-type-options': 'nosniff',
      ...headers,
    },
  });
}

export function errorResponse(error, requestId) {
  const status = error instanceof HttpError ? error.status : 500;
  const code = error instanceof HttpError ? error.code : 'INTERNAL_ERROR';
  const message = error instanceof HttpError
    ? error.message
    : 'An internal error occurred.';
  return json({
    error: {
      code,
      message,
      details: error instanceof HttpError ? error.details : null,
      request_id: requestId,
    },
  }, status, { 'x-request-id': requestId });
}

export async function readJson(request, maxBytes = 1_048_576) {
  const declared = Number(request.headers.get('content-length') || '0');
  if (declared > maxBytes) {
    throw new HttpError(413, 'PAYLOAD_TOO_LARGE', 'Request body is too large.');
  }
  const text = await request.text();
  if (encoder.encode(text).byteLength > maxBytes) {
    throw new HttpError(413, 'PAYLOAD_TOO_LARGE', 'Request body is too large.');
  }
  if (!text.trim()) {
    throw new HttpError(400, 'INVALID_JSON', 'A JSON request body is required.');
  }
  try {
    const value = JSON.parse(text);
    if (value === null || typeof value !== 'object' || Array.isArray(value)) {
      throw new Error('not an object');
    }
    return value;
  } catch {
    throw new HttpError(400, 'INVALID_JSON', 'Request body must be a JSON object.');
  }
}

export function stringField(body, key, options = {}) {
  const { required = true, min = 1, max = 512, trim = true, pattern = null } = options;
  const raw = body?.[key];
  if (raw === undefined || raw === null || raw === '') {
    if (required) {
      throw new HttpError(400, 'VALIDATION_ERROR', `${key} is required.`, { field: key });
    }
    return null;
  }
  if (typeof raw !== 'string') {
    throw new HttpError(400, 'VALIDATION_ERROR', `${key} must be a string.`, { field: key });
  }
  const value = trim ? raw.trim() : raw;
  if (value.length < min || value.length > max) {
    throw new HttpError(400, 'VALIDATION_ERROR', `${key} has an invalid length.`, { field: key });
  }
  if (pattern && !pattern.test(value)) {
    throw new HttpError(400, 'VALIDATION_ERROR', `${key} has an invalid format.`, { field: key });
  }
  return value;
}

export function enumField(body, key, allowed, options = {}) {
  const { required = true, fallback = null } = options;
  const raw = body?.[key];
  if (raw === undefined || raw === null || raw === '') {
    if (required) {
      throw new HttpError(400, 'VALIDATION_ERROR', `${key} is required.`, { field: key });
    }
    return fallback;
  }
  if (typeof raw !== 'string' || !allowed.includes(raw)) {
    throw new HttpError(400, 'VALIDATION_ERROR', `${key} must be one of: ${allowed.join(', ')}.`, {
      field: key,
    });
  }
  return raw;
}

export function intField(body, key, options = {}) {
  const { required = true, min = Number.MIN_SAFE_INTEGER, max = Number.MAX_SAFE_INTEGER, fallback = null } = options;
  const raw = body?.[key];
  if (raw === undefined || raw === null || raw === '') {
    if (required) {
      throw new HttpError(400, 'VALIDATION_ERROR', `${key} is required.`, { field: key });
    }
    return fallback;
  }
  const value = typeof raw === 'number' ? raw : Number(raw);
  if (!Number.isInteger(value) || value < min || value > max) {
    throw new HttpError(400, 'VALIDATION_ERROR', `${key} must be an integer within range.`, {
      field: key,
    });
  }
  return value;
}

export function boolField(body, key, fallback = false) {
  const raw = body?.[key];
  if (raw === undefined || raw === null) return fallback;
  if (raw === true || raw === 1 || raw === '1') return true;
  if (raw === false || raw === 0 || raw === '0') return false;
  throw new HttpError(400, 'VALIDATION_ERROR', `${key} must be a boolean.`, { field: key });
}

export function normalizePhone(value) {
  if (typeof value !== 'string') return '';
  let phone = value.trim().replace(/[\s\-().]/g, '');
  if (phone.startsWith('00')) phone = `+${phone.slice(2)}`;
  if (phone.startsWith('0') && phone.length >= 10) phone = `+255${phone.slice(1)}`;
  return phone;
}

export function maskPhone(value) {
  const phone = normalizePhone(value);
  if (!phone) return null;
  if (phone.length <= 4) return '****';
  return `${phone.slice(0, 3)}****${phone.slice(-2)}`;
}

export function parseLimit(value, fallback = 50, max = 200) {
  const parsed = Number(value ?? fallback);
  if (!Number.isInteger(parsed) || parsed < 1) return fallback;
  return Math.min(parsed, max);
}

export function encodeCursor(value) {
  return btoa(JSON.stringify(value)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function decodeCursor(value) {
  if (!value) return null;
  try {
    const padded = value.replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(atob(padded));
  } catch {
    throw new HttpError(400, 'INVALID_CURSOR', 'The pagination cursor is invalid.');
  }
}

export function base64UrlEncode(bytes) {
  const binary = Array.from(bytes, (b) => String.fromCharCode(b)).join('');
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function base64UrlDecode(value) {
  const padded = value.replace(/-/g, '+').replace(/_/g, '/');
  const binary = atob(padded.padEnd(Math.ceil(padded.length / 4) * 4, '='));
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}

export function textToBytes(value) {
  return encoder.encode(value);
}

export function bytesToText(bytes) {
  return decoder.decode(bytes);
}

export function hex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}

export function fromHex(value) {
  if (typeof value !== 'string' || value.length % 2 !== 0) return new Uint8Array();
  return Uint8Array.from(value.match(/.{2}/g) || [], (pair) => parseInt(pair, 16));
}

export async function sha256Hex(value) {
  const digest = await crypto.subtle.digest('SHA-256', textToBytes(value));
  return hex(new Uint8Array(digest));
}

export async function hmacSha256Hex(secret, value) {
  const key = await crypto.subtle.importKey(
    'raw',
    textToBytes(secret),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign'],
  );
  const signature = await crypto.subtle.sign('HMAC', key, textToBytes(value));
  return hex(new Uint8Array(signature));
}

export function constantTimeEqualHex(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export function uuid() {
  return crypto.randomUUID().replace(/-/g, '');
}

export function nowMs() {
  return Date.now();
}

export function safeJsonParse(value, fallback = null) {
  if (typeof value !== 'string') return fallback;
  try {
    return JSON.parse(value);
  } catch {
    return fallback;
  }
}

export function requestIdOf(request) {
  return request.headers.get('cf-ray') || crypto.randomUUID();
}

export function clientIp(request) {
  return request.headers.get('cf-connecting-ip')
    || (request.headers.get('x-forwarded-for') || '').split(',')[0].trim()
    || 'unknown';
}

export function requireEnv(env, name, minLength = 1) {
  const value = env?.[name];
  if (typeof value !== 'string' || value.length < minLength) {
    throw new HttpError(503, 'SERVER_NOT_CONFIGURED', `Server secret ${name} is not configured.`);
  }
  return value;
}

export function isUniqueViolation(error) {
  const message = String(error?.message || error || '').toLowerCase();
  return message.includes('unique constraint') || message.includes('constraint failed');
}
