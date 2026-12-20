package com.zamcan.madrassa.management;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.data.local.EduNoorDatabase;
import com.zamcan.madrassa.data.model.*;
import com.zamcan.madrassa.data.repository.*;
import com.zamcan.madrassa.domain.auth.CredentialPolicy;
import com.zamcan.madrassa.domain.auth.PasswordVerifier;
import com.zamcan.madrassa.domain.auth.Pbkdf2PasswordVerifier;
import com.zamcan.madrassa.ui.components.EduNoorButton;
import com.zamcan.madrassa.ui.components.FloatingOutlineField;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PasswordActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    public static Intent open(Activity activity, String madrassaId, String accountId, boolean parent) {
        return new Intent(activity, PasswordActivity.class).putExtra("madrassa", madrassaId)
                .putExtra("account", accountId).putExtra("parent", parent);
    }

    @Override protected void attachBaseContext(Context context) {
        super.attachBaseContext(LanguageManager.wrap(context));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String accountId = getIntent().getStringExtra("account");
        String madrassaId = getIntent().getStringExtra("madrassa");
        boolean parent = getIntent().getBooleanExtra("parent", false);
        if (accountId == null || madrassaId == null) { finish(); return; }
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(22), dp(18), dp(22), dp(22));
        form.setBackgroundColor(getColor(R.color.edunoor_background));
        TextView back = EduNoorButton.secondary(this, getString(R.string.navigation_back));
        back.setOnClickListener(v -> finish());
        form.addView(back);
        TextView title = new TextView(this);
        title.setText(R.string.manage_password);
        title.setTextSize(24);
        title.setTextColor(getColor(R.color.edunoor_walnut));
        title.setPadding(0, dp(22), 0, dp(16));
        form.addView(title);
        FloatingOutlineField current = field(form, R.string.manage_current_password);
        FloatingOutlineField next = field(form, R.string.manage_new_password);
        FloatingOutlineField repeat = field(form, R.string.manage_repeat_password);
        TextView save = EduNoorButton.primary(this, getString(R.string.dashboard_save_class));
        form.addView(save);
        save.setOnClickListener(v -> {
            String oldPassword = current.getTypedValue();
            String newPassword = next.getTypedValue();
            AccountRole role = parent ? AccountRole.PARENT : AccountRole.USTADH;
            if (!CredentialPolicy.validNewPassword(role, newPassword)) {
                next.setErrorMessage(getString(parent ? R.string.manage_password_rule
                        : R.string.manage_ustadh_password_rule));
                return;
            }
            if (!newPassword.equals(repeat.getTypedValue())) {
                repeat.setErrorMessage(getString(R.string.manage_password_mismatch));
                return;
            }
            save.setEnabled(false);
            worker.execute(() -> {
                boolean changed = false;
                try (EduNoorDatabase database = new EduNoorDatabase(this)) {
                    android.database.sqlite.SQLiteDatabase writable = database.getWritableDatabase();
                    writable.beginTransaction();
                    try {
                        Madrassa school = new MadrassaRepository(database).findById(madrassaId);
                        if (school == null || school.approvalStatus != ApprovalStatus.ACTIVE) {
                            throw new SecurityException("School unavailable");
                        }
                        CredentialRepository repository = new CredentialRepository(database);
                        AccountCredential credential = repository.findByAccount(accountId, role);
                        Parent parentRecord = parent ? new ParentRepository(database).findById(accountId) : null;
                        Ustadh ustadh = parent ? null : new UstadhRepository(database).findById(accountId);
                        boolean validAccount = parent ? parentRecord != null && parentRecord.active
                                && madrassaId.equals(parentRecord.madrassaId)
                                : ustadh != null && ustadh.active && madrassaId.equals(ustadh.madrassaId);
                        Pbkdf2PasswordVerifier verifier = new Pbkdf2PasswordVerifier();
                        if (!validAccount || !CredentialPolicy.belongsToMadrassa(credential, madrassaId)
                                || !verifier.matches(oldPassword, credential.passwordHash, credential.passwordSalt)) {
                            throw new SecurityException("Invalid current password");
                        }
                        PasswordVerifier.PasswordHashResult hash = verifier.hash(newPassword);
                        credential.passwordHash = hash.hash;
                        credential.passwordSalt = hash.salt;
                        credential.firstLogin = false;
                        credential.updatedAt = System.currentTimeMillis();
                        repository.update(credential);
                        if (parentRecord != null) {
                            parentRecord.firstLogin = false;
                            new ParentRepository(database).update(parentRecord);
                        }
                        writable.setTransactionSuccessful();
                        changed = true;
                    } finally {
                        writable.endTransaction();
                    }
                } catch (RuntimeException ignored) {
                    changed = false;
                }
                boolean success = changed;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    save.setEnabled(true);
                    current.setValue("");
                    next.setValue("");
                    repeat.setValue("");
                    Toast.makeText(this, success ? R.string.dashboard_record_saved
                            : R.string.manage_password_failed, Toast.LENGTH_LONG).show();
                    if (success) finish();
                });
            });
        });
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(form);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(scroll);
    }

    private FloatingOutlineField field(LinearLayout form, int label) {
        FloatingOutlineField field = new FloatingOutlineField(this);
        field.setLabel(getString(label));
        field.setPasswordMode();
        field.getEditText().setSaveEnabled(false);
        form.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
