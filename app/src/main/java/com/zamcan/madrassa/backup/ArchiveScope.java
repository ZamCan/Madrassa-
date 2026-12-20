package com.zamcan.madrassa.backup;

/** Whitelisted tenant queries, shared by export, restore and host SQLite checks. */
public final class ArchiveScope {
    public static final String[] TABLES={"madrassas","madrassa_phones","ustadhs","parents","credentials",
            "pending_registration_credentials","class_groups","programmes","students","parent_student_links",
            "student_programmes","courses","academic_units","lessons","learning_materials","assignments",
            "assessments","learning_progress","attendance","fees","sms_messages","content_shares",
            "student_groups","student_group_members"};
    private ArchiveScope() { }
    public static String forTable(String table) {
        if (!java.util.Arrays.asList(TABLES).contains(table)) throw new IllegalArgumentException("Unknown table");
        if ("madrassas".equals(table)) return "id=?1";
        if ("parent_student_links".equals(table) || "student_programmes".equals(table) || "attendance".equals(table)) return "student_id IN (SELECT id FROM students WHERE madrassa_id=?1)";
        if ("student_group_members".equals(table)) return "group_id IN (SELECT id FROM student_groups WHERE madrassa_id=?1)";
        String base=table+".madrassa_id=?1";
        String foreign=null, parent=null;
        if ("courses".equals(table) || "learning_materials".equals(table) || "assignments".equals(table)) { foreign="programme_id"; parent="programmes"; }
        else if ("academic_units".equals(table)) { foreign="course_id"; parent="courses"; }
        else if ("lessons".equals(table)) { foreign="unit_id"; parent="academic_units"; }
        else if ("assessments".equals(table)) { foreign="student_id"; parent="students"; }
        else if ("learning_progress".equals(table)) { foreign="learner_id"; parent="students"; }
        if (foreign!=null) base+=" OR ("+table+".madrassa_id IS NULL AND "+foreign+" IN (SELECT id FROM "+parent+" WHERE "+forTable(parent)+"))";
        return base;
    }
}
