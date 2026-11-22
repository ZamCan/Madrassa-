import { HttpError } from './util.js';

const ALL_PERMISSIONS = [
  'institution:read', 'institution:update',
  'membership:read', 'membership:write',
  'student:read', 'student:write',
  'class:read', 'class:write',
  'attendance:read', 'attendance:write',
  'progress:read', 'progress:write',
  'hifz:read', 'hifz:write',
  'message:read', 'message:write',
  'sms:read', 'sms:topup',
  'audit:read',
  'sync:read', 'sync:write',
  'fee:read', 'fee:write',
  'exam:read', 'exam:write',
  'parent_link:read', 'parent_link:write',
];

export const ROLE_PERMISSIONS = {
  ADMIN: new Set(ALL_PERMISSIONS),
  HEAD_USTADH: new Set([
    'institution:read', 'membership:read',
    'student:read', 'student:write',
    'class:read', 'class:write',
    'attendance:read', 'attendance:write',
    'progress:read', 'progress:write',
    'hifz:read', 'hifz:write',
    'message:read', 'message:write',
    'sms:read', 'audit:read',
    'sync:read', 'sync:write',
    'fee:read', 'fee:write',
    'exam:read', 'exam:write',
    'parent_link:read', 'parent_link:write',
  ]),
  USTADH: new Set([
    'institution:read', 'student:read',
    'class:read',
    'attendance:read', 'attendance:write',
    'progress:read', 'progress:write',
    'hifz:read', 'hifz:write',
    'message:read', 'message:write',
    'sync:read', 'sync:write',
    'fee:read', 'exam:read',
    'parent_link:read',
  ]),
  PARENT: new Set([
    'institution:read', 'student:read', 'class:read',
    'attendance:read', 'progress:read', 'hifz:read',
    'message:read', 'message:write',
    'sync:read', 'sync:write',
    'fee:read', 'exam:read',
    'parent_link:read',
  ]),
  STUDENT: new Set(['institution:read', 'student:read', 'class:read', 'progress:read']),
};

export function hasPermission(role, permission) {
  return Boolean(ROLE_PERMISSIONS[role]?.has(permission));
}

export function membershipFor(auth, tenantId) {
  return auth.memberships.find((membership) => membership.madrassaId === tenantId) || null;
}

export function roleFor(auth, tenantId) {
  return membershipFor(auth, tenantId)?.role || null;
}

export function requirePlatformAdmin(auth) {
  if (!auth.isPlatformAdmin) {
    throw new HttpError(403, 'FORBIDDEN', 'Platform administrator access is required.');
  }
}

export function requirePermission(auth, tenantId, permission, options = {}) {
  const { allowPlatform = false } = options;
  if (allowPlatform && auth.isPlatformAdmin) {
    return { role: 'PLATFORM_ADMIN', ustadhId: null, parentId: null };
  }
  const membership = membershipFor(auth, tenantId);
  if (!membership) {
    throw new HttpError(403, 'FORBIDDEN', 'You are not a member of this Madrassa.');
  }
  if (!hasPermission(membership.role, permission)) {
    throw new HttpError(403, 'FORBIDDEN', `Role ${membership.role} cannot perform ${permission}.`);
  }
  return membership;
}

export async function ustadhIdFor(auth, db, tenantId) {
  const membership = membershipFor(auth, tenantId);
  if (membership?.ustadhId) return membership.ustadhId;
  const row = await db.get(
    'SELECT id FROM ustadhs WHERE madrassa_id = ? AND user_id = ? AND active = 1 LIMIT 1',
    [tenantId, auth.userId],
  );
  return row?.id || null;
}

export async function parentIdFor(auth, db, tenantId) {
  const membership = membershipFor(auth, tenantId);
  if (membership?.parentId) return membership.parentId;
  const row = await db.get(
    'SELECT id FROM parents WHERE madrassa_id = ? AND user_id = ? AND active = 1 LIMIT 1',
    [tenantId, auth.userId],
  );
  return row?.id || null;
}

export async function getStudent(db, tenantId, studentId) {
  return db.get(
    `SELECT id, madrassa_id, parent_id, full_name, parent_guardian_name,
            main_phone, emergency_phone, class_id, quran_level, hifz_level,
            active, created_at, updated_at, version
       FROM students
      WHERE id = ? AND madrassa_id = ? AND deleted_at IS NULL`,
    [studentId, tenantId],
  );
}

