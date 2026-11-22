-- EduNoor cloud schema — 0001 identity, institutions and tenancy.
-- Target: Turso/libSQL (SQLite dialect). Timestamps are Unix milliseconds.
-- This migration is additive and idempotent. Never edit after deployment;
-- add a new numbered migration instead.

CREATE TABLE IF NOT EXISTS schema_migrations (
    version     INTEGER PRIMARY KEY,
    name        TEXT NOT NULL,
    checksum    TEXT NOT NULL,
    applied_at  INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    applied_by  TEXT NOT NULL DEFAULT 'turso-cli'
);

CREATE TABLE IF NOT EXISTS users (
    id                 TEXT PRIMARY KEY,
    full_name          TEXT NOT NULL,
    phone              TEXT NOT NULL UNIQUE,
    email              TEXT COLLATE NOCASE UNIQUE,
    status             TEXT NOT NULL DEFAULT 'ACTIVE'
                       CHECK (status IN ('ACTIVE','INACTIVE','LOCKED')),
    is_platform_admin  INTEGER NOT NULL DEFAULT 0
                       CHECK (is_platform_admin IN (0,1)),
    created_at         INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at         INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    CHECK (length(trim(full_name)) > 0),
    CHECK (length(trim(phone)) > 0)
);

CREATE TABLE IF NOT EXISTS user_credentials (
    user_id               TEXT PRIMARY KEY
                          REFERENCES users(id) ON DELETE CASCADE,
    password_hash         TEXT NOT NULL,
    password_salt         TEXT NOT NULL,
    algorithm             TEXT NOT NULL DEFAULT 'PBKDF2_SHA256',
    iterations            INTEGER NOT NULL DEFAULT 210000
                          CHECK (iterations >= 100000),
    must_change_password  INTEGER NOT NULL DEFAULT 0
                          CHECK (must_change_password IN (0,1)),
    failed_attempts       INTEGER NOT NULL DEFAULT 0
                          CHECK (failed_attempts >= 0),
    locked_until          INTEGER,
    password_updated_at   INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    created_at            INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at            INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)
);

CREATE TABLE IF NOT EXISTS madrassas (
    id                   TEXT PRIMARY KEY,
    name                 TEXT NOT NULL,
    type                 TEXT NOT NULL,
    administration_type  TEXT NOT NULL,
    region               TEXT NOT NULL,
    district             TEXT NOT NULL,
    ward                 TEXT NOT NULL,
    area                 TEXT NOT NULL,
    nearby_landmark      TEXT,
    masjid_name          TEXT,
    masjid_location      TEXT,
    head_ustadh_id       TEXT,
    phone                TEXT NOT NULL,
    secondary_phone      TEXT,
    email                TEXT NOT NULL,
    ustadh_count         INTEGER NOT NULL DEFAULT 0 CHECK (ustadh_count >= 0),
    approval_status      TEXT NOT NULL DEFAULT 'DRAFT'
                         CHECK (approval_status IN
                         ('DRAFT','SUBMITTED','UNDER_REVIEW','APPROVED','ACTIVE','REJECTED')),
    rejection_reason     TEXT,
    submitted_at         INTEGER NOT NULL DEFAULT 0,
    approved_at          INTEGER NOT NULL DEFAULT 0,
    created_at           INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at           INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at           INTEGER,
    version              INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    CHECK (length(trim(name)) > 0),
    CHECK (length(trim(phone)) > 0)
);

CREATE TABLE IF NOT EXISTS madrassa_branches (
    id             TEXT PRIMARY KEY,
    madrassa_id    TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    name           TEXT NOT NULL,
    address        TEXT,
    region         TEXT,
    district       TEXT,
    ward           TEXT,
    area           TEXT,
    latitude       REAL,
    longitude      REAL,
    phone          TEXT,
    active         INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at     INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at     INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at     INTEGER,
    version        INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (latitude IS NULL OR (latitude >= -90 AND latitude <= 90)),
    CHECK (longitude IS NULL OR (longitude >= -180 AND longitude <= 180))
);

