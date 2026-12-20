package com.zamcan.madrassa;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;


import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.data.local.EduNoorDatabase;
import com.zamcan.madrassa.data.model.Madrassa;
import com.zamcan.madrassa.data.model.Parent;
import com.zamcan.madrassa.data.model.Ustadh;
import com.zamcan.madrassa.data.repository.MadrassaRepository;
import com.zamcan.madrassa.data.repository.ParentRepository;
import com.zamcan.madrassa.data.repository.UstadhRepository;
import com.zamcan.madrassa.domain.academic.AcademicCoreServiceFactory;
import com.zamcan.madrassa.domain.authorization.UstadhAccessPolicy;
import com.zamcan.madrassa.domain.common.TenantPolicy;
import com.zamcan.madrassa.domain.programme.ProgrammeSetupService;
import com.zamcan.madrassa.domain.session.ParentSessionFactory;
import com.zamcan.madrassa.ui.components.EduNoorButton;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Checks the local account and prepares the role dashboard after sign-in. */
public class InitializationActivity extends Activity {

    private static final String EXTRA_ROLE = "edunoor_role";
    private static final String EXTRA_MADRASSA_ID = "edunoor_madrassa_id";
    private static final String EXTRA_PARENT_ID = "edunoor_parent_id";
    private static final String EXTRA_USTADH_ID = "edunoor_ustadh_id";

    private static final String ROLE_USTADH = "ustadh";
    private static final String ROLE_PARENT = "parent";

    public static Intent forUstadh(
            Context context,
            String madrassaId
    ) {
        return forUstadh(context, madrassaId, null);
    }

    public static Intent forUstadh(
            Context context,
            String madrassaId,
            String ustadhId
    ) {
        Intent intent =
                new Intent(context, InitializationActivity.class);

        intent.putExtra(EXTRA_ROLE, ROLE_USTADH);
        intent.putExtra(EXTRA_MADRASSA_ID, madrassaId);
        intent.putExtra(EXTRA_USTADH_ID, ustadhId);

        return intent;
    }

    public static Intent forParent(
            Context context,
            String parentId
    ) {
        Intent intent =
                new Intent(context, InitializationActivity.class);

        intent.putExtra(EXTRA_ROLE, ROLE_PARENT);
        intent.putExtra(EXTRA_PARENT_ID, parentId);

        return intent;
    }

    private final ExecutorService worker =
            Executors.newSingleThreadExecutor();

    private final Handler ui = new Handler();

    private TextView stepView;
    private TextView madrassaNameView;
    private TextView roleView;
    private TextView statusView;
    private TextView continueButton;

    private LinearLayout readyPanel;

    private String role;
    private String madrassaId;
    private String parentId;
    private String ustadhId;

    private boolean sessionUsable;

    @Override
    protected void attachBaseContext(
            android.content.Context newBase
    ) {
        super.attachBaseContext(
                LanguageManager.wrap(newBase)
        );
    }

    private int dp(float value) {
        return (int) (
                value * getResources()
                        .getDisplayMetrics()
                        .density + 0.5f
        );
    }

    private TextView text(
            String value,
            float size,
            int color,
            boolean bold
    ) {
        TextView view = new TextView(this);

        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);

        view.setTypeface(
                Typeface.create(
                        "sans",
                        bold ? Typeface.BOLD : Typeface.NORMAL
                )
        );

        return view;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        role = getIntent().getStringExtra(EXTRA_ROLE);
        madrassaId = getIntent().getStringExtra(EXTRA_MADRASSA_ID);
        parentId = getIntent().getStringExtra(EXTRA_PARENT_ID);
        ustadhId = getIntent().getStringExtra(EXTRA_USTADH_ID);

        int walnut = getColor(R.color.edunoor_soil_deep);
        int gold = getColor(R.color.edunoor_gold);
        int goldSoft = getColor(R.color.edunoor_gold_soft);

        getWindow().setStatusBarColor(walnut);
        getWindow().setNavigationBarColor(walnut);
        getWindow().getDecorView().setSystemUiVisibility(0);

