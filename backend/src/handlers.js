import {
  authenticateRequest,
  createPasswordRecord,
  createSession,
  hashPassword,
  sessionTtlSeconds,
  signToken,
  verifyPassword,
} from './auth.js';
import {
  appendSyncStatement,
  audit,
  ensureDevice,
  parseDateOnly,
  publicAttendance,
  publicClass,
  publicHifzEvaluation,
  publicMessage,
  publicProgress,
  publicStudent,
  publicWallet,
  rateLimit,
} from './core.js';
import {
  assertClassAccess,
  assertStudentAccess,
  canAccessStudent,
  classScopeSql,
  getClass,
  getStudent,
  isOptedOut,
  membershipFor,
  parentIdFor,
  requirePermission,
  requirePlatformAdmin,
  resolveParentForStudent,
  smsConsent,
  studentScopeSql,
  ustadhIdFor,
} from './policy.js';
import {
  boolField,
  clientIp,
  constantTimeEqualHex,
  decodeCursor,
  encodeCursor,
  enumField,
  hmacSha256Hex,
  HttpError,
  intField,
  isUniqueViolation,
  maskPhone,
  normalizePhone,
  nowMs,
  parseLimit,
  readJson,
  requireEnv,
  safeJsonParse,
  sha256Hex,
  stringField,
  uuid,
} from './util.js';

