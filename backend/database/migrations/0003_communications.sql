-- EduNoor cloud schema — 0003 parent/institution communications and SMS ledger.
-- Brevo is staff/admin email only. Keltap is the planned SMS provider.
-- Provider credentials and webhook secrets live only in Worker secrets.

CREATE TABLE IF NOT EXISTS message_threads (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    parent_id     TEXT NOT NULL,
    subject       TEXT,
    status        TEXT NOT NULL DEFAULT 'OPEN'
                  CHECK (status IN ('OPEN','CLOSED','ARCHIVED')),
    created_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    last_message_at INTEGER,
    UNIQUE (id, madrassa_id),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (parent_id, madrassa_id)
        REFERENCES parents(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS messages (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    thread_id     TEXT NOT NULL,
    sender_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    sender_role   TEXT NOT NULL
                  CHECK (sender_role IN ('ADMIN','HEAD_USTADH','USTADH','PARENT','SYSTEM')),
    channel       TEXT NOT NULL
                  CHECK (channel IN ('IN_APP','SMS','EMAIL')),
    category      TEXT NOT NULL DEFAULT 'OPERATIONAL'
                  CHECK (category IN
                  ('OPERATIONAL','ACADEMIC','FINANCE','ANNOUNCEMENT','MARKETING')),
    template_key  TEXT,
    body          TEXT NOT NULL,
    status        TEXT NOT NULL DEFAULT 'QUEUED'
                  CHECK (status IN
                  ('DRAFT','QUEUED','SENT','DELIVERED','PARTIAL','FAILED','BLOCKED')),
    idempotency_key TEXT NOT NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    sent_at       INTEGER,
    UNIQUE (madrassa_id, idempotency_key),
    UNIQUE (id, madrassa_id),
    FOREIGN KEY (thread_id, madrassa_id)
        REFERENCES message_threads(id, madrassa_id) ON DELETE CASCADE,
    CHECK (length(trim(body)) > 0),
    CHECK (length(trim(idempotency_key)) > 0)
);

CREATE TABLE IF NOT EXISTS message_recipients (
    id                 TEXT PRIMARY KEY,
    madrassa_id        TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    message_id         TEXT NOT NULL,
    recipient_user_id  TEXT REFERENCES users(id) ON DELETE SET NULL,
    recipient_parent_id TEXT,
    recipient_student_id TEXT,
    channel            TEXT NOT NULL
                       CHECK (channel IN ('IN_APP','SMS','EMAIL')),
    phone_masked       TEXT,
    delivery_status    TEXT NOT NULL DEFAULT 'QUEUED'
                       CHECK (delivery_status IN
                       ('QUEUED','SENDING','SENT','DELIVERED','FAILED','BLOCKED','OPTED_OUT')),
    provider_message_id TEXT,
    error_code         TEXT,
    queued_at          INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    sent_at            INTEGER,
    delivered_at       INTEGER,
    UNIQUE (message_id, recipient_user_id, channel),
    UNIQUE (id, madrassa_id),
    FOREIGN KEY (message_id, madrassa_id)
        REFERENCES messages(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (recipient_parent_id, madrassa_id)
        REFERENCES parents(id, madrassa_id) ON DELETE SET NULL,
    FOREIGN KEY (recipient_student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE SET NULL,
    CHECK (recipient_user_id IS NOT NULL
           OR recipient_parent_id IS NOT NULL)
);

CREATE TABLE IF NOT EXISTS notification_preferences (
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    channel       TEXT NOT NULL
                  CHECK (channel IN ('IN_APP','SMS','EMAIL')),
    category      TEXT NOT NULL
                  CHECK (category IN
                  ('OPERATIONAL','ACADEMIC','FINANCE','ANNOUNCEMENT','MARKETING')),
    enabled       INTEGER NOT NULL DEFAULT 1 CHECK (enabled IN (0,1)),
    consent_at    INTEGER,
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    PRIMARY KEY (madrassa_id, user_id, channel, category)
);

CREATE TABLE IF NOT EXISTS consent_records (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    channel       TEXT NOT NULL
                  CHECK (channel IN ('IN_APP','SMS','EMAIL')),
    category      TEXT NOT NULL
                  CHECK (category IN
                  ('OPERATIONAL','ACADEMIC','FINANCE','ANNOUNCEMENT','MARKETING')),
    action        TEXT NOT NULL CHECK (action IN ('GRANTED','WITHDRAWN')),
    policy_version TEXT NOT NULL,
    source        TEXT NOT NULL DEFAULT 'APP',
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)
);

CREATE TABLE IF NOT EXISTS sms_wallets (
    madrassa_id   TEXT PRIMARY KEY REFERENCES madrassas(id) ON DELETE CASCADE,
    balance_units INTEGER NOT NULL DEFAULT 0 CHECK (balance_units >= 0),
    currency      TEXT NOT NULL DEFAULT 'TZS',
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1)
);

CREATE TABLE IF NOT EXISTS sms_ledger (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES sms_wallets(madrassa_id) ON DELETE RESTRICT,
    message_id    TEXT,
    delta_units   INTEGER NOT NULL CHECK (delta_units <> 0),
    kind          TEXT NOT NULL
                  CHECK (kind IN ('TOPUP','SEND','REFUND','ADJUSTMENT')),
    external_reference TEXT,
    idempotency_key TEXT NOT NULL,
    balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
    created_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    UNIQUE (madrassa_id, idempotency_key),
    FOREIGN KEY (message_id, madrassa_id)
        REFERENCES messages(id, madrassa_id) ON DELETE SET NULL
);

CREATE TABLE IF NOT EXISTS sms_topup_intents (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES sms_wallets(madrassa_id) ON DELETE RESTRICT,
    amount_units  INTEGER NOT NULL CHECK (amount_units > 0),
    currency      TEXT NOT NULL DEFAULT 'TZS',
    status        TEXT NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING','CONFIRMED','FAILED','CANCELLED')),
    provider      TEXT,
    provider_reference TEXT,
    idempotency_key TEXT NOT NULL,
    created_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    confirmed_at  INTEGER,
    UNIQUE (madrassa_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS provider_events (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT REFERENCES madrassas(id) ON DELETE SET NULL,
    provider      TEXT NOT NULL CHECK (provider IN ('KELTAP','BREVO')),
    event_key     TEXT NOT NULL,
    event_type    TEXT,
    payload_hash  TEXT NOT NULL,
    status        TEXT NOT NULL DEFAULT 'RECEIVED'
                  CHECK (status IN ('RECEIVED','PROCESSED','IGNORED','FAILED')),
    received_at   INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    processed_at  INTEGER,
    UNIQUE (provider, event_key)
);

CREATE TABLE IF NOT EXISTS institution_sender_settings (
    madrassa_id   TEXT PRIMARY KEY REFERENCES madrassas(id) ON DELETE CASCADE,
    sms_sender_id TEXT,
    email_from_name TEXT,
    email_from_address TEXT,
    reply_to      TEXT,
    status        TEXT NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING','VERIFIED','DISABLED')),
    updated_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)
);

CREATE TABLE IF NOT EXISTS message_delivery_jobs (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    message_id    TEXT NOT NULL,
    recipient_id  TEXT NOT NULL,
    channel       TEXT NOT NULL
                  CHECK (channel IN ('IN_APP','SMS','EMAIL')),
    status        TEXT NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN
                  ('PENDING','SENDING','SENT','DELIVERED','FAILED','BLOCKED','DEAD_LETTER')),
    attempts      INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    last_error    TEXT,
    provider      TEXT,
    provider_message_id TEXT,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    UNIQUE (message_id, recipient_id, channel),
    FOREIGN KEY (message_id, madrassa_id)
        REFERENCES messages(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (recipient_id, madrassa_id)
        REFERENCES message_recipients(id, madrassa_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_threads_parent
    ON message_threads(parent_id, last_message_at);
CREATE INDEX IF NOT EXISTS idx_threads_student
    ON message_threads(student_id, last_message_at);
CREATE INDEX IF NOT EXISTS idx_messages_thread
    ON messages(thread_id, created_at);
CREATE INDEX IF NOT EXISTS idx_messages_status
    ON messages(madrassa_id, status, created_at);
CREATE INDEX IF NOT EXISTS idx_recipients_message
    ON message_recipients(message_id, delivery_status);
CREATE INDEX IF NOT EXISTS idx_recipients_parent
    ON message_recipients(recipient_parent_id, channel);
CREATE INDEX IF NOT EXISTS idx_preferences_user
    ON notification_preferences(user_id, channel, category);
CREATE INDEX IF NOT EXISTS idx_consent_user
    ON consent_records(madrassa_id, user_id, channel, created_at);
CREATE INDEX IF NOT EXISTS idx_ledger_wallet
    ON sms_ledger(madrassa_id, created_at);
CREATE INDEX IF NOT EXISTS idx_topups_wallet
    ON sms_topup_intents(madrassa_id, status, created_at);
CREATE INDEX IF NOT EXISTS idx_provider_events_status
    ON provider_events(provider, status, received_at);
CREATE INDEX IF NOT EXISTS idx_delivery_jobs_due
    ON message_delivery_jobs(status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_delivery_jobs_tenant
    ON message_delivery_jobs(madrassa_id, status);

INSERT OR IGNORE INTO schema_migrations (version, name, checksum, applied_by)
VALUES (3, '0003_communications', 'c95b6c3f7b7f56540f4c42c285b45fabfaf5207d880f967c34c8e34149fc8314', 'turso-cli');