CREATE TABLE IF NOT EXISTS mosque_affiliations (
    id                TEXT PRIMARY KEY,
    madrassa_id       TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    masjid_name       TEXT NOT NULL,
    masjid_location   TEXT,
    latitude          REAL,
    longitude         REAL,
    verification_status TEXT NOT NULL DEFAULT 'PENDING'
                      CHECK (verification_status IN
                      ('PENDING','VERIFIED','REJECTED','REVOKED')),
    verified_at       INTEGER,
    verified_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at        INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at        INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at        INTEGER,
    version           INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (latitude IS NULL OR (latitude >= -90 AND latitude <= 90)),
    CHECK (longitude IS NULL OR (longitude >= -180 AND longitude <= 180))
);

CREATE TABLE IF NOT EXISTS ustadhs (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    full_name     TEXT NOT NULL,
    phone         TEXT NOT NULL,
    email         TEXT COLLATE NOCASE,
    head_ustadh   INTEGER NOT NULL DEFAULT 0 CHECK (head_ustadh IN (0,1)),
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    UNIQUE (madrassa_id, user_id),
    UNIQUE (madrassa_id, phone),
    CHECK (length(trim(full_name)) > 0),
    CHECK (length(trim(phone)) > 0)
);

CREATE TABLE IF NOT EXISTS parents (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    full_name     TEXT NOT NULL,
    phone         TEXT NOT NULL,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    UNIQUE (madrassa_id, user_id),
    UNIQUE (madrassa_id, phone),
    CHECK (length(trim(full_name)) > 0),
    CHECK (length(trim(phone)) > 0)
);

CREATE TABLE IF NOT EXISTS class_groups (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    branch_id     TEXT,
    code          TEXT,
    name          TEXT NOT NULL,
    teacher_id    TEXT,
    order_index   INTEGER NOT NULL DEFAULT 0,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    UNIQUE (madrassa_id, code),
    FOREIGN KEY (branch_id, madrassa_id)
        REFERENCES madrassa_branches(id, madrassa_id) ON DELETE SET NULL,
    FOREIGN KEY (teacher_id, madrassa_id)
        REFERENCES ustadhs(id, madrassa_id) ON DELETE SET NULL,
    CHECK (length(trim(name)) > 0)
);

CREATE TABLE IF NOT EXISTS students (
    id                    TEXT PRIMARY KEY,
    madrassa_id           TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    parent_id             TEXT,
    full_name             TEXT NOT NULL,
    parent_guardian_name  TEXT NOT NULL,
    main_phone            TEXT NOT NULL,
    emergency_phone       TEXT,
    class_id              TEXT NOT NULL,
    quran_level           TEXT NOT NULL,
    hifz_level            TEXT NOT NULL,
    active                INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at            INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at            INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at            INTEGER,
    version               INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    FOREIGN KEY (parent_id, madrassa_id)
        REFERENCES parents(id, madrassa_id) ON DELETE SET NULL,
    FOREIGN KEY (class_id, madrassa_id)
        REFERENCES class_groups(id, madrassa_id) ON DELETE RESTRICT,
    CHECK (length(trim(full_name)) > 0),
    CHECK (length(trim(main_phone)) > 0)
);