const ROLES = ['ADMIN', 'HEAD_USTADH', 'USTADH', 'PARENT', 'STUDENT'];
const ATTENDANCE_STATUSES = ['PRESENT', 'ABSENT', 'LATE', 'EXCUSED'];
const PROGRESS_STATUSES = ['NOT_STARTED', 'STARTED', 'IN_PROGRESS', 'COMPLETED', 'REVIEWING', 'NEEDS_REVIEW'];
const CHANNELS = ['IN_APP', 'SMS', 'EMAIL'];
const CATEGORIES = ['OPERATIONAL', 'ACADEMIC', 'FINANCE', 'ANNOUNCEMENT', 'MARKETING'];
const APPROVAL_STATUSES = ['DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'APPROVED', 'ACTIVE', 'REJECTED'];

function ok(body, status = 200) {
  return { status, body };
}

async function membershipsFor(db, userId) {
  return db.all(
    `SELECT m.madrassa_id, m.role, m.ustadh_id, m.parent_id, ma.name AS madrassa_name
       FROM madrassa_memberships m
       JOIN madrassas ma ON ma.id = m.madrassa_id
      WHERE m.user_id = ? AND m.status = 'ACTIVE' AND ma.deleted_at IS NULL
      ORDER BY ma.name ASC`,
    [userId],
  );
}

function membershipJson(row) {
  return {
    madrassaId: row.madrassa_id,
    madrassaName: row.madrassa_name,
    role: row.role,
    ustadhId: row.ustadh_id,
    parentId: row.parent_id,
  };
}

function institutionJson(row, role = null) {
  return {
    id: row.id,
    name: row.name,
    type: row.type,
    administrationType: row.administration_type,
    region: row.region,
    district: row.district,
    ward: row.ward,
    area: row.area,
    nearbyLandmark: row.nearby_landmark,
    masjidName: row.masjid_name,
    masjidLocation: row.masjid_location,
    headUstadhId: row.head_ustadh_id,
    phone: row.phone,
    secondaryPhone: row.secondary_phone,
    email: row.email,
    ustadhCount: Number(row.ustadh_count),
    approvalStatus: row.approval_status,
    rejectionReason: row.rejection_reason,
    submittedAt: Number(row.submitted_at),
    approvedAt: Number(row.approved_at),
    createdAt: Number(row.created_at),
    updatedAt: Number(row.updated_at),
    version: Number(row.version),
    role,
  };
}

export async function health({ db }) {
  const started = nowMs();
  try {
    const row = await db.get('SELECT MAX(version) AS version FROM schema_migrations');
    return ok({
      status: 'ok',
      database: 'connected',
      schemaVersion: row?.version === null || row?.version === undefined ? 0 : Number(row.version),
      latencyMs: nowMs() - started,
      time: new Date().toISOString(),
    });
  } catch {
    return ok({ status: 'degraded', database: 'unavailable', time: new Date().toISOString() }, 503);
  }
}

export async function login({ request, db, env, requestId }) {
  const body = await readJson(request);
  const identifier = stringField(body, 'identifier', { max: 320 });
  const password = stringField(body, 'password', { max: 256, trim: false });
  const deviceId = stringField(body, 'device_id', { required: false, max: 128 });
  const at = nowMs();
  const ipHash = (await sha256Hex(clientIp(request))).slice(0, 32);
  await rateLimit(db, `login:${ipHash}`, 60_000, 10, at);

  const phone = normalizePhone(identifier);
  const email = identifier.includes('@') ? identifier.trim().toLowerCase() : '';
  const user = await db.get(
    `SELECT id, full_name, phone, email, status, is_platform_admin
       FROM users
      WHERE phone = ? OR lower(email) = ?
      LIMIT 1`,
    [phone, email],
  );

  if (!user) {
    await hashPassword(password, '00'.repeat(16), 100_000);
    throw new HttpError(401, 'INVALID_CREDENTIALS', 'The identifier or password is incorrect.');
  }

  if (user.status !== 'ACTIVE') {
    throw new HttpError(403, 'ACCOUNT_INACTIVE', 'This account is not active.');
  }

  const credential = await db.get(
    `SELECT user_id, password_hash, password_salt, iterations, failed_attempts, locked_until
       FROM user_credentials WHERE user_id = ?`,
    [user.id],
  );
  if (!credential) {
    throw new HttpError(401, 'INVALID_CREDENTIALS', 'The identifier or password is incorrect.');
  }

  let attempts = Number(credential.failed_attempts);
  let lockedUntil = credential.locked_until === null ? null : Number(credential.locked_until);
  if (lockedUntil !== null && lockedUntil <= at) {
    attempts = 0;
    lockedUntil = null;
    await db.run(
      'UPDATE user_credentials SET failed_attempts = 0, locked_until = NULL, updated_at = ? WHERE user_id = ?',
      [at, user.id],
    );
  }
  if (lockedUntil !== null && lockedUntil > at) {
    throw new HttpError(423, 'ACCOUNT_LOCKED', 'Too many failed attempts. Try again later.');
  }

  const matches = await verifyPassword(password, credential.password_hash, credential.password_salt, credential.iterations);
  if (!matches) {
    attempts += 1;
    const nextLock = attempts >= 5 ? at + 15 * 60 * 1000 : null;
    await db.run(
      `UPDATE user_credentials
          SET failed_attempts = ?, locked_until = COALESCE(?, locked_until), updated_at = ?
        WHERE user_id = ?`,
      [attempts, nextLock, at, user.id],
    );
    await audit(db, {
      actorUserId: user.id,
      action: 'LOGIN_FAILED',
      entityType: 'user',
      entityId: user.id,
      metadata: { attempts },
      requestId,
    });
    throw new HttpError(401, 'INVALID_CREDENTIALS', 'The identifier or password is incorrect.');
  }

  await db.run(
    'UPDATE user_credentials SET failed_attempts = 0, locked_until = NULL, updated_at = ? WHERE user_id = ?',
    [at, user.id],
  );

  const ttl = sessionTtlSeconds(env);
  const session = await createSession(db, {
    userId: user.id,
    deviceId,
    ttlSeconds: ttl,
    ipHash,
    userAgentHash: (await sha256Hex(request.headers.get('user-agent') || '')).slice(0, 32),
  });
  const token = await signToken({
    sub: user.id,
    sid: session.sessionId,
    iat: Math.floor(session.issuedAt / 1000),
    exp: Math.floor(session.expiresAt / 1000),
    jti: uuid(),
  }, requireEnv(env, 'AUTH_SECRET', 32));
  const memberships = await membershipsFor(db, user.id);
  await audit(db, {
    actorUserId: user.id,
    action: 'LOGIN_SUCCESS',
    entityType: 'user',
    entityId: user.id,
    metadata: { deviceId: deviceId || null },
    requestId,
  });

  return ok({
    token,
    tokenType: 'Bearer',
    expiresAt: session.expiresAt,
    user: {
      id: user.id,
      fullName: user.full_name,
      phone: user.phone,
      email: user.email,
      isPlatformAdmin: Number(user.is_platform_admin) === 1,
    },
    memberships: memberships.map(membershipJson),
  });
}

export async function logout({ request, db, auth, requestId }) {
  await readJson(request).catch(() => ({}));
  await db.run('UPDATE auth_sessions SET revoked_at = ? WHERE id = ?', [nowMs(), auth.sessionId]);
  await audit(db, {
    actorUserId: auth.userId,
    action: 'LOGOUT',
    entityType: 'session',
    entityId: auth.sessionId,
    requestId,
  });
  return ok({ loggedOut: true });
}

export async function me({ auth }) {
  return ok({
    user: {
      id: auth.userId,
      fullName: auth.fullName,
      phone: auth.phone,
      email: auth.email,
      isPlatformAdmin: auth.isPlatformAdmin,
    },
    memberships: auth.memberships.map((membership) => ({
      madrassaId: membership.madrassaId,
      madrassaName: membership.madrassaName,
      role: membership.role,
      ustadhId: membership.ustadhId,
      parentId: membership.parentId,
    })),
  });
}

export async function listInstitutions({ db, auth }) {
  if (auth.isPlatformAdmin) {
    const rows = await db.all(
      `SELECT * FROM madrassas WHERE deleted_at IS NULL ORDER BY name ASC`,
    );
    return ok({ institutions: rows.map((row) => institutionJson(row, 'PLATFORM_ADMIN')) });
  }
  const rows = await db.all(
    `SELECT ma.*, m.role
       FROM madrassa_memberships m
       JOIN madrassas ma ON ma.id = m.madrassa_id
      WHERE m.user_id = ? AND m.status = 'ACTIVE' AND ma.deleted_at IS NULL
      ORDER BY ma.name ASC`,
    [auth.userId],
  );
  return ok({ institutions: rows.map((row) => institutionJson(row, row.role)) });
}

export async function createInstitution({ request, db, auth, requestId }) {
  requirePlatformAdmin(auth);
  const body = await readJson(request);
  const id = uuid();
  const at = nowMs();
  const name = stringField(body, 'name', { max: 200 });
  const type = stringField(body, 'type', { max: 80 });
  const administrationType = stringField(body, 'administration_type', { max: 80 });
  const region = stringField(body, 'region', { max: 120 });
  const district = stringField(body, 'district', { max: 120 });
  const ward = stringField(body, 'ward', { max: 120 });
  const area = stringField(body, 'area', { max: 120 });
  const phone = normalizePhone(stringField(body, 'phone', { max: 40 }));
  const email = stringField(body, 'email', { max: 200 });
  const adminUserId = stringField(body, 'admin_user_id', { required: false, max: 64 });

  if (adminUserId) {
    const user = await db.get('SELECT id FROM users WHERE id = ? AND status = ?', [adminUserId, 'ACTIVE']);
    if (!user) throw new HttpError(400, 'VALIDATION_ERROR', 'admin_user_id does not identify an active user.');
  }

  const statements = [
    {
      sql: `INSERT INTO madrassas
              (id, name, type, administration_type, region, district, ward, area,
               nearby_landmark, masjid_name, masjid_location, phone, secondary_phone, email,
               ustadh_count, approval_status, submitted_at, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'DRAFT', ?, ?, ?)`,
      args: [
        id, name, type, administrationType, region, district, ward, area,
        stringField(body, 'nearby_landmark', { required: false, max: 200 }),
        stringField(body, 'masjid_name', { required: false, max: 200 }),
        stringField(body, 'masjid_location', { required: false, max: 200 }),
        phone,
        stringField(body, 'secondary_phone', { required: false, max: 40 }),
        email, at, at, at,
      ],
    },
    { sql: 'INSERT INTO sms_wallets (madrassa_id, balance_units, updated_at) VALUES (?, 0, ?)', args: [id, at] },
    {
      sql: 'INSERT INTO institution_sender_settings (madrassa_id, status, updated_at) VALUES (?, ?, ?)',
      args: [id, 'PENDING', at],
    },
  ];
  if (adminUserId) {
    statements.push({
      sql: `INSERT INTO madrassa_memberships
              (id, madrassa_id, user_id, role, status, created_at, updated_at)
            VALUES (?, ?, ?, 'ADMIN', 'ACTIVE', ?, ?)`,
      args: [uuid(), id, adminUserId, at, at],
    });
  }
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'INSTITUTION_CREATED', 'madrassa', ?, ?, ?, ?)`,
    args: [uuid(), id, auth.userId, id, JSON.stringify({ name }), requestId, at],
  });
  await db.batch(statements);
  const row = await db.get('SELECT * FROM madrassas WHERE id = ?', [id]);
  return ok({ institution: institutionJson(row, 'ADMIN') }, 201);
}

export async function getInstitution({ db, auth, tenantId }) {
  requirePermission(auth, tenantId, 'institution:read', { allowPlatform: true });
  const row = await db.get('SELECT * FROM madrassas WHERE id = ? AND deleted_at IS NULL', [tenantId]);
  if (!row) throw new HttpError(404, 'INSTITUTION_NOT_FOUND', 'Madrassa was not found.');
  return ok({ institution: institutionJson(row, membershipFor(auth, tenantId)?.role || 'PLATFORM_ADMIN') });
}

const INSTITUTION_FIELDS = {
  name: ['name', (v) => stringField({ name: v }, 'name', { max: 200 })],
  type: ['type', (v) => stringField({ type: v }, 'type', { max: 80 })],
  administration_type: ['administration_type', (v) => stringField({ administration_type: v }, 'administration_type', { max: 80 })],
  region: ['region', (v) => stringField({ region: v }, 'region', { max: 120 })],
  district: ['district', (v) => stringField({ district: v }, 'district', { max: 120 })],
  ward: ['ward', (v) => stringField({ ward: v }, 'ward', { max: 120 })],
  area: ['area', (v) => stringField({ area: v }, 'area', { max: 120 })],
  nearby_landmark: ['nearby_landmark', (v) => stringField({ nearby_landmark: v }, 'nearby_landmark', { required: false, max: 200 })],
  masjid_name: ['masjid_name', (v) => stringField({ masjid_name: v }, 'masjid_name', { required: false, max: 200 })],
  masjid_location: ['masjid_location', (v) => stringField({ masjid_location: v }, 'masjid_location', { required: false, max: 200 })],
  phone: ['phone', (v) => normalizePhone(stringField({ phone: v }, 'phone', { max: 40 }))],
  secondary_phone: ['secondary_phone', (v) => stringField({ secondary_phone: v }, 'secondary_phone', { required: false, max: 40 })],
  email: ['email', (v) => stringField({ email: v }, 'email', { max: 200 })],
  approval_status: ['approval_status', (v) => enumField({ approval_status: v }, 'approval_status', APPROVAL_STATUSES)],
  rejection_reason: ['rejection_reason', (v) => stringField({ rejection_reason: v }, 'rejection_reason', { required: false, max: 500 })],
};

export async function patchInstitution({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'institution:update', { allowPlatform: true });
  const body = await readJson(request);
  const existing = await db.get('SELECT * FROM madrassas WHERE id = ? AND deleted_at IS NULL', [tenantId]);
  if (!existing) throw new HttpError(404, 'INSTITUTION_NOT_FOUND', 'Madrassa was not found.');
  const expectedVersion = intField(body, 'version', { required: false, min: 1 });
  if (expectedVersion !== null && expectedVersion !== Number(existing.version)) {
    throw new HttpError(409, 'VERSION_CONFLICT', 'The institution was changed by another client.', {
      serverVersion: Number(existing.version),
    });
  }
  const sets = [];
  const args = [];
  for (const [field, [column, normalize]] of Object.entries(INSTITUTION_FIELDS)) {
    if (Object.prototype.hasOwnProperty.call(body, field)) {
      sets.push(`${column} = ?`);
      args.push(normalize(body[field]));
    }
  }
  if (sets.length === 0) throw new HttpError(400, 'VALIDATION_ERROR', 'No supported fields were supplied.');
  const at = nowMs();
  sets.push('updated_at = ?', 'version = version + 1');
  args.push(at);
  const statements = [
    {
      sql: `UPDATE madrassas SET ${sets.join(', ')} WHERE id = ? AND deleted_at IS NULL`,
      args: [...args, tenantId],
    },
    {
      sql: `INSERT INTO audit_events
              (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
            VALUES (?, ?, ?, 'INSTITUTION_UPDATED', 'madrassa', ?, ?, ?, ?)`,
      args: [uuid(), tenantId, auth.userId, tenantId, JSON.stringify({ fields: sets.map((s) => s.split(' =')[0]) }), requestId, at],
    },
  ];
  await db.batch(statements);
  const row = await db.get('SELECT * FROM madrassas WHERE id = ?', [tenantId]);
  return ok({ institution: institutionJson(row) });
}

export async function listMemberships({ db, auth, tenantId }) {
  requirePermission(auth, tenantId, 'membership:read');
  const rows = await db.all(
    `SELECT m.*, u.full_name, u.phone, u.email
       FROM madrassa_memberships m
       JOIN users u ON u.id = m.user_id
      WHERE m.madrassa_id = ?
      ORDER BY m.role ASC, u.full_name ASC`,
    [tenantId],
  );
  return ok({
    memberships: rows.map((row) => ({
      id: row.id,
      userId: row.user_id,
      fullName: row.full_name,
      phone: row.phone,
      email: row.email,
      role: row.role,
      status: row.status,
      ustadhId: row.ustadh_id,
      parentId: row.parent_id,
      verifiedAt: row.verified_at === null ? null : Number(row.verified_at),
    })),
  });
}

export async function createMembership({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'membership:write');
  const body = await readJson(request);
  const userId = stringField(body, 'user_id', { max: 64 });
  const role = enumField(body, 'role', ROLES);
  const ustadhId = stringField(body, 'ustadh_id', { required: false, max: 64 });
  const parentId = stringField(body, 'parent_id', { required: false, max: 64 });
  const user = await db.get('SELECT id, full_name FROM users WHERE id = ? AND status = ?', [userId, 'ACTIVE']);
  if (!user) throw new HttpError(400, 'VALIDATION_ERROR', 'user_id does not identify an active user.');
  if ((role === 'USTADH' || role === 'HEAD_USTADH')) {
    if (!ustadhId) throw new HttpError(400, 'VALIDATION_ERROR', 'ustadh_id is required for Ustadh roles.');
    const ustadh = await db.get('SELECT id, user_id FROM ustadhs WHERE id = ? AND madrassa_id = ?', [ustadhId, tenantId]);
    if (!ustadh) throw new HttpError(400, 'VALIDATION_ERROR', 'ustadh_id is not in this Madrassa.');
    if (ustadh.user_id !== userId) throw new HttpError(409, 'PROFILE_USER_MISMATCH', 'Ustadh profile belongs to a different user.');
  }
  if (role === 'PARENT') {
    if (!parentId) throw new HttpError(400, 'VALIDATION_ERROR', 'parent_id is required for PARENT role.');
    const parent = await db.get('SELECT id, user_id FROM parents WHERE id = ? AND madrassa_id = ?', [parentId, tenantId]);
    if (!parent) throw new HttpError(400, 'VALIDATION_ERROR', 'parent_id is not in this Madrassa.');
    if (parent.user_id !== userId) throw new HttpError(409, 'PROFILE_USER_MISMATCH', 'Parent profile belongs to a different user.');
  }
  const id = uuid();
  const at = nowMs();
  try {
    await db.batch([
      {
        sql: `INSERT INTO madrassa_memberships
                (id, madrassa_id, user_id, role, status, ustadh_id, parent_id, verified_at, created_at, updated_at)
              VALUES (?, ?, ?, ?, 'ACTIVE', ?, ?, ?, ?, ?)`,
        args: [id, tenantId, userId, role, ustadhId || null, parentId || null, at, at, at],
      },
      {
        sql: `INSERT INTO audit_events
                (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
              VALUES (?, ?, ?, 'MEMBERSHIP_CREATED', 'membership', ?, ?, ?, ?)`,
        args: [uuid(), tenantId, auth.userId, id, JSON.stringify({ userId, role }), requestId, at],
      },
    ]);
  } catch (error) {
    if (isUniqueViolation(error)) {
      throw new HttpError(409, 'MEMBERSHIP_EXISTS', 'This membership already exists.');
    }
    throw error;
  }
  return ok({ membership: { id, userId, role, status: 'ACTIVE', ustadhId: ustadhId || null, parentId: parentId || null } }, 201);
}

export async function patchMembership({ request, db, auth, tenantId, membershipId, requestId }) {
  requirePermission(auth, tenantId, 'membership:write');
  const body = await readJson(request);
  const status = enumField(body, 'status', ['INVITED', 'ACTIVE', 'SUSPENDED', 'REVOKED']);
  const existing = await db.get('SELECT * FROM madrassa_memberships WHERE id = ? AND madrassa_id = ?', [membershipId, tenantId]);
  if (!existing) throw new HttpError(404, 'MEMBERSHIP_NOT_FOUND', 'Membership was not found.');
  if (existing.user_id === auth.userId && existing.role === 'ADMIN' && status !== 'ACTIVE') {
    throw new HttpError(409, 'SELF_REVOCATION_FORBIDDEN', 'An administrator cannot revoke their own admin membership.');
  }
  const at = nowMs();
  await db.batch([
    {
      sql: 'UPDATE madrassa_memberships SET status = ?, updated_at = ? WHERE id = ? AND madrassa_id = ?',
      args: [status, at, membershipId, tenantId],
    },
    {
      sql: `INSERT INTO audit_events
              (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
            VALUES (?, ?, ?, 'MEMBERSHIP_STATUS_CHANGED', 'membership', ?, ?, ?, ?)`,
      args: [uuid(), tenantId, auth.userId, membershipId, JSON.stringify({ status }), requestId, at],
    },
  ]);
  return ok({ membership: { id: membershipId, status } });
}

export async function listParentLinks({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'parent_link:read');
  const membership = membershipFor(auth, tenantId);
  const filters = ['psl.madrassa_id = ?'];
  const args = [tenantId];
  let parentId = url.searchParams.get('parent_id');
  let studentId = url.searchParams.get('student_id');
  if (membership.role === 'PARENT') {
    parentId = membership.parentId;
    if (!parentId) return ok({ links: [] });
  }
  if (parentId) {
    filters.push('psl.parent_id = ?');
    args.push(parentId);
  }
  if (studentId) {
    filters.push('psl.student_id = ?');
    args.push(studentId);
  }
  if (membership.role === 'USTADH') {
    filters.push(`psl.student_id IN (
      SELECT s.id FROM students s
      JOIN class_groups c ON c.id = s.class_id AND c.madrassa_id = s.madrassa_id
      WHERE c.teacher_id = ? AND s.madrassa_id = ?
    )`);
    args.push(membership.ustadhId, tenantId);
  }
  const rows = await db.all(
    `SELECT psl.*, p.full_name AS parent_name, p.phone AS parent_phone,
            s.full_name AS student_name
       FROM parent_student_links psl
       JOIN parents p ON p.id = psl.parent_id AND p.madrassa_id = psl.madrassa_id
       JOIN students s ON s.id = psl.student_id AND s.madrassa_id = psl.madrassa_id
      WHERE ${filters.join(' AND ')}
      ORDER BY s.full_name ASC, p.full_name ASC`,
    args,
  );
  return ok({
    links: rows.map((row) => ({
      parentId: row.parent_id,
      parentName: row.parent_name,
      parentPhone: row.parent_phone,
      studentId: row.student_id,
      studentName: row.student_name,
      relationship: row.relationship,
      status: row.status,
      verifiedAt: row.verified_at === null ? null : Number(row.verified_at),
    })),
  });
}

export async function createParentLink({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'parent_link:write');
  const body = await readJson(request);
  const parentId = stringField(body, 'parent_id', { max: 64 });
  const studentId = stringField(body, 'student_id', { max: 64 });
  const relationship = enumField(body, 'relationship', ['MOTHER', 'FATHER', 'GUARDIAN', 'OTHER'], { required: false, fallback: 'GUARDIAN' });
  const parent = await db.get('SELECT id FROM parents WHERE id = ? AND madrassa_id = ? AND active = 1', [parentId, tenantId]);
  const student = await getStudent(db, tenantId, studentId);
  if (!parent) throw new HttpError(404, 'PARENT_NOT_FOUND', 'Parent was not found in this Madrassa.');
  if (!student) throw new HttpError(404, 'STUDENT_NOT_FOUND', 'Student was not found in this Madrassa.');
  const at = nowMs();
  await db.batch([
    {
      sql: `INSERT INTO parent_student_links
              (madrassa_id, parent_id, student_id, relationship, status, verified_at, verified_by_user_id, created_at, updated_at)
            VALUES (?, ?, ?, ?, 'VERIFIED', ?, ?, ?, ?)
            ON CONFLICT(parent_id, student_id) DO UPDATE SET
              relationship = excluded.relationship, status = 'VERIFIED',
              verified_at = excluded.verified_at, verified_by_user_id = excluded.verified_by_user_id,
              updated_at = excluded.updated_at`,
      args: [tenantId, parentId, studentId, relationship, at, auth.userId, at, at],
    },
    {
      sql: 'UPDATE students SET parent_id = ?, updated_at = ?, version = version + 1 WHERE id = ? AND madrassa_id = ?',
      args: [parentId, at, studentId, tenantId],
    },
    {
      sql: `INSERT INTO audit_events
              (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
            VALUES (?, ?, ?, 'PARENT_LINK_VERIFIED', 'parent_student_link', ?, ?, ?, ?)`,
      args: [uuid(), tenantId, auth.userId, `${parentId}:${studentId}`, JSON.stringify({ relationship }), requestId, at],
    },
  ]);
  return ok({ parentId, studentId, relationship, status: 'VERIFIED', verifiedAt: at }, 201);
}

export async function deleteParentLink({ db, auth, tenantId, url, requestId }) {
  requirePermission(auth, tenantId, 'parent_link:write');
  const parentId = url.searchParams.get('parent_id');
  const studentId = url.searchParams.get('student_id');
  if (!parentId || !studentId) throw new HttpError(400, 'VALIDATION_ERROR', 'parent_id and student_id are required.');
  const at = nowMs();
  await db.batch([
    {
      sql: `UPDATE parent_student_links SET status = 'REVOKED', updated_at = ?
             WHERE madrassa_id = ? AND parent_id = ? AND student_id = ?`,
      args: [at, tenantId, parentId, studentId],
    },
    {
      sql: `UPDATE students SET parent_id = NULL, updated_at = ?, version = version + 1
             WHERE madrassa_id = ? AND id = ? AND parent_id = ?`,
      args: [at, tenantId, studentId, parentId],
    },
    {
      sql: `INSERT INTO audit_events
              (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
            VALUES (?, ?, ?, 'PARENT_LINK_REVOKED', 'parent_student_link', ?, '{}', ?, ?)`,
      args: [uuid(), tenantId, auth.userId, `${parentId}:${studentId}`, requestId, at],
    },
  ]);
  return ok({ parentId, studentId, status: 'REVOKED' });
}

export async function listStudents({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'student:read');
  const scope = studentScopeSql(auth, tenantId, 's');
  const filters = ['s.madrassa_id = ?', 's.deleted_at IS NULL', scope.sql];
  const args = [tenantId, ...scope.args];
  const after = url.searchParams.get('after');
  if (after) {
    filters.push('s.id > ?');
    args.push(after);
  }
  const classId = url.searchParams.get('class_id');
  if (classId) {
    filters.push('s.class_id = ?');
    args.push(classId);
  }
  const active = url.searchParams.get('active');
  if (active === '1' || active === 'true') filters.push('s.active = 1');
  if (active === '0' || active === 'false') filters.push('s.active = 0');
  const limit = parseLimit(url.searchParams.get('limit'), 50, 200);
  const rows = await db.all(
    `SELECT s.* FROM students s
      WHERE ${filters.join(' AND ')}
      ORDER BY s.id ASC
      LIMIT ?`,
    [...args, limit + 1],
  );
  const hasMore = rows.length > limit;
  const page = hasMore ? rows.slice(0, limit) : rows;
  return ok({
    students: page.map(publicStudent),
    nextCursor: hasMore ? page[page.length - 1].id : null,
  });
}

export async function getStudentHandler({ db, auth, tenantId, studentId }) {
  requirePermission(auth, tenantId, 'student:read');
  const student = await assertStudentAccess(db, auth, tenantId, studentId);
  return ok({ student: publicStudent(student) });
}

export async function createStudent({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'student:write');
  const body = await readJson(request);
  const id = uuid();
  const at = nowMs();
  const classId = stringField(body, 'class_id', { max: 64 });
  const parentId = stringField(body, 'parent_id', { required: false, max: 64 });
  const group = await getClass(db, tenantId, classId);
  if (!group) throw new HttpError(400, 'VALIDATION_ERROR', 'class_id is not in this Madrassa.');
  if (parentId) {
    const parent = await db.get('SELECT id FROM parents WHERE id = ? AND madrassa_id = ? AND active = 1', [parentId, tenantId]);
    if (!parent) throw new HttpError(400, 'VALIDATION_ERROR', 'parent_id is not in this Madrassa.');
  }
  const values = {
    fullName: stringField(body, 'full_name', { max: 200 }),
    parentGuardianName: stringField(body, 'parent_guardian_name', { max: 200 }),
    mainPhone: normalizePhone(stringField(body, 'main_phone', { max: 40 })),
    emergencyPhone: stringField(body, 'emergency_phone', { required: false, max: 40 }),
    quranLevel: stringField(body, 'quran_level', { max: 80 }),
    hifzLevel: stringField(body, 'hifz_level', { max: 80 }),
  };
  const statements = [
    {
      sql: `INSERT INTO students
              (id, madrassa_id, parent_id, full_name, parent_guardian_name, main_phone,
               emergency_phone, class_id, quran_level, hifz_level, active, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 1)`,
      args: [
        id, tenantId, parentId || null, values.fullName, values.parentGuardianName,
        values.mainPhone, values.emergencyPhone || null, classId, values.quranLevel,
        values.hifzLevel, at, at,
      ],
    },
    {
      sql: `INSERT INTO student_class_history
              (id, madrassa_id, student_id, class_id, started_at, created_at)
            VALUES (?, ?, ?, ?, ?, ?)`,
      args: [uuid(), tenantId, id, classId, at, at],
    },
  ];
  if (parentId) {
    statements.push({
      sql: `INSERT INTO parent_student_links
              (madrassa_id, parent_id, student_id, relationship, status, verified_at, verified_by_user_id, created_at, updated_at)
            VALUES (?, ?, ?, 'GUARDIAN', 'VERIFIED', ?, ?, ?, ?)`,
      args: [tenantId, parentId, id, at, auth.userId, at, at],
    });
  }
  appendSyncStatement(statements, {
    tenantId, entityType: 'students', entityId: id, operation: 'INSERT', version: 1,
    actorUserId: auth.userId,
    payload: { id, ...values, classId, parentId: parentId || null, active: true },
  });
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'STUDENT_ADMITTED', 'student', ?, ?, ?, ?)`,
    args: [uuid(), tenantId, auth.userId, id, JSON.stringify({ classId }), requestId, at],
  });
  await db.batch(statements);
  const row = await getStudent(db, tenantId, id);
  return ok({ student: publicStudent(row) }, 201);
}

export async function patchStudent({ request, db, auth, tenantId, studentId, requestId }) {
  requirePermission(auth, tenantId, 'student:write');
  const body = await readJson(request);
  const existing = await getStudent(db, tenantId, studentId);
  if (!existing) throw new HttpError(404, 'STUDENT_NOT_FOUND', 'Student was not found.');
  const expectedVersion = intField(body, 'version', { required: false, min: 1 });
  if (expectedVersion !== null && expectedVersion !== Number(existing.version)) {
    throw new HttpError(409, 'VERSION_CONFLICT', 'The student was changed by another client.', {
      serverVersion: Number(existing.version),
    });
  }
  const sets = [];
  const args = [];
  const fields = {
    full_name: ['full_name', (v) => stringField({ full_name: v }, 'full_name', { max: 200 })],
    parent_guardian_name: ['parent_guardian_name', (v) => stringField({ parent_guardian_name: v }, 'parent_guardian_name', { max: 200 })],
    main_phone: ['main_phone', (v) => normalizePhone(stringField({ main_phone: v }, 'main_phone', { max: 40 }))],
    emergency_phone: ['emergency_phone', (v) => stringField({ emergency_phone: v }, 'emergency_phone', { required: false, max: 40 })],
    quran_level: ['quran_level', (v) => stringField({ quran_level: v }, 'quran_level', { max: 80 })],
    hifz_level: ['hifz_level', (v) => stringField({ hifz_level: v }, 'hifz_level', { max: 80 })],
    active: ['active', (v) => boolField({ active: v }, 'active') ? 1 : 0],
  };
  for (const [field, [column, normalize]] of Object.entries(fields)) {
    if (Object.prototype.hasOwnProperty.call(body, field)) {
      sets.push(`${column} = ?`);
      args.push(normalize(body[field]));
    }
  }
  let newClassId = null;
  if (Object.prototype.hasOwnProperty.call(body, 'class_id')) {
    newClassId = stringField(body, 'class_id', { max: 64 });
    const group = await getClass(db, tenantId, newClassId);
    if (!group) throw new HttpError(400, 'VALIDATION_ERROR', 'class_id is not in this Madrassa.');
    sets.push('class_id = ?');
    args.push(newClassId);
  }
  if (sets.length === 0) throw new HttpError(400, 'VALIDATION_ERROR', 'No supported fields were supplied.');
  const at = nowMs();
  sets.push('updated_at = ?', 'version = version + 1');
  args.push(at);
  const statements = [
    {
      sql: `UPDATE students SET ${sets.join(', ')} WHERE id = ? AND madrassa_id = ?`,
      args: [...args, studentId, tenantId],
    },
  ];
  if (newClassId && newClassId !== existing.class_id) {
    statements.push(
      {
        sql: `UPDATE student_class_history SET ended_at = ?
               WHERE student_id = ? AND madrassa_id = ? AND ended_at IS NULL`,
        args: [at, studentId, tenantId],
      },
      {
        sql: `INSERT INTO student_class_history
                (id, madrassa_id, student_id, class_id, started_at, created_at)
              VALUES (?, ?, ?, ?, ?, ?)`,
        args: [uuid(), tenantId, studentId, newClassId, at, at],
      },
    );
  }
  appendSyncStatement(statements, {
    tenantId, entityType: 'students', entityId: studentId, operation: 'UPDATE',
    version: Number(existing.version) + 1, actorUserId: auth.userId,
    payload: { id: studentId, ...body },
  });
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'STUDENT_UPDATED', 'student', ?, ?, ?, ?)`,
    args: [uuid(), tenantId, auth.userId, studentId, JSON.stringify({ fields: sets.map((s) => s.split(' =')[0]) }), requestId, at],
  });
  await db.batch(statements);
  const row = await getStudent(db, tenantId, studentId);
  return ok({ student: publicStudent(row) });
}

export async function listClasses({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'class:read');
  const scope = classScopeSql(auth, tenantId, 'c');
  const rows = await db.all(
    `SELECT c.*, u.full_name AS teacher_name
       FROM class_groups c
       LEFT JOIN ustadhs u ON u.id = c.teacher_id AND u.madrassa_id = c.madrassa_id
      WHERE c.madrassa_id = ? AND c.deleted_at IS NULL AND ${scope.sql}
      ORDER BY c.order_index ASC, c.name ASC
      LIMIT ?`,
    [tenantId, ...scope.args, parseLimit(url.searchParams.get('limit'), 100, 200)],
  );
  return ok({ classes: rows.map(publicClass) });
}

export async function createClass({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'class:write');
  const body = await readJson(request);
  const id = uuid();
  const at = nowMs();
  const teacherId = stringField(body, 'teacher_id', { required: false, max: 64 });
  if (teacherId) {
    const teacher = await db.get('SELECT id FROM ustadhs WHERE id = ? AND madrassa_id = ? AND active = 1', [teacherId, tenantId]);
    if (!teacher) throw new HttpError(400, 'VALIDATION_ERROR', 'teacher_id is not an active Ustadh in this Madrassa.');
  }
  const values = {
    code: stringField(body, 'code', { required: false, max: 40 }),
    name: stringField(body, 'name', { max: 120 }),
    orderIndex: intField(body, 'order_index', { required: false, min: 0, max: 100000, fallback: 0 }),
    branchId: stringField(body, 'branch_id', { required: false, max: 64 }),
  };
  const statements = [
    {
      sql: `INSERT INTO class_groups
              (id, madrassa_id, branch_id, code, name, teacher_id, order_index, active, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 1)`,
      args: [id, tenantId, values.branchId || null, values.code || null, values.name, teacherId || null, values.orderIndex, at, at],
    },
  ];
  appendSyncStatement(statements, {
    tenantId, entityType: 'class_groups', entityId: id, operation: 'INSERT', version: 1,
    actorUserId: auth.userId,
    payload: { id, ...values, teacherId: teacherId || null, active: true },
  });
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'CLASS_CREATED', 'class_group', ?, ?, ?, ?)`,
    args: [uuid(), tenantId, auth.userId, id, JSON.stringify({ teacherId: teacherId || null }), requestId, at],
  });
  await db.batch(statements);
  const row = await db.get('SELECT * FROM class_groups WHERE id = ? AND madrassa_id = ?', [id, tenantId]);
  return ok({ class: publicClass(row) }, 201);
}

