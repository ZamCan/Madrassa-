-- EduNoor cloud schema — 0002 academic core, examinations and Qur'an/Hifz.
-- Additive and idempotent. Global (non-tenant) programme/course content may
-- have a NULL madrassa_id; every learner-owned record is tenant-scoped.

CREATE TABLE IF NOT EXISTS programmes (
    id                 TEXT PRIMARY KEY,
    madrassa_id        TEXT REFERENCES madrassas(id) ON DELETE CASCADE,
    name               TEXT NOT NULL,
    category           TEXT,
    default_programme  INTEGER NOT NULL DEFAULT 0
                       CHECK (default_programme IN (0,1)),
    active             INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at         INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at         INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at         INTEGER,
    version            INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (length(trim(name)) > 0)
);

CREATE TABLE IF NOT EXISTS courses (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT REFERENCES madrassas(id) ON DELETE CASCADE,
    programme_id  TEXT NOT NULL REFERENCES programmes(id) ON DELETE RESTRICT,
    name          TEXT NOT NULL,
    level_number  INTEGER NOT NULL DEFAULT 0 CHECK (level_number >= 0),
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (length(trim(name)) > 0)
);

CREATE TABLE IF NOT EXISTS academic_units (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT REFERENCES madrassas(id) ON DELETE CASCADE,
    course_id     TEXT NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    name          TEXT NOT NULL,
    order_index   INTEGER NOT NULL DEFAULT 0,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (length(trim(name)) > 0)
);

CREATE TABLE IF NOT EXISTS lessons (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT REFERENCES madrassas(id) ON DELETE CASCADE,
    unit_id       TEXT NOT NULL REFERENCES academic_units(id) ON DELETE CASCADE,
    name          TEXT NOT NULL,
    content_type  TEXT NOT NULL,
    order_index   INTEGER NOT NULL DEFAULT 0,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (length(trim(name)) > 0),
    CHECK (length(trim(content_type)) > 0)
);

CREATE TABLE IF NOT EXISTS learning_materials (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT REFERENCES madrassas(id) ON DELETE CASCADE,
    programme_id  TEXT NOT NULL REFERENCES programmes(id) ON DELETE CASCADE,
    title         TEXT NOT NULL,
    author        TEXT,
    type          TEXT NOT NULL,
    content       TEXT NOT NULL,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    CHECK (length(trim(title)) > 0),
    CHECK (length(trim(type)) > 0)
);

CREATE TABLE IF NOT EXISTS assignments (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT REFERENCES madrassas(id) ON DELETE CASCADE,
    programme_id  TEXT NOT NULL REFERENCES programmes(id) ON DELETE CASCADE,
    course_id     TEXT REFERENCES courses(id) ON DELETE SET NULL,
    unit_id       TEXT REFERENCES academic_units(id) ON DELETE SET NULL,
    lesson_id     TEXT REFERENCES lessons(id) ON DELETE SET NULL,
    title         TEXT NOT NULL,
    description   TEXT,
    max_points    REAL NOT NULL DEFAULT 100 CHECK (max_points > 0),
    due_date      INTEGER NOT NULL DEFAULT 0,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (length(trim(title)) > 0)
);

