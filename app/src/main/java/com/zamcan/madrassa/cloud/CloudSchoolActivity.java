package com.zamcan.madrassa.cloud;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import com.zamcan.madrassa.core.validation.EduNoorRules;
import com.zamcan.madrassa.ui.components.*;
import org.json.*;
import java.util.concurrent.*;

/** Optional school service; Solo learning and local portals never depend on a cloud login. */
public final class CloudSchoolActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout body;
    private TextView status;
    private String schoolId,role="",schoolName="";
    private boolean busy;
    private CheckBox inboxAlerts;
    private interface Task { Runnable run(SchoolCloudClient client) throws Exception; }
    private interface PasswordAction { void run(String password); }
    private interface RecordAction { void run(JSONObject record); }
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(LanguageManager.wrap(base));}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        schoolId=getIntent().getStringExtra("school");
        if(state!=null){schoolId=state.getString("school",schoolId);role=state.getString("role","");schoolName=state.getString("name","");}
        Uri data=getIntent().getData();
        if(data!=null && "madrassa".equals(data.getScheme()) && ("recover".equals(data.getHost()) || "verify".equals(data.getHost())))callback(data);
        else if(!SchoolCloudClient.configured(this) || data!=null && "connect".equals(data.getHost()))connection();
        else account();
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);Uri data=intent.getData();if(data!=null && ("recover".equals(data.getHost())||"verify".equals(data.getHost())))callback(data);}
    private void screen(int title){
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(18),dp(8),dp(18),dp(12));root.setBackgroundColor(getColor(R.color.edunoor_surface));
        TextView back=EduNoorButton.secondary(this,getString(R.string.navigation_back));back.setOnClickListener(v->finish());root.addView(back);
        TextView heading=text(getString(title),25);root.addView(heading);
        status=text("",13);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);root.addView(status);
        ScrollView scroll=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(1);scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
    }
    private TextView text(String value,int size){TextView text=new TextView(this);text.setText(value);text.setTextSize(size);text.setTextColor(getColor(R.color.edunoor_ink));text.setPadding(0,dp(10),0,dp(10));return text;}
    private void button(int label,Runnable action){TextView button=EduNoorButton.secondary(this,getString(label));button.setOnClickListener(v->{if(!busy)action.run();});LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);body.addView(button,p);}
    private FloatingOutlineField field(LinearLayout container,int label,boolean password){FloatingOutlineField field=new FloatingOutlineField(this);field.setLabel(getString(label));if(password)field.setPasswordMode();else field.setTextMode();container.addView(field,new LinearLayout.LayoutParams(-1,-2));return field;}
    private JSONObject command(String action)throws JSONException{return new JSONObject().put("action",action).put("schoolId",schoolId);}
    private void work(Task task){
        if(busy)return;busy=true;if(status==null)screen(R.string.cloud_title);status.setText(R.string.cloud_working);
        worker.execute(()->{
            try{Runnable done=task.run(new SchoolCloudClient(this));runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;status.setText("");done.run();});}
            catch(Exception failure){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;
                if(failure instanceof SchoolCloudClient.ApiException && ((SchoolCloudClient.ApiException)failure).status==401)signIn();
                status.setText(errorText(failure));});}
        });
    }
    private int errorText(Exception error){
        if(error instanceof SchoolCloudClient.ApiException){String code=((SchoolCloudClient.ApiException)error).code;
            if(((SchoolCloudClient.ApiException)error).status==413)return R.string.cloud_payload_limit;
            if(code.equals("local_link_required"))return R.string.cloud_local_link_required;
            if(code.equals("registration_email_mismatch"))return R.string.cloud_registration_email;
            if(code.contains("revision")||code.equals("row_conflict"))return R.string.cloud_conflict;
            if(code.equals("email_setup_required"))return R.string.staff_email_setup;
            if(code.equals("sms_setup_required"))return R.string.cloud_sms_setup;
            if(code.contains("invite"))return R.string.cloud_invite_invalid;
            if(((SchoolCloudClient.ApiException)error).status==403)return R.string.cloud_access_denied;
            if(((SchoolCloudClient.ApiException)error).status==401)return R.string.cloud_signin_required;
        }return R.string.cloud_failed;
    }
    private void connection(){
        screen(R.string.cloud_connection);body.addView(text(getString(R.string.cloud_connection_detail),15));
        FloatingOutlineField link=field(body,R.string.cloud_connection_link,false);link.getEditText().setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        Uri incoming=getIntent().getData();if(incoming!=null && "connect".equals(incoming.getHost()))link.setValue(incoming.toString());
        button(R.string.cloud_connect,()->{
            final String value=link.getValue();try{SchoolCloudClient.configure(this,value);signIn();}catch(Exception invalid){link.setErrorMessage(getString(R.string.cloud_bad_connection));}
        });
    }
    private void signIn(){
        screen(R.string.cloud_signin);body.addView(text(getString(R.string.cloud_optional),14));
        FloatingOutlineField email=field(body,R.string.cloud_email,false);email.setEmailMode();FloatingOutlineField password=field(body,R.string.password,true);
        button(R.string.login,()->{String address=email.getValue(),secret=password.getTypedValue();password.setValue("");work(client->{client.login(address,secret);return this::account;});});
        button(R.string.cloud_signup,this::signUp);button(R.string.cloud_recover,this::recovery);button(R.string.cloud_connection,this::connection);
    }
    private void signUp(){
        screen(R.string.cloud_signup);FloatingOutlineField name=field(body,R.string.cloud_name,false),email=field(body,R.string.cloud_email,false),pass=field(body,R.string.password,true),repeat=field(body,R.string.manage_repeat_password,true);email.setEmailMode();
        button(R.string.cloud_signup,()->{String secret=pass.getTypedValue();if(secret.length()<12||secret.length()>256){pass.setErrorMessage(getString(R.string.backup_password_rule));return;}
            if(!secret.equals(repeat.getTypedValue())){repeat.setErrorMessage(getString(R.string.manage_password_mismatch));return;}
            String address=email.getValue(),fullName=name.getValue();pass.setValue("");repeat.setValue("");
            work(client->{client.signUp(fullName,address,secret);client.login(address,secret);return this::account;});});
        button(R.string.cloud_signin,this::signIn);
    }
    private void recovery(){
        screen(R.string.cloud_recover);FloatingOutlineField email=field(body,R.string.cloud_email,false);email.setEmailMode();
        body.addView(text(getString(R.string.cloud_recovery_detail),14));
        button(R.string.cloud_send_link,()->{String address=email.getValue();work(client->{JSONObject token=client.recoveryEmail(address);return ()->otp(token,false);});});
        button(R.string.cloud_signin,this::signIn);
    }
    private void callback(Uri data) { account(); }
    private void otp(JSONObject token,boolean verification) {
        screen(verification?R.string.cloud_verify:R.string.cloud_recover);
        body.addView(text(getString(R.string.cloud_otp_detail),15));
        String phrase=token.optString("phrase");
        if(!phrase.isEmpty())body.addView(text(getString(R.string.cloud_otp_phrase,phrase),16));
        FloatingOutlineField code=field(body,R.string.cloud_otp_code,false);code.setNumberMode();
        code.getEditText().setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});
        FloatingOutlineField next=verification?null:field(body,R.string.manage_new_password,true);
        FloatingOutlineField repeat=verification?null:field(body,R.string.manage_repeat_password,true);
        button(R.string.dialog_ok,()->{
            String value=code.getValue();if(!value.matches("[0-9]{6}")){code.setErrorMessage(getString(R.string.cloud_otp_detail));return;}
            String password=verification?"":next.getTypedValue();
            if(!verification&&(password.length()<12||password.length()>256)){next.setErrorMessage(getString(R.string.backup_password_rule));return;}
            if(!verification&&!password.equals(repeat.getTypedValue())){repeat.setErrorMessage(getString(R.string.manage_password_mismatch));return;}
            code.setValue("");if(next!=null){next.setValue("");repeat.setValue("");}
            work(client->{
                if(verification)client.finishVerification(token.getString("userId"),value);
                else client.finishRecovery(token.getString("userId"),value,password);
                return verification?this::account:this::signIn;
            });
        });
        button(R.string.cloud_signin,this::signIn);
    }
    private void account(){
        if(status==null)screen(R.string.cloud_title);
        work(client->{JSONObject identity=client.account();
            if(!identity.optBoolean("emailVerification"))return ()->{screen(R.string.cloud_verify);body.addView(text(getString(R.string.cloud_verify_detail),15));
                button(R.string.cloud_verify,()->work(c->{JSONObject token=c.verifyEmail();return ()->otp(token,true);}));button(R.string.cloud_refresh,this::account);button(R.string.cloud_logout,()->work(c->{c.logout();return this::signIn;}));};
            JSONObject result=client.call(new JSONObject().put("action","account"));client.cache("account",result);
            return ()->accountView(result);
        });
    }
    private void accountView(JSONObject result){
        screen(R.string.cloud_title);body.addView(text(result.optJSONObject("user").optString("name"),18));
        JSONArray own=result.optJSONArray("schools"),members=result.optJSONArray("memberships");
        if(own!=null)for(int i=0;i<own.length();i++){JSONObject row=own.optJSONObject(i);if(row==null)continue;card(row.optString("name"),stateLabel(row.optString("status")),()->openSchool(row.optString("id"),"HEAD",row.optString("name")));}
        if(members!=null)for(int i=0;i<members.length();i++){JSONObject row=members.optJSONObject(i);if(row==null)continue;card(row.optString("schoolId"),roleName(row.optString("role")),()->openSchool(row.optString("schoolId"),row.optString("role"),row.optString("schoolId")));}
        button(R.string.cloud_submit_registration,this::chooseRegistration);button(R.string.cloud_redeem,this::redeem);
        if(result.optJSONObject("user").optBoolean("admin"))button(R.string.cloud_review,this::reviewSchools);
        button(R.string.cloud_refresh,this::account);button(R.string.cloud_logout,()->work(c->{c.logout();return this::signIn;}));
    }
    private String roleName(String value){return getString("HEAD".equals(value)?R.string.cloud_head:"PARENT".equals(value)?R.string.cloud_parent:R.string.cloud_teacher);}
    private void card(String title,String detail,Runnable open){LinearLayout card=EduNoorCard.create(this,"",title,detail,null);card.setOnClickListener(v->{if(!busy)open.run();});LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);body.addView(card,p);}
    private void chooseRegistration(){work(client->{JSONArray local=LocalSchoolBridge.schools(this);return ()->choose(local,"name",R.string.cloud_submit_registration,row->password(R.string.cloud_local_password,proof->work(c->{
        JSONObject registration=LocalSchoolBridge.registration(this,row.getString("id"),proof);
        JSONObject response=c.call(new JSONObject().put("action","school.submit").put("registration",registration));
        return ()->{schoolId=response.optString("schoolId");openSchool(schoolId,"HEAD",row.optString("name"));};
    })));});}
    private void redeem(){LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(18),dp(12),dp(18),dp(8));FloatingOutlineField code=field(form,R.string.cloud_invite_code,false);code.getEditText().setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        Uri data=getIntent().getData();if(data!=null&&"invite".equals(data.getHost()))code.setValue(data.getQueryParameter("code"));
        new AlertDialog.Builder(this).setTitle(R.string.cloud_redeem).setView(form).setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.dialog_ok,(d,w)->{
            String value=code.getValue();work(client->{client.call(new JSONObject().put("action","invite.redeem").put("code",value));return this::account;});}).show();}
    private void openSchool(String id,String selectedRole,String name){schoolId=id;role=selectedRole;schoolName=name;screen(R.string.cloud_title);
        if("HEAD".equals(role))work(client->{JSONObject approval=client.call(command("school.status"));return ()->headView(approval);});
        else loadFeed();
    }
    private void headView(JSONObject approval){
        screen(R.string.cloud_head);body.addView(text(schoolName,25));body.addView(text(stateLabel(approval.optString("status"))+"\n"+approval.optString("reason"),15));
        if("APPROVED".equals(approval.optString("status"))){
            Runnable activate=()->password(R.string.cloud_local_password,proof->work(client->{JSONObject fresh=client.call(command("school.status"));LocalSchoolBridge.activateApproved(this,schoolId,fresh,proof);client.bindSchool(schoolId);return ()->status.setText(R.string.dashboard_record_saved);}));
            Runnable upload=()->password(R.string.cloud_local_password,proof->work(client->{JSONObject packet=LocalSchoolBridge.export(this,schoolId,proof);JSONObject response=client.call(command("snapshot.put").put("packet",packet).put("revision",revision()));saveRevision(response.getLong("revision"));client.bindSchool(schoolId);return ()->status.setText(R.string.cloud_synced);}));
            Runnable download=()->new AlertDialog.Builder(this).setTitle(R.string.cloud_download).setMessage(R.string.backup_restore_notice).setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.dialog_ok,(d,w)->work(client->{
                SchoolCloudClient.VerifiedSnapshot proof=client.verifiedSnapshot(schoolId);
                try(com.zamcan.madrassa.data.local.EduNoorDatabase helper=new com.zamcan.madrassa.data.local.EduNoorDatabase(this)){com.zamcan.madrassa.backup.SchoolArchive.restoreFromLinkedService(helper,proof);}
                saveRevision(proof.revision());client.bindSchool(schoolId);return ()->status.setText(R.string.cloud_synced);
            })).show();
            actionGroup(R.string.cloud_school_data,new int[]{R.string.cloud_activate,R.string.cloud_upload,R.string.cloud_download},new Runnable[]{activate,upload,download});
            actionGroup(R.string.cloud_people,new int[]{R.string.cloud_invite,R.string.cloud_revoke},new Runnable[]{this::createInvite,this::revokeMember});
            actionGroup(R.string.cloud_messages,new int[]{R.string.cloud_message,R.string.cloud_bulk,R.string.cloud_message_history,R.string.cloud_bulk_history,R.string.staff_email,R.string.staff_email_history},new Runnable[]{this::composeMessage,this::composeBulk,this::messageHistory,this::bulkHistory,this::chooseStaffEmail,this::staffEmailHistory});
            actionGroup(R.string.cloud_security,new int[]{R.string.cloud_reset_local_head,R.string.cloud_open_local},new Runnable[]{this::resetLocalHead,()->startActivity(new Intent(this,com.zamcan.madrassa.auth.ustadh.UstadhLoginActivity.class))});
        }
        button(R.string.cloud_refresh,()->openSchool(schoolId,role,schoolName));button(R.string.cloud_title,this::account);
    }
    private void actionGroup(int title,int[] labels,Runnable[] actions){String[] names=new String[labels.length];for(int i=0;i<labels.length;i++)names[i]=getString(labels[i]);card(getString(title),android.text.TextUtils.join(" · ",names),()->new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,w)->actions[w].run()).setNegativeButton(R.string.dialog_cancel,null).show());}
    private void loadFeed(){
        work(client->{JSONObject response;boolean cached=false;
            try{response=client.call(command("snapshot.get"));client.cache("feed-"+schoolId,response);}
            catch(java.io.IOException failure){if(failure instanceof SchoolCloudClient.ApiException && ((SchoolCloudClient.ApiException)failure).status<500)throw failure;
                response=client.cached("feed-"+schoolId);if(response==null)throw failure;cached=true;}
            final JSONObject data=response;final boolean offline=cached;return ()->feedView(data,offline);
        });
    }
    private void feedView(JSONObject response,boolean cached){
        screen("PARENT".equals(role)?R.string.cloud_parent:R.string.cloud_teacher);if(cached)status.setText(R.string.cloud_cached);
        JSONObject feed=response.optJSONObject("feed");if(feed==null){status.setText(R.string.cloud_failed);return;}
        body.addView(text(feed.optJSONObject("school").optString("name"),21));JSONArray students=feed.optJSONArray("students");
        if(students!=null)for(int i=0;i<students.length();i++){JSONObject student=students.optJSONObject(i);if(student!=null)card(student.optString("full_name"),student.optString("quran_level")+" · "+student.optString("hifz_level"),()->studentView(student,cached));}
        if("PARENT".equals(role)){
            button(R.string.cloud_inbox,this::inbox);
            CheckBox alerts=new CheckBox(this);inboxAlerts=alerts;alerts.setText(R.string.cloud_alerts);alerts.setChecked(getSharedPreferences("school_cloud",0).getBoolean("alerts",false));
            alerts.setOnCheckedChangeListener((button,enabled)->{if(enabled){if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},78);
                if(!InboxJob.schedule(this,schoolId)){button.setChecked(false);status.setText(R.string.cloud_failed);}}else InboxJob.cancel(this);});body.addView(alerts);
        }
        button(R.string.cloud_refresh,this::loadFeed);button(R.string.cloud_title,this::account);
    }
    private void studentView(JSONObject student,boolean cached){
        screen(R.string.cloud_student);if(cached)status.setText(R.string.cloud_cached);body.addView(text(student.optString("full_name"),23));
        JSONArray fees=student.optJSONArray("fees");if(fees!=null)for(int i=0;i<fees.length();i++){JSONObject fee=fees.optJSONObject(i);if(fee==null)continue;
            String label=fee.optString("type")+" · TZS "+String.format(java.util.Locale.getDefault(),"%,.0f",fee.optDouble("amount"))+" · "+fee.optString("status");
            body.addView(text(label,16));if("PARENT".equals(role)&&!cached&&("UNPAID".equals(fee.optString("status"))||"OVERDUE".equals(fee.optString("status")))){
                TextView report=EduNoorButton.secondary(this,getString(R.string.cloud_report_fee));report.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(R.string.cloud_report_fee).setMessage(R.string.cloud_report_notice)
                    .setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.dialog_ok,(d,w)->work(client->{client.call(command("fee.report").put("feeId",fee.getString("id")));return this::loadFeed;})).show());body.addView(report);}
        }
        JSONArray attendance=student.optJSONArray("attendance");if(attendance!=null)for(int i=Math.max(0,attendance.length()-30);i<attendance.length();i++){JSONObject row=attendance.optJSONObject(i);if(row!=null)body.addView(text(row.optString("date")+" · "+row.optString("status"),14));}
        if("TEACHER".equals(role)&&!cached)button(R.string.cloud_attendance,()->new AlertDialog.Builder(this).setTitle(R.string.cloud_attendance).setItems(new String[]{getString(R.string.cloud_present),getString(R.string.cloud_absent),getString(R.string.cloud_late),getString(R.string.cloud_excused)},(d,choice)->work(client->{
            client.call(command("attendance.record").put("studentId",student.getString("id")).put("classId",student.getString("class_id"))
                .put("date",java.time.LocalDate.now().toString()).put("status",new String[]{"PRESENT","ABSENT","LATE","EXCUSED"}[choice]));return this::loadFeed;
        })).show());
        if ("TEACHER".equals(role) && !cached) {
            button(R.string.teacher_message_guardian, () -> messageForm(
                    student.optString("full_name"), "studentId", student.optString("id"), false));
        }
        button(R.string.cloud_refresh,this::loadFeed);
    }
    private void inbox(){work(client->{JSONObject result;boolean cached=false;
        try{result=client.call(command("inbox"));client.cache("inbox-"+schoolId,result);}catch(java.io.IOException failure){if(failure instanceof SchoolCloudClient.ApiException && ((SchoolCloudClient.ApiException)failure).status<500)throw failure;result=client.cached("inbox-"+schoolId);if(result==null)throw failure;cached=true;}
        JSONObject data=result;boolean offline=cached;return ()->{screen(R.string.cloud_inbox);if(offline)status.setText(R.string.cloud_cached);messageRows(data.optJSONArray("messages"),false);button(R.string.cloud_refresh,this::inbox);button(R.string.cloud_title,this::account);};});}
    private void messageRows(JSONArray messages,boolean refreshable){
        if(messages==null||messages.length()==0)body.addView(text(getString(R.string.cloud_empty),15));
        if(messages!=null)for(int i=0;i<messages.length();i++){JSONObject row=messages.optJSONObject(i);if(row==null)continue;body.addView(text(row.optString("text")+"\n"+stateLabel(row.optString("status")),16));
            if(refreshable && "keltap".equals(row.optString("provider"))
                    && ("ACCEPTED".equals(row.optString("status")) || "UNKNOWN".equals(row.optString("status")))){
                body.addView(text(getString(R.string.cloud_keltap_delivery),14));
            }
            if(refreshable&&"SMS".equals(row.optString("delivery"))&&!row.isNull("providerId")){TextView refresh=EduNoorButton.secondary(this,getString(R.string.cloud_refresh));refresh.setOnClickListener(v->work(client->{client.call(command("message.status").put("messageId",row.getString("id")));return this::messageHistory;}));body.addView(refresh);}}
    }
    private void messageHistory(){work(client->{JSONObject result=client.call(command("message.list"));return ()->{screen(R.string.cloud_message_history);messageRows(result.optJSONArray("messages"),true);button(R.string.cloud_refresh,this::messageHistory);button(R.string.cloud_title,this::account);};});}
    private void resetLocalHead(){
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(18),dp(10),dp(18),dp(8));
        FloatingOutlineField service=field(form,R.string.cloud_service_password,true),next=field(form,R.string.manage_new_password,true),repeat=field(form,R.string.manage_repeat_password,true);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.cloud_reset_local_head).setView(form).setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.dialog_ok,null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(-1).setOnClickListener(v->{
            String fresh=next.getTypedValue();
            if(!EduNoorRules.validUstadhPassword(fresh)){next.setErrorMessage(getString(R.string.manage_ustadh_password_rule));return;}
            if(!fresh.equals(repeat.getTypedValue())){repeat.setErrorMessage(getString(R.string.manage_password_mismatch));return;}
            String old=service.getTypedValue();service.setValue("");next.setValue("");repeat.setValue("");dialog.dismiss();
            work(client->{
                client.requireRecoveryLink(schoolId);
                String email=client.account().getString("email");client.login(email,old);
                com.zamcan.madrassa.domain.auth.PasswordVerifier.PasswordHashResult hash=new com.zamcan.madrassa.domain.auth.Pbkdf2PasswordVerifier().hash(fresh);
                client.call(command("head.password.reset").put("passwordHash",hash.hash).put("passwordSalt",hash.salt));
                SchoolCloudClient.VerifiedSnapshot proof=client.verifiedSnapshot(schoolId);
                try(com.zamcan.madrassa.data.local.EduNoorDatabase helper=new com.zamcan.madrassa.data.local.EduNoorDatabase(this)){
                    com.zamcan.madrassa.backup.SchoolArchive.restoreFromLinkedService(helper,proof);
                }
                saveRevision(proof.revision());return ()->status.setText(R.string.cloud_synced);
            });
        }));dialog.show();
    }
    private void createInvite(){new AlertDialog.Builder(this).setTitle(R.string.cloud_invite).setItems(new String[]{getString(R.string.cloud_parent),getString(R.string.cloud_teacher)},(d,choice)->work(client->{
        JSONObject result=client.call(command("snapshot.get"));JSONArray rows=result.getJSONObject("packet").getJSONObject("tables").getJSONArray(choice==0?"parents":"ustadhs");JSONArray active=new JSONArray();for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(row.optInt("active")==1&&row.optInt("head_ustadh")==0)active.put(row);}
        return ()->choose(active,"full_name",R.string.cloud_invite,row->work(c->{JSONObject invitation=c.call(command("invite.create").put("role",choice==0?"PARENT":"TEACHER").put("accountId",row.getString("id")));
            return ()->{TextView code=text(invitation.optString("code"),20);code.setTextIsSelectable(true);new AlertDialog.Builder(this).setTitle(R.string.cloud_invite_code).setView(code).setMessage(R.string.cloud_invite_notice).setPositiveButton(R.string.dialog_ok,null).show();};}));
    })).show();}
    private void revokeMember(){work(client->{JSONArray rows=client.call(command("member.list")).getJSONArray("members");return ()->choose(rows,"accountId",R.string.cloud_revoke,row->new AlertDialog.Builder(this).setTitle(R.string.cloud_revoke).setMessage(R.string.cloud_revoke_notice).setNegativeButton(R.string.dialog_cancel,null)
        .setPositiveButton(R.string.dialog_ok,(d,w)->work(c->{c.call(command("member.revoke").put("userId",row.getString("userId")));return ()->status.setText(R.string.dashboard_record_saved);})).show());});}
    private void composeMessage(){work(client->{JSONArray rows=client.call(command("snapshot.get")).getJSONObject("packet").getJSONObject("tables").getJSONArray("parents");return ()->choose(rows,"full_name",R.string.cloud_message,this::messageForm);});}
    private void composeBulk(){work(client->{JSONArray rows=client.call(command("snapshot.get")).getJSONObject("packet").getJSONObject("tables").getJSONArray("parents");JSONArray active=new JSONArray();for(int i=0;i<rows.length();i++)if(rows.getJSONObject(i).optInt("active")==1)active.put(rows.getJSONObject(i));return ()->{
        if(active.length()==0){status.setText(R.string.cloud_empty);return;}String[] names=new String[active.length()];boolean[] selected=new boolean[names.length];for(int i=0;i<names.length;i++)names[i]=active.optJSONObject(i).optString("full_name");
        AlertDialog picker=new AlertDialog.Builder(this).setTitle(R.string.cloud_bulk).setMultiChoiceItems(names,selected,(d,w,checked)->selected[w]=checked).setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.dialog_ok,null).create();
        picker.setOnShowListener(d->picker.getButton(-1).setOnClickListener(v->{JSONArray ids=new JSONArray();for(int i=0;i<selected.length;i++)if(selected[i])ids.put(active.optJSONObject(i).optString("id"));if(ids.length()<1||ids.length()>100){status.setText(R.string.cloud_bulk_limit);return;}picker.dismiss();bulkForm(ids);}));picker.show();
    };});}
    private void bulkForm(JSONArray recipients){
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(18),dp(10),dp(18),dp(10));form.addView(text(getString(R.string.cloud_bulk_notice),14));
        FloatingOutlineField message=field(form,R.string.cloud_message_text,false);message.getEditText().setSingleLine(false);message.getEditText().setMinLines(3);message.getEditText().setMaxLines(6);
        CheckBox sms=new CheckBox(this);sms.setText(R.string.cloud_sms_consent);form.addView(sms);TextView feedback=text("",13);form.addView(feedback);String requestId=java.util.UUID.randomUUID().toString();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(getString(R.string.cloud_bulk)+" · "+recipients.length()).setView(form).setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.cloud_send,null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{String value=message.getValue();if(value.isEmpty()||value.length()>1600){message.setErrorMessage(getString(R.string.cloud_message_rule));return;}boolean bySms=sms.isChecked();dialog.getButton(-1).setEnabled(false);message.getEditText().setEnabled(false);sms.setEnabled(false);feedback.setText(R.string.cloud_working);
            worker.execute(()->{try{JSONObject job=new SchoolCloudClient(this).call(command("bulk.create").put("parentIds",recipients).put("text",value).put("requestId",requestId).put("delivery",bySms?"SMS":"IN_APP").put("confirmedConsent",bySms));runOnUiThread(()->{if(!isDestroyed()){dialog.dismiss();bulkView(job);}});}catch(Exception failure){runOnUiThread(()->{if(!isDestroyed()){feedback.setText(errorText(failure));dialog.getButton(-1).setEnabled(true);}});}});
        }));dialog.show();
    }
    private void bulkHistory(){work(client->{JSONArray jobs=client.call(command("bulk.list")).getJSONArray("jobs");return ()->{screen(R.string.cloud_bulk_history);if(jobs.length()==0)body.addView(text(getString(R.string.cloud_empty),15));for(int i=0;i<jobs.length();i++){JSONObject job=jobs.optJSONObject(i);card(stateLabel(job.optString("status"))+" · "+job.optInt("next")+" / "+job.optJSONArray("parentIds").length(),job.optString("text"),()->bulkView(job));}button(R.string.cloud_refresh,this::bulkHistory);};});}
    private void bulkView(JSONObject job){screen(R.string.cloud_bulk);String id=job.optString("id");JSONArray parents=job.optJSONArray("parentIds");body.addView(text(stateLabel(job.optString("status"))+" · "+job.optInt("next")+" / "+(parents==null?0:parents.length()),19));body.addView(text(job.optString("text"),16));body.addView(text(getString(R.string.cloud_bulk_notice),13));
        button(R.string.cloud_refresh,()->bulkAction("bulk.status",id));if(!"COMPLETED".equals(job.optString("status"))){boolean paused="PAUSED".equals(job.optString("status"));button(paused?R.string.cloud_resume:R.string.cloud_pause,()->bulkAction(paused?"bulk.resume":"bulk.pause",id));if(!paused)button(R.string.cloud_bulk_next,()->bulkAction("bulk.next",id));}
        JSONArray results=job.optJSONArray("results");if(results!=null)for(int i=0;i<results.length();i++){JSONObject row=results.optJSONObject(i);body.addView(text(row.optString("parentId")+" · "+stateLabel(row.optString("status")),14));}button(R.string.cloud_bulk_history,this::bulkHistory);
    }
    private void bulkAction(String action,String id){work(client->{JSONObject job=client.call(command(action).put("jobId",id));return ()->bulkView(job);});}
    private String stateLabel(String state){int resource=getResources().getIdentifier("cloud_state_"+state.toLowerCase(java.util.Locale.ROOT),"string",getPackageName());return resource==0?state:getString(resource);}
    private void messageForm(JSONObject parent){
        messageForm(parent.optString("full_name"), "parentId", parent.optString("id"), true);
    }
    private void messageForm(String title, String recipientField, String recipient, boolean showHistory){
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(18),dp(10),dp(18),dp(10));
        FloatingOutlineField message=field(form,R.string.cloud_message_text,false);message.getEditText().setSingleLine(false);message.getEditText().setMinLines(3);message.getEditText().setMaxLines(6);
        CheckBox sms=new CheckBox(this);sms.setText(R.string.cloud_sms_consent);form.addView(sms);TextView feedback=text("",13);form.addView(feedback);
        String requestId=java.util.UUID.randomUUID().toString();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(form).setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.cloud_send,null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(-1).setOnClickListener(v->{String value=message.getValue();if(value.isEmpty()||value.length()>1600){message.setErrorMessage(getString(R.string.cloud_message_rule));return;}boolean bySms=sms.isChecked();
            dialog.getButton(-1).setEnabled(false);message.getEditText().setEnabled(false);sms.setEnabled(false);feedback.setText(R.string.cloud_working);
            worker.execute(()->{try{SchoolCloudClient client=new SchoolCloudClient(this);JSONObject result=client.call(command("message.send").put(recipientField,recipient).put("requestId",requestId)
                    .put("text",value).put("delivery",bySms?"SMS":"IN_APP").put("confirmedConsent",bySms));
                runOnUiThread(()->{if(!isDestroyed()){dialog.dismiss();status.setText(R.string.cloud_message_saved);if(showHistory)messageHistory();}});
            }catch(Exception failure){runOnUiThread(()->{if(!isDestroyed()){feedback.setText(errorText(failure));dialog.getButton(-1).setEnabled(true);}});}});
        }));dialog.show();
    }
    private void chooseStaffEmail() {
        work(client -> {
            JSONArray members = client.call(command("member.list")).getJSONArray("members");
            JSONArray teachers = new JSONArray();
            JSONObject tables = client.call(command("snapshot.get")).getJSONObject("packet").getJSONObject("tables");
            JSONArray roster = tables.getJSONArray("ustadhs");
            for (int i = 0; i < members.length(); i++) {
                JSONObject member = members.getJSONObject(i);
                if (!"TEACHER".equals(member.optString("role")) || !member.optBoolean("active")) continue;
                for (int j = 0; j < roster.length(); j++) {
                    JSONObject teacher = roster.getJSONObject(j);
                    if (teacher.optInt("active") == 1 && teacher.optInt("head_ustadh") != 1
                            && teacher.optString("id").equals(member.optString("accountId"))) {
                        teachers.put(new JSONObject().put("name", teacher.optString("full_name"))
                                .put("userId", member.getString("userId")));
                        break;
                    }
                }
            }
            return () -> choose(teachers,"name",R.string.staff_email,this::staffEmailForm);
        });
    }

    private void staffEmailForm(JSONObject teacher) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(1);
        form.setPadding(dp(18),dp(8),dp(18),dp(8));
        FloatingOutlineField subject = field(form,R.string.staff_email_subject,false);
        FloatingOutlineField message = field(form,R.string.cloud_message_text,false);
        message.getEditText().setSingleLine(false);
        message.getEditText().setMinLines(3);
        String requestId = java.util.UUID.randomUUID().toString();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(teacher.optString("name")).setView(form)
                .setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.cloud_send,null).create();
        dialog.setOnShowListener(window -> dialog.getButton(-1).setOnClickListener(view -> {
            String title=subject.getValue(), bodyText=message.getValue();
            if(title.isEmpty()||title.length()>120){subject.setErrorMessage(getString(R.string.staff_email_subject));return;}
            if(bodyText.isEmpty()||bodyText.length()>1600){message.setErrorMessage(getString(R.string.cloud_message_rule));return;}
            dialog.dismiss();
            work(client -> {
                JSONObject response = client.call(command("staff.email.send").put("recipientId",teacher.getString("userId"))
                        .put("requestId",requestId).put("subject",title).put("text",bodyText));
                return () -> status.setText(stateLabel(response.optString("status")));
            });
        }));
        dialog.show();
    }

    private void staffEmailHistory() {
        work(client -> {
            JSONArray results=client.call(command("staff.email.list")).getJSONArray("results");
            return () -> {
                screen(R.string.staff_email_history);
                if(results.length()==0) body.addView(text(getString(R.string.cloud_empty),15));
                for(int i=0;i<results.length();i++){
                    JSONObject item=results.optJSONObject(i);
                    if(item!=null) body.addView(text(item.optString("subject")+" · "+stateLabel(item.optString("status")),16));
                }
            };
        });
    }

    private void reviewSchools(){work(client->{JSONArray rows=client.call(new JSONObject().put("action","admin.schools")).getJSONArray("schools");return ()->choose(rows,"schoolId",R.string.cloud_review,row->{JSONObject registration=row.optJSONObject("registration");String description=registration==null?"":registration.optString("name")+"\n"+registration.optString("phone")+"\n"+registration.optString("region");
        new AlertDialog.Builder(this).setTitle(R.string.cloud_review).setMessage(description).setPositiveButton(R.string.cloud_approve,(d,w)->review(row,"APPROVED",""))
            .setNegativeButton(R.string.dialog_cancel,null).setNeutralButton(R.string.cloud_reject,(d,w)->{
                LinearLayout form=new LinearLayout(this);form.setOrientation(1);FloatingOutlineField reason=field(form,R.string.cloud_reason,false);
                new AlertDialog.Builder(this).setTitle(R.string.cloud_reject).setView(form).setPositiveButton(R.string.dialog_ok,(x,y)->review(row,"REJECTED",reason.getValue())).setNegativeButton(R.string.dialog_cancel,null).show();}).show();});});}
    private void review(JSONObject row,String decision,String reason){work(client->{client.call(new JSONObject().put("action","admin.review").put("schoolId",row.getString("schoolId")).put("status",decision).put("reason",reason).put("revision",row.getLong("revision")));return this::reviewSchools;});}
    private void password(int label,PasswordAction action){LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(18),dp(10),dp(18),dp(8));FloatingOutlineField field=field(form,label,true);
        new AlertDialog.Builder(this).setTitle(label).setView(form).setNegativeButton(R.string.dialog_cancel,null).setPositiveButton(R.string.dialog_ok,(d,w)->{String value=field.getTypedValue();field.setValue("");action.run(value);}).show();}
    private void choose(JSONArray rows,String label,int title,RecordAction selected){if(rows==null||rows.length()==0){status.setText(R.string.cloud_empty);return;}String[] names=new String[rows.length()];for(int i=0;i<names.length;i++)names[i]=rows.optJSONObject(i).optString(label);
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,index)->selected.run(rows.optJSONObject(index))).setNegativeButton(R.string.dialog_cancel,null).show();}
    private String revisionKey(){String connection=getSharedPreferences("school_cloud",0).getString("connection","");return connection+"|"+schoolId;}
    private long revision(){return getSharedPreferences("school_cloud_revisions",0).getLong(revisionKey(),-1);}
    private void saveRevision(long value){getSharedPreferences("school_cloud_revisions",0).edit().putLong(revisionKey(),value).commit();}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==78 && (results.length==0||results[0]!=PackageManager.PERMISSION_GRANTED)){
            InboxJob.cancel(this);if(inboxAlerts!=null)inboxAlerts.setChecked(false);if(status!=null)status.setText(R.string.cloud_alert_permission);
        }
    }
    @Override protected void onSaveInstanceState(Bundle out){out.putString("school",schoolId);out.putString("role",role);out.putString("name",schoolName);super.onSaveInstanceState(out);}
    @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}
}