export async function enrollStudent({ request, db, auth, tenantId, classId, requestId }) {
  requirePermission(auth, tenantId, 'class:write');
  const group = await assertClassAccess(db, auth, tenantId, classId);
  const body = await readJson(request);
  const studentId = stringField(body, 'student_id', { max: 64 });
  const student = await getStudent(db, tenantId, studentId);
  if (!student) throw new HttpError(404, 'STUDENT_NOT_FOUND', 'Student was not found in this Madrassa.');
  if (student.class_id === classId) {
    return ok({ studentId, classId, unchanged: true });
  }
  const at = nowMs();
  const statements = [
    {
      sql: 'UPDATE students SET class_id = ?, updated_at = ?, version = version + 1 WHERE id = ? AND madrassa_id = ?',
      args: [classId, at, studentId, tenantId],
    },
    {
      sql: `UPDATE student_class_history SET ended_at = ?
             WHERE student_id = ? AND madrassa_id = ? AND ended_at IS NULL`,
      args: [at, studentId, tenantId],
    },
    {
      sql: `INSERT INTO student_class_history
              (id, madrassa_id, student_id, class_id, started_at, created_at)
            VALUES (?, ?, ?, ?, ?, ?)`,
      args: [uuid(), tenantId, studentId, classId, at, at],
    },
  ];
  appendSyncStatement(statements, {
    tenantId, entityType: 'students', entityId: studentId, operation: 'UPDATE',
    version: Number(student.version) + 1, actorUserId: auth.userId,
    payload: { id: studentId, classId },
  });
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'STUDENT_ENROLLED', 'student', ?, ?, ?, ?)`,
    args: [uuid(), tenantId, auth.userId, studentId, JSON.stringify({ classId }), requestId, at],
  });
  await db.batch(statements);
  return ok({ studentId, classId, unchanged: false, class: publicClass(group) });
}

export async function recordAttendance({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'attendance:write');
  const body = await readJson(request);
  const input = Array.isArray(body.records) ? body.records : [body];
  if (input.length === 0 || input.length > 200) {
    throw new HttpError(400, 'VALIDATION_ERROR', 'Provide between 1 and 200 attendance records.');
  }
  const at = nowMs();
  const recordedBy = (await ustadhIdFor(auth, db, tenantId)) || auth.userId;
  const prepared = [];
  for (const record of input) {
    const studentId = stringField(record, 'student_id', { max: 64 });
    const classId = stringField(record, 'class_id', { max: 64 });
    const date = parseDateOnly(stringField(record, 'date', { max: 10 }), 'date');
    const status = enumField(record, 'status', ATTENDANCE_STATUSES);
    const note = stringField(record, 'note', { required: false, max: 500 });
    const clientVersion = intField(record, 'version', { required: false, min: 1 });
    const student = await assertStudentAccess(db, auth, tenantId, studentId);
    await assertClassAccess(db, auth, tenantId, classId);
    if (student.class_id !== classId) {
      throw new HttpError(409, 'STUDENT_NOT_IN_CLASS', 'Student is not enrolled in this class.');
    }
    const existing = await db.get(
      `SELECT * FROM attendance WHERE madrassa_id = ? AND student_id = ? AND class_id = ? AND date = ?`,
      [tenantId, studentId, classId, date],
    );
    if (existing && clientVersion !== null && Number(existing.version) !== clientVersion) {
      throw new HttpError(409, 'VERSION_CONFLICT', 'Attendance was changed by another client.', {
        studentId, date, serverVersion: Number(existing.version),
      });
    }
    const nextVersion = existing ? Number(existing.version) + 1 : 1;
    const id = existing?.id || stringField(record, 'id', { required: false, max: 64 }) || uuid();
    prepared.push({ id, studentId, classId, date, status, note, existing, nextVersion });
  }

  const statements = [];
  for (const item of prepared) {
    if (item.existing) {
      statements.push({
        sql: `UPDATE attendance
                 SET status = ?, note = ?, recorded_by = ?, recorded_at = ?, updated_at = ?, version = ?
               WHERE id = ? AND madrassa_id = ? AND version = ?`,
        args: [
          item.status, item.note, recordedBy, item.existing.recorded_at, at, item.nextVersion,
          item.id, tenantId, item.existing.version,
        ],
      });
    } else {
      statements.push({
        sql: `INSERT INTO attendance
                (id, madrassa_id, student_id, class_id, date, status, note, recorded_by, recorded_at, updated_at, version)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)`,
        args: [item.id, tenantId, item.studentId, item.classId, item.date, item.status, item.note, recordedBy, at, at],
      });
    }
    appendSyncStatement(statements, {
      tenantId, entityType: 'attendance', entityId: item.id,
      operation: item.existing ? 'UPDATE' : 'INSERT', version: item.nextVersion,
      actorUserId: auth.userId,
      payload: {
        id: item.id, studentId: item.studentId, classId: item.classId,
        date: item.date, status: item.status, note: item.note,
        recordedBy, recordedAt: at, updatedAt: at, version: item.nextVersion,
      },
    });
    statements.push({
      sql: `INSERT INTO audit_events
              (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
            VALUES (?, ?, ?, 'ATTENDANCE_RECORDED', 'attendance', ?, ?, ?, ?)`,
      args: [
        uuid(), tenantId, auth.userId, item.id,
        JSON.stringify({ studentId: item.studentId, classId: item.classId, date: item.date, status: item.status }),
        requestId, at,
      ],
    });
  }
  await db.batch(statements);
  const records = [];
  for (const item of prepared) {
    const row = await db.get('SELECT * FROM attendance WHERE id = ? AND madrassa_id = ?', [item.id, tenantId]);
    records.push(publicAttendance(row));
  }
  return ok({ records }, 201);
}

export async function listAttendance({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'attendance:read');
  const studentId = url.searchParams.get('student_id');
  if (studentId) await assertStudentAccess(db, auth, tenantId, studentId);
  const scope = studentScopeSql(auth, tenantId, 's');
  const filters = ['a.madrassa_id = ?', scope.sql];
  const args = [tenantId, ...scope.args];
  if (studentId) {
    filters.push('a.student_id = ?');
    args.push(studentId);
  }
  const from = url.searchParams.get('from');
  const to = url.searchParams.get('to');
  if (from) { filters.push('a.date >= ?'); args.push(parseDateOnly(from, 'from')); }
  if (to) { filters.push('a.date <= ?'); args.push(parseDateOnly(to, 'to')); }
  const limit = parseLimit(url.searchParams.get('limit'), 100, 500);
  const rows = await db.all(
    `SELECT a.* FROM attendance a
       JOIN students s ON s.id = a.student_id AND s.madrassa_id = a.madrassa_id
      WHERE ${filters.join(' AND ')}
      ORDER BY a.date DESC, a.id DESC
      LIMIT ?`,
    [...args, limit],
  );
  return ok({ attendance: rows.map(publicAttendance) });
}

export async function recordProgress({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'progress:write');
  const body = await readJson(request);
  const studentId = stringField(body, 'student_id', { max: 64 });
  const lessonId = stringField(body, 'lesson_id', { max: 64 });
  const status = enumField(body, 'status', PROGRESS_STATUSES);
  const clientVersion = intField(body, 'version', { required: false, min: 1 });
  await assertStudentAccess(db, auth, tenantId, studentId);
  const lesson = await db.get(
    `SELECT id FROM lessons WHERE id = ? AND (madrassa_id = ? OR madrassa_id IS NULL) AND deleted_at IS NULL`,
    [lessonId, tenantId],
  );
  if (!lesson) throw new HttpError(404, 'LESSON_NOT_FOUND', 'Lesson was not found for this Madrassa.');
  const existing = await db.get(
    'SELECT * FROM learning_progress WHERE student_id = ? AND lesson_id = ? AND madrassa_id = ?',
    [studentId, lessonId, tenantId],
  );
  if (existing && clientVersion !== null && Number(existing.version) !== clientVersion) {
    throw new HttpError(409, 'VERSION_CONFLICT', 'Progress was changed by another client.', {
      serverVersion: Number(existing.version),
    });
  }
  const at = nowMs();
  const id = existing?.id || uuid();
  const nextVersion = existing ? Number(existing.version) + 1 : 1;
  const statements = [];
  if (existing) {
    statements.push({
      sql: `UPDATE learning_progress
               SET status = ?, verified_by_user_id = ?, verified_at = ?, updated_at = ?, version = ?
             WHERE id = ? AND madrassa_id = ? AND version = ?`,
      args: [status, auth.userId, at, at, nextVersion, id, tenantId, existing.version],
    });
  } else {
    statements.push({
      sql: `INSERT INTO learning_progress
              (id, madrassa_id, student_id, lesson_id, status, verified_by_user_id, verified_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1)`,
      args: [id, tenantId, studentId, lessonId, status, auth.userId, at, at],
    });
  }
  appendSyncStatement(statements, {
    tenantId, entityType: 'learning_progress', entityId: id,
    operation: existing ? 'UPDATE' : 'INSERT', version: nextVersion, actorUserId: auth.userId,
    payload: { id, studentId, lessonId, status, updatedAt: at, version: nextVersion },
  });
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'PROGRESS_RECORDED', 'learning_progress', ?, ?, ?, ?)`,
    args: [uuid(), tenantId, auth.userId, id, JSON.stringify({ studentId, lessonId, status }), requestId, at],
  });
  await db.batch(statements);
  const row = await db.get('SELECT * FROM learning_progress WHERE id = ?', [id]);
  return ok({ progress: publicProgress(row) }, existing ? 200 : 201);
}

