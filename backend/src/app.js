import {
  authenticate,
  brevoWebhook,
  createClass,
  createInstitution,
  createMembership,
  createMessage,
  createParentLink,
  createStudent,
  createTopupIntent,
  deleteParentLink,
  enrollStudent,
  getInstitution,
  getStudentHandler,
  health,
  keltapWebhook,
  listAttendance,
  listAudit,
  listClasses,
  listHifzEvaluations,
  listInstitutions,
  listMemberships,
  listMessages,
  listParentLinks,
  listPreferences,
  listProgress,
  listStudents,
  login,
  logout,
  me,
  patchInstitution,
  patchMembership,
  patchStudent,
  putPreferences,
  recordAttendance,
  recordHifzEvaluation,
  recordProgress,
  replyToMessage,
  smsBalance,
  smsLedger,
  syncPull,
  syncPush,
} from './handlers.js';
import { createDatabase } from './db.js';
import { errorResponse, HttpError, json, requestIdOf } from './util.js';

/**
 * Route table for the EduNoor Worker API.
 *
 * Path parameters are decoded and passed to handlers by name. Every route
 * except health, login and provider webhooks requires a bearer session.
 * Tenant authorization is enforced inside the handlers, never by the router.
 */
const ROUTES = [
  { method: 'GET', pattern: /^\/health$/, handler: health, auth: false },
  { method: 'GET', pattern: /^\/v1\/health$/, handler: health, auth: false },
  { method: 'POST', pattern: /^\/v1\/auth\/login$/, handler: login, auth: false },
  { method: 'POST', pattern: /^\/v1\/auth\/logout$/, handler: logout, auth: true },
  { method: 'GET', pattern: /^\/v1\/auth\/me$/, handler: me, auth: true },

  { method: 'GET', pattern: /^\/v1\/institutions$/, handler: listInstitutions, auth: true },
  { method: 'POST', pattern: /^\/v1\/institutions$/, handler: createInstitution, auth: true },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)$/, handler: getInstitution, auth: true, params: ['tenantId'] },
  { method: 'PATCH', pattern: /^\/v1\/institutions\/([^/]+)$/, handler: patchInstitution, auth: true, params: ['tenantId'] },

  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/memberships$/, handler: listMemberships, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/memberships$/, handler: createMembership, auth: true, params: ['tenantId'] },
  { method: 'PATCH', pattern: /^\/v1\/institutions\/([^/]+)\/memberships\/([^/]+)$/, handler: patchMembership, auth: true, params: ['tenantId', 'membershipId'] },

  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/parent-links$/, handler: listParentLinks, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/parent-links$/, handler: createParentLink, auth: true, params: ['tenantId'] },
  { method: 'DELETE', pattern: /^\/v1\/institutions\/([^/]+)\/parent-links$/, handler: deleteParentLink, auth: true, params: ['tenantId'] },

  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/students$/, handler: listStudents, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/students$/, handler: createStudent, auth: true, params: ['tenantId'] },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/students\/([^/]+)$/, handler: getStudentHandler, auth: true, params: ['tenantId', 'studentId'] },
  { method: 'PATCH', pattern: /^\/v1\/institutions\/([^/]+)\/students\/([^/]+)$/, handler: patchStudent, auth: true, params: ['tenantId', 'studentId'] },

  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/classes$/, handler: listClasses, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/classes$/, handler: createClass, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/classes\/([^/]+)\/enrollments$/, handler: enrollStudent, auth: true, params: ['tenantId', 'classId'] },

  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/attendance$/, handler: recordAttendance, auth: true, params: ['tenantId'] },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/attendance$/, handler: listAttendance, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/progress$/, handler: recordProgress, auth: true, params: ['tenantId'] },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/progress$/, handler: listProgress, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/hifz$/, handler: recordHifzEvaluation, auth: true, params: ['tenantId'] },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/hifz$/, handler: listHifzEvaluations, auth: true, params: ['tenantId'] },

  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/messages$/, handler: createMessage, auth: true, params: ['tenantId'] },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/messages$/, handler: listMessages, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/messages\/([^/]+)\/replies$/, handler: replyToMessage, auth: true, params: ['tenantId', 'messageId'] },

  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/preferences$/, handler: listPreferences, auth: true, params: ['tenantId'] },
  { method: 'PUT', pattern: /^\/v1\/institutions\/([^/]+)\/preferences$/, handler: putPreferences, auth: true, params: ['tenantId'] },

  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/sms\/balance$/, handler: smsBalance, auth: true, params: ['tenantId'] },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/sms\/ledger$/, handler: smsLedger, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/sms\/topups$/, handler: createTopupIntent, auth: true, params: ['tenantId'] },

  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/sync\/pull$/, handler: syncPull, auth: true, params: ['tenantId'] },
  { method: 'POST', pattern: /^\/v1\/institutions\/([^/]+)\/sync\/push$/, handler: syncPush, auth: true, params: ['tenantId'] },
  { method: 'GET', pattern: /^\/v1\/institutions\/([^/]+)\/audit$/, handler: listAudit, auth: true, params: ['tenantId'] },

  { method: 'POST', pattern: /^\/v1\/webhooks\/keltap$/, handler: keltapWebhook, auth: false },
  { method: 'POST', pattern: /^\/v1\/webhooks\/brevo$/, handler: brevoWebhook, auth: false },
];

function normalizePath(pathname) {
  if (pathname.length > 1 && pathname.endsWith('/')) return pathname.slice(0, -1);
  return pathname;
}

function matchRoute(method, pathname) {
  let pathMatched = false;
  for (const route of ROUTES) {
    const match = route.pattern.exec(pathname);
    if (!match) continue;
    pathMatched = true;
    if (route.method !== method) continue;
    const params = {};
    (route.params || []).forEach((name, index) => {
      params[name] = decodeURIComponent(match[index + 1]);
    });
    return { route, params };
  }
  if (pathMatched) {
    throw new HttpError(405, 'METHOD_NOT_ALLOWED', 'This method is not allowed for the requested path.');
  }
  throw new HttpError(404, 'NOT_FOUND', 'The requested endpoint does not exist.');
}

function withHeaders(response, requestId) {
  const headers = new Headers(response.headers);
  headers.set('x-request-id', requestId);
  headers.set('referrer-policy', 'no-referrer');
  headers.set('x-frame-options', 'DENY');
  headers.set('permissions-policy', 'camera=(), microphone=(), geolocation=()');
  return new Response(response.body, { status: response.status, headers });
}

export async function handleRequest(request, env, _ctx = null, options = {}) {
  const requestId = requestIdOf(request);
  let db = null;
  try {
    const url = new URL(request.url);
    const pathname = normalizePath(url.pathname);
    const { route, params } = matchRoute(request.method.toUpperCase(), pathname);

    // Tests may inject a disposable database; production always creates the
    // official libSQL client from TURSO_DATABASE_URL and TURSO_AUTH_TOKEN.
    db = options.db || createDatabase(env);

    let auth = null;
    if (route.auth) {
      auth = await authenticate({ request, db, env });
    }

    const response = await route.handler({
      request,
      db,
      env,
      auth,
      requestId,
      url,
      ...params,
    });
    if (!response || typeof response.status !== 'number') {
      throw new Error(`Handler ${route.handler.name} returned an invalid response.`);
    }
    return withHeaders(json(response.body, response.status), requestId);
  } catch (error) {
    return withHeaders(errorResponse(error, requestId), requestId);
  }
}

export { ROUTES };
