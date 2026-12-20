import com.zamcan.madrassa.data.model.*;
import com.zamcan.madrassa.domain.attendance.AttendanceService;
import com.zamcan.madrassa.domain.auth.Pbkdf2PasswordVerifier;
import com.zamcan.madrassa.domain.auth.parent.ParentProvisioningService;
import com.zamcan.madrassa.domain.authorization.MadrassaAccessContext;
import com.zamcan.madrassa.domain.common.OperationResult;
import com.zamcan.madrassa.domain.finance.FeeService;
import com.zamcan.madrassa.domain.repository.*;
import com.zamcan.madrassa.domain.students.StudentAdmissionService;

import java.lang.reflect.Proxy;
import java.util.*;

public final class DomainChecks {
    private static int assertions;
    private static final Map<String, Student> students = new HashMap<>();
    private static final Map<String, Parent> parents = new HashMap<>();
    private static final Map<String, ClassGroup> classes = new HashMap<>();
    private static final Map<String, Fee> fees = new HashMap<>();
    private static final Map<String, Attendance> attendance = new HashMap<>();
    private static final Map<String, Programme> programmes = new HashMap<>();

    public static void main(String[] args) {
        StudentStore studentStore = store(StudentStore.class, students);
        ParentStore parentStore = store(ParentStore.class, parents);
        ClassStore classStore = store(ClassStore.class, classes);
        FeeStore feeStore = store(FeeStore.class, fees);
        AttendanceStore attendanceStore = store(AttendanceStore.class, attendance);
        ProgrammeStore programmeStore = store(ProgrammeStore.class, programmes);

        Parent parent = new Parent();
        parent.id = "parent"; parent.madrassaId = "school"; parent.active = true;
        parent.phone = "+255712345678";
        parents.put(parent.id, parent);
        ClassGroup group = new ClassGroup();
        group.id = "class"; group.madrassaId = "school"; group.name = "Beginners"; group.active = true;
        classes.put(group.id, group);
        ClassGroup other = new ClassGroup();
        other.id = "other"; other.madrassaId = "school"; other.active = true;
        classes.put(other.id, other);
        Student student = learner("learner", group.id);
        students.put(student.id, student);

        AttendanceService register = new AttendanceService(attendanceStore, studentStore, classStore, "school");
        Attendance wrongClass = entry("wrong", student.id, "other", "2026-11-21");
        check(!register.record(wrongClass).isSuccess(), "Attendance rejects a class the student is not enrolled in");
        Attendance invalidDate = entry("invalid", student.id, "class", "2026-02-30");
        check(!register.record(invalidDate).isSuccess(), "Attendance rejects impossible calendar dates");
        Attendance original = entry("record", student.id, "class", "2026-11-21");
        check(register.record(original).isSuccess(), "Attendance accepts enrolled student");
        Attendance duplicate = entry("duplicate", student.id, "class", "2026-11-21");
        check(register.record(duplicate).getStatus() == OperationResult.Status.CONFLICT,
                "Attendance rejects duplicate student/date/class");
        Attendance moved = entry(original.id, student.id, "other", original.date);
        check(!register.update(moved).isSuccess(), "Correction cannot silently move attendance to another class");
        Attendance correction = entry(original.id, student.id, original.classId, original.date);
        correction.status = AttendanceStatus.LATE;
        check(register.update(correction).isSuccess(), "Existing attendance status can be corrected");

        FeeService finance = new FeeService(feeStore, studentStore, "school");
        Fee bad = fee(student.id, Double.NaN);
        check(!finance.createFee(bad).isSuccess(), "Fee rejects NaN amount");
        check(!finance.createFee(fee(student.id, Double.POSITIVE_INFINITY)).isSuccess(),
                "Fee rejects infinite amount");
        Fee charge = fee(student.id, 15000);
        check(finance.createFee(charge).isSuccess(), "Valid fee created");
        check(!finance.confirmPayment(charge.id, "teacher").isSuccess(),
                "Fee confirmation requires a parent report first");
        check(finance.submitPayment(charge.id, parent.id).isSuccess(), "Parent report moves fee to pending");
        long reported = charge.submittedAt;
        check(finance.submitPayment(charge.id, parent.id).isSuccess() && charge.submittedAt == reported,
                "Repeated payment report is idempotent");
        check(finance.confirmPayment(charge.id, "teacher").isSuccess(), "Pending fee may be confirmed");
        check(finance.lock(charge.id).isSuccess(), "Confirmed fee may be locked");
        check(!finance.submitPayment(charge.id, parent.id).isSuccess(), "Locked fee cannot be reported again");
        charge.madrassaId = "another-school";
        check(!finance.confirmPayment(charge.id, "teacher").isSuccess(), "Cross-school fee rejected");

        StudentAdmissionStore admissionStore = (value, parentId) -> students.put(value.id, value);
        StudentAdmissionService admission = new StudentAdmissionService(parentStore, studentStore, classStore,
                programmeStore, admissionStore, MadrassaAccessContext.forMadrassa("school"));
        Student child = learner("new-student", group.id);
        admission.admit(child, parent.id);
        check(parent.id.equals(students.get(child.id).parentId), "Enrollment links the parent");
        Student crossSchool = learner("foreign", group.id);
        crossSchool.madrassaId = "other-school";
        expectFailure(() -> admission.admit(crossSchool, parent.id), "Cross-school enrollment rejected");
        check(!students.containsKey(crossSchool.id), "Rejected enrollment writes no student");
        Student missingProgramme = learner("missing-programme", group.id);
        missingProgramme.programmeIds.add("missing");
        expectFailure(() -> admission.admit(missingProgramme, parent.id), "Unknown programme rejected");
        group.active = false;
        expectFailure(() -> admission.admit(learner("inactive-class", group.id), parent.id),
                "Enrollment rejects archived class");
        group.active = true;

        final AccountCredential[] created = new AccountCredential[1];
        ParentProvisioningStore provisioning = (value, credential) -> {
            parents.put(value.id, value);
            created[0] = credential;
        };
        Pbkdf2PasswordVerifier passwords = new Pbkdf2PasswordVerifier();
        ParentProvisioningService provision = new ParentProvisioningService(parentStore, provisioning, passwords);
        check(provision.provision("school", "Guardian", "+255700000001", "letters").status
                        == ParentProvisioningService.Status.INVALID_PASSWORD,
                "Initial parent password requires numbers");
        ParentProvisioningService.Result provisioned =
                provision.provision("school", "Guardian", "+255700000001", "Guardian123");
        check(provisioned.status == ParentProvisioningService.Status.SUCCESS && created[0].firstLogin,
                "New parent must change initial password");
        check(!"Guardian123".equals(created[0].passwordHash)
                && passwords.matches("Guardian123", created[0].passwordHash, created[0].passwordSalt)
                && !passwords.matches("wrong", created[0].passwordHash, created[0].passwordSalt),
                "Provisioned password is hashed and verifies correctly");
        check(provision.provision("school", "Duplicate", "+255700000001", "Guardian123").status
                        == ParentProvisioningService.Status.DUPLICATE_PHONE,
                "Provisioning rejects duplicate phones");

        System.out.println(assertions + " domain checks passed.");
    }