export async function listProgress({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'progress:read');
  const studentId = url.searchParams.get('student_id');
  if (studentId) await assertStudentAccess(db, auth, tenantId, studentId);
  const scope = studentScopeSql(auth, tenantId, 's');
  const filters = ['p.madrassa_id = ?', scope.sql];
  const args = [tenantId, ...scope.args];
  if (studentId) { filters.push('p.student_id = ?'); args.push(studentId); }
  const rows = await db.all(
    `SELECT p.* FROM learning_progress p
       JOIN students s ON s.id = p.student_id AND s.madrassa_id = p.madrassa_id
      WHERE ${filters.join(' AND ')}
      ORDER BY p.updated_at DESC
      LIMIT ?`,
    [...args, parseLimit(url.searchParams.get('limit'), 100, 500)],
  );
  return ok({ progress: rows.map(publicProgress) });
}

export async function recordHifzEvaluation({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'hifz:write');
  const body = await readJson(request);
  const studentId = stringField(body, 'student_id', { max: 64 });
  const targetId = stringField(body, 'target_id', { required: false, max: 64 });
  const surahNumber = intField(body, 'surah_number', { min: 1, max: 114 });
  const ayahStart = intField(body, 'ayah_start', { min: 1, max: 1000 });
  const ayahEnd = intField(body, 'ayah_end', { min: ayahStart, max: 1000 });
  const grade = stringField(body, 'grade', { max: 40 });
  const memorizationScore = intField(body, 'memorization_score', { required: false, min: 0, max: 100 });
  const tajweedScore = intField(body, 'tajweed_score', { required: false, min: 0, max: 100 });
  const fluencyScore = intField(body, 'fluency_score', { required: false, min: 0, max: 100 });
  const notes = stringField(body, 'notes', { required: false, max: 2000 });
  await assertStudentAccess(db, auth, tenantId, studentId);
  if (targetId) {
    const target = await db.get(
      'SELECT id FROM hifz_targets WHERE id = ? AND student_id = ? AND madrassa_id = ? AND deleted_at IS NULL',
      [targetId, studentId, tenantId],
    );
    if (!target) throw new HttpError(400, 'VALIDATION_ERROR', 'target_id does not belong to this student.');
  }
  const id = uuid();
  const at = nowMs();
  const statements = [
    {
      sql: `INSERT INTO hifz_evaluations
              (id, madrassa_id, student_id, target_id, surah_number, ayah_start, ayah_end, grade,
               memorization_score, tajweed_score, fluency_score, notes, evaluated_by_user_id,
               evaluated_at, verified, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 1)`,
      args: [
        id, tenantId, studentId, targetId || null, surahNumber, ayahStart, ayahEnd, grade,
        memorizationScore, tajweedScore, fluencyScore, notes, auth.userId, at, at, at,
      ],
    },
  ];
  appendSyncStatement(statements, {
    tenantId, entityType: 'hifz_evaluations', entityId: id, operation: 'INSERT', version: 1,
    actorUserId: auth.userId,
    payload: {
      id, studentId, targetId: targetId || null, surahNumber, ayahStart, ayahEnd,
      grade, memorizationScore, tajweedScore, fluencyScore, notes,
      evaluatedByUserId: auth.userId, evaluatedAt: at, version: 1,
    },
  });
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'HIFZ_EVALUATED', 'hifz_evaluation', ?, ?, ?, ?)`,
    args: [
      uuid(), tenantId, auth.userId, id,
      JSON.stringify({ studentId, surahNumber, ayahStart, ayahEnd, grade }),
      requestId, at,
    ],
  });
  await db.batch(statements);
  const row = await db.get('SELECT * FROM hifz_evaluations WHERE id = ?', [id]);
  return ok({ evaluation: publicHifzEvaluation(row) }, 201);
}

export async function listHifzEvaluations({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'hifz:read');
  const studentId = url.searchParams.get('student_id');
  if (studentId) await assertStudentAccess(db, auth, tenantId, studentId);
  const scope = studentScopeSql(auth, tenantId, 's');
  const filters = ['h.madrassa_id = ?', scope.sql];
  const args = [tenantId, ...scope.args];
  if (studentId) { filters.push('h.student_id = ?'); args.push(studentId); }
  const rows = await db.all(
    `SELECT h.* FROM hifz_evaluations h
       JOIN students s ON s.id = h.student_id AND s.madrassa_id = h.madrassa_id
      WHERE ${filters.join(' AND ')}
      ORDER BY h.evaluated_at DESC
      LIMIT ?`,
    [...args, parseLimit(url.searchParams.get('limit'), 100, 500)],
  );
  return ok({ evaluations: rows.map(publicHifzEvaluation) });
}

export async function createMessage({ request, db, auth, env, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'message:write');
  const body = await readJson(request);
  const studentId = stringField(body, 'student_id', { max: 64 });
  const parentId = stringField(body, 'parent_id', { required: false, max: 64 });
  const channel = enumField(body, 'channel', CHANNELS);
  const category = enumField(body, 'category', CATEGORIES, { required: false, fallback: 'OPERATIONAL' });
  const messageBody = stringField(body, 'body', { max: 4000, trim: false });
  const subject = stringField(body, 'subject', { required: false, max: 200 });
  const templateKey = stringField(body, 'template_key', { required: false, max: 100 });
  const idempotencyKey = stringField(body, 'idempotency_key', { max: 128 });
  const providedThreadId = stringField(body, 'thread_id', { required: false, max: 64 });
  if (channel === 'EMAIL') {
    throw new HttpError(403, 'BREVO_STAFF_ONLY', 'Brevo email is restricted to staff/admin channels and is not available for parent messaging.');
  }
  if (channel === 'SMS' && env.SMS_PROVIDER_MODE !== 'test') {
    if (env.SMS_PROVIDER_MODE === 'live') {
      throw new HttpError(503, 'SMS_PROVIDER_NOT_IMPLEMENTED', 'Keltap live delivery is not enabled until its API contract is verified.');
    }
    throw new HttpError(503, 'SMS_PROVIDER_NOT_CONFIGURED', 'Keltap SMS delivery is not configured.');
  }
  await assertStudentAccess(db, auth, tenantId, studentId);
  const parent = await resolveParentForStudent(db, tenantId, studentId, parentId);
  if (await isOptedOut(db, tenantId, parent.user_id, channel, category)) {
    throw new HttpError(409, 'RECIPIENT_OPTED_OUT', 'The parent has opted out of this channel and category.');
  }
  if (channel === 'SMS' && !await smsConsent(db, tenantId, parent.user_id, category)) {
    throw new HttpError(409, 'SMS_CONSENT_REQUIRED', 'The parent has not granted SMS consent for this category.');
  }

  const existing = await db.get(
    'SELECT * FROM messages WHERE madrassa_id = ? AND idempotency_key = ?',
    [tenantId, idempotencyKey],
  );
  if (existing) {
    return ok({ message: publicMessage(existing), duplicate: true }, 200);
  }

  let thread = null;
  if (providedThreadId) {
    thread = await db.get(
      'SELECT * FROM message_threads WHERE id = ? AND madrassa_id = ? AND parent_id = ? AND student_id = ?',
      [providedThreadId, tenantId, parent.id, studentId],
    );
    if (!thread) throw new HttpError(404, 'THREAD_NOT_FOUND', 'Message thread was not found for this parent and student.');
  } else {
    thread = await db.get(
      `SELECT * FROM message_threads
        WHERE madrassa_id = ? AND parent_id = ? AND student_id = ? AND status = 'OPEN'
        ORDER BY created_at DESC LIMIT 1`,
      [tenantId, parent.id, studentId],
    );
  }
  const at = nowMs();
  const messageId = uuid();
  const recipientId = uuid();
  const threadId = thread?.id || uuid();
  const isSms = channel === 'SMS';
  const deliveryStatus = channel === 'IN_APP' ? 'DELIVERED' : 'BLOCKED';
  const messageStatus = channel === 'IN_APP' ? 'DELIVERED' : 'BLOCKED';
  const statements = [];
  if (!thread) {
    statements.push({
      sql: `INSERT INTO message_threads
              (id, madrassa_id, student_id, parent_id, subject, status, created_by_user_id, created_at, updated_at, last_message_at)
            VALUES (?, ?, ?, ?, ?, 'OPEN', ?, ?, ?, ?)`,
      args: [threadId, tenantId, studentId, parent.id, subject || null, auth.userId, at, at, at],
    });
  } else {
    statements.push({
      sql: 'UPDATE message_threads SET last_message_at = ?, updated_at = ? WHERE id = ?',
      args: [at, at, threadId],
    });
  }
  statements.push(
    {
      sql: `INSERT INTO messages
              (id, madrassa_id, thread_id, sender_user_id, sender_role, channel, category,
               template_key, body, status, idempotency_key, created_at, updated_at, sent_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      args: [
        messageId, tenantId, threadId, auth.userId,
        membershipFor(auth, tenantId)?.role || 'ADMIN', channel, category,
        templateKey || null, messageBody, messageStatus, idempotencyKey, at, at,
        channel === 'IN_APP' ? at : null,
      ],
    },
    {
      sql: `INSERT INTO message_recipients
              (id, madrassa_id, message_id, recipient_user_id, recipient_parent_id,
               recipient_student_id, channel, phone_masked, delivery_status, queued_at, sent_at, delivered_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      args: [
        recipientId, tenantId, messageId, parent.user_id, parent.id, studentId, channel,
        maskPhone(parent.phone), deliveryStatus, at,
        channel === 'IN_APP' ? at : null, channel === 'IN_APP' ? at : null,
      ],
    },
  );
  if (isSms) {
    statements.push({
      sql: `INSERT INTO message_delivery_jobs
              (id, madrassa_id, message_id, recipient_id, channel, status, attempts,
               next_attempt_at, last_error, provider, created_at, updated_at)
            VALUES (?, ?, ?, ?, 'SMS', 'BLOCKED', 0, ?, 'PROVIDER_NOT_CONFIGURED', 'KELTAP', ?, ?)`,
      args: [uuid(), tenantId, messageId, recipientId, at, at, at],
    });
  }
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'MESSAGE_CREATED', 'message', ?, ?, ?, ?)`,
    args: [
      uuid(), tenantId, auth.userId, messageId,
      JSON.stringify({ channel, category, studentId, parentId: parent.id, status: messageStatus }),
      requestId, at,
    ],
  });
  try {
    await db.batch(statements);
  } catch (error) {
    if (isUniqueViolation(error)) {
      const duplicate = await db.get(
        'SELECT * FROM messages WHERE madrassa_id = ? AND idempotency_key = ?',
        [tenantId, idempotencyKey],
      );
      if (duplicate) return ok({ message: publicMessage(duplicate), duplicate: true }, 200);
    }
    throw error;
  }
  const row = await db.get('SELECT * FROM messages WHERE id = ?', [messageId]);
  return ok({
    message: publicMessage(row),
    threadId,
    recipient: {
      id: recipientId,
      parentId: parent.id,
      deliveryStatus,
      phoneMasked: maskPhone(parent.phone),
    },
    provider: isSms ? { mode: 'test', liveDelivery: false } : null,
    duplicate: false,
  }, 201);
}

