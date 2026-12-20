package com.zamcan.madrassa.backup;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.*;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.MainActivity;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.data.local.EduNoorDatabase;
import com.zamcan.madrassa.data.repository.MadrassaRepository;
import com.zamcan.madrassa.ui.components.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.*;

/** Explicit encrypted school export/recovery through Android's document picker. */
public final class BackupActivity extends Activity {
    private static final int SAVE=81, OPEN=82;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private TextView status, export, restore;
    private String school, teacher;
    private boolean busy;
    private File pendingExport;
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(LanguageManager.wrap(base)); }
    public static Intent exportSchool(Activity owner,String school,String teacher) {
        return new Intent(owner,BackupActivity.class).putExtra("school",school).putExtra("teacher",teacher);
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        school=getIntent().getStringExtra("school"); teacher=getIntent().getStringExtra("teacher");
        if (state!=null) {
            String path=state.getString("pending_export");
            if (path!=null) {
                File file=new File(path);
                if (getCacheDir().equals(file.getParentFile()) && file.getName().startsWith("edunoor-encrypted-") && file.isFile()) pendingExport=file;
            }
        }
        content=new LinearLayout(this); content.setOrientation(1); content.setPadding(dp(22),dp(14),dp(22),dp(18));
        content.setBackgroundColor(getColor(R.color.edunoor_surface));
        TextView back=EduNoorButton.secondary(this,getString(R.string.navigation_back)); back.setOnClickListener(v->finish()); content.addView(back);
        TextView title=text(getString(R.string.backup_title),26); content.addView(title);
        content.addView(text(getString(R.string.backup_explanation),15));
        export=EduNoorButton.primary(this,getString(R.string.backup_export));
        export.setOnClickListener(v->exportForm());
        if (school!=null && teacher!=null) content.addView(export);
        restore=EduNoorButton.secondary(this,getString(R.string.backup_restore));
        restore.setOnClickListener(v->{ if (!busy) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),OPEN); });
        content.addView(restore);
        status=text("",14); status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE); content.addView(status);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.addView(content); setContentView(scroll);
    }
    private void exportForm() {
        if (busy || school==null || teacher==null) return;
        LinearLayout form=form();
        FloatingOutlineField current=field(form,R.string.backup_head_password);
        FloatingOutlineField pass=field(form,R.string.backup_passphrase);
        FloatingOutlineField repeat=field(form,R.string.manage_repeat_password);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.backup_export).setView(form)
                .setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.backup_export,null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(-1).setOnClickListener(v->{
            if (pass.getTypedValue().length()<12) { pass.setErrorMessage(getString(R.string.backup_password_rule)); return; }
            if (!pass.getTypedValue().equals(repeat.getTypedValue())) { repeat.setErrorMessage(getString(R.string.manage_password_mismatch)); return; }
            final String proof=current.getTypedValue(); final char[] secret=pass.getTypedValue().toCharArray();
            current.setValue(""); pass.setValue(""); repeat.setValue(""); dialog.dismiss(); lock(true);
            worker.execute(()->{
                File encrypted=null;
                try (EduNoorDatabase helper=new EduNoorDatabase(this)) {
                    JSONObject payload=SchoolArchive.export(helper,school,teacher,proof);
                    byte[] plain=payload.toString().getBytes(StandardCharsets.UTF_8), packet;
                    try { packet=BackupCipher.encrypt(plain,secret); } finally { Arrays.fill(plain,(byte)0); }
                    encrypted=File.createTempFile("edunoor-encrypted-",".mdrbackup",getCacheDir());
                    try (FileOutputStream output=new FileOutputStream(encrypted)) { output.write(packet); output.getFD().sync(); }
                    final File ready=encrypted;
                    runOnUiThread(()->{
                        if (isFinishing() || isDestroyed()) { ready.delete(); return; }
                        pendingExport=ready; lock(false);
                        try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,
                                        "Madrassa-"+java.time.LocalDate.now()+".mdrbackup"),SAVE); }
                        catch (ActivityNotFoundException unavailable) { clearExport(); status.setText(R.string.backup_failed); }
                    });
                } catch (Exception failure) { if (encrypted!=null) encrypted.delete(); failed(); }
                finally { Arrays.fill(secret,'\0'); }
            });
        })); dialog.show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==SAVE) {
            File file=pendingExport; pendingExport=null;
            if (result!=RESULT_OK || data==null || data.getData()==null) { if (file!=null) file.delete(); return; }
            if (file==null || !file.isFile()) { status.setText(R.string.backup_failed); return; }
            Uri target=data.getData(); lock(true);
            worker.execute(()->{
                try (InputStream input=new FileInputStream(file); OutputStream output=getContentResolver().openOutputStream(target,"wt")) {
                    if (output==null) throw new IOException();
                    byte[] buffer=new byte[8192]; int count; while ((count=input.read(buffer))!=-1) output.write(buffer,0,count);
                    output.flush();
                    runOnUiThread(()->{ if (!isDestroyed()) { lock(false); status.setText(R.string.backup_saved); } });
                } catch (Exception failure) { failed(); }
                finally { file.delete(); }
            });
        } else if (request==OPEN && result==RESULT_OK && data!=null && data.getData()!=null) openForm(data.getData());
    }
    private void openForm(Uri source) {
        LinearLayout form=form(); FloatingOutlineField pass=field(form,R.string.backup_passphrase);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.backup_restore).setView(form)
                .setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.dialog_ok,null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(-1).setOnClickListener(v->{
            if (pass.getTypedValue().length()<12) { pass.setErrorMessage(getString(R.string.backup_password_rule)); return; }
            char[] secret=pass.getTypedValue().toCharArray(); pass.setValue(""); dialog.dismiss(); lock(true);
            worker.execute(()->{
                byte[] plain=null;
                try (InputStream input=getContentResolver().openInputStream(source); EduNoorDatabase helper=new EduNoorDatabase(this)) {
                    if (input==null) throw new IOException();
                    ByteArrayOutputStream output=new ByteArrayOutputStream(); byte[] buffer=new byte[8192]; int count;
                    while ((count=input.read(buffer))!=-1) {
                        if (output.size()+count>BackupCipher.MAXIMUM+52) throw new IOException("Archive too large"); output.write(buffer,0,count);
                    }
                    plain=BackupCipher.decrypt(output.toByteArray(),secret);
                    String json=new String(plain,StandardCharsets.UTF_8); checkDepth(json);
                    JSONObject packet=new JSONObject(json); SchoolArchive.validate(helper.getWritableDatabase(),packet);
                    boolean exists=new MadrassaRepository(helper).findById(packet.getString("school_id"))!=null;
                    runOnUiThread(()->{ if (!isFinishing() && !isDestroyed()) { lock(false); confirmRestore(packet,exists); } });
                } catch (Exception failure) { failed(); }
                finally { Arrays.fill(secret,'\0'); if (plain!=null) Arrays.fill(plain,(byte)0); }
            });
        })); dialog.show();
    }
    private void confirmRestore(JSONObject packet,boolean exists) {
        LinearLayout form=form();
        try {
            String name=packet.getJSONObject("tables").getJSONArray("madrassas").getJSONObject(0).getString("name");
            form.addView(text(name+"\n\n"+getString(R.string.backup_restore_notice),15));
        } catch (JSONException invalid) { status.setText(R.string.backup_failed); return; }
        FloatingOutlineField current=exists?field(form,R.string.backup_head_password):null;
        new AlertDialog.Builder(this).setTitle(R.string.backup_restore).setView(form)
                .setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.backup_confirm_restore,(dialog,which)->{
                    String proof=current==null?"":current.getTypedValue(); if (current!=null) current.setValue(""); lock(true);
                    worker.execute(()->{
                        try (EduNoorDatabase helper=new EduNoorDatabase(this)) {
                            SchoolArchive.restore(helper,packet,proof);
                            android.content.SharedPreferences revisions=getSharedPreferences("school_cloud_revisions",MODE_PRIVATE);
                            android.content.SharedPreferences.Editor clear=revisions.edit();
                            String suffix="|"+packet.getString("school_id");
                            for(String key:revisions.getAll().keySet())if(key.endsWith(suffix))clear.remove(key);
                            clear.commit();
                            runOnUiThread(()->{
                                if (isDestroyed()) return;
                                Toast.makeText(this,R.string.backup_restored,Toast.LENGTH_LONG).show();
                                startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
                                finish();
                            });
                        } catch (Exception failure) { failed(); }
                    });
                }).show();
    }
    private static void checkDepth(String json) throws IOException {
        int depth=0; boolean string=false,escape=false;
        for (int i=0;i<json.length();i++) {
            char c=json.charAt(i);
            if (string) { if (escape) escape=false; else if (c=='\\') escape=true; else if (c=='"') string=false; }
            else if (c=='"') string=true;
            else if (c=='{' || c=='[') { if (++depth>8) throw new IOException("Archive nesting"); }
            else if (c=='}' || c==']') { if (--depth<0) throw new IOException("Archive structure"); }
        }
        if (depth!=0 || string) throw new IOException("Archive structure");
    }
    private LinearLayout form() { LinearLayout form=new LinearLayout(this); form.setOrientation(1); form.setPadding(dp(20),dp(10),dp(20),dp(8)); return form; }
    private FloatingOutlineField field(LinearLayout form,int title) {
        FloatingOutlineField field=new FloatingOutlineField(this); field.setLabel(getString(title)); field.setPasswordMode(); form.addView(field); return field;
    }
    private TextView text(String value,int size) { TextView text=new TextView(this); text.setText(value); text.setTextSize(size); text.setTextColor(getColor(R.color.edunoor_ink)); text.setPadding(0,dp(16),0,dp(16)); return text; }
    private void lock(boolean value) { busy=value; export.setEnabled(!value); restore.setEnabled(!value); status.setText(value?R.string.backup_working:R.string.backup_ready); }
    private void failed() { runOnUiThread(()->{ if (!isDestroyed()) { lock(false); status.setText(R.string.backup_failed); } }); }
    private void clearExport() { if (pendingExport!=null) { pendingExport.delete(); pendingExport=null; } }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    @Override protected void onSaveInstanceState(Bundle out) { if (pendingExport!=null) out.putString("pending_export",pendingExport.getAbsolutePath()); super.onSaveInstanceState(out); }
    @Override protected void onDestroy() { if (isFinishing()) clearExport(); worker.shutdown(); super.onDestroy(); }
}
