package com.zamcan.madrassa;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.zamcan.madrassa.data.model.Attendance;
import com.zamcan.madrassa.data.model.AttendanceStatus;
import com.zamcan.madrassa.data.model.FeeStatus;
import com.zamcan.madrassa.data.repository.AttendanceRepository;
import com.zamcan.madrassa.domain.attendance.AttendanceService;
import com.zamcan.madrassa.domain.finance.FeeService;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.data.local.EduNoorDatabase;
import com.zamcan.madrassa.data.model.ApprovalStatus;
import com.zamcan.madrassa.data.model.ClassGroup;
import com.zamcan.madrassa.data.model.Fee;
import com.zamcan.madrassa.data.model.LearningProgress;
import com.zamcan.madrassa.data.model.Madrassa;
import com.zamcan.madrassa.data.model.Parent;
import com.zamcan.madrassa.data.model.Programme;
import com.zamcan.madrassa.data.model.Student;
import com.zamcan.madrassa.data.model.Ustadh;
import com.zamcan.madrassa.data.repository.ClassRepository;
import com.zamcan.madrassa.data.repository.FeeRepository;
import com.zamcan.madrassa.data.repository.LearningProgressRepository;
import com.zamcan.madrassa.data.repository.MadrassaRepository;
import com.zamcan.madrassa.data.repository.ParentRepository;
import com.zamcan.madrassa.data.repository.ProgrammeRepository;
import com.zamcan.madrassa.data.repository.StudentRepository;
import com.zamcan.madrassa.data.repository.UstadhRepository;
import com.zamcan.madrassa.domain.academic.ClassManagementService;
import com.zamcan.madrassa.domain.authorization.MadrassaAccessContext;
import com.zamcan.madrassa.domain.authorization.UstadhAccessPolicy;
import com.zamcan.madrassa.domain.authorization.parent.ParentAccessPolicy;
import com.zamcan.madrassa.domain.common.IdGenerator;
import com.zamcan.madrassa.domain.common.TenantPolicy;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import com.zamcan.madrassa.ui.components.EduNoorCard;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local dashboard scoped to the authenticated role and Madrassa. */
public final class RoleDashboardActivity extends Activity {

    private static final String EXTRA_ROLE = "edunoor_role";
    private static final String EXTRA_MADRASSA_ID = "edunoor_madrassa_id";
    private static final String EXTRA_PARENT_ID = "edunoor_parent_id";
    private static final String EXTRA_USTADH_ID = "edunoor_ustadh_id";

    private final ExecutorService worker =
            Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler();

    private String role;
    private String madrassaId;
    private String parentId;
    private String ustadhId;
    private LinearLayout content;
    private TextView scopeSubtitle;
    private String selectedChildId;

    public static Intent forParent(
            Activity activity,
            String parentId,
            String madrassaId
    ) {
        return new Intent(activity, RoleDashboardActivity.class)
                .putExtra(EXTRA_ROLE, "parent")
                .putExtra(EXTRA_PARENT_ID, parentId)
                .putExtra(EXTRA_MADRASSA_ID, madrassaId);
    }

    public static Intent forUstadh(
            Activity activity,
            String madrassaId,
            String ustadhId
    ) {
        return new Intent(activity, RoleDashboardActivity.class)
                .putExtra(EXTRA_ROLE, "ustadh")
                .putExtra(EXTRA_MADRASSA_ID, madrassaId)
                .putExtra(EXTRA_USTADH_ID, ustadhId);
    }

    private int dp(float value) {
        return Math.round(
                value * getResources()
                        .getDisplayMetrics().density + 0.5f
        );
    }

    private TextView text(
            CharSequence value,
            float size,
            int color,
            boolean bold
    ) {
        TextView view = new TextView(this);
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setTypeface(Typeface.create(
                "sans",
                bold ? Typeface.BOLD : Typeface.NORMAL
        ));
        view.setIncludeFontPadding(true);
        return view;
    }

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(LanguageManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) selectedChildId = savedInstanceState.getString("selected_child");

        role = getIntent().getStringExtra(EXTRA_ROLE);
        madrassaId = getIntent().getStringExtra(EXTRA_MADRASSA_ID);
        parentId = getIntent().getStringExtra(EXTRA_PARENT_ID);
        ustadhId = getIntent().getStringExtra(EXTRA_USTADH_ID);