export async function listMessages({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'message:read');
  const membership = membershipFor(auth, tenantId);
  const filters = ['m.madrassa_id = ?'];
  const args = [tenantId];
  if (membership.role === 'PARENT') {
    if (!membership.parentId) return ok({ messages: [], nextCursor: null });
    filters.push('th.parent_id = ?');
    args.push(membership.parentId);
  } else if (membership.role === 'USTADH') {
    filters.push(`(m.sender_user_id = ? OR th.student_id IN (
      SELECT s.id FROM students s
      JOIN class_groups c ON c.id = s.class_id AND c.madrassa_id = s.madrassa_id
      WHERE c.teacher_id = ? AND s.madrassa_id = ?
    ))`);
    args.push(auth.userId, membership.ustadhId, tenantId);
  }
  const studentId = url.searchParams.get('student_id');
  if (studentId) {
    await assertStudentAccess(db, auth, tenantId, studentId);
    filters.push('th.student_id = ?');
    args.push(studentId);
  }
  const cursor = decodeCursor(url.searchParams.get('cursor'));
  if (cursor?.createdAt && cursor?.id) {
    filters.push('(m.created_at < ? OR (m.created_at = ? AND m.id < ?))');
    args.push(cursor.createdAt, cursor.createdAt, cursor.id);
  }
  const limit = parseLimit(url.searchParams.get('limit'), 50, 200);
  const rows = await db.all(
    `SELECT m.*, th.parent_id, th.student_id
       FROM messages m
       JOIN message_threads th ON th.id = m.thread_id AND th.madrassa_id = m.madrassa_id
      WHERE ${filters.join(' AND ')}
      ORDER BY m.created_at DESC, m.id DESC
      LIMIT ?`,
    [...args, limit + 1],
  );
  const hasMore = rows.length > limit;
  const page = hasMore ? rows.slice(0, limit) : rows;
  const last = page[page.length - 1];
  return ok({
    messages: page.map((row) => ({ ...publicMessage(row), parentId: row.parent_id, studentId: row.student_id })),
    nextCursor: hasMore ? encodeCursor({ createdAt: Number(last.created_at), id: last.id }) : null,
  });
}

