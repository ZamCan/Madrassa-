import {
  base64UrlDecode,
  base64UrlEncode,
  bytesToText,
  constantTimeEqualHex,
  fromHex,
  hex,
  HttpError,
  requireEnv,
  textToBytes,
  uuid,
} from './util.js';

const PBKDF2_MIN_ITERATIONS = 100_000;
const PBKDF2_DEFAULT_ITERATIONS = 210_000;

export async function hashPassword(password, saltHex, iterations = PBKDF2_DEFAULT_ITERATIONS) {
  if (typeof password !== 'string' || password.length < 1) {
    throw new HttpError(400, 'VALIDATION_ERROR', 'Password is required.');
  }
  const rounds = Math.max(PBKDF2_MIN_ITERATIONS, Number(iterations) || PBKDF2_DEFAULT_ITERATIONS);
  const key = await crypto.subtle.importKey(
    'raw',
    textToBytes(password),
    'PBKDF2',
    false,
    ['deriveBits'],
  );
  const bits = await crypto.subtle.deriveBits(
    {
      name: 'PBKDF2',
      hash: 'SHA-256',
      salt: fromHex(saltHex),
      iterations: rounds,
    },
    key,
    256,
  );
  return hex(new Uint8Array(bits));
}

export async function createPasswordRecord(password, iterations = PBKDF2_DEFAULT_ITERATIONS) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const saltHex = hex(salt);
  const rounds = Math.max(PBKDF2_MIN_ITERATIONS, Number(iterations) || PBKDF2_DEFAULT_ITERATIONS);
  const hash = await hashPassword(password, saltHex, rounds);
  return { hash, salt: saltHex, iterations: rounds };
}

export async function verifyPassword(password, hash, salt, iterations) {
  if (typeof hash !== 'string' || typeof salt !== 'string') return false;
  const computed = await hashPassword(password, salt, iterations);
  return constantTimeEqualHex(computed, hash);
}

async function hmacKey(secret) {
  return crypto.subtle.importKey(
    'raw',
    textToBytes(secret),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign', 'verify'],
  );
}

export async function signToken(payload, secret) {
  const header = base64UrlEncode(textToBytes(JSON.stringify({ alg: 'HS256', typ: 'JWT' })));
  const body = base64UrlEncode(textToBytes(JSON.stringify(payload)));
  const data = `${header}.${body}`;
  const key = await hmacKey(secret);
  const signature = await crypto.subtle.sign('HMAC', key, textToBytes(data));
  return `${data}.${base64UrlEncode(new Uint8Array(signature))}`;
}

export async function verifyToken(token, secret) {
  if (typeof token !== 'string') {
    throw new HttpError(401, 'UNAUTHENTICATED', 'A bearer token is required.');
  }
  const parts = token.split('.');
  if (parts.length !== 3) {
    throw new HttpError(401, 'UNAUTHENTICATED', 'The session token is invalid.');
  }
  const [headerPart, bodyPart, signaturePart] = parts;
  let header;
  let payload;
  try {
    header = JSON.parse(bytesToText(base64UrlDecode(headerPart)));
    payload = JSON.parse(bytesToText(base64UrlDecode(bodyPart)));
  } catch {
    throw new HttpError(401, 'UNAUTHENTICATED', 'The session token is invalid.');
  }
  if (header?.alg !== 'HS256' || typeof payload?.sub !== 'string' || typeof payload?.sid !== 'string') {
    throw new HttpError(401, 'UNAUTHENTICATED', 'The session token is invalid.');
  }
  const key = await hmacKey(secret);
  const valid = await crypto.subtle.verify(
    'HMAC',
    key,
    base64UrlDecode(signaturePart),
    textToBytes(`${headerPart}.${bodyPart}`),
  );
  if (!valid) {
    throw new HttpError(401, 'UNAUTHENTICATED', 'The session token is invalid.');
  }
  const now = Math.floor(Date.now() / 1000);
  if (typeof payload.exp !== 'number' || payload.exp <= now) {
    throw new HttpError(401, 'SESSION_EXPIRED', 'The session has expired.');
  }
  if (typeof payload.iat !== 'number' || payload.iat > now + 120) {
    throw new HttpError(401, 'UNAUTHENTICATED', 'The session token is invalid.');
  }
  return payload;
}

export async function createSession(db, { userId, deviceId, ttlSeconds, ipHash, userAgentHash }) {
  const sessionId = uuid();
  const issuedAt = Date.now();
  const expiresAt = issuedAt + ttlSeconds * 1000;
  await db.run(
    `INSERT INTO auth_sessions
       (id, user_id, device_id, issued_at, expires_at, last_seen_at, ip_hash, user_agent_hash)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    [sessionId, userId, deviceId || null, issuedAt, expiresAt, issuedAt, ipHash || null, userAgentHash || null],
  );
  return { sessionId, issuedAt, expiresAt };
}

export async function authenticateRequest(request, db, env) {
  const secret = requireEnv(env, 'AUTH_SECRET', 32);
  const authorization = request.headers.get('authorization') || '';
  const match = /^Bearer\s+(.+)$/i.exec(authorization);
  if (!match) {
    throw new HttpError(401, 'UNAUTHENTICATED', 'A bearer token is required.');
  }
  const payload = await verifyToken(match[1], secret);
  const row = await db.get(
    `SELECT s.id AS session_id, s.user_id, s.expires_at, s.revoked_at,
            u.status AS user_status, u.is_platform_admin, u.full_name, u.phone, u.email
       FROM auth_sessions s
       JOIN users u ON u.id = s.user_id
      WHERE s.id = ?`,
    [payload.sid],
  );
  if (!row || row.user_id !== payload.sub) {
    throw new HttpError(401, 'UNAUTHENTICATED', 'The session token is invalid.');
  }
  if (row.revoked_at !== null || Number(row.expires_at) <= Date.now()) {
    throw new HttpError(401, 'SESSION_EXPIRED', 'The session has expired.');
  }
  if (row.user_status !== 'ACTIVE') {
    throw new HttpError(403, 'ACCOUNT_INACTIVE', 'The account is not active.');
  }
  await db.run('UPDATE auth_sessions SET last_seen_at = ? WHERE id = ?', [Date.now(), row.session_id]);
  const memberships = await db.all(
    `SELECT m.madrassa_id, m.role, m.ustadh_id, m.parent_id, m.status,
            ma.name AS madrassa_name
       FROM madrassa_memberships m
       JOIN madrassas ma ON ma.id = m.madrassa_id
      WHERE m.user_id = ? AND m.status = 'ACTIVE' AND ma.deleted_at IS NULL
      ORDER BY ma.name ASC`,
    [row.user_id],
  );
  return {
    userId: row.user_id,
    sessionId: row.session_id,
    fullName: row.full_name,
    phone: row.phone,
    email: row.email,
    isPlatformAdmin: Number(row.is_platform_admin) === 1,
    memberships: memberships.map((membership) => ({
      madrassaId: membership.madrassa_id,
      role: membership.role,
      ustadhId: membership.ustadh_id,
      parentId: membership.parent_id,
      madrassaName: membership.madrassa_name,
    })),
  };
}

export function sessionTtlSeconds(env) {
  const parsed = Number(env?.AUTH_SESSION_TTL_SECONDS || 43_200);
  if (!Number.isFinite(parsed) || parsed < 300 || parsed > 2_592_000) return 43_200;
  return Math.floor(parsed);
}