CREATE TABLE IF NOT EXISTS parent_student_links (
    madrassa_id       TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    parent_id         TEXT NOT NULL,
    student_id        TEXT NOT NULL,
    relationship      TEXT NOT NULL DEFAULT 'GUARDIAN'
                      CHECK (relationship IN
                      ('MOTHER','FATHER','GUARDIAN','OTHER')),
    status            TEXT NOT NULL DEFAULT 'VERIFIED'
                      CHECK (status IN ('PENDING','VERIFIED','REVOKED')),
    verified_at       INTEGER,
    verified_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at        INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at        INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    PRIMARY KEY (parent_id, student_id),
    FOREIGN KEY (parent_id, madrassa_id)
        REFERENCES parents(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS madrassa_memberships (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role          TEXT NOT NULL
                  CHECK (role IN ('ADMIN','HEAD_USTADH','USTADH','PARENT','STUDENT')),
    status        TEXT NOT NULL DEFAULT 'ACTIVE'
                  CHECK (status IN ('INVITED','ACTIVE','SUSPENDED','REVOKED')),
    ustadh_id     TEXT,
    parent_id     TEXT,
    verified_at   INTEGER,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    UNIQUE (madrassa_id, user_id, role),
    FOREIGN KEY (ustadh_id, madrassa_id)
        REFERENCES ustadhs(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (parent_id, madrassa_id)
        REFERENCES parents(id, madrassa_id) ON DELETE CASCADE,
    CHECK (role <> 'USTADH' OR ustadh_id IS NOT NULL),
    CHECK (role <> 'HEAD_USTADH' OR ustadh_id IS NOT NULL),
    CHECK (role <> 'PARENT' OR parent_id IS NOT NULL)
);

CREATE TABLE IF NOT EXISTS madrassa_role_permissions (
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    role          TEXT NOT NULL
                  CHECK (role IN ('ADMIN','HEAD_USTADH','USTADH','PARENT','STUDENT')),
    permission    TEXT NOT NULL,
    granted       INTEGER NOT NULL DEFAULT 1 CHECK (granted IN (0,1)),
    updated_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    PRIMARY KEY (madrassa_id, role, permission)
);

CREATE TABLE IF NOT EXISTS auth_sessions (
    id             TEXT PRIMARY KEY,
    user_id        TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id      TEXT,
    issued_at      INTEGER NOT NULL,
    expires_at     INTEGER NOT NULL,
    revoked_at     INTEGER,
    last_seen_at   INTEGER,
    ip_hash        TEXT,
    user_agent_hash TEXT,
    CHECK (expires_at > issued_at)
);

CREATE TABLE IF NOT EXISTS rate_limits (
    key           TEXT PRIMARY KEY,
    window_start  INTEGER NOT NULL,
    count         INTEGER NOT NULL DEFAULT 0 CHECK (count >= 0),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)
);

CREATE INDEX IF NOT EXISTS idx_madrassas_status
    ON madrassas(approval_status, deleted_at);
CREATE INDEX IF NOT EXISTS idx_madrassas_name
    ON madrassas(name);
CREATE INDEX IF NOT EXISTS idx_branches_madrassa
    ON madrassa_branches(madrassa_id, active);
CREATE INDEX IF NOT EXISTS idx_mosques_madrassa
    ON mosque_affiliations(madrassa_id, verification_status);
CREATE INDEX IF NOT EXISTS idx_ustadhs_madrassa
    ON ustadhs(madrassa_id, active);
CREATE INDEX IF NOT EXISTS idx_ustadhs_user
    ON ustadhs(user_id);
CREATE INDEX IF NOT EXISTS idx_parents_madrassa
    ON parents(madrassa_id, active);
CREATE INDEX IF NOT EXISTS idx_parents_user
    ON parents(user_id);
CREATE INDEX IF NOT EXISTS idx_classes_madrassa
    ON class_groups(madrassa_id, active, order_index);
CREATE INDEX IF NOT EXISTS idx_classes_teacher
    ON class_groups(teacher_id, active);
CREATE INDEX IF NOT EXISTS idx_students_madrassa
    ON students(madrassa_id, active, full_name);
CREATE INDEX IF NOT EXISTS idx_students_parent
    ON students(parent_id);
CREATE INDEX IF NOT EXISTS idx_students_class
    ON students(class_id, active);
CREATE INDEX IF NOT EXISTS idx_parent_links_student
    ON parent_student_links(student_id, status);
CREATE INDEX IF NOT EXISTS idx_memberships_user
    ON madrassa_memberships(user_id, status);
CREATE INDEX IF NOT EXISTS idx_memberships_tenant_role
    ON madrassa_memberships(madrassa_id, role, status);
CREATE INDEX IF NOT EXISTS idx_role_permissions_tenant
    ON madrassa_role_permissions(madrassa_id, role, granted);
CREATE INDEX IF NOT EXISTS idx_auth_sessions_user
    ON auth_sessions(user_id, expires_at);
CREATE INDEX IF NOT EXISTS idx_auth_sessions_expiry
    ON auth_sessions(expires_at);

INSERT OR IGNORE INTO schema_migrations (version, name, checksum, applied_by)
VALUES (1, '0001_identity_tenancy', '727020d493d841cbf9471edf45874546e360b5bc3ef4cb6991bfdabcaec55eaf', 'turso-cli');