export async function replyToMessage({ request, db, auth, tenantId, messageId, requestId }) {
  requirePermission(auth, tenantId, 'message:write');
  const original = await db.get(
    `SELECT m.*, th.parent_id, th.student_id
       FROM messages m
       JOIN message_threads th ON th.id = m.thread_id AND th.madrassa_id = m.madrassa_id
      WHERE m.id = ? AND m.madrassa_id = ?`,
    [messageId, tenantId],
  );
  if (!original) throw new HttpError(404, 'MESSAGE_NOT_FOUND', 'Message was not found.');
  const membership = membershipFor(auth, tenantId);
  if (membership.role === 'PARENT') {
    if (original.parent_id !== membership.parentId) {
      throw new HttpError(403, 'FORBIDDEN', 'You are not a participant in this thread.');
    }
  } else if (membership.role === 'USTADH') {
    const allowed = await canAccessStudent(db, auth, tenantId, original.student_id);
    if (!allowed) throw new HttpError(403, 'FORBIDDEN', 'This thread is not for your assigned class.');
  }
  const body = await readJson(request);
  const replyBody = stringField(body, 'body', { max: 4000, trim: false });
  const idempotencyKey = stringField(body, 'idempotency_key', { max: 128 });
  const existing = await db.get(
    'SELECT * FROM messages WHERE madrassa_id = ? AND idempotency_key = ?',
    [tenantId, idempotencyKey],
  );
  if (existing) return ok({ message: publicMessage(existing), duplicate: true });
  const id = uuid();
  const at = nowMs();
  await db.batch([
    {
      sql: `INSERT INTO messages
              (id, madrassa_id, thread_id, sender_user_id, sender_role, channel, category,
               body, status, idempotency_key, created_at, updated_at, sent_at)
            VALUES (?, ?, ?, ?, ?, 'IN_APP', ?, ?, 'DELIVERED', ?, ?, ?, ?)`,
      args: [
        id, tenantId, original.thread_id, auth.userId, membership.role,
        original.category, replyBody, idempotencyKey, at, at, at,
      ],
    },
    {
      sql: 'UPDATE message_threads SET last_message_at = ?, updated_at = ? WHERE id = ?',
      args: [at, at, original.thread_id],
    },
    {
      sql: `INSERT INTO audit_events
              (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
            VALUES (?, ?, ?, 'MESSAGE_REPLIED', 'message', ?, ?, ?, ?)`,
      args: [uuid(), tenantId, auth.userId, id, JSON.stringify({ threadId: original.thread_id }), requestId, at],
    },
  ]);
  const row = await db.get('SELECT * FROM messages WHERE id = ?', [id]);
  return ok({ message: publicMessage(row) }, 201);
}

export async function listPreferences({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'institution:read');
  const membership = membershipFor(auth, tenantId);
  let userId = auth.userId;
  const requested = url.searchParams.get('user_id');
  if (requested && requested !== auth.userId) {
    requirePermission(auth, tenantId, 'membership:write');
    userId = requested;
  }
  const rows = await db.all(
    `SELECT * FROM notification_preferences
      WHERE madrassa_id = ? AND user_id = ?
      ORDER BY channel ASC, category ASC`,
    [tenantId, userId],
  );
  return ok({
    preferences: rows.map((row) => ({
      channel: row.channel,
      category: row.category,
      enabled: Number(row.enabled) === 1,
      consentAt: row.consent_at === null ? null : Number(row.consent_at),
      updatedAt: Number(row.updated_at),
    })),
  });
}

export async function putPreferences({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'institution:read');
  const body = await readJson(request);
  if (!Array.isArray(body.preferences) || body.preferences.length === 0 || body.preferences.length > 50) {
    throw new HttpError(400, 'VALIDATION_ERROR', 'preferences must contain 1 to 50 entries.');
  }
  const at = nowMs();
  const statements = [];
  for (const preference of body.preferences) {
    const channel = enumField(preference, 'channel', CHANNELS);
    const category = enumField(preference, 'category', CATEGORIES);
    const enabled = boolField(preference, 'enabled', true);
    statements.push({
      sql: `INSERT INTO notification_preferences
              (madrassa_id, user_id, channel, category, enabled, consent_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(madrassa_id, user_id, channel, category) DO UPDATE SET
              enabled = excluded.enabled,
              consent_at = excluded.consent_at,
              updated_at = excluded.updated_at`,
      args: [tenantId, auth.userId, channel, category, enabled ? 1 : 0, enabled ? at : null, at],
    });
    statements.push({
      sql: `INSERT INTO consent_records
              (id, madrassa_id, user_id, channel, category, action, policy_version, source, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, 'APP', ?)`,
      args: [
        uuid(), tenantId, auth.userId, channel, category,
        enabled ? 'GRANTED' : 'WITHDRAWN', stringField(body, 'policy_version', { required: false, max: 40 }) || '2026-11-22',
        at,
      ],
    });
  }
  statements.push({
    sql: `INSERT INTO audit_events
            (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
          VALUES (?, ?, ?, 'NOTIFICATION_PREFERENCES_UPDATED', 'notification_preferences', ?, ?, ?, ?)`,
    args: [uuid(), tenantId, auth.userId, auth.userId, JSON.stringify({ count: body.preferences.length }), requestId, at],
  });
  await db.batch(statements);
  return ok({ updated: body.preferences.length });
}

export async function smsBalance({ db, auth, tenantId }) {
  requirePermission(auth, tenantId, 'sms:read');
  const wallet = await db.get('SELECT * FROM sms_wallets WHERE madrassa_id = ?', [tenantId]);
  if (!wallet) {
    return ok({
      wallet: {
        madrassaId: tenantId, balanceUnits: 0, currency: 'TZS', updatedAt: 0, version: 1,
        providerBalance: null, providerBalanceVerified: false,
      },
    });
  }
  return ok({ wallet: publicWallet(wallet) });
}