export async function getClass(db, tenantId, classId) {
  return db.get(
    `SELECT id, madrassa_id, branch_id, code, name, teacher_id, order_index,
            active, created_at, updated_at, version
       FROM class_groups
      WHERE id = ? AND madrassa_id = ? AND deleted_at IS NULL`,
    [classId, tenantId],
  );
}

export async function canAccessStudent(db, auth, tenantId, studentId) {
  const membership = membershipFor(auth, tenantId);
  if (!membership) return false;
  const student = await getStudent(db, tenantId, studentId);
  if (!student) return false;
  if (membership.role === 'ADMIN' || membership.role === 'HEAD_USTADH') return true;
  if (membership.role === 'USTADH') {
    const ustadhId = membership.ustadhId || await ustadhIdFor(auth, db, tenantId);
    if (!ustadhId) return false;
    const teacher = await db.get(
      'SELECT 1 AS ok FROM class_groups WHERE id = ? AND madrassa_id = ? AND teacher_id = ? LIMIT 1',
      [student.class_id, tenantId, ustadhId],
    );
    return Boolean(teacher);
  }
  if (membership.role === 'PARENT') {
    const parentId = membership.parentId || await parentIdFor(auth, db, tenantId);
    if (!parentId) return false;
    const link = await db.get(
      `SELECT 1 AS ok FROM parent_student_links
        WHERE parent_id = ? AND student_id = ? AND madrassa_id = ? AND status = 'VERIFIED'
        LIMIT 1`,
      [parentId, studentId, tenantId],
    );
    return Boolean(link);
  }
  return false;
}

export async function assertStudentAccess(db, auth, tenantId, studentId) {
  const student = await getStudent(db, tenantId, studentId);
  if (!student) {
    throw new HttpError(404, 'STUDENT_NOT_FOUND', 'Student was not found in this Madrassa.');
  }
  if (!await canAccessStudent(db, auth, tenantId, studentId)) {
    throw new HttpError(403, 'FORBIDDEN', 'You are not authorized for this student.');
  }
  return student;
}

export async function assertClassAccess(db, auth, tenantId, classId) {
  const group = await getClass(db, tenantId, classId);
  if (!group) {
    throw new HttpError(404, 'CLASS_NOT_FOUND', 'Class was not found in this Madrassa.');
  }
  const membership = membershipFor(auth, tenantId);
  if (!membership) throw new HttpError(403, 'FORBIDDEN', 'You are not a member of this Madrassa.');
  if (membership.role === 'ADMIN' || membership.role === 'HEAD_USTADH') return group;
  if (membership.role === 'USTADH') {
    const ustadhId = membership.ustadhId || await ustadhIdFor(auth, db, tenantId);
    if (group.teacher_id !== ustadhId) {
      throw new HttpError(403, 'FORBIDDEN', 'This class is not assigned to you.');
    }
    return group;
  }
  if (membership.role === 'PARENT') {
    const parentId = membership.parentId || await parentIdFor(auth, db, tenantId);
    const link = await db.get(
      `SELECT 1 AS ok
         FROM students s
         JOIN parent_student_links psl
           ON psl.student_id = s.id AND psl.madrassa_id = s.madrassa_id
        WHERE s.class_id = ? AND s.madrassa_id = ?
          AND psl.parent_id = ? AND psl.status = 'VERIFIED'
        LIMIT 1`,
      [classId, tenantId, parentId],
    );
    if (!link) throw new HttpError(403, 'FORBIDDEN', 'This class is not linked to your children.');
    return group;
  }
  throw new HttpError(403, 'FORBIDDEN', 'You are not authorized for this class.');
}

export function studentScopeSql(auth, tenantId, alias = 's') {
  const membership = membershipFor(auth, tenantId);
  if (!membership) return { sql: '0 = 1', args: [] };
  if (membership.role === 'ADMIN' || membership.role === 'HEAD_USTADH') {
    return { sql: '1 = 1', args: [] };
  }
  if (membership.role === 'USTADH') {
    if (!membership.ustadhId) return { sql: '0 = 1', args: [] };
    return {
      sql: `${alias}.class_id IN (SELECT id FROM class_groups WHERE teacher_id = ? AND madrassa_id = ?)`,
      args: [membership.ustadhId, tenantId],
    };
  }
  if (membership.role === 'PARENT') {
    if (!membership.parentId) return { sql: '0 = 1', args: [] };
    return {
      sql: `${alias}.id IN (SELECT student_id FROM parent_student_links WHERE parent_id = ? AND madrassa_id = ? AND status = 'VERIFIED')`,
      args: [membership.parentId, tenantId],
    };
  }
  return { sql: '0 = 1', args: [] };
}

