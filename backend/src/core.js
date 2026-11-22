import { HttpError, nowMs, safeJsonParse, uuid } from './util.js';

export async function audit(db, {
  tenantId = null,
  actorUserId = null,
  action,
  entityType = null,
  entityId = null,
  metadata = null,
  requestId = null,
}) {
  await db.run(
    `INSERT INTO audit_events
       (id, madrassa_id, actor_user_id, action, entity_type, entity_id, metadata_json, request_id, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    [
      uuid(), tenantId, actorUserId, action, entityType, entityId,
      metadata ? JSON.stringify(metadata) : null, requestId, nowMs(),
    ],
  );
}

export async function appendSyncChange(db, {
  tenantId,
  entityType,
  entityId,
  operation,
  version,
  actorUserId = null,
  payload = null,
  changedAt = nowMs(),
}) {
  await db.run(
    `INSERT OR IGNORE INTO sync_changes
       (madrassa_id, entity_type, entity_id, operation, version, changed_at, actor_user_id, payload_json)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    [
      tenantId, entityType, entityId, operation, version, changedAt,
      actorUserId, payload ? JSON.stringify(payload) : null,
    ],
  );
}

export function appendSyncStatement(statements, args) {
  statements.push({
    sql: `INSERT OR IGNORE INTO sync_changes
            (madrassa_id, entity_type, entity_id, operation, version, changed_at, actor_user_id, payload_json)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    args: [
      args.tenantId, args.entityType, args.entityId, args.operation, args.version,
      args.changedAt ?? nowMs(), args.actorUserId ?? null,
      args.payload ? JSON.stringify(args.payload) : null,
    ],
  });
}

export async function rateLimit(db, key, windowMs, max, at = nowMs()) {
  const windowStart = Math.floor(at / windowMs) * windowMs;
  const row = await db.get(
    `INSERT INTO rate_limits(key, window_start, count, updated_at)
     VALUES (?, ?, 1, ?)
     ON CONFLICT(key) DO UPDATE SET
       count = CASE WHEN rate_limits.window_start = excluded.window_start
                    THEN rate_limits.count + 1 ELSE 1 END,
       window_start = excluded.window_start,
       updated_at = excluded.updated_at
     RETURNING count`,
    [key, windowStart, at],
  );
  if (Number(row?.count || 0) > max) {
    throw new HttpError(429, 'RATE_LIMITED', 'Too many requests. Try again shortly.');
  }
}

export async function ensureDevice(db, {
  deviceId,
  tenantId,
  userId,
  appVersion = null,
  platform = 'ANDROID',
}) {
  const at = nowMs();
  await db.run(
    `INSERT OR IGNORE INTO sync_devices
       (device_id, madrassa_id, user_id, platform, app_version, last_seen_at, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)`,
    [deviceId, tenantId, userId, platform, appVersion, at, at],
  );
  const device = await db.get(
    `SELECT device_id, madrassa_id, user_id, revoked_at
       FROM sync_devices WHERE device_id = ? AND madrassa_id = ?`,
    [deviceId, tenantId],
  );
  if (!device || device.user_id !== userId) {
    throw new HttpError(403, 'DEVICE_NOT_AUTHORIZED', 'This device is not registered to the current account.');
  }
  if (device.revoked_at !== null) {
    throw new HttpError(403, 'DEVICE_REVOKED', 'This device has been revoked.');
  }
  await db.run(
    'UPDATE sync_devices SET last_seen_at = ?, app_version = ? WHERE device_id = ? AND madrassa_id = ?',
    [at, appVersion, deviceId, tenantId],
  );
  return device;
}

export function parseDateOnly(value, field = 'date') {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    throw new HttpError(400, 'VALIDATION_ERROR', `${field} must use YYYY-MM-DD.`, { field });
  }
  const [year, month, day] = value.split('-').map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  if (date.getUTCFullYear() !== year || date.getUTCMonth() !== month - 1 || date.getUTCDate() !== day) {
    throw new HttpError(400, 'VALIDATION_ERROR', `${field} is not a valid date.`, { field });
  }
  return value;
}

export function parseJsonObject(value, field) {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) {
    throw new HttpError(400, 'VALIDATION_ERROR', `${field} must be an object.`, { field });
  }
  return value;
}

export function publicStudent(row) {
  return {
    id: row.id,
    madrassaId: row.madrassa_id,
    parentId: row.parent_id,
    fullName: row.full_name,
    parentGuardianName: row.parent_guardian_name,
    mainPhone: row.main_phone,
    emergencyPhone: row.emergency_phone,
    classId: row.class_id,
    quranLevel: row.quran_level,
    hifzLevel: row.hifz_level,
    active: Number(row.active) === 1,
    createdAt: Number(row.created_at),
    updatedAt: Number(row.updated_at),
    version: Number(row.version),
  };
}

export function publicClass(row) {
  return {
    id: row.id,
    madrassaId: row.madrassa_id,
    branchId: row.branch_id,
    code: row.code,
    name: row.name,
    teacherId: row.teacher_id,
    teacherName: row.teacher_name ?? null,
    orderIndex: Number(row.order_index),
    active: Number(row.active) === 1,
    version: Number(row.version),
  };
}

export function publicAttendance(row) {
  return {
    id: row.id,
    madrassaId: row.madrassa_id,
    studentId: row.student_id,
    classId: row.class_id,
    date: row.date,
    status: row.status,
    note: row.note,
    recordedBy: row.recorded_by,
    recordedAt: Number(row.recorded_at),
    updatedAt: Number(row.updated_at),
    version: Number(row.version),
  };
}

export function publicProgress(row) {
  return {
    id: row.id,
    madrassaId: row.madrassa_id,
    studentId: row.student_id,
    lessonId: row.lesson_id,
    status: row.status,
    verifiedByUserId: row.verified_by_user_id,
    verifiedAt: row.verified_at === null ? null : Number(row.verified_at),
    updatedAt: Number(row.updated_at),
    version: Number(row.version),
  };
}

export function publicHifzEvaluation(row) {
  return {
    id: row.id,
    madrassaId: row.madrassa_id,
    studentId: row.student_id,
    targetId: row.target_id,
    surahNumber: Number(row.surah_number),
    ayahStart: Number(row.ayah_start),
    ayahEnd: Number(row.ayah_end),
    grade: row.grade,
    memorizationScore: row.memorization_score === null ? null : Number(row.memorization_score),
    tajweedScore: row.tajweed_score === null ? null : Number(row.tajweed_score),
    fluencyScore: row.fluency_score === null ? null : Number(row.fluency_score),
    notes: row.notes,
    evaluatedByUserId: row.evaluated_by_user_id,
    evaluatedAt: Number(row.evaluated_at),
    verified: Number(row.verified) === 1,
    version: Number(row.version),
  };
}

export function publicMessage(row) {
  return {
    id: row.id,
    madrassaId: row.madrassa_id,
    threadId: row.thread_id,
    senderUserId: row.sender_user_id,
    senderRole: row.sender_role,
    channel: row.channel,
    category: row.category,
    templateKey: row.template_key,
    body: row.body,
    status: row.status,
    createdAt: Number(row.created_at),
    sentAt: row.sent_at === null ? null : Number(row.sent_at),
  };
}

export function publicWallet(row) {
  return {
    madrassaId: row.madrassa_id,
    balanceUnits: Number(row.balance_units),
    currency: row.currency,
    updatedAt: Number(row.updated_at),
    version: Number(row.version),
    providerBalance: null,
    providerBalanceVerified: false,
  };
}

export function parseMetadata(value) {
  const parsed = safeJsonParse(value, null);
  return parsed && typeof parsed === 'object' ? parsed : null;
}