export async function smsLedger({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'sms:read');
  const rows = await db.all(
    `SELECT * FROM sms_ledger
      WHERE madrassa_id = ?
      ORDER BY created_at DESC, id DESC
      LIMIT ?`,
    [tenantId, parseLimit(url.searchParams.get('limit'), 100, 500)],
  );
  return ok({
    ledger: rows.map((row) => ({
      id: row.id,
      messageId: row.message_id,
      deltaUnits: Number(row.delta_units),
      kind: row.kind,
      externalReference: row.external_reference,
      balanceAfter: Number(row.balance_after),
      createdAt: Number(row.created_at),
    })),
  });
}

export async function createTopupIntent({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'sms:topup');
  const body = await readJson(request);
  const amountUnits = intField(body, 'amount_units', { min: 1, max: 10_000_000 });
  const idempotencyKey = stringField(body, 'idempotency_key', { max: 128 });
  const existing = await db.get(
    'SELECT * FROM sms_topup_intents WHERE madrassa_id = ? AND idempotency_key = ?',
    [tenantId, idempotencyKey],
  );
  if (existing) {
    return ok({ topup: { id: existing.id, status: existing.status, amountUnits: Number(existing.amount_units) }, duplicate: true });
  }
  const id = uuid();
  const at = nowMs();
  await db.batch([
    {
      sql: `INSERT INTO sms_topup_intents
              (id, madrassa_id, amount_units, currency, status, idempotency_key, created_by_user_id, created_at)
            VALUES (?, ?, ?, 'TZS', 'PENDING', ?, ?, ?)`,
      args: [id, tenantId, amountUnits, idempotencyKey, auth.userId, at],
    },
    {
      sql: `INSERT INTO audit_events
              (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
            VALUES (?, ?, ?, 'SMS_TOPUP_INTENT_CREATED', 'sms_topup_intent', ?, ?, ?, ?)`,
      args: [uuid(), tenantId, auth.userId, id, JSON.stringify({ amountUnits }), requestId, at],
    },
  ]);
  return ok({ topup: { id, status: 'PENDING', amountUnits }, note: 'No credit is applied until verified payment/provider confirmation.' }, 202);
}

/**
 * Exported for wallet tests. The ledger trigger is the authoritative
 * balance mutation; this helper only writes an idempotent ledger row.
 */
export async function debitWallet(db, {
  tenantId,
  messageId = null,
  units,
  idempotencyKey,
  actorUserId = null,
}) {
  if (!Number.isInteger(units) || units <= 0) {
    throw new HttpError(400, 'VALIDATION_ERROR', 'units must be a positive integer.');
  }
  const existing = await db.get(
    'SELECT * FROM sms_ledger WHERE madrassa_id = ? AND idempotency_key = ?',
    [tenantId, idempotencyKey],
  );
  if (existing) return { duplicate: true, entry: existing };
  const wallet = await db.get('SELECT * FROM sms_wallets WHERE madrassa_id = ?', [tenantId]);
  if (!wallet) throw new HttpError(409, 'WALLET_NOT_FOUND', 'SMS wallet was not found.');
  if (Number(wallet.balance_units) < units) {
    throw new HttpError(409, 'INSUFFICIENT_BALANCE', 'The SMS wallet has insufficient balance.');
  }
  const id = uuid();
  const at = nowMs();
  await db.run(
    `INSERT INTO sms_ledger
       (id, madrassa_id, message_id, delta_units, kind, idempotency_key, balance_after, created_by_user_id, created_at)
     VALUES (?, ?, ?, ?, 'SEND', ?, ?, ?, ?)`,
    [id, tenantId, messageId, -units, idempotencyKey, Number(wallet.balance_units) - units, actorUserId, at],
  );
  const entry = await db.get('SELECT * FROM sms_ledger WHERE id = ?', [id]);
  return { duplicate: false, entry };
}

export async function keltapWebhook({ request, db, env }) {
  const raw = await request.text();
  const secret = requireEnv(env, 'KELTAP_WEBHOOK_SECRET', 24);
  const signature = (request.headers.get('x-keltap-signature') || '').replace(/^sha256=/, '').toLowerCase();
  const expected = await hmacSha256Hex(secret, raw);
  if (!constantTimeEqualHex(signature, expected)) {
    throw new HttpError(401, 'INVALID_SIGNATURE', 'Webhook signature is invalid.');
  }
  return processProviderEvent({ db, provider: 'KELTAP', raw });
}

export async function brevoWebhook({ request, db, env }) {
  const raw = await request.text();
  const secret = requireEnv(env, 'BREVO_WEBHOOK_SECRET', 24);
  const signature = (request.headers.get('x-brevo-signature') || '').replace(/^sha256=/, '').toLowerCase();
  const expected = await hmacSha256Hex(secret, raw);
  if (!constantTimeEqualHex(signature, expected)) {
    throw new HttpError(401, 'INVALID_SIGNATURE', 'Webhook signature is invalid.');
  }
  return processProviderEvent({ db, provider: 'BREVO', raw });
}

async function processProviderEvent({ db, provider, raw }) {
  let payload;
  try {
    payload = JSON.parse(raw);
  } catch {
    throw new HttpError(400, 'INVALID_JSON', 'Webhook body must be JSON.');
  }
  const payloadHash = await sha256Hex(raw);
  const eventKey = String(payload.id || payload.event_id || payload.eventKey || payloadHash);
  const at = nowMs();
  const insert = await db.run(
    `INSERT OR IGNORE INTO provider_events
       (id, madrassa_id, provider, event_key, event_type, payload_hash, status, received_at)
     VALUES (?, ?, ?, ?, ?, ?, 'RECEIVED', ?)`,
    [uuid(), payload.madrassa_id || payload.tenant_id || null, provider, eventKey,
      payload.type || payload.event || null, payloadHash, at],
  );
  if (Number(insert.changes) === 0) {
    return ok({ received: true, duplicate: true });
  }
  if (provider === 'KELTAP') {
    const providerMessageId = payload.message_id || payload.provider_message_id || payload.sms_id;
    const status = String(payload.status || payload.delivery_status || '').toUpperCase();
    const mapped = status === 'DELIVERED' ? 'DELIVERED'
      : status === 'SENT' ? 'SENT'
        : status === 'FAILED' || status === 'UNDELIVERED' || status === 'REJECTED' ? 'FAILED'
          : null;
    if (providerMessageId && mapped) {
      await db.run(
        `UPDATE message_recipients SET delivery_status = ?, provider_message_id = COALESCE(provider_message_id, ?),
                delivered_at = CASE WHEN ? = 'DELIVERED' THEN ? ELSE delivered_at END
          WHERE provider_message_id = ?`,
        [mapped, providerMessageId, mapped, at, providerMessageId],
      );
      await db.run(
        `UPDATE message_delivery_jobs SET status = ?, provider_message_id = COALESCE(provider_message_id, ?),
                updated_at = ?
          WHERE provider_message_id = ?`,
        [mapped, providerMessageId, at, providerMessageId],
      );
    }
  }
  await db.run(
    `UPDATE provider_events SET status = 'PROCESSED', processed_at = ?
      WHERE provider = ? AND event_key = ?`,
    [at, provider, eventKey],
  );
  return ok({ received: true, duplicate: false, provider });
}

async function canSeeSyncChange(db, auth, tenantId, change) {
  const membership = membershipFor(auth, tenantId);
  if (!membership) return false;
  if (membership.role === 'ADMIN' || membership.role === 'HEAD_USTADH') return true;
  const payload = safeJsonParse(change.payload_json, {});
  const studentId = payload.studentId || payload.student_id || (
    ['students', 'attendance', 'learning_progress', 'assessments', 'hifz_evaluations', 'fees'].includes(change.entity_type)
      ? change.entity_id
      : null
  );
  if (studentId && ['students', 'attendance', 'learning_progress', 'assessments', 'hifz_evaluations', 'fees'].includes(change.entity_type)) {
    return canAccessStudent(db, auth, tenantId, studentId);
  }
  if (change.entity_type === 'class_groups') {
    const group = await getClass(db, tenantId, change.entity_id);
    if (!group) return false;
    if (membership.role === 'USTADH') return group.teacher_id === membership.ustadhId;
    if (membership.role === 'PARENT') {
      const row = await db.get(
        `SELECT 1 AS ok FROM students s
           JOIN parent_student_links psl ON psl.student_id = s.id AND psl.madrassa_id = s.madrassa_id
          WHERE s.class_id = ? AND s.madrassa_id = ? AND psl.parent_id = ? AND psl.status = 'VERIFIED'
          LIMIT 1`,
        [group.id, tenantId, membership.parentId],
      );
      return Boolean(row);
    }
  }
  return false;
}

export async function syncPull({ request, db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'sync:read');
  const deviceId = url.searchParams.get('device_id');
  if (!deviceId) throw new HttpError(400, 'VALIDATION_ERROR', 'device_id is required.');
  await ensureDevice(db, {
    deviceId,
    tenantId,
    userId: auth.userId,
    appVersion: url.searchParams.get('app_version'),
  });
  const cursor = Number(url.searchParams.get('cursor') || 0);
  if (!Number.isInteger(cursor) || cursor < 0) {
    throw new HttpError(400, 'VALIDATION_ERROR', 'cursor must be a non-negative integer.');
  }
  const limit = parseLimit(url.searchParams.get('limit'), 200, 500);
  const rows = await db.all(
    `SELECT * FROM sync_changes
      WHERE madrassa_id = ? AND seq > ?
      ORDER BY seq ASC
      LIMIT ?`,
    [tenantId, cursor, limit + 1],
  );
  const hasMore = rows.length > limit;
  const page = hasMore ? rows.slice(0, limit) : rows;
  const visible = [];
  for (const row of page) {
    if (await canSeeSyncChange(db, auth, tenantId, row)) {
      visible.push({
        seq: Number(row.seq),
        entityType: row.entity_type,
        entityId: row.entity_id,
        operation: row.operation,
        version: Number(row.version),
        changedAt: Number(row.changed_at),
        payload: safeJsonParse(row.payload_json, null),
      });
    }
  }
  const nextCursor = page.length ? Number(page[page.length - 1].seq) : cursor;
  await db.run(
    `INSERT INTO sync_cursors (device_id, madrassa_id, cursor, updated_at)
     VALUES (?, ?, ?, ?)
     ON CONFLICT(device_id, madrassa_id) DO UPDATE SET cursor = excluded.cursor, updated_at = excluded.updated_at`,
    [deviceId, tenantId, nextCursor, nowMs()],
  );
  return ok({ changes: visible, nextCursor, hasMore });
}

