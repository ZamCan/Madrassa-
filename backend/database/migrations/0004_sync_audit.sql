-- EduNoor cloud schema — 0004 synchronization, audit and idempotency.
-- The change log is append-only. Client cursors are per device and tenant.

CREATE TABLE IF NOT EXISTS audit_events (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT REFERENCES madrassas(id) ON DELETE SET NULL,
    actor_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    action        TEXT NOT NULL,
    entity_type   TEXT,
    entity_id     TEXT,
    metadata_json TEXT,
    request_id    TEXT,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    CHECK (length(trim(action)) > 0)
);

CREATE TABLE IF NOT EXISTS sync_devices (
    device_id     TEXT NOT NULL,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    platform      TEXT NOT NULL DEFAULT 'ANDROID',
    app_version   TEXT,
    last_seen_at  INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    revoked_at    INTEGER,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    PRIMARY KEY (device_id, madrassa_id)
);

CREATE TABLE IF NOT EXISTS sync_cursors (
    device_id     TEXT NOT NULL,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    cursor        INTEGER NOT NULL DEFAULT 0 CHECK (cursor >= 0),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    PRIMARY KEY (device_id, madrassa_id),
    FOREIGN KEY (device_id, madrassa_id)
        REFERENCES sync_devices(device_id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS sync_changes (
    seq           INTEGER PRIMARY KEY AUTOINCREMENT,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    entity_type   TEXT NOT NULL,
    entity_id     TEXT NOT NULL,
    operation     TEXT NOT NULL CHECK (operation IN ('INSERT','UPDATE','DELETE')),
    version       INTEGER NOT NULL CHECK (version >= 1),
    changed_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    actor_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    payload_json  TEXT,
    UNIQUE (madrassa_id, entity_type, entity_id, version)
);

CREATE TABLE IF NOT EXISTS sync_conflicts (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    device_id     TEXT NOT NULL,
    entity_type   TEXT NOT NULL,
    entity_id     TEXT NOT NULL,
    client_version INTEGER NOT NULL,
    server_version INTEGER NOT NULL,
    resolution    TEXT NOT NULL DEFAULT 'SERVER_WINS'
                  CHECK (resolution IN
                  ('CLIENT_WINS','SERVER_WINS','MERGED','MANUAL','PENDING')),
    resolved_at   INTEGER,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    FOREIGN KEY (device_id, madrassa_id)
        REFERENCES sync_devices(device_id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS idempotency_keys (
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    idempotency_key TEXT NOT NULL,
    endpoint      TEXT NOT NULL,
    request_hash  TEXT NOT NULL,
    user_id       TEXT REFERENCES users(id) ON DELETE SET NULL,
    response_status INTEGER NOT NULL,
    response_body TEXT NOT NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    expires_at    INTEGER NOT NULL,
    PRIMARY KEY (madrassa_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_audit_tenant_time
    ON audit_events(madrassa_id, created_at);
CREATE INDEX IF NOT EXISTS idx_audit_actor
    ON audit_events(actor_user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_sync_devices_user
    ON sync_devices(user_id, last_seen_at);
CREATE INDEX IF NOT EXISTS idx_sync_changes_tenant_seq
    ON sync_changes(madrassa_id, seq);
CREATE INDEX IF NOT EXISTS idx_sync_changes_entity
    ON sync_changes(madrassa_id, entity_type, entity_id);
CREATE INDEX IF NOT EXISTS idx_sync_conflicts_tenant
    ON sync_conflicts(madrassa_id, created_at);
CREATE INDEX IF NOT EXISTS idx_idempotency_expiry
    ON idempotency_keys(expires_at);

INSERT OR IGNORE INTO schema_migrations (version, name, checksum, applied_by)
VALUES (4, '0004_sync_audit', 'a83454df1ed984be8e60d10c13b0c7e014b8701f4f3d7d4a7458debb9d9f7509', 'turso-cli');
