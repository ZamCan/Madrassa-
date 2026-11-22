import { createClient } from '@libsql/client/web';
import { HttpError } from './util.js';

/**
 * Thin database facade used by the Worker and by tests.
 * Production uses the official libSQL web client against Turso.
 * Tests inject a node:sqlite adapter with the same shape.
 */
export class Database {
  constructor(client) {
    this.client = client;
  }

  async execute(sql, args = []) {
    return this.client.execute({ sql, args });
  }

  async all(sql, args = []) {
    const result = await this.execute(sql, args);
    return result.rows || [];
  }

  async get(sql, args = []) {
    const rows = await this.all(sql, args);
    return rows[0] || null;
  }

  async run(sql, args = []) {
    const result = await this.execute(sql, args);
    return {
      changes: Number(result.rowsAffected || 0),
      lastInsertRowid: result.lastInsertRowid === undefined || result.lastInsertRowid === null
        ? null
        : String(result.lastInsertRowid),
      rows: result.rows || [],
    };
  }

  /**
   * Atomic write batch. libSQL wraps a write batch in a transaction.
   * Every statement is parameterized; callers must never interpolate data.
   */
  async batch(statements, mode = 'write') {
    if (!Array.isArray(statements) || statements.length === 0) return [];
    return this.client.batch(
      statements.map((statement) => ({
        sql: statement.sql,
        args: statement.args || [],
      })),
      mode,
    );
  }
}

export function createDatabase(env) {
  const url = env?.TURSO_DATABASE_URL;
  const token = env?.TURSO_AUTH_TOKEN;
  if (typeof url !== 'string' || !url.startsWith('libsql://')) {
    throw new HttpError(503, 'DATABASE_NOT_CONFIGURED', 'TURSO_DATABASE_URL is not configured.');
  }
  if (typeof token !== 'string' || token.length < 20) {
    throw new HttpError(503, 'DATABASE_NOT_CONFIGURED', 'TURSO_AUTH_TOKEN is not configured.');
  }
  const client = createClient({ url, authToken: token });
  return new Database(client);
}