    private static Student learner(String id, String classId) {
        Student value = new Student();
        value.id = id; value.madrassaId = "school"; value.classId = classId; value.fullName = "Student";
        value.parentGuardianName = "Guardian"; value.mainPhone = "+255712345678";
        value.quranLevel = "Beginner"; value.hifzLevel = "Starting"; value.active = true;
        return value;
    }

    private static Attendance entry(String id, String studentId, String classId, String date) {
        Attendance value = new Attendance();
        value.id = id; value.studentId = studentId; value.classId = classId;
        value.date = date; value.status = AttendanceStatus.PRESENT;
        return value;
    }

    private static Fee fee(String studentId, double amount) {
        Fee value = new Fee();
        value.studentId = studentId; value.type = "Tuition"; value.amount = amount;
        return value;
    }

    private static void expectFailure(Runnable action, String message) {
        try { action.run(); } catch (RuntimeException expected) { check(true, message); return; }
        check(false, message);
    }

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    @SuppressWarnings("unchecked")
    private static <T, V> T store(Class<T> type, Map<String, V> data) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            String name = method.getName();
            if ("findById".equals(name)) return data.get(args[0]);
            if ("findByPhone".equals(name) || "existsByPhone".equals(name)) {
                for (V value : data.values()) {
                    if (Objects.equals(value.getClass().getField("phone").get(value), args[0])) {
                        return "existsByPhone".equals(name) ? true : value;
                    }
                }
                return "existsByPhone".equals(name) ? false : null;
            }
            if ("save".equals(name) || "update".equals(name)) {
                Object value = args[0];
                data.put((String) value.getClass().getField("id").get(value), (V) value);
                return method.getReturnType() == boolean.class ? true : null;
            }
            if ("findByClassAndDate".equals(name)) {
                List<V> found = new ArrayList<>();
                for (V value : data.values()) {
                    Attendance record = (Attendance) value;
                    if (Objects.equals(record.classId, args[0]) && Objects.equals(record.date, args[1])) found.add(value);
                }
                return found;
            }
            throw new UnsupportedOperationException(name);
        });
    }
}
