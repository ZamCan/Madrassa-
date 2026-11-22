#!/usr/bin/env python3
"""Disposable SQLite migration + tenant-isolation tests for EduNoor cloud schema.

Run: python3 backend/database/tests/test_migrations.py
No network, Turso credentials or production data are used.
"""
from __future__ import annotations

import hashlib
import sqlite3
import sys
import tempfile
import unittest
from pathlib import Path

MIGRATIONS = Path(__file__).resolve().parents[1] / "migrations"
FILES = sorted(MIGRATIONS.glob("*.sql"))
NOW = 1_700_000_000_000


def apply_all(conn: sqlite3.Connection) -> None:
    conn.execute("PRAGMA foreign_keys = ON")
    for path in FILES:
        sql = path.read_text(encoding="utf-8")
        conn.executescript(sql)
    conn.commit()


class SchemaTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.NamedTemporaryFile(suffix=".db", delete=False)
        self.tmp.close()
        self.conn = sqlite3.connect(self.tmp.name)
        self.conn.row_factory = sqlite3.Row
        apply_all(self.conn)

    def tearDown(self) -> None:
        self.conn.close()
        Path(self.tmp.name).unlink(missing_ok=True)

    def insert_core(self) -> None:
        c = self.conn
        c.execute("PRAGMA foreign_keys = ON")
        users = [
            ("u_admin1", "Admin One", "+255700000001", "admin1@example.test", 0),
            ("u_admin2", "Admin Two", "+255700000002", "admin2@example.test", 0),
            ("u_admin3", "Admin Three", "+255700000003", "admin3@example.test", 0),
            ("u_ust1", "Ustadh One", "+255700000011", "ust1@example.test", 0),
            ("u_ust2", "Ustadh Two", "+255700000012", "ust2@example.test", 0),
            ("u_par1", "Parent One", "+255700000021", "par1@example.test", 0),
            ("u_par2", "Parent Two", "+255700000022", "par2@example.test", 0),
            ("u_par3", "Parent Three", "+255700000023", "par3@example.test", 0),
        ]
        c.executemany(
            "INSERT INTO users(id,full_name,phone,email,is_platform_admin) "
            "VALUES (?,?,?,?,?)",
            users,
        )
        for mid, name in (("m1", "Madrassa One"), ("m2", "Madrassa Two"), ("m3", "Madrassa Three")):
            c.execute(
                "INSERT INTO madrassas(id,name,type,administration_type,region,district,"
                "ward,area,phone,email,approval_status) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                (mid, name, "MADRASSA", "COMMUNITY", "Dar es Salaam", "Kinondoni",
                 "Ward", "Area", "+255700000000", f"{mid}@example.test", "ACTIVE"),
            )
        c.execute(
            "INSERT INTO ustadhs(id,madrassa_id,user_id,full_name,phone,head_ustadh) "
            "VALUES ('t1','m1','u_ust1','Ustadh One','+255700000011',1)"
        )
        c.execute(
            "INSERT INTO ustadhs(id,madrassa_id,user_id,full_name,phone) "
            "VALUES ('t2','m2','u_ust2','Ustadh Two','+255700000012')"
        )
        for pid, mid, uid, phone in (
            ("p1", "m1", "u_par1", "+255700000021"),
            ("p2", "m2", "u_par2", "+255700000022"),
            ("p3", "m3", "u_par3", "+255700000023"),
        ):
            c.execute(
                "INSERT INTO parents(id,madrassa_id,user_id,full_name,phone) "
                "VALUES (?,?,?,?,?)",
                (pid, mid, uid, pid.upper(), phone),
            )
        c.execute(
            "INSERT INTO class_groups(id,madrassa_id,code,name,teacher_id) "
            "VALUES ('c1','m1','1','Class One','t1')"
        )
        c.execute(
            "INSERT INTO class_groups(id,madrassa_id,code,name,teacher_id) "
            "VALUES ('c2','m2','1','Class One','t2')"
        )
        c.execute(
            "INSERT INTO class_groups(id,madrassa_id,code,name) "
            "VALUES ('c3','m3','1','Class One')"
        )
        for sid, mid, pid, cid in (
            ("s1", "m1", "p1", "c1"),
            ("s2", "m2", "p2", "c2"),
            ("s3", "m3", "p3", "c3"),
        ):
            c.execute(
                "INSERT INTO students(id,madrassa_id,parent_id,full_name,parent_guardian_name,"
                "main_phone,class_id,quran_level,hifz_level) VALUES (?,?,?,?,?,?,?,?,?)",
                (sid, mid, pid, f"Student {sid}", f"Guardian {sid}",
                 "+255700000099", cid, "BEGINNER", "NONE"),
            )
        for mid, uid, role, ustadh, parent in (
            ("m1", "u_admin1", "ADMIN", None, None),
            ("m2", "u_admin2", "ADMIN", None, None),
            ("m3", "u_admin3", "ADMIN", None, None),
            ("m1", "u_ust1", "HEAD_USTADH", "t1", None),
            ("m2", "u_ust2", "USTADH", "t2", None),
            ("m1", "u_par1", "PARENT", None, "p1"),
            ("m2", "u_par2", "PARENT", None, "p2"),
            ("m3", "u_par3", "PARENT", None, "p3"),
        ):
            c.execute(
                "INSERT INTO madrassa_memberships(id,madrassa_id,user_id,role,ustadh_id,parent_id) "
                "VALUES (?,?,?,?,?,?)",
                (f"mem_{uid}_{mid}", mid, uid, role, ustadh, parent),
            )
        c.executemany(
            "INSERT INTO parent_student_links(madrassa_id,parent_id,student_id,status,verified_at) "
            "VALUES (?,?,?,'VERIFIED',?)",
            [("m1", "p1", "s1", NOW), ("m2", "p2", "s2", NOW), ("m3", "p3", "s3", NOW)],
        )
        c.commit()

    def test_migrations_recorded_and_foreign_keys_on(self) -> None:
        versions = [r[0] for r in self.conn.execute(
            "SELECT version FROM schema_migrations ORDER BY version"
        )]
        self.assertEqual(versions, [1, 2, 3, 4, 5])
        self.assertEqual(self.conn.execute("PRAGMA foreign_keys").fetchone()[0], 1)
        checksums = [r[0] for r in self.conn.execute("SELECT checksum FROM schema_migrations")]
        self.assertNotIn("PENDING", checksums)
        for path in FILES:
            version = int(path.name.split("_", 1)[0])
            body = path.read_text(encoding="utf-8").split(
                "INSERT OR IGNORE INTO schema_migrations"
            )[0]
            expected = hashlib.sha256(body.encode("utf-8")).hexdigest()
            recorded = self.conn.execute(
                "SELECT checksum FROM schema_migrations WHERE version = ?",
                (version,),
            ).fetchone()[0]
            self.assertEqual(recorded, expected, path.name)

    def test_expected_tables_exist(self) -> None:
        expected = {
            "madrassas", "madrassa_branches", "mosque_affiliations", "users",
            "user_credentials", "ustadhs", "parents", "students",
            "parent_student_links", "madrassa_memberships",
            "madrassa_role_permissions", "auth_sessions", "rate_limits",
            "programmes", "courses", "academic_units", "lessons",
            "learning_materials", "assignments", "assessments",
            "learning_progress", "attendance", "fees", "examinations",
            "examination_results", "student_programmes", "student_groups",
            "student_group_members", "class_schedules", "student_class_history",
            "content_shares", "quran_surah_metadata", "hifz_targets",
            "hifz_evaluations", "revision_schedules", "learning_milestones",
            "message_threads", "messages", "message_recipients",
            "notification_preferences", "consent_records", "sms_wallets",
            "sms_ledger", "sms_topup_intents", "provider_events",
            "institution_sender_settings", "message_delivery_jobs",
            "audit_events", "sync_devices", "sync_cursors", "sync_changes",
            "sync_conflicts", "idempotency_keys", "schema_migrations",
        }
        actual = {r[0] for r in self.conn.execute(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
        )}
        self.assertTrue(expected <= actual, sorted(expected - actual))

    def test_three_tenants_and_cross_tenant_link_rejected(self) -> None:
        self.insert_core()
        count = self.conn.execute("SELECT COUNT(*) FROM madrassas").fetchone()[0]
        self.assertEqual(count, 3)
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO parent_student_links(madrassa_id,parent_id,student_id) "
                "VALUES ('m1','p1','s2')"
            )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO students(id,madrassa_id,parent_id,full_name,parent_guardian_name,"
                "main_phone,class_id,quran_level,hifz_level) "
                "VALUES ('bad','m1','p2','Bad','Bad','+255700000098','c1','X','X')"
            )

    def test_ustadh_cannot_teach_cross_tenant_class(self) -> None:
        self.insert_core()
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO class_groups(id,madrassa_id,code,name,teacher_id) "
                "VALUES ('cx','m1','X','Cross','t2')"
            )

    def test_membership_uniqueness(self) -> None:
        self.insert_core()
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO madrassa_memberships(id,madrassa_id,user_id,role,parent_id) "
                "VALUES ('dup','m1','u_par1','PARENT','p1')"
            )

    def test_attendance_duplicate_and_cross_tenant_rejected(self) -> None:
        self.insert_core()
        self.conn.execute(
            "INSERT INTO attendance(id,madrassa_id,student_id,class_id,date,status,recorded_by) "
            "VALUES ('a1','m1','s1','c1','2026-11-22','PRESENT','t1')"
        )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO attendance(id,madrassa_id,student_id,class_id,date,status) "
                "VALUES ('a2','m1','s1','c1','2026-11-22','ABSENT')"
            )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO attendance(id,madrassa_id,student_id,class_id,date,status) "
                "VALUES ('a3','m1','s2','c1','2026-11-23','PRESENT')"
            )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO attendance(id,madrassa_id,student_id,class_id,date,status) "
                "VALUES ('a4','m1','s1','c1','22/11/2026','PRESENT')"
            )

    def test_learning_progress_unique_and_invalid_fk(self) -> None:
        self.insert_core()
        self.conn.execute(
            "INSERT INTO programmes(id,madrassa_id,name) VALUES ('pr1','m1','Hifz')"
        )
        self.conn.execute(
            "INSERT INTO courses(id,madrassa_id,programme_id,name) VALUES ('co1','m1','pr1','Course')"
        )
        self.conn.execute(
            "INSERT INTO academic_units(id,madrassa_id,course_id,name) VALUES ('un1','m1','co1','Unit')"
        )
        self.conn.execute(
            "INSERT INTO lessons(id,madrassa_id,unit_id,name,content_type) "
            "VALUES ('le1','m1','un1','Lesson','TEXT')"
        )
        self.conn.execute(
            "INSERT INTO learning_progress(id,madrassa_id,student_id,lesson_id,status) "
            "VALUES ('lp1','m1','s1','le1','IN_PROGRESS')"
        )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO learning_progress(id,madrassa_id,student_id,lesson_id,status) "
                "VALUES ('lp2','m1','s1','le1','COMPLETED')"
            )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO learning_progress(id,madrassa_id,student_id,lesson_id,status) "
                "VALUES ('lp3','m1','missing','le1','COMPLETED')"
            )

    def test_wallet_never_negative_and_ledger_idempotent(self) -> None:
        self.insert_core()
        self.conn.execute(
            "INSERT INTO sms_wallets(madrassa_id,balance_units) VALUES ('m1',0)"
        )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO sms_wallets(madrassa_id,balance_units) VALUES ('m2',-1)"
            )
        self.conn.execute(
            "INSERT INTO sms_ledger(id,madrassa_id,delta_units,kind,idempotency_key,balance_after) "
            "VALUES ('l1','m1',100,'TOPUP','topup-1',100)"
        )
        balance = self.conn.execute(
            "SELECT balance_units FROM sms_wallets WHERE madrassa_id='m1'"
        ).fetchone()[0]
        self.assertEqual(balance, 100)
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO sms_ledger(id,madrassa_id,delta_units,kind,idempotency_key,balance_after) "
                "VALUES ('l2','m1',100,'TOPUP','topup-1',200)"
            )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO sms_ledger(id,madrassa_id,delta_units,kind,idempotency_key,balance_after) "
                "VALUES ('l3','m1',-101,'SEND','send-1',-1)"
            )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO sms_ledger(id,madrassa_id,delta_units,kind,idempotency_key,balance_after) "
                "VALUES ('l4','m1',-10,'SEND','send-2',50)"
            )
        balance = self.conn.execute(
            "SELECT balance_units FROM sms_wallets WHERE madrassa_id='m1'"
        ).fetchone()[0]
        self.assertEqual(balance, 100, "failed ledger rows must not mutate the wallet")
        self.conn.execute(
            "INSERT INTO sms_ledger(id,madrassa_id,delta_units,kind,idempotency_key,balance_after) "
            "VALUES ('l5','m1',-40,'SEND','send-3',60)"
        )
        balance, version = self.conn.execute(
            "SELECT balance_units, version FROM sms_wallets WHERE madrassa_id='m1'"
        ).fetchone()
        self.assertEqual(balance, 60)
        self.assertEqual(version, 3)

    def test_message_idempotency_and_provider_dedupe(self) -> None:
        self.insert_core()
        self.conn.execute(
            "INSERT INTO message_threads(id,madrassa_id,student_id,parent_id,subject) "
            "VALUES ('th1','m1','s1','p1','Attendance')"
        )
        self.conn.execute(
            "INSERT INTO messages(id,madrassa_id,thread_id,sender_user_id,sender_role,channel,body,idempotency_key) "
            "VALUES ('msg1','m1','th1','u_ust1','USTADH','SMS','Present today','idem-1')"
        )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO messages(id,madrassa_id,thread_id,sender_user_id,sender_role,channel,body,idempotency_key) "
                "VALUES ('msg2','m1','th1','u_ust1','USTADH','SMS','Duplicate','idem-1')"
            )
        self.conn.execute(
            "INSERT INTO provider_events(id,provider,event_key,payload_hash) "
            "VALUES ('ev1','KELTAP','k-1','hash1')"
        )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO provider_events(id,provider,event_key,payload_hash) "
                "VALUES ('ev2','KELTAP','k-1','hash2')"
            )

    def test_sync_change_dedupe_and_audit(self) -> None:
        self.insert_core()
        self.conn.execute(
            "INSERT INTO sync_changes(madrassa_id,entity_type,entity_id,operation,version) "
            "VALUES ('m1','attendance','a1','INSERT',1)"
        )
        with self.assertRaises(sqlite3.IntegrityError):
            self.conn.execute(
                "INSERT INTO sync_changes(madrassa_id,entity_type,entity_id,operation,version) "
                "VALUES ('m1','attendance','a1','UPDATE',1)"
            )
        self.conn.execute(
            "INSERT INTO audit_events(id,madrassa_id,actor_user_id,action,entity_type,entity_id) "
            "VALUES ('au1','m1','u_admin1','ATTENDANCE_RECORDED','attendance','a1')"
        )
        self.assertEqual(self.conn.execute("SELECT COUNT(*) FROM audit_events").fetchone()[0], 1)

    def test_foreign_key_check_clean(self) -> None:
        self.insert_core()
        self.assertEqual(self.conn.execute("PRAGMA foreign_key_check").fetchall(), [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
