package com.zamcan.madrassa.management;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.core.validation.EduNoorRules;
import com.zamcan.madrassa.data.local.EduNoorDatabase;
import com.zamcan.madrassa.data.model.*;
import com.zamcan.madrassa.data.repository.*;
import com.zamcan.madrassa.domain.auth.Pbkdf2PasswordVerifier;
import com.zamcan.madrassa.domain.auth.parent.ParentProvisioningService;
import com.zamcan.madrassa.domain.authorization.MadrassaAccessContext;
import com.zamcan.madrassa.domain.authorization.UstadhAccessPolicy;
import com.zamcan.madrassa.domain.common.IdGenerator;
import com.zamcan.madrassa.domain.common.TenantPolicy;
import com.zamcan.madrassa.domain.students.StudentAdmissionService;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import com.zamcan.madrassa.ui.components.EduNoorCard;
import com.zamcan.madrassa.ui.components.FloatingOutlineField;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class SchoolManagementActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private String madrassaId;
    private String ustadhId;
    private LinearLayout content;
    private static final int EXPORT_REPORT = 52;

    public static Intent open(Activity activity, String madrassaId, String ustadhId) {
        return new Intent(activity, SchoolManagementActivity.class)
                .putExtra("madrassa", madrassaId).putExtra("ustadh", ustadhId);
    }

    @Override protected void attachBaseContext(Context context) {
        super.attachBaseContext(LanguageManager.wrap(context));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        madrassaId = getIntent().getStringExtra("madrassa");
        ustadhId = getIntent().getStringExtra("ustadh");
        if (madrassaId == null || ustadhId == null) {
            finish();
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.edunoor_background));
        root.setPadding(dp(16), dp(10), dp(16), dp(10));
        TextView back = EduNoorButton.secondary(this, getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish());
        root.addView(back);
        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(16), 0, dp(12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        read(database -> () -> {
            EduNoorCard.section(content, R.string.nav_accounts);
            action(R.string.manage_parent, R.string.manage_parent_detail, this::parentForm);
            action(R.string.manage_staff, R.string.manage_staff_detail, this::staffForm);
            action(R.string.manage_reset_parent, R.string.manage_reset_parent_detail, this::chooseParentReset);
            EduNoorCard.section(content, R.string.nav_students);
            action(R.string.manage_admit, R.string.manage_admit_detail, this::chooseAdmissionParent);
            action(R.string.manage_programme, R.string.manage_programme_detail, this::programmeForm);
            action(R.string.manage_levels, R.string.manage_levels_detail, () -> chooseStudent(false, this::levelForm));
            action(R.string.manage_archive, R.string.manage_archive_detail,
                    () -> chooseStudent(false, student -> archiveStudent(student, true)));
            action(R.string.manage_restore, R.string.manage_restore_detail,
                    () -> chooseStudent(true, student -> archiveStudent(student, false)));
            EduNoorCard.section(content, R.string.nav_records);
            action(R.string.backup_title, R.string.backup_management_detail,
                    () -> startActivity(com.zamcan.madrassa.backup.BackupActivity.exportSchool(this,madrassaId,ustadhId)));
            action(R.string.manage_export, R.string.manage_export_detail, this::exportReport);
            action(R.string.manage_message, R.string.manage_message_detail, this::chooseMessageParent);
        });
    }

    private void action(int title, int detail, Runnable action) {
        LinearLayout card = EduNoorCard.create(this, "", getString(title), "", null);
        card.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = 0;
        content.addView(card, params);
    }

    private void authorize(EduNoorDatabase database) {
        Madrassa madrassa = new MadrassaRepository(database).findById(madrassaId);
        Ustadh ustadh = new UstadhRepository(database).findById(ustadhId);
        if (madrassa == null || madrassa.approvalStatus != ApprovalStatus.ACTIVE
                || ustadh == null || !ustadh.active || !ustadh.headUstadh
                || !UstadhAccessPolicy.belongsToMadrassa(ustadh, madrassaId)) {
            throw new SecurityException("Head Ustadh access required");
        }
    }

    private interface Query { Runnable run(EduNoorDatabase database); }
    private interface Write { boolean run(EduNoorDatabase database); }

    private void read(Query query) {
        worker.execute(() -> {
            try (EduNoorDatabase database = new EduNoorDatabase(this)) {
                authorize(database);
                post(query.run(database));
            } catch (RuntimeException error) {
                post(() -> Toast.makeText(this, R.string.dashboard_data_unavailable, Toast.LENGTH_LONG).show());
            }
        });
    }

    private void save(AlertDialog dialog, Write write) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        dialog.setCancelable(false);
        worker.execute(() -> {
            boolean saved = false;
            try (EduNoorDatabase database = new EduNoorDatabase(this)) {
                android.database.sqlite.SQLiteDatabase writable = database.getWritableDatabase();
                writable.beginTransaction();
                try {
                    authorize(database);
                    if (write.run(database)) {
                        writable.setTransactionSuccessful();
                        saved = true;
                    }
                } finally {
                    writable.endTransaction();
                }
            } catch (RuntimeException error) {
                saved = false;
            }
            boolean success = saved;
            post(() -> {
                dialog.setCancelable(true);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                if (success) dialog.dismiss();
                Toast.makeText(this, success ? R.string.dashboard_record_saved
                        : R.string.manage_save_failed, Toast.LENGTH_LONG).show();
            });
        });
    }

    private void post(Runnable action) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) action.run(); });
    }

    private LinearLayout form() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(8));
        return form;
    }

    private FloatingOutlineField field(LinearLayout form, int label, boolean password) {
        FloatingOutlineField field = new FloatingOutlineField(this);
        field.setLabel(getString(label));
        if (password) {
            field.setPasswordMode();
            field.getEditText().setSaveEnabled(false);
        } else {
            field.setTextMode();
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        form.addView(field, params);
        return field;
    }

    private AlertDialog dialog(int title, LinearLayout form) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(scroll)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dashboard_save_class, null).create();
        dialog.show();
        return dialog;
    }

    private boolean required(FloatingOutlineField... fields) {
        for (FloatingOutlineField field : fields) {
            if (field.getTypedValue().trim().isEmpty()) {
                field.setErrorMessage(getString(R.string.manage_required));
                return false;
            }
        }
        return true;
    }

    private void parentForm() {
        LinearLayout form = form();
        FloatingOutlineField name = field(form, R.string.manage_full_name, false);
        FloatingOutlineField phone = field(form, R.string.manage_phone, false);
        phone.getEditText().setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        FloatingOutlineField password = field(form, R.string.manage_initial_password, true);
        password.getEditText().setSaveEnabled(false);
        AlertDialog dialog = dialog(R.string.manage_parent, form);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!required(name, phone, password)) return;
            String normalized = ParentProvisioningService.normalizePhone(phone.getTypedValue());
            if (normalized == null || !normalized.matches("[+][1-9][0-9]{7,14}")) {
                phone.setErrorMessage(getString(R.string.manage_phone_format));
                return;
            }
            String secret = password.getTypedValue();
            if (!EduNoorRules.validParentPassword(secret)) {
                password.setErrorMessage(getString(R.string.manage_password_rule));
                return;
            }
            String fullName = name.getTypedValue().trim();
            save(dialog, database -> new ParentProvisioningService(new ParentRepository(database),
                    new ParentProvisioningRepository(database), new Pbkdf2PasswordVerifier())
                    .provision(madrassaId, fullName, normalized, secret).status
                    == ParentProvisioningService.Status.SUCCESS);
        });
    }

    private void staffForm() {
        LinearLayout form = form();
        FloatingOutlineField name = field(form, R.string.manage_full_name, false);
        FloatingOutlineField phone = field(form, R.string.manage_phone, false);
        phone.getEditText().setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        FloatingOutlineField password = field(form, R.string.manage_initial_password, true);
        AlertDialog dialog = dialog(R.string.manage_staff, form);
        String id = IdGenerator.newId();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!required(name, phone, password)) return;
            String normalized = ParentProvisioningService.normalizePhone(phone.getTypedValue());
            if (normalized == null || !normalized.matches("[+][1-9][0-9]{7,14}")) {
                phone.setErrorMessage(getString(R.string.manage_phone_format));
                return;
            }
            String secret = password.getTypedValue();
            if (!EduNoorRules.validUstadhPassword(secret)) {
                password.setErrorMessage(getString(R.string.manage_ustadh_password_rule));
                return;
            }
            String fullName = name.getTypedValue().trim();
            save(dialog, database -> {
                UstadhRepository staff = new UstadhRepository(database);
                if (staff.existsByPhone(normalized)) return false;
                com.zamcan.madrassa.domain.auth.PasswordVerifier.PasswordHashResult hash =
                        new Pbkdf2PasswordVerifier().hash(secret);
                Ustadh ustadh = new Ustadh();
                ustadh.id = id;
                ustadh.madrassaId = madrassaId;
                ustadh.fullName = fullName;
                ustadh.phone = normalized;
                ustadh.active = true;
                staff.save(ustadh);
                if (staff.findById(id) == null) return false;
                AccountCredential credential = new AccountCredential();
                credential.id = IdGenerator.newId();
                credential.accountId = id;
                credential.madrassaId = madrassaId;
                credential.role = AccountRole.USTADH;
                credential.passwordHash = hash.hash;
                credential.passwordSalt = hash.salt;
                credential.active = true;
                credential.firstLogin = true;
                credential.createdAt = System.currentTimeMillis();
                credential.updatedAt = credential.createdAt;
                new CredentialRepository(database).save(credential);
                return true;
            });
        });
    }

    private void chooseMessageParent() {
        read(database -> {
            List<Parent> parents = new ArrayList<>();
            for (Parent parent : new ParentRepository(database).findByMadrassa(madrassaId)) {
                if (parent.active) parents.add(parent);
            }
            return () -> {
                if (parents.isEmpty()) {
                    Toast.makeText(this, R.string.manage_admission_needs, Toast.LENGTH_LONG).show();
                    return;
                }
                String[] names = new String[parents.size()];
                for (int i = 0; i < names.length; i++) names[i] = parents.get(i).fullName;
                new AlertDialog.Builder(this).setTitle(R.string.manage_choose_parent)
                        .setItems(names, (dialog, which) -> messageForm(parents.get(which)))
                        .setNegativeButton(R.string.dialog_cancel, null).show();
            };
        });
    }

    private void messageForm(Parent parent) {
        LinearLayout form = form();
        FloatingOutlineField message = field(form, R.string.manage_message, false);
        message.getEditText().setSingleLine(false);
        message.getEditText().setMinLines(3);
        AlertDialog dialog = dialog(R.string.manage_message, form);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(R.string.manage_open_sms);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!required(message)) return;
            String text = message.getTypedValue();
            read(database -> {
                Parent current = new ParentRepository(database).findById(parent.id);
                if (current == null || !current.active || !madrassaId.equals(current.madrassaId)) {
                    throw new SecurityException("Parent unavailable");
                }
                return () -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_SENDTO,
                                android.net.Uri.fromParts("smsto", current.phone, null)).putExtra("sms_body", text));
                        dialog.dismiss();
                    } catch (android.content.ActivityNotFoundException unavailable) {
                        Toast.makeText(this, R.string.quran_unavailable, Toast.LENGTH_SHORT).show();
                    }
                };
            });
        });
    }

    private void exportReport() {
        Intent export = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv").putExtra(Intent.EXTRA_TITLE, "EduNoor-students.csv");
        try {
            startActivityForResult(export, EXPORT_REPORT);
        } catch (android.content.ActivityNotFoundException unavailable) {
            Toast.makeText(this, R.string.manage_export_failed, Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT_REPORT || result != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri destination = data.getData();
        worker.execute(() -> {
            boolean success = false;
            try (EduNoorDatabase database = new EduNoorDatabase(this)) {
                authorize(database);
                List<Student> students = new StudentRepository(database).findByMadrassa(madrassaId);
                java.util.Map<String, String> classes = new java.util.HashMap<>();
                for (ClassGroup group : new ClassRepository(database).findByMadrassa(madrassaId)) {
                    classes.put(group.id, group.name);
                }
                try (java.io.OutputStream stream = getContentResolver().openOutputStream(destination, "wt")) {
                    if (stream == null) throw new java.io.IOException("Export unavailable");
                    java.io.Writer writer = new java.io.OutputStreamWriter(stream, java.nio.charset.StandardCharsets.UTF_8);
                    writer.write("\ufeff");
                    csv(writer, "Student", "Guardian", "Phone", "Class", "Quran level", "Hifz level", "Active");
                    for (Student student : students) {
                        csv(writer, student.fullName, student.parentGuardianName, student.mainPhone,
                                classes.get(student.classId), student.quranLevel, student.hifzLevel,
                                Boolean.toString(student.active));
                    }
                    writer.flush();
                    success = true;
                }
            } catch (Exception unavailable) {
                success = false;
            }
            boolean saved = success;
            post(() -> Toast.makeText(this, saved ? R.string.dashboard_record_saved : R.string.manage_export_failed,
                    Toast.LENGTH_LONG).show());
        });
    }

    private static void csv(java.io.Writer writer, String... fields) throws java.io.IOException {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) writer.write(',');
            String value = fields[i] == null ? "" : fields[i];
            String trimmed = value.trim();
            if (!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0) value = "'" + value;
            writer.write('"' + value.replace("\r", " ").replace("\n", " ").replace("\"", "\"\"") + '"');
        }
        writer.write("\r\n");
    }

    private void chooseParentReset() {
        read(database -> {
            List<Parent> parents = new ArrayList<>();
            for (Parent parent : new ParentRepository(database).findByMadrassa(madrassaId)) {
                if (parent.active) parents.add(parent);
            }
            return () -> {
                String[] names = new String[parents.size()];
                for (int i = 0; i < names.length; i++) names[i] = parents.get(i).fullName + " · " + parents.get(i).phone;
                if (names.length == 0) {
                    Toast.makeText(this, R.string.manage_admission_needs, Toast.LENGTH_SHORT).show();
                    return;
                }
                new AlertDialog.Builder(this).setTitle(R.string.manage_reset_parent)
                        .setItems(names, (dialog, which) -> resetParent(parents.get(which)))
                        .setNegativeButton(R.string.dialog_cancel, null).show();
            };
        });
    }

    private void resetParent(Parent original) {
        LinearLayout form = form();
        FloatingOutlineField password = field(form, R.string.manage_initial_password, true);
        AlertDialog dialog = dialog(R.string.manage_reset_parent, form);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String secret = password.getTypedValue();
            if (!EduNoorRules.validParentPassword(secret)) {
                password.setErrorMessage(getString(R.string.manage_password_rule));
                return;
            }
            new AlertDialog.Builder(this).setTitle(original.fullName)
                    .setMessage(R.string.manage_reset_parent_detail)
                    .setNegativeButton(R.string.dialog_cancel, null)
                    .setPositiveButton(R.string.dialog_ok, (confirm, choice) -> save(dialog, database -> {
                        ParentRepository parents = new ParentRepository(database);
                        Parent parent = parents.findById(original.id);
                        if (parent == null || !parent.active || !madrassaId.equals(parent.madrassaId)) return false;
                        CredentialRepository credentials = new CredentialRepository(database);
                        AccountCredential credential = credentials.findByAccount(parent.id, AccountRole.PARENT);
                        if (!com.zamcan.madrassa.domain.auth.CredentialPolicy.belongsToMadrassa(credential, madrassaId)) {
                            return false;
                        }
                        com.zamcan.madrassa.domain.auth.PasswordVerifier.PasswordHashResult hash =
                                new Pbkdf2PasswordVerifier().hash(secret);
                        credential.passwordHash = hash.hash;
                        credential.passwordSalt = hash.salt;
                        credential.firstLogin = true;
                        credential.updatedAt = System.currentTimeMillis();
                        credentials.update(credential);
                        parent.firstLogin = true;
                        parents.update(parent);
                        return true;
                    })).show();
        });
    }

    private void chooseAdmissionParent() {
        read(database -> {
            List<Parent> parents = new ArrayList<>();
            for (Parent parent : new ParentRepository(database).findByMadrassa(madrassaId)) {
                if (parent.active) parents.add(parent);
            }
            List<ClassGroup> classes = new ClassRepository(database).findActiveByMadrassa(madrassaId);
            List<Programme> programmes = new ProgrammeRepository(database).findActiveByMadrassa(madrassaId);
            return () -> {
                if (parents.isEmpty() || classes.isEmpty()) {
                    Toast.makeText(this, R.string.manage_admission_needs, Toast.LENGTH_LONG).show();
                    return;
                }
                String[] names = new String[parents.size()];
                for (int i = 0; i < names.length; i++) names[i] = parents.get(i).fullName + " · " + parents.get(i).phone;
                new AlertDialog.Builder(this).setTitle(R.string.manage_choose_parent)
                        .setItems(names, (dialog, which) -> admissionForm(parents.get(which), classes, programmes))
                        .setNegativeButton(R.string.dialog_cancel, null).show();
            };
        });
    }

    private void admissionForm(Parent parent, List<ClassGroup> classes, List<Programme> programmes) {
        LinearLayout form = form();
        FloatingOutlineField name = field(form, R.string.manage_full_name, false);
        FloatingOutlineField emergency = field(form, R.string.manage_emergency, false);
        emergency.getEditText().setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        FloatingOutlineField quran = field(form, R.string.manage_quran_level, false);
        FloatingOutlineField hifz = field(form, R.string.manage_hifz_level, false);
        android.widget.Spinner classPicker = new android.widget.Spinner(this);
        String[] classNames = new String[classes.size()];
        for (int i = 0; i < classNames.length; i++) classNames[i] = classes.get(i).name;
        classPicker.setAdapter(new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, classNames));
        classPicker.setContentDescription(getString(R.string.dashboard_classes));
        form.addView(classPicker, new LinearLayout.LayoutParams(-1, dp(52)));
        List<android.widget.CheckBox> options = new ArrayList<>();
        for (Programme programme : programmes) {
            android.widget.CheckBox option = new android.widget.CheckBox(this);
            option.setText(programme.name);
            option.setChecked(programme.defaultProgramme);
            form.addView(option);
            options.add(option);
        }
        AlertDialog dialog = dialog(R.string.manage_admit, form);
        String studentId = IdGenerator.newId();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!required(name, quran, hifz)) return;
            String contact = emergency.getTypedValue().trim();
            String normalized = contact.isEmpty() ? null : ParentProvisioningService.normalizePhone(contact);
            if (!contact.isEmpty() && (normalized == null || !normalized.matches("[+][1-9][0-9]{7,14}"))) {
                emergency.setErrorMessage(getString(R.string.manage_phone_format));
                return;
            }
            Student student = new Student();
            student.id = studentId;
            student.madrassaId = madrassaId;
            student.fullName = name.getTypedValue().trim();
            student.parentGuardianName = parent.fullName;
            student.mainPhone = parent.phone;
            student.emergencyPhone = normalized;
            student.classId = classes.get(classPicker.getSelectedItemPosition()).id;
            student.quranLevel = quran.getTypedValue().trim();
            student.hifzLevel = hifz.getTypedValue().trim();
            student.active = true;
            for (int i = 0; i < options.size(); i++) {
                if (options.get(i).isChecked()) student.programmeIds.add(programmes.get(i).id);
            }
            save(dialog, database -> {
                new StudentAdmissionService(new ParentRepository(database), new StudentRepository(database),
                        new ClassRepository(database), new ProgrammeRepository(database),
                        new StudentAdmissionRepository(database), MadrassaAccessContext.forMadrassa(madrassaId))
                        .admit(student, parent.id);
                return true;
            });
        });
    }

    private void programmeForm() {
        LinearLayout form = form();
        FloatingOutlineField name = field(form, R.string.manage_programme_name, false);
        AlertDialog dialog = dialog(R.string.manage_programme, form);
        String programmeId = IdGenerator.newId();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!required(name)) return;
            String value = name.getTypedValue().trim();
            save(dialog, database -> {
                ProgrammeRepository repository = new ProgrammeRepository(database);
                for (Programme existing : repository.findByMadrassa(madrassaId)) {
                    if (existing.name.equalsIgnoreCase(value)) return false;
                }
                Programme programme = new Programme();
                programme.id = programmeId;
                programme.madrassaId = madrassaId;
                programme.name = value;
                programme.category = "ISLAMIC";
                programme.active = true;
                return repository.save(programme);
            });
        });
    }

    private void chooseStudent(boolean archived, Consumer<Student> choose) {
        read(database -> {
            List<Student> students = new ArrayList<>();
            for (Student student : new StudentRepository(database).findByMadrassa(madrassaId)) {
                if (student.active != archived) students.add(student);
            }
            return () -> {
                String[] names = new String[students.size()];
                for (int i = 0; i < names.length; i++) names[i] = students.get(i).fullName;
                if (names.length == 0) {
                    Toast.makeText(this, R.string.dashboard_no_students, Toast.LENGTH_SHORT).show();
                    return;
                }
                new AlertDialog.Builder(this).setTitle(R.string.dashboard_students)
                        .setItems(names, (dialog, which) -> choose.accept(students.get(which)))
                        .setNegativeButton(R.string.dialog_cancel, null).show();
            };
        });
    }

    private Student student(EduNoorDatabase database, String id) {
        Student student = new StudentRepository(database).findById(id);
        if (student == null || !TenantPolicy.sameMadrassa(madrassaId, student.madrassaId)) {
            throw new SecurityException("Student unavailable");
        }
        return student;
    }

    private void levelForm(Student original) {
        LinearLayout form = form();
        FloatingOutlineField quran = field(form, R.string.manage_quran_level, false);
        FloatingOutlineField hifz = field(form, R.string.manage_hifz_level, false);
        quran.setValue(original.quranLevel);
        hifz.setValue(original.hifzLevel);
        AlertDialog dialog = dialog(R.string.manage_levels, form);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!required(quran, hifz)) return;
            String quranValue = quran.getTypedValue().trim();
            String hifzValue = hifz.getTypedValue().trim();
            save(dialog, database -> {
                Student current = student(database, original.id);
                if (!current.active) return false;
                current.quranLevel = quranValue;
                current.hifzLevel = hifzValue;
                new StudentRepository(database).update(current);
                return true;
            });
        });
    }

    private void archiveStudent(Student original, boolean archive) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(original.fullName)
                .setMessage(archive ? R.string.manage_archive_detail : R.string.manage_restore_detail)
                .setPositiveButton(R.string.dialog_ok, null)
                .setNegativeButton(R.string.dialog_cancel, null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save(dialog, database -> {
            Student current = student(database, original.id);
            current.active = !archive;
            new StudentRepository(database).update(current);
            return true;
        }));
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