export async function syncPush({ request, db, auth, tenantId, requestId }) {
  requirePermission(auth, tenantId, 'sync:write');
  const body = await readJson(request);
  const deviceId = stringField(body, 'device_id', { max: 128 });
  await ensureDevice(db, { deviceId, tenantId, userId: auth.userId, appVersion: body.app_version });
  if (!Array.isArray(body.changes) || body.changes.length === 0 || body.changes.length > 100) {
    throw new HttpError(400, 'VALIDATION_ERROR', 'changes must contain 1 to 100 entries.');
  }
  const results = [];
  const conflicts = [];
  for (const change of body.changes) {
    try {
      const result = await applySyncChange({ db, auth, tenantId, change, requestId });
      results.push(result);
      if (result.status === 'conflict') conflicts.push(result);
    } catch (error) {
      results.push({
        id: change?.id || null,
        status: 'rejected',
        code: error instanceof HttpError ? error.code : 'INTERNAL_ERROR',
        message: error instanceof HttpError ? error.message : 'Change could not be applied.',
      });
    }
  }
  return ok({ results, conflicts }, conflicts.length ? 207 : 200);
}

async function applySyncChange({ db, auth, tenantId, change, requestId }) {
  if (!change || typeof change !== 'object') {
    throw new HttpError(400, 'VALIDATION_ERROR', 'Each change must be an object.');
  }
  const entityType = enumField(change, 'entity_type', ['attendance', 'learning_progress', 'assessments', 'hifz_evaluations']);
  const operation = enumField(change, 'operation', ['INSERT', 'UPDATE', 'DELETE']);
  const entityId = stringField(change, 'id', { max: 64 });
  const baseVersion = intField(change, 'base_version', { required: false, min: 0 });
  const data = change.data && typeof change.data === 'object' ? change.data : {};
  const at = nowMs();

  if (entityType === 'attendance') {
    const studentId = stringField(data, 'student_id', { max: 64 });
    const classId = stringField(data, 'class_id', { max: 64 });
    const date = parseDateOnly(stringField(data, 'date', { max: 10 }), 'date');
    await assertStudentAccess(db, auth, tenantId, studentId);
    await assertClassAccess(db, auth, tenantId, classId);
    const existing = await db.get(
      'SELECT * FROM attendance WHERE id = ? AND madrassa_id = ?',
      [entityId, tenantId],
    );
    if (operation === 'DELETE') {
      if (!existing) return { id: entityId, status: 'applied', duplicate: true, version: baseVersion || 0 };
      if (baseVersion !== null && Number(existing.version) !== baseVersion) {
        return { id: entityId, status: 'conflict', serverVersion: Number(existing.version) };
      }
      const nextVersion = Number(existing.version) + 1;
      const statements = [
        { sql: 'DELETE FROM attendance WHERE id = ? AND madrassa_id = ?', args: [entityId, tenantId] },
      ];
      appendSyncStatement(statements, {
        tenantId, entityType, entityId, operation: 'DELETE', version: nextVersion,
        actorUserId: auth.userId, payload: { id: entityId },
      });
      await db.batch(statements);
      return { id: entityId, status: 'applied', version: nextVersion };
    }
    const status = enumField(data, 'status', ATTENDANCE_STATUSES);
    const note = stringField(data, 'note', { required: false, max: 500 });
    if (existing && baseVersion !== null && Number(existing.version) !== baseVersion) {
      return { id: entityId, status: 'conflict', serverVersion: Number(existing.version) };
    }
    const nextVersion = existing ? Number(existing.version) + 1 : 1;
    const statements = [];
    if (existing) {
      statements.push({
        sql: `UPDATE attendance SET status = ?, note = ?, updated_at = ?, version = ?
               WHERE id = ? AND madrassa_id = ? AND version = ?`,
        args: [status, note, at, nextVersion, entityId, tenantId, existing.version],
      });
    } else {
      statements.push({
        sql: `INSERT INTO attendance
                (id, madrassa_id, student_id, class_id, date, status, note, recorded_by, recorded_at, updated_at, version)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)`,
        args: [entityId, tenantId, studentId, classId, date, status, note, auth.userId, at, at],
      });
    }
    appendSyncStatement(statements, {
      tenantId, entityType, entityId, operation: existing ? 'UPDATE' : 'INSERT',
      version: nextVersion, actorUserId: auth.userId,
      payload: { id: entityId, studentId, classId, date, status, note, updatedAt: at, version: nextVersion },
    });
    await db.batch(statements);
    return { id: entityId, status: 'applied', version: nextVersion };
  }

  if (entityType === 'learning_progress') {
    const studentId = stringField(data, 'student_id', { max: 64 });
    const lessonId = stringField(data, 'lesson_id', { max: 64 });
    const status = enumField(data, 'status', PROGRESS_STATUSES);
    await assertStudentAccess(db, auth, tenantId, studentId);
    const lesson = await db.get(
      'SELECT id FROM lessons WHERE id = ? AND (madrassa_id = ? OR madrassa_id IS NULL) AND deleted_at IS NULL',
      [lessonId, tenantId],
    );
    if (!lesson) throw new HttpError(404, 'LESSON_NOT_FOUND', 'Lesson was not found.');
    const existing = await db.get(
      'SELECT * FROM learning_progress WHERE id = ? AND madrassa_id = ?',
      [entityId, tenantId],
    );
    if (operation === 'DELETE') {
      if (!existing) return { id: entityId, status: 'applied', duplicate: true };
      if (baseVersion !== null && Number(existing.version) !== baseVersion) {
        return { id: entityId, status: 'conflict', serverVersion: Number(existing.version) };
      }
      const nextVersion = Number(existing.version) + 1;
      const statements = [
        { sql: 'DELETE FROM learning_progress WHERE id = ? AND madrassa_id = ?', args: [entityId, tenantId] },
      ];
      appendSyncStatement(statements, {
        tenantId, entityType, entityId, operation: 'DELETE', version: nextVersion,
        actorUserId: auth.userId, payload: { id: entityId },
      });
      await db.batch(statements);
      return { id: entityId, status: 'applied', version: nextVersion };
    }
    if (existing && baseVersion !== null && Number(existing.version) !== baseVersion) {
      return { id: entityId, status: 'conflict', serverVersion: Number(existing.version) };
    }
    const nextVersion = existing ? Number(existing.version) + 1 : 1;
    const statements = [];
    if (existing) {
      statements.push({
        sql: `UPDATE learning_progress SET status = ?, updated_at = ?, version = ?
               WHERE id = ? AND madrassa_id = ? AND version = ?`,
        args: [status, at, nextVersion, entityId, tenantId, existing.version],
      });
    } else {
      statements.push({
        sql: `INSERT INTO learning_progress
                (id, madrassa_id, student_id, lesson_id, status, updated_at, version)
              VALUES (?, ?, ?, ?, ?, ?, 1)`,
        args: [entityId, tenantId, studentId, lessonId, status, at],
      });
    }
    appendSyncStatement(statements, {
      tenantId, entityType, entityId, operation: existing ? 'UPDATE' : 'INSERT',
      version: nextVersion, actorUserId: auth.userId,
      payload: { id: entityId, studentId, lessonId, status, updatedAt: at, version: nextVersion },
    });
    await db.batch(statements);
    return { id: entityId, status: 'applied', version: nextVersion };
  }

  if (entityType === 'assessments') {
    const studentId = stringField(data, 'student_id', { max: 64 });
    const assignmentId = stringField(data, 'assignment_id', { max: 64 });
    await assertStudentAccess(db, auth, tenantId, studentId);
    const assignment = await db.get(
      'SELECT id FROM assignments WHERE id = ? AND (madrassa_id = ? OR madrassa_id IS NULL)',
      [assignmentId, tenantId],
    );
    if (!assignment) throw new HttpError(404, 'ASSIGNMENT_NOT_FOUND', 'Assignment was not found.');
    const existing = await db.get('SELECT * FROM assessments WHERE id = ? AND madrassa_id = ?', [entityId, tenantId]);
    if (existing) return { id: entityId, status: 'applied', duplicate: true, version: Number(existing.version) };
    const score = Number(data.score);
    if (!Number.isFinite(score) || score < 0) throw new HttpError(400, 'VALIDATION_ERROR', 'score is invalid.');
    const status = enumField(data, 'status', PROGRESS_STATUSES, { required: false, fallback: 'COMPLETED' });
    const feedback = stringField(data, 'feedback', { required: false, max: 2000 });
    const statements = [{
      sql: `INSERT INTO assessments
              (id, madrassa_id, student_id, assignment_id, score, feedback, status, recorded_at, recorded_by, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)`,
      args: [entityId, tenantId, studentId, assignmentId, score, feedback, status, at, auth.userId, at, at],
    }];
    appendSyncStatement(statements, {
      tenantId, entityType, entityId, operation: 'INSERT', version: 1,
      actorUserId: auth.userId,
      payload: { id: entityId, studentId, assignmentId, score, feedback, status, recordedAt: at, version: 1 },
    });
    await db.batch(statements);
    return { id: entityId, status: 'applied', version: 1 };
  }

  if (entityType === 'hifz_evaluations') {
    const studentId = stringField(data, 'student_id', { max: 64 });
    const surahNumber = intField(data, 'surah_number', { min: 1, max: 114 });
    const ayahStart = intField(data, 'ayah_start', { min: 1, max: 1000 });
    const ayahEnd = intField(data, 'ayah_end', { min: ayahStart, max: 1000 });
    const grade = stringField(data, 'grade', { max: 40 });
    await assertStudentAccess(db, auth, tenantId, studentId);
    const existing = await db.get('SELECT * FROM hifz_evaluations WHERE id = ? AND madrassa_id = ?', [entityId, tenantId]);
    if (existing) return { id: entityId, status: 'applied', duplicate: true, version: Number(existing.version) };
    const statements = [{
      sql: `INSERT INTO hifz_evaluations
              (id, madrassa_id, student_id, surah_number, ayah_start, ayah_end, grade, notes,
               evaluated_by_user_id, evaluated_at, verified, created_at, updated_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 1)`,
      args: [
        entityId, tenantId, studentId, surahNumber, ayahStart, ayahEnd, grade,
        stringField(data, 'notes', { required: false, max: 2000 }), auth.userId, at, at, at,
      ],
    }];
    appendSyncStatement(statements, {
      tenantId, entityType, entityId, operation: 'INSERT', version: 1,
      actorUserId: auth.userId,
      payload: { id: entityId, studentId, surahNumber, ayahStart, ayahEnd, grade, evaluatedAt: at, version: 1 },
    });
    await db.batch(statements);
    return { id: entityId, status: 'applied', version: 1 };
  }

  throw new HttpError(400, 'UNSUPPORTED_ENTITY', 'This entity type cannot be synchronized.');
}

export async function listAudit({ db, auth, tenantId, url }) {
  requirePermission(auth, tenantId, 'audit:read');
  const rows = await db.all(
    `SELECT * FROM audit_events
      WHERE madrassa_id = ?
      ORDER BY created_at DESC, id DESC
      LIMIT ?`,
    [tenantId, parseLimit(url.searchParams.get('limit'), 100, 500)],
  );
  return ok({
    events: rows.map((row) => ({
      id: row.id,
      actorUserId: row.actor_user_id,
      action: row.action,
      entityType: row.entity_type,
      entityId: row.entity_id,
      metadata: safeJsonParse(row.metadata_json, null),
      requestId: row.request_id,
      createdAt: Number(row.created_at),
    })),
  });
}

export async function authenticate({ request, db, env }) {
  return authenticateRequest(request, db, env);
}

export { createPasswordRecord };