CREATE TABLE IF NOT EXISTS assessments (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    assignment_id TEXT NOT NULL REFERENCES assignments(id) ON DELETE RESTRICT,
    programme_id  TEXT REFERENCES programmes(id) ON DELETE SET NULL,
    score         REAL NOT NULL CHECK (score >= 0),
    feedback      TEXT,
    status        TEXT NOT NULL
                  CHECK (status IN
                  ('NOT_STARTED','STARTED','IN_PROGRESS','COMPLETED','REVIEWING','NEEDS_REVIEW')),
    recorded_at   INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    recorded_by   TEXT,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS learning_progress (
    id                  TEXT PRIMARY KEY,
    madrassa_id         TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id          TEXT NOT NULL,
    lesson_id           TEXT NOT NULL REFERENCES lessons(id) ON DELETE CASCADE,
    status              TEXT NOT NULL
                        CHECK (status IN
                        ('NOT_STARTED','STARTED','IN_PROGRESS','COMPLETED','REVIEWING','NEEDS_REVIEW')),
    verified_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    verified_at         INTEGER,
    updated_at          INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version             INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (student_id, lesson_id),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS attendance (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    class_id      TEXT NOT NULL,
    date          TEXT NOT NULL,
    status        TEXT NOT NULL
                  CHECK (status IN ('PRESENT','ABSENT','LATE','EXCUSED')),
    note          TEXT,
    recorded_by   TEXT,
    recorded_at   INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (madrassa_id, student_id, class_id, date),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (class_id, madrassa_id)
        REFERENCES class_groups(id, madrassa_id) ON DELETE RESTRICT,
    CHECK (date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]')
);

CREATE TABLE IF NOT EXISTS fees (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    type          TEXT NOT NULL,
    amount        REAL NOT NULL CHECK (amount >= 0),
    currency      TEXT NOT NULL DEFAULT 'TZS',
    deadline      TEXT,
    status        TEXT NOT NULL DEFAULT 'UNPAID'
                  CHECK (status IN
                  ('UNPAID','PENDING','CONFIRMED','PAID','OVERDUE','CANCELLED','LOCKED')),
    submitted_at  INTEGER NOT NULL DEFAULT 0,
    confirmed_at  INTEGER NOT NULL DEFAULT 0,
    locked_at     INTEGER NOT NULL DEFAULT 0,
    submitted_by  TEXT,
    confirmed_by  TEXT,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE,
    CHECK (length(trim(type)) > 0)
);

CREATE TABLE IF NOT EXISTS examinations (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    programme_id  TEXT REFERENCES programmes(id) ON DELETE SET NULL,
    course_id     TEXT REFERENCES courses(id) ON DELETE SET NULL,
    title         TEXT NOT NULL,
    scheduled_at  INTEGER NOT NULL DEFAULT 0,
    max_points    REAL NOT NULL DEFAULT 100 CHECK (max_points > 0),
    published     INTEGER NOT NULL DEFAULT 0 CHECK (published IN (0,1)),
    created_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (length(trim(title)) > 0)
);

CREATE TABLE IF NOT EXISTS examination_results (
    id             TEXT PRIMARY KEY,
    madrassa_id    TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    examination_id TEXT NOT NULL,
    student_id     TEXT NOT NULL,
    score          REAL NOT NULL CHECK (score >= 0),
    grade          TEXT,
    remarks        TEXT,
    recorded_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    recorded_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at     INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version        INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (examination_id, student_id),
    FOREIGN KEY (examination_id, madrassa_id)
        REFERENCES examinations(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS student_programmes (
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    programme_id  TEXT NOT NULL REFERENCES programmes(id) ON DELETE CASCADE,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    PRIMARY KEY (student_id, programme_id),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS student_groups (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    name          TEXT NOT NULL,
    description   TEXT,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    CHECK (length(trim(name)) > 0)
);

CREATE TABLE IF NOT EXISTS student_group_members (
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    group_id      TEXT NOT NULL,
    student_id    TEXT NOT NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    PRIMARY KEY (group_id, student_id),
    FOREIGN KEY (group_id, madrassa_id)
        REFERENCES student_groups(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS class_schedules (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    class_id      TEXT NOT NULL,
    weekday       INTEGER NOT NULL CHECK (weekday BETWEEN 0 AND 6),
    start_time    TEXT NOT NULL,
    end_time      TEXT NOT NULL,
    room          TEXT,
    effective_from TEXT,
    effective_to   TEXT,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    FOREIGN KEY (class_id, madrassa_id)
        REFERENCES class_groups(id, madrassa_id) ON DELETE CASCADE,
    CHECK (start_time GLOB '[0-9][0-9]:[0-9][0-9]'),
    CHECK (end_time GLOB '[0-9][0-9]:[0-9][0-9]')
);

CREATE TABLE IF NOT EXISTS student_class_history (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    class_id      TEXT NOT NULL,
    started_at    INTEGER NOT NULL,
    ended_at      INTEGER,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (class_id, madrassa_id)
        REFERENCES class_groups(id, madrassa_id) ON DELETE RESTRICT,
    CHECK (ended_at IS NULL OR ended_at >= started_at)
);

CREATE TABLE IF NOT EXISTS content_shares (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    content_type  TEXT NOT NULL
                  CHECK (content_type IN ('LESSON','MATERIAL','ASSIGNMENT')),
    content_id    TEXT NOT NULL,
    scope         TEXT NOT NULL
                  CHECK (scope IN ('MADRASSA','STUDENT','GROUP')),
    target_id     TEXT,
    created_by    TEXT,
    active        INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    CHECK (scope = 'MADRASSA' OR target_id IS NOT NULL)
);

-- Structural Qur'an reference metadata only. No Qur'an text or audio is
-- stored in Turso. Rows are populated only from a provenance-verified source.
CREATE TABLE IF NOT EXISTS quran_surah_metadata (
    surah_number          INTEGER PRIMARY KEY CHECK (surah_number BETWEEN 1 AND 114),
    name_arabic           TEXT,
    name_transliteration  TEXT,
    ayah_count            INTEGER CHECK (ayah_count IS NULL OR ayah_count > 0),
    revelation_place      TEXT CHECK (revelation_place IS NULL OR revelation_place IN ('MAKKAH','MADINAH')),
    provenance_source     TEXT,
    provenance_checksum   TEXT,
    verified_at           INTEGER
);

CREATE TABLE IF NOT EXISTS hifz_targets (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    surah_number  INTEGER NOT NULL CHECK (surah_number BETWEEN 1 AND 114),
    ayah_start    INTEGER NOT NULL CHECK (ayah_start >= 1),
    ayah_end      INTEGER NOT NULL CHECK (ayah_end >= ayah_start),
    target_type   TEXT NOT NULL DEFAULT 'MEMORIZATION'
                  CHECK (target_type IN ('MEMORIZATION','REVISION')),
    due_date      TEXT,
    status        TEXT NOT NULL DEFAULT 'ACTIVE'
                  CHECK (status IN ('ACTIVE','COMPLETED','CANCELLED')),
    assigned_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    deleted_at    INTEGER,
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    UNIQUE (student_id, surah_number, ayah_start, ayah_end, target_type),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS hifz_evaluations (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    target_id     TEXT,
    surah_number  INTEGER NOT NULL CHECK (surah_number BETWEEN 1 AND 114),
    ayah_start    INTEGER NOT NULL CHECK (ayah_start >= 1),
    ayah_end      INTEGER NOT NULL CHECK (ayah_end >= ayah_start),
    grade         TEXT NOT NULL,
    memorization_score INTEGER CHECK (memorization_score BETWEEN 0 AND 100),
    tajweed_score      INTEGER CHECK (tajweed_score BETWEEN 0 AND 100),
    fluency_score      INTEGER CHECK (fluency_score BETWEEN 0 AND 100),
    notes         TEXT,
    evaluated_by_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    evaluated_at  INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    verified      INTEGER NOT NULL DEFAULT 1 CHECK (verified IN (0,1)),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (id, madrassa_id),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (target_id, madrassa_id)
        REFERENCES hifz_targets(id, madrassa_id) ON DELETE SET NULL,
    CHECK (length(trim(grade)) > 0)
);

CREATE TABLE IF NOT EXISTS revision_schedules (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    hifz_target_id TEXT,
    due_date      TEXT NOT NULL,
    status        TEXT NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING','COMPLETED','MISSED')),
    completed_at  INTEGER,
    created_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    version       INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1),
    UNIQUE (hifz_target_id, due_date),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE,
    FOREIGN KEY (hifz_target_id, madrassa_id)
        REFERENCES hifz_targets(id, madrassa_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS learning_milestones (
    id            TEXT PRIMARY KEY,
    madrassa_id   TEXT NOT NULL REFERENCES madrassas(id) ON DELETE CASCADE,
    student_id    TEXT NOT NULL,
    milestone_type TEXT NOT NULL,
    title         TEXT NOT NULL,
    achieved_at   INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    verified_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000),
    FOREIGN KEY (student_id, madrassa_id)
        REFERENCES students(id, madrassa_id) ON DELETE CASCADE,
    CHECK (length(trim(title)) > 0)
);

CREATE INDEX IF NOT EXISTS idx_programmes_madrassa
    ON programmes(madrassa_id, active, deleted_at);
CREATE INDEX IF NOT EXISTS idx_courses_programme
    ON courses(programme_id, active);
CREATE INDEX IF NOT EXISTS idx_courses_madrassa
    ON courses(madrassa_id, active);
CREATE INDEX IF NOT EXISTS idx_units_course
    ON academic_units(course_id, order_index);
CREATE INDEX IF NOT EXISTS idx_lessons_unit
    ON lessons(unit_id, order_index);
CREATE INDEX IF NOT EXISTS idx_materials_programme
    ON learning_materials(programme_id, active);
CREATE INDEX IF NOT EXISTS idx_assignments_programme
    ON assignments(programme_id, due_date);
CREATE INDEX IF NOT EXISTS idx_assessments_student
    ON assessments(student_id, recorded_at);
CREATE INDEX IF NOT EXISTS idx_assessments_assignment
    ON assessments(assignment_id);
CREATE INDEX IF NOT EXISTS idx_progress_student
    ON learning_progress(student_id, updated_at);
CREATE INDEX IF NOT EXISTS idx_progress_lesson
    ON learning_progress(lesson_id);
CREATE INDEX IF NOT EXISTS idx_attendance_student
    ON attendance(student_id, date);
CREATE INDEX IF NOT EXISTS idx_attendance_class_date
    ON attendance(class_id, date);
CREATE INDEX IF NOT EXISTS idx_fees_student
    ON fees(student_id, status);
CREATE INDEX IF NOT EXISTS idx_fees_madrassa
    ON fees(madrassa_id, status, deadline);
CREATE INDEX IF NOT EXISTS idx_exams_madrassa
    ON examinations(madrassa_id, scheduled_at);
CREATE INDEX IF NOT EXISTS idx_exam_results_student
    ON examination_results(student_id, recorded_at);
CREATE INDEX IF NOT EXISTS idx_student_programmes_programme
    ON student_programmes(programme_id);
CREATE INDEX IF NOT EXISTS idx_student_groups_madrassa
    ON student_groups(madrassa_id, active);
CREATE INDEX IF NOT EXISTS idx_group_members_student
    ON student_group_members(student_id);
CREATE INDEX IF NOT EXISTS idx_class_schedules_class
    ON class_schedules(class_id, weekday, start_time);
CREATE INDEX IF NOT EXISTS idx_class_history_student
    ON student_class_history(student_id, started_at);
CREATE INDEX IF NOT EXISTS idx_content_shares_content
    ON content_shares(content_type, content_id);
CREATE INDEX IF NOT EXISTS idx_content_shares_target
    ON content_shares(madrassa_id, scope, target_id);
CREATE INDEX IF NOT EXISTS idx_hifz_targets_student
    ON hifz_targets(student_id, status, due_date);
CREATE INDEX IF NOT EXISTS idx_hifz_evaluations_student
    ON hifz_evaluations(student_id, evaluated_at);
CREATE INDEX IF NOT EXISTS idx_revision_due
    ON revision_schedules(madrassa_id, status, due_date);
CREATE INDEX IF NOT EXISTS idx_milestones_student
    ON learning_milestones(student_id, achieved_at);

INSERT OR IGNORE INTO schema_migrations (version, name, checksum, applied_by)
VALUES (2, '0002_academic_quran', '21a5cfbd2c2d7b976709d62e7f3592dea0ab5bd685b01052c0b1d2f9ef8906a1', 'turso-cli');