        LinearLayout root = new LinearLayout(this);

        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(26), dp(24), dp(26), dp(24));

        root.setBackgroundColor(walnut);

        /*
         * BRAND IDENTITY — same mark and wordmark as the
         * splash screen, so startup and post-login share
         * one visual language.
         */
        ImageView icon = new ImageView(this);

        icon.setImageResource(R.mipmap.ic_launcher);

        root.addView(
                icon,
                new LinearLayout.LayoutParams(
                        dp(76),
                        dp(76)
                )
        );

        TextView brand = text(
                getString(R.string.splash_brand),
                13,
                gold,
                true
        );


        LinearLayout.LayoutParams brandParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        brandParams.topMargin = dp(12);

        root.addView(brand, brandParams);

        /*
         * REAL INITIALIZATION STATUS
         *
         * Replaced line by line by the actual work below.
         */
        stepView = text(
                "",
                12,
                goldSoft,
                false
        );


        LinearLayout.LayoutParams stepParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        stepParams.topMargin = dp(18);

        root.addView(stepView, stepParams);

        /*
         * WELCOME PANEL — revealed when the work above is
         * actually complete. For parents the Madrassa name is
         * the prominent element, as required by the spec.
         */
        readyPanel = new LinearLayout(this);

        readyPanel.setOrientation(LinearLayout.VERTICAL);
        readyPanel.setGravity(Gravity.CENTER);
        readyPanel.setVisibility(View.GONE);

        madrassaNameView = text(
                "",
                22,
                getColor(R.color.edunoor_white),
                true
        );

        roleView = text(
                "",
                12,
                gold,
                true
        );

        LinearLayout.LayoutParams roleParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        roleParams.topMargin = dp(4);

        statusView = text(
                "",
                11,
                goldSoft,
                false
        );

        LinearLayout.LayoutParams statusParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        statusParams.topMargin = dp(10);

        continueButton = EduNoorButton.primary(
                this,
                getString(R.string.dialog_ok)
        );

        LinearLayout.LayoutParams buttonParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(50)
                );

        buttonParams.topMargin = dp(18);

        readyPanel.addView(madrassaNameView);
        readyPanel.addView(roleView, roleParams);
        readyPanel.addView(statusView, statusParams);
        readyPanel.addView(continueButton, buttonParams);

        LinearLayout.LayoutParams readyParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        readyParams.topMargin = dp(20);

        root.addView(readyPanel, readyParams);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(walnut);
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);

        continueButton.setOnClickListener(v -> {
            if (!sessionUsable) {
                return;
            }

            if (ROLE_PARENT.equals(role)
                    && parentId != null
                    && madrassaId != null) {
                startActivity(RoleDashboardActivity.forParent(
                        this,
                        parentId,
                        madrassaId
                ));
            } else if (ROLE_USTADH.equals(role)
                    && madrassaId != null
                    && ustadhId != null) {
                startActivity(RoleDashboardActivity.forUstadh(
                        this,
                        madrassaId,
                        ustadhId
                ));
            } else {
                return;
            }

            setResult(RESULT_OK);
            finish();
        });

        worker.execute(this::runInitialization);
    }

    /*
     * The real initialization sequence. Every announce() call
     * names work that is genuinely performed right after it.
     */
    private void runInitialization() {

        String madrassaName = null;
        String statusLine = "";
        boolean usable = false;

        try (EduNoorDatabase database = new EduNoorDatabase(this)) {
            if ((!ROLE_PARENT.equals(role)
                    && !ROLE_USTADH.equals(role))
                    || (ROLE_PARENT.equals(role)
                    && (parentId == null || parentId.trim().isEmpty()))
                    || (ROLE_USTADH.equals(role)
                    && (madrassaId == null
                    || madrassaId.trim().isEmpty()
                    || ustadhId == null
                    || ustadhId.trim().isEmpty()))) {
                throw new SecurityException("Invalid session scope.");
            }

            /*
             * Step 1 — open the local database. This creates or
             * upgrades the on-device schema, which is the real
             * first cost of a session on a fresh install.
             */
            announce(R.string.init_step_database);

            database.getWritableDatabase();

            /*
             * Step 2 — load the record this session is about.
             */
            if (ROLE_PARENT.equals(role)) {

                announce(R.string.init_step_parent_account);

                Parent parent =
                        new ParentRepository(database)
                                .findById(parentId);

                if (parent == null || !parent.active) {
                    statusLine =
                            getString(R.string.login_invalid_credentials);
                } else {

                    announce(R.string.init_step_madrassa);

                    Madrassa madrassa =
                            new MadrassaRepository(this)
                                    .findById(parent.madrassaId);

                    if (madrassa == null
                            || !TenantPolicy.sameMadrassa(
                            parent.madrassaId,
                            madrassa.id
                    )
                            || madrassa.approvalStatus
                            != com.zamcan.madrassa.data.model
                            .ApprovalStatus.ACTIVE) {
                        statusLine =
                                getString(R.string.login_madrassa_inactive);
                    } else {
                        madrassaId = parent.madrassaId;
                        madrassaName = madrassa.name;

                        /*
                         * Step 3 — build the parent session, which
                         * validates the account and snapshots the
                         * students this parent may access.
                         */
                        announce(R.string.init_step_parent_session);

                        new ParentSessionFactory().create(parent);

                        statusLine =
                                getString(
                                        R.string.init_session_ready
                                );
                        usable = true;
                    }
                }

            } else {

                announce(R.string.init_step_madrassa);

                Madrassa madrassa =
                        new MadrassaRepository(this)
                                .findById(madrassaId);

                Ustadh ustadh =
                        new UstadhRepository(getApplicationContext())
                                .findById(ustadhId);

                if (madrassa == null
                        || ustadh == null
                        || !UstadhAccessPolicy.belongsToMadrassa(
                        ustadh,
                        madrassa.id
                )) {
                    statusLine =
                            getString(R.string.login_invalid_credentials);
                } else {
                    madrassaName = madrassa.name;

                    /*
                     * Step 3 — confirm the Madrassa is actually
                     * approved and active on this device.
                     */
                    announce(R.string.init_step_ustadh_status);

                    if (!ustadh.active
                            || madrassa.approvalStatus
                            != com.zamcan.madrassa.data.model
                            .ApprovalStatus.ACTIVE) {

                        statusLine =
                                getString(
                                        R.string
                                                .login_madrassa_inactive
                                );
                    } else {
                        AcademicCoreServiceFactory.forMadrassa(
                                database,
                                madrassa.id
                        );
                        new ProgrammeSetupService(
                                new com.zamcan.madrassa.data.repository
                                        .ProgrammeRepository(database)
                        ).ensureMadrassaDefaults(madrassa.id);

                        statusLine =
                                getString(
                                        R.string
                                                .init_session_ready
                                );
                        usable = true;
                    }
                }
            }

        } catch (RuntimeException error) {
            /*
             * Local-first resilience: a storage problem must
             * degrade into an honest message, never a crash.
             */
            statusLine =
                    getString(R.string.login_failed);
        }

        final String finalName =
                madrassaName == null
                        ? getString(R.string.app_name)
                        : madrassaName;

        final String finalStatus = statusLine;
        final boolean finalUsable = usable;

        ui.post(() -> {
            sessionUsable = finalUsable;

            madrassaNameView.setText(finalName);
            statusView.setText(finalStatus);
            continueButton.setEnabled(finalUsable);
            continueButton.setAlpha(finalUsable ? 1f : 0.45f);

            roleView.setText(
                    ROLE_PARENT.equals(role)
                            ? getString(R.string.parent_role)
                            : getString(R.string.ustadh_role)
            );

            stepView.setVisibility(View.GONE);
            readyPanel.setVisibility(View.VISIBLE);
        });
    }

    private void announce(int messageRes) {
        ui.post(() -> stepView.setText(getString(messageRes)));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        worker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
    }
}
