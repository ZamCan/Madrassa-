package com.zamcan.madrassa.backup;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.zamcan.madrassa.data.local.EduNoorDatabase;
import com.zamcan.madrassa.data.model.*;
import com.zamcan.madrassa.data.repository.*;
import com.zamcan.madrassa.domain.auth.Pbkdf2PasswordVerifier;
import org.json.*;
import java.util.*;

/** Tenant-only logical archive; validation precedes a single atomic replacement transaction. */
public final class SchoolArchive {
    private static final String[] TABLES={"madrassas","madrassa_phones","ustadhs","parents","credentials",
            "pending_registration_credentials","class_groups","programmes","students","parent_student_links",
            "student_programmes","courses","academic_units","lessons","learning_materials","assignments",
            "assessments","learning_progress","attendance","fees","sms_messages","content_shares",
            "student_groups","student_group_members"};
    private static final int MAX_ROWS=100000;
    private SchoolArchive() { }
    static boolean authorize(EduNoorDatabase helper,String school,String teacher,String password) {
        Madrassa tenant=new MadrassaRepository(helper).findById(school);
        Ustadh head=new UstadhRepository(helper).findById(teacher);
        AccountCredential credential=new CredentialRepository(helper).findByAccount(teacher,AccountRole.USTADH);
        return tenant!=null && tenant.approvalStatus==ApprovalStatus.ACTIVE && head!=null && head.active && head.headUstadh
                && school.equals(head.madrassaId) && teacher.equals(tenant.headUstadhId)
                && credential!=null && credential.active && school.equals(credential.madrassaId)
                && new Pbkdf2PasswordVerifier().matches(password,credential.passwordHash,credential.passwordSalt);
    }
    public static JSONObject export(EduNoorDatabase helper,String school,String teacher,String password) throws Exception {
        SQLiteDatabase database=helper.getWritableDatabase();
        database.beginTransaction();
        try {
            if (!authorize(helper,school,teacher,password)) throw new SecurityException("Head password required");
            JSONObject tables=new JSONObject(); int total=0, characters=0;
            for (String table:TABLES) {
                JSONArray records=new JSONArray();
                try (Cursor cursor=database.query(table,null,scope(table),new String[]{school},null,null,null)) {
                    String[] columns=cursor.getColumnNames();
                    while (cursor.moveToNext()) {
                        if (++total>MAX_ROWS) throw new IllegalArgumentException("Archive too large");
                        JSONObject record=new JSONObject();
                        for (int i=0;i<columns.length;i++) {
                            Object value;
                            switch (cursor.getType(i)) {
                                case Cursor.FIELD_TYPE_NULL: value=JSONObject.NULL; break;
                                case Cursor.FIELD_TYPE_INTEGER: value=cursor.getLong(i); break;
                                case Cursor.FIELD_TYPE_FLOAT: value=cursor.getDouble(i); break;
                                case Cursor.FIELD_TYPE_STRING: value=cursor.getString(i); break;
                                default: throw new IllegalArgumentException("Unsupported column");
                            }
                            record.put(columns[i],value);
                        }
                        characters+=record.toString().length();
                        if (characters>BackupCipher.MAXIMUM/4) throw new IllegalArgumentException("Archive too large");
                        records.put(record);
                    }
                }
                tables.put(table,records);
            }
            JSONObject packet=new JSONObject().put("format","edunoor-school").put("version",1)
                    .put("database_version",database.getVersion()).put("created_at",System.currentTimeMillis())
                    .put("school_id",school).put("tables",tables);
            validate(database,packet); database.setTransactionSuccessful(); return packet;
        } finally { database.endTransaction(); }
    }
    public static void restore(EduNoorDatabase helper,JSONObject packet,String currentPassword) throws Exception {
        restoreInternal(helper,packet,currentPassword,null);
    }
    public static void restoreFromLinkedService(EduNoorDatabase helper,
            com.zamcan.madrassa.cloud.SchoolCloudClient.VerifiedSnapshot proof) throws Exception {
        if(proof==null)throw new SecurityException("Service proof required");
        restoreInternal(helper,proof.packet(),"",proof);
    }
    private static void restoreInternal(EduNoorDatabase helper,JSONObject packet,String currentPassword,
            com.zamcan.madrassa.cloud.SchoolCloudClient.VerifiedSnapshot proof) throws Exception {
        SQLiteDatabase database=helper.getWritableDatabase(); database.beginTransaction();
        try {
            validate(database,packet);
            String school=packet.getString("school_id");
            Madrassa existing=new MadrassaRepository(helper).findById(school);
            if(proof!=null)proof.authorizeExisting(existing);
            else if (existing!=null && !authorize(helper,school,existing.headUstadhId,currentPassword)) throw new SecurityException("Current head password required");
            // Reversing the fixed dependency order deletes only this tenant's rows.
            // All removals run before their parent rows disappear from scope subqueries.
            String[] deletion={"student_group_members","parent_student_links","student_programmes",
                    "content_shares","assessments","learning_progress","attendance","fees","sms_messages",
                    "assignments","learning_materials","lessons","academic_units","courses","student_groups",
                    "credentials","pending_registration_credentials","students","parents","class_groups",
                    "programmes","ustadhs","madrassa_phones","madrassas"};
            for (String table:deletion) database.delete(table,scope(table),new String[]{school});
            JSONObject tables=packet.getJSONObject("tables");
            for (String table:TABLES) {
                JSONArray records=tables.getJSONArray(table);
                for (int i=0;i<records.length();i++) {
                    JSONObject row=records.getJSONObject(i); ContentValues values=new ContentValues();
                    for (Iterator<String> keys=row.keys();keys.hasNext();) {
                        String key=keys.next(); Object value=row.get(key);
                        if (value==JSONObject.NULL) values.putNull(key);
                        else if (value instanceof String) values.put(key,(String)value);
                        else if (value instanceof Float || value instanceof Double) values.put(key,((Number)value).doubleValue());
                        else values.put(key,((Number)value).longValue());
                    }
                    // Never use REPLACE: an ID/phone collision with another tenant must roll back.
                    database.insertOrThrow(table,null,values);
                }
            }
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
    }
    static void validate(SQLiteDatabase database,JSONObject packet) throws Exception {
        if (!"edunoor-school".equals(packet.getString("format")) || packet.getInt("version")!=1
                || packet.getInt("database_version")!=database.getVersion()) throw new IllegalArgumentException("Archive version mismatch");
        String school=packet.getString("school_id");
        if (school.isEmpty() || school.length()>128) throw new IllegalArgumentException("Archive tenant");
        JSONObject tables=packet.getJSONObject("tables");
        Set<String> names=new HashSet<>(); tables.keys().forEachRemaining(names::add);
        if (!names.equals(new HashSet<>(Arrays.asList(TABLES)))) throw new IllegalArgumentException("Archive tables");
        Map<String,Set<String>> ids=new HashMap<>(); int total=0;
        for (String table:TABLES) {
            Map<String,String> columns=new HashMap<>(); Set<String> required=new HashSet<>();
            try (Cursor schema=database.rawQuery("PRAGMA table_info("+table+")",null)) {
                while (schema.moveToNext()) {
                    String name=schema.getString(1); columns.put(name,schema.getString(2));
                    if (schema.getInt(3)==1 || schema.getInt(5)>0) required.add(name);
                }
            }
            Set<String> ownIds=new HashSet<>(); ids.put(table,ownIds);
            JSONArray records=tables.getJSONArray(table);
            if ((total+=records.length())>MAX_ROWS) throw new IllegalArgumentException("Archive too large");
            for (int i=0;i<records.length();i++) {
                JSONObject row=records.getJSONObject(i); Set<String> keys=new HashSet<>(); row.keys().forEachRemaining(keys::add);
                if (!keys.equals(columns.keySet())) throw new IllegalArgumentException("Archive columns");
                for (String name:keys) {
                    Object value=row.get(name);
                    if (value==JSONObject.NULL) { if (required.contains(name)) throw new IllegalArgumentException("Required value"); continue; }
                    String type=columns.get(name);
                    if (type.contains("TEXT") && !(value instanceof String)) throw new IllegalArgumentException("Text type");
                    if (!type.contains("TEXT")) {
                        if (!(value instanceof Number)) throw new IllegalArgumentException("Number type");
                        double number=((Number)value).doubleValue();
                        if (Double.isNaN(number) || Double.isInfinite(number)
                                || (type.contains("INTEGER") && number!=((Number)value).longValue())) throw new IllegalArgumentException("Number range");
                    }
                }
                if (row.has("id")) {
                    String id=row.getString("id"); if (id.isEmpty() || !ownIds.add(id)) throw new IllegalArgumentException("Duplicate ID");
                }
                if (row.has("madrassa_id") && !row.isNull("madrassa_id") && !school.equals(row.getString("madrassa_id"))) throw new SecurityException("Foreign tenant");
            }
        }
        if (tables.getJSONArray("madrassas").length()!=1 || !ids.get("madrassas").contains(school)) throw new SecurityException("Archive school");
        JSONObject root=tables.getJSONArray("madrassas").getJSONObject(0);
        if (!"ACTIVE".equals(root.getString("approval_status"))) throw new SecurityException("Active school required");
        require(ids,"ustadhs",root.getString("head_ustadh_id"),false);
        boolean validHead=false;
        JSONArray teachers=tables.getJSONArray("ustadhs");
        for (int i=0;i<teachers.length();i++) {
            JSONObject teacher=teachers.getJSONObject(i);
            if (root.getString("head_ustadh_id").equals(teacher.getString("id"))) validHead=teacher.getInt("active")==1 && teacher.getInt("head_ustadh")==1;
        }
        if (!validHead) throw new SecurityException("Head identity");
        links(tables,ids,"class_groups","teacher_id","ustadhs",true);
        links(tables,ids,"students","parent_id","parents",true);
        links(tables,ids,"students","class_id","class_groups",false);
        links(tables,ids,"parent_student_links","parent_id","parents",false);
        links(tables,ids,"parent_student_links","student_id","students",false);
        links(tables,ids,"student_programmes","student_id","students",false);
        links(tables,ids,"student_programmes","programme_id","programmes",false);
        links(tables,ids,"courses","programme_id","programmes",false);
        links(tables,ids,"academic_units","course_id","courses",false);
        links(tables,ids,"lessons","unit_id","academic_units",false);
        links(tables,ids,"learning_materials","programme_id","programmes",false);
        links(tables,ids,"assignments","programme_id","programmes",false);
        links(tables,ids,"assignments","course_id","courses",true);
        links(tables,ids,"assignments","unit_id","academic_units",true);
        links(tables,ids,"assignments","lesson_id","lessons",true);
        links(tables,ids,"assessments","student_id","students",false);
        links(tables,ids,"assessments","assignment_id","assignments",false);
        links(tables,ids,"assessments","programme_id","programmes",true);
        links(tables,ids,"learning_progress","lesson_id","lessons",false);
        links(tables,ids,"attendance","student_id","students",false);
        links(tables,ids,"attendance","class_id","class_groups",false);
        links(tables,ids,"fees","student_id","students",false);
        links(tables,ids,"student_group_members","group_id","student_groups",false);
        links(tables,ids,"student_group_members","student_id","students",false);
        JSONArray progress=tables.getJSONArray("learning_progress");
        for (int i=0;i<progress.length();i++) {
            String learner=progress.getJSONObject(i).getString("learner_id");
            if (!ids.get("students").contains(learner) && !ids.get("ustadhs").contains(learner)) throw new SecurityException("Learner identity");
        }
        boolean headCredential=false;
        JSONArray credentials=tables.getJSONArray("credentials");
        for (int i=0;i<credentials.length();i++) {
            JSONObject credential=credentials.getJSONObject(i); String role=credential.getString("role");
            String account=credential.getString("account_id");
            if (!"PARENT".equals(role) && !"USTADH".equals(role)) throw new SecurityException("Credential role");
            require(ids,"PARENT".equals(role)?"parents":"ustadhs",account,false);
            if (Base64.getDecoder().decode(credential.getString("password_hash")).length!=32
                    || Base64.getDecoder().decode(credential.getString("password_salt")).length!=16) throw new SecurityException("Credential encoding");
            if ("USTADH".equals(role) && account.equals(root.getString("head_ustadh_id")) && credential.getInt("active")==1) headCredential=true;
        }
        if (!headCredential) throw new SecurityException("Head credential");
    }
    private static void links(JSONObject tables,Map<String,Set<String>> ids,String from,String field,String target,boolean optional) throws Exception {
        JSONArray records=tables.getJSONArray(from);
        for (int i=0;i<records.length();i++) {
            JSONObject row=records.getJSONObject(i); require(ids,target,row.isNull(field)?null:row.getString(field),optional);
        }
    }
    private static void require(Map<String,Set<String>> ids,String table,String id,boolean optional) {
        if (optional && (id==null || id.isEmpty())) return;
        if (id==null || !ids.get(table).contains(id)) throw new SecurityException("Foreign relation");
    }
    static String scope(String table) { return ArchiveScope.forTable(table); }
}