export function classScopeSql(auth, tenantId, alias = 'c') {
  const membership = membershipFor(auth, tenantId);
  if (!membership) return { sql: '0 = 1', args: [] };
  if (membership.role === 'ADMIN' || membership.role === 'HEAD_USTADH') {
    return { sql: '1 = 1', args: [] };
  }
  if (membership.role === 'USTADH') {
    if (!membership.ustadhId) return { sql: '0 = 1', args: [] };
    return { sql: `${alias}.teacher_id = ?`, args: [membership.ustadhId] };
  }
  if (membership.role === 'PARENT') {
    if (!membership.parentId) return { sql: '0 = 1', args: [] };
    return {
      sql: `${alias}.id IN (
        SELECT s.class_id FROM students s
        JOIN parent_student_links psl ON psl.student_id = s.id AND psl.madrassa_id = s.madrassa_id
        WHERE psl.parent_id = ? AND psl.madrassa_id = ? AND psl.status = 'VERIFIED'
      )`,
      args: [membership.parentId, tenantId],
    };
  }
  return { sql: '0 = 1', args: [] };
}

export async function resolveParentForStudent(db, tenantId, studentId, parentId = null) {
  if (parentId) {
    const link = await db.get(
      `SELECT p.id, p.user_id, p.full_name, p.phone
         FROM parent_student_links psl
         JOIN parents p ON p.id = psl.parent_id AND p.madrassa_id = psl.madrassa_id
        WHERE psl.parent_id = ? AND psl.student_id = ? AND psl.madrassa_id = ?
          AND psl.status = 'VERIFIED' AND p.active = 1
        LIMIT 1`,
      [parentId, studentId, tenantId],
    );
    if (!link) {
      throw new HttpError(409, 'PARENT_LINK_REQUIRED', 'The parent is not verified for this student.');
    }
    return link;
  }
  const links = await db.all(
    `SELECT p.id, p.user_id, p.full_name, p.phone
       FROM parent_student_links psl
       JOIN parents p ON p.id = psl.parent_id AND p.madrassa_id = psl.madrassa_id
      WHERE psl.student_id = ? AND psl.madrassa_id = ?
        AND psl.status = 'VERIFIED' AND p.active = 1
      ORDER BY psl.verified_at ASC, p.id ASC
      LIMIT 2`,
    [studentId, tenantId],
  );
  if (links.length === 0) {
    throw new HttpError(409, 'PARENT_LINK_REQUIRED', 'No verified parent is linked to this student.');
  }
  if (links.length > 1 && !parentId) {
    throw new HttpError(409, 'PARENT_SELECTION_REQUIRED', 'More than one verified parent exists; supply parent_id.');
  }
  return links[0];
}

export async function smsConsent(db, tenantId, userId, category) {
  const pref = await db.get(
    `SELECT enabled, consent_at FROM notification_preferences
      WHERE madrassa_id = ? AND user_id = ? AND channel = 'SMS' AND category = ?
      LIMIT 1`,
    [tenantId, userId, category],
  );
  if (pref) {
    return Number(pref.enabled) === 1 && pref.consent_at !== null;
  }
  const consent = await db.get(
    `SELECT action FROM consent_records
      WHERE madrassa_id = ? AND user_id = ? AND channel = 'SMS' AND category = ?
      ORDER BY created_at DESC LIMIT 1`,
    [tenantId, userId, category],
  );
  return consent?.action === 'GRANTED';
}

export async function isOptedOut(db, tenantId, userId, channel, category) {
  const pref = await db.get(
    `SELECT enabled FROM notification_preferences
      WHERE madrassa_id = ? AND user_id = ? AND channel = ? AND category = ?
      LIMIT 1`,
    [tenantId, userId, channel, category],
  );
  return Boolean(pref && Number(pref.enabled) === 0);
}