        int background = getColor(R.color.edunoor_background);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.edunoor_background));
        root.setPadding(dp(16), dp(10), dp(16), dp(18));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = text("‹", 30,
                getColor(R.color.edunoor_clay), false);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription(getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(48)));

        TextView title = text(
                "parent".equals(role)
                        ? getString(R.string.dashboard_parent)
                        : getString(R.string.dashboard_ustadh),
                21,
                getColor(R.color.edunoor_walnut),
                true
        );
        header.addView(title, new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1
        ));

        root.addView(header, new LinearLayout.LayoutParams(
                -1,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        scopeSubtitle = text(
                getString(R.string.dashboard_local_scope),
                11,
                getColor(R.color.edunoor_muted),
                false
        );
        LinearLayout.LayoutParams subtitleParams =
                new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(4);
        root.addView(scopeSubtitle, subtitleParams);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(12), 0, 0);

        TextView loading = text(
                getString(R.string.dashboard_loading),
                12,
                getColor(R.color.edunoor_muted),
                false
        );
        loading.setGravity(Gravity.CENTER);
        content.addView(loading, new LinearLayout.LayoutParams(-1, dp(64)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (!validIntent()) {
            showDenied();
            return;
        }


    }

    @Override protected void onResume() {
        super.onResume();
        if (validIntent()) worker.execute(this::loadSnapshot);
    }

    private boolean validIntent() {
        if (madrassaId == null || madrassaId.trim().isEmpty()) {
            return false;
        }

        if ("parent".equals(role)) {
            return parentId != null && !parentId.trim().isEmpty();
        }

        return "ustadh".equals(role)
                && ustadhId != null
                && !ustadhId.trim().isEmpty();
    }

    private void showDenied() {
        content.removeAllViews();
        TextView message = text(
                getString(R.string.dashboard_access_denied),
                13,
                getColor(R.color.edunoor_clay),
                true
        );
        message.setGravity(Gravity.CENTER);
        content.addView(message, new LinearLayout.LayoutParams(-1, dp(100)));
    }

    private void loadSnapshot() {
        Snapshot snapshot = null;
        String error = null;

        try (EduNoorDatabase database = new EduNoorDatabase(this)) {
            Madrassa madrassa = requireActiveMadrassa(database);

            if ("parent".equals(role)) {
                snapshot = loadParent(database, madrassa);
            } else {
                snapshot = loadUstadh(database, madrassa);
            }
        } catch (RuntimeException exception) {
            error = getString(R.string.dashboard_data_unavailable);
        }

        final Snapshot result = snapshot;
        final String finalError = error;
        ui.post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (result == null) {
                showError(finalError);
            } else {
                render(result);
            }
        });
    }

    private Snapshot loadParent(
            EduNoorDatabase database,
            Madrassa madrassa
    ) {
        Parent parent = new ParentRepository(database).findById(parentId);

        if (parent == null
                || !parent.active
                || !TenantPolicy.sameMadrassa(
                parent.madrassaId,
                madrassa.id
        )) {
            throw new SecurityException("Parent scope is unavailable.");
        }

        StudentRepository students = new StudentRepository(database);
        List<Student> children = new ArrayList<>();

        for (Student student : students.findByParent(parent.id)) {
            if (ParentAccessPolicy.canAccessStudent(parent, student)
                    && TenantPolicy.sameMadrassa(
                    student.madrassaId,
                    madrassa.id
            )) {
                children.add(student);
            }
        }

        List<Fee> fees = new ArrayList<>();
        FeeRepository feeRepository = new FeeRepository(database);
        for (Fee fee : feeRepository.findByMadrassa(madrassa.id)) {
            if (containsStudent(children, fee.studentId)
                    && TenantPolicy.sameMadrassa(
                    fee.madrassaId,
                    madrassa.id
            )) {
                fees.add(fee);
            }
        }

        int progressCount = countProgress(
                new LearningProgressRepository(database),
                children,
                madrassa.id
        );

        return new Snapshot(
                madrassa.name,
                children,
                visibleClasses(database, children, madrassa.id),
                new ArrayList<>(),
                fees,
                progressCount,
                false,
                false
        );
    }

    private Snapshot loadUstadh(
            EduNoorDatabase database,
            Madrassa madrassa
    ) {
        Ustadh ustadh = requireActiveUstadh(database);

        StudentRepository students = new StudentRepository(database);
        List<Student> allStudents =
                students.findByMadrassa(madrassa.id);
        List<Fee> fees =
                new FeeRepository(database).findByMadrassa(madrassa.id);
        int progressCount = countProgress(
                new LearningProgressRepository(database),
                allStudents,
                madrassa.id
        );

        return new Snapshot(
                madrassa.name,
                allStudents,
                new ClassRepository(database).findByMadrassa(madrassa.id),
                new ProgrammeRepository(database).findByMadrassa(madrassa.id),
                fees,
                progressCount,
                true,
                ustadh.headUstadh
        );
    }

    private Madrassa requireActiveMadrassa(EduNoorDatabase database) {
        Madrassa madrassa = new MadrassaRepository(database).findById(madrassaId);
        if (madrassa == null || madrassa.approvalStatus != ApprovalStatus.ACTIVE) {
            throw new SecurityException("Madrassa scope is unavailable.");
        }
        return madrassa;
    }

    private List<ClassGroup> visibleClasses(EduNoorDatabase database, List<Student> children, String id) {
        List<ClassGroup> visible = new ArrayList<>();
        for (ClassGroup group : new ClassRepository(database).findByMadrassa(id)) {
            for (Student child : children) {
                if (group.id.equals(child.classId)) {
                    visible.add(group);
                    break;
                }
            }
        }
        return visible;
    }

    private Ustadh requireActiveUstadh(EduNoorDatabase database) {
        Ustadh ustadh = new UstadhRepository(database)
                .findById(ustadhId);

        if (ustadh == null
                || !ustadh.active
                || !UstadhAccessPolicy.belongsToMadrassa(
                ustadh,
                madrassaId
        )) {
            throw new SecurityException("Ustadh scope is unavailable.");
        }
        return ustadh;
    }

    private void showAddClass() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPaddingRelative(dp(24), dp(8), dp(24), 0);
        EditText name = new EditText(this);
        name.setHint(R.string.dashboard_class_name);
        name.setSingleLine(true);
        fields.addView(name);
        EditText code = new EditText(this);
        code.setHint(R.string.dashboard_class_code);
        code.setSingleLine(true);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        fields.addView(code);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.dashboard_add_class)
                .setView(fields)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dashboard_save_class, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String className = name.getText().toString().trim();
            if (className.isEmpty()) {
                name.setError(getString(R.string.dashboard_class_name_required));
                return;
            }
            String classCode = code.getText().toString().trim();
            button.setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            dialog.setCancelable(false);
            worker.execute(() -> saveClass(dialog, code, className, classCode));
        });
    }

    private void saveClass(AlertDialog dialog, EditText code, String className, String classCode) {
        boolean saved = false;
        boolean duplicate = false;
        try (EduNoorDatabase database = new EduNoorDatabase(this)) {
            requireActiveMadrassa(database);
            requireActiveUstadh(database);
            android.database.sqlite.SQLiteDatabase writable = database.getWritableDatabase();
            writable.beginTransaction();
            try {
                ClassRepository classes = new ClassRepository(database);
                ClassGroup group = new ClassGroup();
                group.id = IdGenerator.newId();
                group.madrassaId = madrassaId;
                group.name = className;
                group.code = classCode;
                group.active = true;
                group.orderIndex = classes.findByMadrassa(madrassaId).size();
                ClassManagementService service = new ClassManagementService(
                        classes, MadrassaAccessContext.forMadrassa(madrassaId));
                if (service.create(group)) {
                    writable.setTransactionSuccessful();
                    saved = true;
                }
            } catch (IllegalArgumentException validation) {
                // The form validates name and code length before saving.
                duplicate = true;
            } finally {
                writable.endTransaction();
            }
        } catch (RuntimeException error) {
            saved = false;
        }

        boolean success = saved;
        boolean duplicateCode = duplicate;
        ui.post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (success) {
                dialog.dismiss();
            } else {
                dialog.setCancelable(true);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                code.setError(getString(duplicateCode
                        ? R.string.dashboard_class_code_duplicate : R.string.dashboard_class_save_failed));
            }
        });
        if (success) {
            loadSnapshot();
        }
    }

    private int countProgress(
            LearningProgressRepository repository,
            List<Student> students,
            String tenantId
    ) {
        int count = 0;
        for (Student student : students) {
            for (LearningProgress progress :
                    repository.findByLearner(student.id)) {
                if (TenantPolicy.sameMadrassa(
                        progress.madrassaId,
                        tenantId
                )) {
                    count++;
                }
            }
        }
        return count;
    }

    private boolean containsStudent(
            List<Student> students,
            String studentId
    ) {
        for (Student student : students) {
            if (student.id.equals(studentId)) {
                return true;
            }
        }
        return false;
    }

    private void showError(String message) {
        content.removeAllViews();
        TextView view = text(
                message == null
                        ? getString(R.string.dashboard_data_unavailable)
                        : message,
                13,
                getColor(R.color.edunoor_clay),
                true
        );
        view.setGravity(Gravity.CENTER);
        content.addView(view, new LinearLayout.LayoutParams(-1, dp(100)));
    }

    private void render(Snapshot snapshot) {
        content.removeAllViews();

        if (scopeSubtitle != null) {
            scopeSubtitle.setText(getString(
                    R.string.dashboard_scope_value,
                    snapshot.madrassaName
            ));
        }

        if (snapshot.ustadh) {
            addSummary(snapshot);
            EduNoorCard.section(content, R.string.nav_records);
        }

        if (snapshot.ustadh) {
            addAction(
                    getString(R.string.dashboard_view_students),
                    getString(R.string.dashboard_students_subtitle),
                    () -> showStudents(snapshot.students, snapshot.classes)
            );
            addAction(
                    getString(R.string.dashboard_view_classes),
                    getString(R.string.dashboard_classes_subtitle),
                    () -> showClasses(snapshot.classes, snapshot.students)
            );
            addAction(
                    getString(R.string.dashboard_add_class),
                    getString(R.string.dashboard_add_class_subtitle),
                    this::showAddClass
            );
            if (snapshot.headUstadh) {
                addAction(getString(R.string.manage_school),
                        getString(R.string.manage_school_detail), () -> startActivity(
                                com.zamcan.madrassa.management.SchoolManagementActivity.open(
                                        this, madrassaId, ustadhId)));
                addAction(getString(R.string.dashboard_assign_class),
                        getString(R.string.dashboard_assign_class_detail), () -> assignClass(snapshot));
            }
            addAction(getString(R.string.dashboard_attendance),
                    getString(R.string.dashboard_attendance_teacher), () -> chooseAttendanceClass(snapshot));
            addAction(
                    getString(R.string.dashboard_view_academic),
                    getString(R.string.dashboard_academic_subtitle),
                    () -> showAcademic(snapshot.programmes, snapshot.students)
            );
            addAction(
                    getString(R.string.dashboard_view_fees),
                    getString(R.string.dashboard_fees_subtitle),
                    () -> showFees(snapshot.fees, snapshot.students, snapshot.headUstadh)
            );
        } else {
            renderParentActions(snapshot);
        }

        EduNoorCard.section(content, R.string.nav_tools);
        addAction(
                getString(R.string.dashboard_salah_qibla),
                getString(R.string.dashboard_salah_subtitle),
                () -> startActivity(new Intent(
                        this,
                        IslamicToolsActivity.class
                ))
        );
        addAction(
                getString(R.string.dashboard_calendar),
                getString(R.string.dashboard_calendar_subtitle),
                () -> startActivity(new Intent(
                        this,
                        com.zamcan.madrassa.core.calendar.CalendarActivity.class
                ))
        );

        EduNoorCard.section(content, R.string.nav_accounts);
        addAction(getString(R.string.manage_contact), getString(R.string.manage_contact_detail),
                this::showSchoolContact);

        addAction(getString(R.string.manage_password), getString(R.string.manage_password_detail),
                () -> startActivity(com.zamcan.madrassa.management.PasswordActivity.open(this,
                        madrassaId, "parent".equals(role) ? parentId : ustadhId, "parent".equals(role))));

        TextView landing = EduNoorButton.secondary(
                this,
                getString(R.string.dashboard_back_landing)
        );
        LinearLayout.LayoutParams landingParams =
                new LinearLayout.LayoutParams(-1, -2);
        landingParams.topMargin = dp(10);
        landing.setOnClickListener(v -> {
            Intent intent = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
            finish();
        });
        content.addView(landing, landingParams);
    }

    private void renderParentActions(Snapshot snapshot) {
        if (snapshot.students.isEmpty()) {
            content.addView(EduNoorCard.create(this, "", getString(R.string.dashboard_view_children),
                    getString(R.string.dashboard_no_students), ""), cardParams());
            return;
        }
        Student selected = snapshot.students.get(0);
        for (Student child : snapshot.students) {
            if (child.id.equals(selectedChildId)) selected = child;
        }
        Student child = selected;
        selectedChildId = child.id;
        boolean multiple = snapshot.students.size() > 1;
        LinearLayout profile = EduNoorCard.create(this,
                getString(R.string.dashboard_view_children), studentName(child),
                className(child, snapshot.classes),
                multiple ? getString(R.string.dashboard_switch_child) : "");
        if (multiple) profile.setOnClickListener(v -> chooseStudent(snapshot.students, child.id, item -> {
            selectedChildId = item.id;
            render(snapshot);
        }));
        content.addView(profile, cardParams());

        List<Fee> childFees = new ArrayList<>();
        for (Fee fee : snapshot.fees) if (child.id.equals(fee.studentId)) childFees.add(fee);
        addAction(getString(R.string.dashboard_progress),
                getString(R.string.dashboard_quran_level) + " · " +
                        (child.quranLevel == null || child.quranLevel.trim().isEmpty()
                                ? getString(R.string.dashboard_not_available) : child.quranLevel),
                () -> showStudents(java.util.Collections.singletonList(child), snapshot.classes));
        addAction(getString(R.string.dashboard_attendance), getString(R.string.dashboard_attendance_parent),
                () -> showChildAttendance(child.id));
        addAction(getString(R.string.dashboard_view_fees), getString(R.string.dashboard_fees_subtitle),
                () -> showFees(childFees, java.util.Collections.singletonList(child), false));
    }

    private String studentName(Student student) {
        return student.fullName == null || student.fullName.trim().isEmpty()
                ? getString(R.string.dashboard_unnamed_student) : student.fullName;
    }

    private String className(Student student, List<ClassGroup> classes) {
        for (ClassGroup group : classes) if (group.id.equals(student.classId)) return group.name;
        return getString(R.string.dashboard_not_available);
    }

    private void chooseStudent(List<Student> students, String selected, java.util.function.Consumer<Student> chosen) {
        if (students.isEmpty()) {
            showDialog(getString(R.string.dashboard_students), getString(R.string.dashboard_no_students));
            return;
        }
        String[] names = new String[students.size()];
        int checked = -1;
        for (int i = 0; i < students.size(); i++) {
            names[i] = studentName(students.get(i));
            if (students.get(i).id.equals(selected)) checked = i;
        }
        new AlertDialog.Builder(this).setTitle(R.string.dashboard_students)
                .setSingleChoiceItems(names, checked, (dialog, which) -> {
                    dialog.dismiss();
                    chosen.accept(students.get(which));
                }).setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void chooseAttendanceClass(Snapshot snapshot) {
        List<ClassGroup> groups = new ArrayList<>();
        for (ClassGroup group : snapshot.classes) if (group.active) groups.add(group);
        if (groups.isEmpty()) {
            showDialog(getString(R.string.dashboard_attendance), getString(R.string.dashboard_no_classes));
            return;
        }
        String[] names = new String[groups.size()];
        for (int i = 0; i < names.length; i++) names[i] = groups.get(i).name;
        new AlertDialog.Builder(this).setTitle(R.string.dashboard_classes)
                .setItems(names, (dialog, which) -> chooseAttendanceDate(groups.get(which).id))
                .setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void chooseAttendanceDate(String classId) {
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Africa/Dar_es_Salaam"));
        android.app.DatePickerDialog picker = new android.app.DatePickerDialog(this,
                (view, year, month, day) -> loadAttendance(classId,
                        java.time.LocalDate.of(year, month + 1, day)),
                today.getYear(), today.getMonthValue() - 1, today.getDayOfMonth());
        picker.getDatePicker().setMaxDate(today.atTime(12, 0)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli());
        picker.show();
    }

    private void loadAttendance(String classId, java.time.LocalDate date) {
        readDashboard(database -> {
            requireActiveUstadh(database);
            ClassGroup group = new ClassRepository(database).findById(classId);
            if (group == null || !group.active || !TenantPolicy.sameMadrassa(madrassaId, group.madrassaId)) {
                throw new SecurityException("Class unavailable");
            }
            List<Student> roster = new ArrayList<>();
            for (Student student : new StudentRepository(database).findByMadrassa(madrassaId)) {
                if (student.active && classId.equals(student.classId)) roster.add(student);
            }
            List<Attendance> records = new AttendanceRepository(database).findByClassAndDate(classId, date.toString());
            return () -> showAttendanceRoster(group, date, roster, records);
        });
    }

    private void showAttendanceRoster(ClassGroup group, java.time.LocalDate date,
                                      List<Student> roster, List<Attendance> records) {
        String title = group.name + " · " + date;
        if (roster.isEmpty()) {
            showDialog(title, getString(R.string.dashboard_no_students));
            return;
        }
        java.util.Map<String, AttendanceStatus> statusByStudent = new java.util.HashMap<>();
        for (Attendance record : records) statusByStudent.put(record.studentId, record.status);
        String[] rows = new String[roster.size()];
        for (int i = 0; i < rows.length; i++) {
            Student student = roster.get(i);
            rows[i] = studentName(student) + "\n" + attendanceLabel(statusByStudent.get(student.id));
        }
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(rows, (dialog, which) -> selectAttendance(group.id, date, roster.get(which),
                        statusByStudent.get(roster.get(which).id)))
                .setNeutralButton(R.string.dashboard_attendance_date, (dialog, which) -> chooseAttendanceDate(group.id))
                .setNegativeButton(R.string.dialog_cancel, null).show();
    }

    private void selectAttendance(String classId, java.time.LocalDate date, Student student,
                                  AttendanceStatus current) {
        AttendanceStatus[] statuses = AttendanceStatus.values();
        String[] labels = new String[statuses.length];
        for (int i = 0; i < labels.length; i++) labels[i] = attendanceLabel(statuses[i]);
        new AlertDialog.Builder(this).setTitle(studentName(student))
                .setSingleChoiceItems(labels, current == null ? -1 : current.ordinal(), (dialog, which) -> {
                    dialog.dismiss();
                    writeDashboard(database -> saveAttendance(database, classId, date.toString(),
                            student.id, statuses[which]), () -> loadAttendance(classId, date));
                }).setNegativeButton(R.string.dialog_cancel, (dialog, which) -> loadAttendance(classId, date))
                .show();
    }

    private boolean saveAttendance(EduNoorDatabase database, String classId, String date,
                                   String studentId, AttendanceStatus status) {
        requireActiveUstadh(database);
        StudentRepository students = new StudentRepository(database);
        ClassRepository classes = new ClassRepository(database);
        Student student = students.findById(studentId);
        ClassGroup group = classes.findById(classId);
        if (student == null || !student.active || !classId.equals(student.classId)
                || group == null || !group.active
                || !TenantPolicy.sameMadrassa(madrassaId, student.madrassaId)
                || !TenantPolicy.sameMadrassa(madrassaId, group.madrassaId)) return false;
        AttendanceRepository repository = new AttendanceRepository(database);
        AttendanceService service = new AttendanceService(repository, students, classes, madrassaId);
        for (Attendance record : repository.findByClassAndDate(classId, date)) {
            if (studentId.equals(record.studentId)) {
                record.status = status;
                record.recordedBy = ustadhId;
                return service.update(record).isSuccess();
            }
        }
        Attendance record = new Attendance();
        record.studentId = studentId;
        record.classId = classId;
        record.date = date;
        record.status = status;
        record.recordedBy = ustadhId;
        return service.record(record).isSuccess();
    }

    private void showChildAttendance(String childId) {
        readDashboard(database -> {
            Parent parent = new ParentRepository(database).findById(parentId);
            Student child = new StudentRepository(database).findById(childId);
            if (!ParentAccessPolicy.canAccessStudent(parent, child)
                    || !TenantPolicy.sameMadrassa(madrassaId, child.madrassaId)) {
                throw new SecurityException("Child unavailable");
            }
            List<Attendance> records = new AttendanceRepository(database).findByStudent(childId);
            List<String> rows = new ArrayList<>();
            ClassRepository classes = new ClassRepository(database);
            for (Attendance record : records) {
                ClassGroup group = classes.findById(record.classId);
                if (group != null && TenantPolicy.sameMadrassa(madrassaId, group.madrassaId)) {
                    rows.add(record.date + " · " + attendanceLabel(record.status));
                }
                if (rows.size() == 30) break;
            }
            return () -> showDialog(getString(R.string.dashboard_attendance),
                    rows.isEmpty() ? getString(R.string.dashboard_attendance_empty) : String.join("\n", rows));
        });
    }

    private String attendanceLabel(AttendanceStatus status) {
        int[] labels = {R.string.dashboard_attendance_present, R.string.dashboard_attendance_absent,
                R.string.dashboard_attendance_late, R.string.dashboard_attendance_excused};
        return getString(status == null ? R.string.dashboard_attendance_unmarked : labels[status.ordinal()]);
    }

    private void readDashboard(java.util.function.Function<EduNoorDatabase, Runnable> query) {
        worker.execute(() -> {
            try (EduNoorDatabase database = new EduNoorDatabase(this)) {
                requireActiveMadrassa(database);
                postDashboard(query.apply(database));
            } catch (RuntimeException error) {
                postDashboard(() -> android.widget.Toast.makeText(this,
                        R.string.dashboard_data_unavailable, android.widget.Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void writeDashboard(java.util.function.Predicate<EduNoorDatabase> mutation) {
        writeDashboard(mutation, () -> worker.execute(this::loadSnapshot));
    }

    private void writeDashboard(java.util.function.Predicate<EduNoorDatabase> mutation, Runnable updated) {
        worker.execute(() -> {
            boolean saved = false;
            try (EduNoorDatabase database = new EduNoorDatabase(this)) {
                android.database.sqlite.SQLiteDatabase writable = database.getWritableDatabase();
                writable.beginTransaction();
                try {
                    requireActiveMadrassa(database);
                    if (mutation.test(database)) {
                        writable.setTransactionSuccessful();
                        saved = true;
                    }
                } finally {
                    writable.endTransaction();
                }
            } catch (RuntimeException ignored) {
                saved = false;
            }
            boolean success = saved;
            postDashboard(() -> {
                android.widget.Toast.makeText(this, success ? R.string.dashboard_record_saved
                        : R.string.dashboard_record_failed, android.widget.Toast.LENGTH_SHORT).show();
                if (success) updated.run();
            });
        });
    }

    private void postDashboard(Runnable action) {
        ui.post(() -> {
            if (!isFinishing() && !isDestroyed()) action.run();
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("selected_child", selectedChildId);
        super.onSaveInstanceState(state);
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        return params;
    }

    private void addSummary(Snapshot snapshot) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(14), dp(16), dp(10));
        panel.setBackgroundResource(R.drawable.edunoor_canvas);

        TextView title = text(
                getString(R.string.dashboard_snapshot),
                15,
                getColor(R.color.edunoor_walnut),
                true
        );
        panel.addView(title);

        addSummaryRow(
                panel,
                getString(R.string.dashboard_students),
                String.valueOf(snapshot.students.size())
        );
        addSummaryRow(
                panel,
                getString(R.string.dashboard_classes),
                String.valueOf(snapshot.classes.size())
        );
        addSummaryRow(
                panel,
                getString(R.string.dashboard_programmes),
                String.valueOf(snapshot.programmes.size())
        );
        addSummaryRow(
                panel,
                getString(R.string.dashboard_fees),
                String.valueOf(snapshot.fees.size())
        );
        addSummaryRow(
                panel,
                getString(R.string.dashboard_progress),
                String.valueOf(snapshot.progressCount)
        );

        content.addView(panel, cardParams());
    }

    private void addSummaryRow(
            LinearLayout panel,
            String label,
            String value
    ) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(34));

        TextView labelView = text(
                label,
                12.5f,
                getColor(R.color.edunoor_muted),
                false
        );
        row.addView(labelView, new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1
        ));

        TextView valueView = text(
                value,
                14,
                getColor(R.color.edunoor_walnut),
                true
        );
        valueView.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(valueView, new LinearLayout.LayoutParams(
                dp(48),
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        panel.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addAction(
            String title,
            String subtitle,
            Runnable action
    ) {
        LinearLayout card = EduNoorCard.create(
                this,
                "",
                title,
                title.equals(getString(R.string.dashboard_progress)) ? subtitle : "",
                "›"
        );
        card.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-1, -2);
        content.addView(card, params);
    }

    private void showStudents(List<Student> students, List<ClassGroup> classes) {
        StringBuilder message = new StringBuilder();
        for (Student student : students) {
            if (message.length() > 0) {
                message.append("\n\n");
            }
            message.append(student.fullName == null
                    ? getString(R.string.dashboard_unnamed_student)
                    : student.fullName);
            message.append("\n")
                    .append(getString(R.string.dashboard_class_value))
                    .append(": ")
                    .append(className(student, classes))
                    .append("\n")
                    .append(getString(R.string.dashboard_quran_level))
                    .append(": ")
                    .append(student.quranLevel == null
                            ? getString(R.string.dashboard_not_available)
                            : student.quranLevel);
        }
        showDialog(
                getString(R.string.dashboard_students),
                message.length() == 0
                        ? getString(R.string.dashboard_no_students)
                        : message.toString()
        );
    }

    private void showClasses(
            List<ClassGroup> classes,
            List<Student> students
    ) {
        StringBuilder message = new StringBuilder();
        for (ClassGroup group : classes) {
            if (message.length() > 0) {
                message.append("\n");
            }
            message.append(group.name == null
                    ? getString(R.string.dashboard_not_available)
                    : group.name);
            if (group.code != null && !group.code.trim().isEmpty()) {
                message.append("  (").append(group.code).append(")");
            }
            int count = 0;
            for (Student student : students) {
                if (group.id.equals(student.classId)) {
                    count++;
                }
            }
            message.append("  •  ").append(count);
        }
        showDialog(
                getString(R.string.dashboard_classes),
                message.length() == 0
                        ? getString(R.string.dashboard_no_classes)
                        : message.toString()
        );
    }

    private void showAcademic(
            List<Programme> programmes,
            List<Student> students
    ) {
        StringBuilder message = new StringBuilder();
        for (Programme programme : programmes) {
            if (message.length() > 0) {
                message.append("\n\n");
            }
            message.append(programme.name);
            if (!programme.active) {
                message.append("  •  ")
                        .append(getString(R.string.dashboard_inactive));
            }
        }
        if (message.length() == 0) {
            message.append(getString(R.string.dashboard_no_programmes));
        }
        showDialog(
                getString(R.string.dashboard_academic),
                message.toString()
        );
    }

    private void showFees(List<Fee> fees, List<Student> students, boolean manageFees) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(R.string.dashboard_fees)
                .setNegativeButton(R.string.dialog_cancel, null);
        if (manageFees) {
            dialog.setNeutralButton(R.string.dashboard_fee_add, (view, which) ->
                    chooseStudent(activeStudents(students), null, this::addFee));
        }
        if (fees.isEmpty()) {
            dialog.setMessage(R.string.dashboard_no_fees).show();
            return;
        }
        String[] rows = new String[fees.size()];
        for (int i = 0; i < rows.length; i++) {
            Fee fee = fees.get(i);
            String name = getString(R.string.dashboard_unnamed_student);
            for (Student student : students) {
                if (student.id.equals(fee.studentId)) {
                    name = studentName(student);
                    break;
                }
            }
            rows[i] = name + " · " + fee.type + "\n" + feeAmount(fee) + " · " + feeStatusLabel(fee.status);
        }
        dialog.setItems(rows, (view, i) -> showFee(fees.get(i), manageFees)).show();
    }

    private List<Student> activeStudents(List<Student> students) {
        List<Student> active = new ArrayList<>();
        for (Student student : students) if (student.active) active.add(student);
        return active;
    }

    private void assignClass(Snapshot snapshot) {
        List<ClassGroup> groups = new ArrayList<>();
        for (ClassGroup group : snapshot.classes) if (group.active) groups.add(group);
        if (groups.isEmpty()) {
            showDialog(getString(R.string.dashboard_classes), getString(R.string.dashboard_no_classes));
            return;
        }
        String[] names = new String[groups.size()];
        for (int i = 0; i < names.length; i++) names[i] = groups.get(i).name;
        chooseStudent(activeStudents(snapshot.students), null, student -> new AlertDialog.Builder(this)
                .setTitle(studentName(student))
                .setItems(names, (dialog, index) -> writeDashboard(database -> {
                    if (!requireActiveUstadh(database).headUstadh) return false;
                    return new com.zamcan.madrassa.domain.students.StudentClassAssignmentService(
                            new StudentRepository(database), new ClassRepository(database),
                            MadrassaAccessContext.forMadrassa(madrassaId))
                            .assign(student.id, groups.get(index).id).isSuccess();
                })).setNegativeButton(R.string.dialog_cancel, null).show());
    }

    private void addFee(Student student) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(18), dp(8), dp(18), 0);
        EditText name = new EditText(this);
        name.setHint(R.string.dashboard_fee_name);
        name.setSingleLine(true);
        fields.addView(name, new LinearLayout.LayoutParams(-1, -2));
        EditText amount = new EditText(this);
        amount.setHint(R.string.dashboard_fee_amount);
        amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        fields.addView(amount, new LinearLayout.LayoutParams(-1, -2));
        EditText deadline = new EditText(this);
        deadline.setHint(R.string.dashboard_fee_deadline);
        deadline.setSingleLine(true);
        fields.addView(deadline, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.dashboard_fee_add) + " · " + studentName(student))
                .setView(fields).setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dashboard_save_class, null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String type = name.getText().toString().trim();
            if (type.isEmpty()) {
                name.setError(getString(R.string.dashboard_fee_name));
                return;
            }
            double value;
            try {
                value = Double.parseDouble(amount.getText().toString().trim()
                        .replace(',', '.').replace('٫', '.'));
                if (!Double.isFinite(value) || value <= 0) throw new NumberFormatException();
            } catch (NumberFormatException invalid) {
                amount.setError(getString(R.string.dashboard_fee_amount));
                return;
            }
            String rawDate = deadline.getText().toString().trim();
            String due;
            try {
                due = rawDate.isEmpty() ? null : java.time.LocalDate.parse(rawDate).toString();
            } catch (java.time.format.DateTimeParseException invalid) {
                deadline.setError(getString(R.string.dashboard_fee_deadline));
                return;
            }
            dialog.dismiss();
            writeDashboard(database -> {
                if (!requireActiveUstadh(database).headUstadh) return false;
                Fee fee = new Fee();
                fee.studentId = student.id;
                fee.type = type;
                fee.amount = value;
                fee.deadline = due;
                return new FeeService(new FeeRepository(database), new StudentRepository(database), madrassaId)
                        .createFee(fee).isSuccess();
            });
        });
    }

    private String feeAmount(Fee fee) {
        return java.text.NumberFormat.getNumberInstance().format(fee.amount) + " TZS";
    }

    private void showFee(Fee fee, boolean manageFees) {
        String deadline = fee.deadline == null || fee.deadline.trim().isEmpty()
                ? getString(R.string.dashboard_not_available) : fee.deadline;
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(fee.type)
                .setMessage(getString(R.string.dashboard_fee_details,
                        feeAmount(fee), deadline, feeStatusLabel(fee.status)))
                .setNegativeButton(R.string.dialog_cancel, null);
        boolean report = "parent".equals(role) && (fee.status == FeeStatus.UNPAID || fee.status == FeeStatus.OVERDUE);
        boolean confirm = manageFees && fee.status == FeeStatus.PENDING;
        if (report || confirm) {
            dialog.setPositiveButton(report ? R.string.dashboard_fee_report : R.string.dashboard_fee_confirm,
                    (view, which) -> new AlertDialog.Builder(this)
                            .setMessage(report ? R.string.dashboard_fee_report_prompt : R.string.dashboard_fee_confirm_prompt)
                            .setNegativeButton(R.string.dialog_cancel, null)
                            .setPositiveButton(R.string.dialog_ok, (prompt, choice) ->
                                    writeDashboard(database -> updateFee(database, fee.id, confirm)))
                            .show());
        }
        dialog.show();
    }

    private boolean updateFee(EduNoorDatabase database, String feeId, boolean confirm) {
        FeeRepository fees = new FeeRepository(database);
        StudentRepository students = new StudentRepository(database);
        Fee fee = fees.findById(feeId);
        if (fee == null || !TenantPolicy.sameMadrassa(madrassaId, fee.madrassaId)) return false;
        FeeService service = new FeeService(fees, students, madrassaId);
        if (confirm) {
            if (!requireActiveUstadh(database).headUstadh) return false;
            return service.confirmPayment(feeId, ustadhId).isSuccess();
        }
        Student student = students.findById(fee.studentId);
        Parent parent = new ParentRepository(database).findById(parentId);
        return ParentAccessPolicy.canAccessStudent(parent, student)
                && TenantPolicy.sameMadrassa(madrassaId, student.madrassaId)
                && service.submitPayment(feeId, parentId).isSuccess();
    }

    private void showSchoolContact() {
        readDashboard(database -> {
            Madrassa school = requireActiveMadrassa(database);
            return () -> new AlertDialog.Builder(this).setTitle(school.name)
                    .setMessage((school.phone == null ? "" : school.phone) + "\n"
                            + (school.email == null ? "" : school.email))
                    .setPositiveButton(R.string.manage_call, (dialog, which) -> {
                        if (school.phone == null || school.phone.trim().isEmpty()) return;
                        try {
                            startActivity(new Intent(Intent.ACTION_DIAL,
                                    android.net.Uri.fromParts("tel", school.phone, null)));
                        } catch (android.content.ActivityNotFoundException unavailable) {
                            android.widget.Toast.makeText(this, R.string.quran_unavailable,
                                    android.widget.Toast.LENGTH_SHORT).show();
                        }
                    }).setNegativeButton(R.string.dialog_cancel, null).show();
        });
    }

    private String feeStatusLabel(com.zamcan.madrassa.data.model.FeeStatus status) {
        if (status == null) {
            return getString(R.string.dashboard_not_available);
        }

        switch (status) {
            case UNPAID:
                return getString(R.string.fee_status_unpaid);
            case PENDING:
                return getString(R.string.fee_status_pending);
            case CONFIRMED:
                return getString(R.string.fee_status_confirmed);
            case PAID:
                return getString(R.string.fee_status_paid);
            case OVERDUE:
                return getString(R.string.fee_status_overdue);
            case CANCELLED:
                return getString(R.string.fee_status_cancelled);
            case LOCKED:
                return getString(R.string.fee_status_locked);
            default:
                return getString(R.string.dashboard_not_available);
        }
    }

    private void showDialog(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.dialog_ok, null)
                .show();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private static final class Snapshot {
        final String madrassaName;
        final List<Student> students;
        final List<ClassGroup> classes;
        final List<Programme> programmes;
        final List<Fee> fees;
        final int progressCount;
        final boolean ustadh;
        final boolean headUstadh;

        Snapshot(
                String madrassaName,
                List<Student> students,
                List<ClassGroup> classes,
                List<Programme> programmes,
                List<Fee> fees,
                int progressCount,
                boolean ustadh,
                boolean headUstadh
        ) {
            this.madrassaName = madrassaName;
            this.students = students;
            this.classes = classes;
            this.programmes = programmes;
            this.fees = fees;
            this.progressCount = progressCount;
            this.ustadh = ustadh;
            this.headUstadh = headUstadh;
        }
    }
}
