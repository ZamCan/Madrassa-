-- Private server-side store. D1 is never accessed directly from the Android APK.
CREATE TABLE IF NOT EXISTS school_service_rows (
  id TEXT PRIMARY KEY NOT NULL,
  kind TEXT NOT NULL,
  tenant TEXT NOT NULL,
  owner TEXT NOT NULL,
  payload TEXT NOT NULL CHECK (json_valid(payload)),
  revision INTEGER NOT NULL CHECK (revision >= 0),
  expires INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS service_kind_created ON school_service_rows(kind, created_at, id);
CREATE INDEX IF NOT EXISTS service_kind_owner ON school_service_rows(kind, owner, created_at, id);
CREATE INDEX IF NOT EXISTS service_kind_tenant ON school_service_rows(kind, tenant, created_at, id);
CREATE INDEX IF NOT EXISTS service_kind_tenant_owner ON school_service_rows(kind, tenant, owner, created_at, id);
