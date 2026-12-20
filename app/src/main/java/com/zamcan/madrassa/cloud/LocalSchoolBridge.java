package com.zamcan.madrassa.cloud;

import android.content.Context;
import android.database.Cursor;
import com.zamcan.madrassa.backup.SchoolArchive;
import com.zamcan.madrassa.data.local.EduNoorDatabase;
import com.zamcan.madrassa.data.model.*;
import com.zamcan.madrassa.data.repository.*;
import com.zamcan.madrassa.domain.auth.Pbkdf2PasswordVerifier;
import com.zamcan.madrassa.domain.registration.RegistrationService;
import org.json.*;

/** Applies authenticated service results through existing native domain/transaction rules. */
final class LocalSchoolBridge {
    private LocalSchoolBridge() { }
    static JSONArray schools(Context context) throws Exception {
        JSONArray result=new JSONArray();
        try(EduNoorDatabase database=new EduNoorDatabase(context)){
            for(Madrassa school:new MadrassaRepository(database).findAll())result.put(new JSONObject().put("id",school.id).put("name",school.name));
        }return result;
    }
    static JSONObject registration(Context context,String id,String password) throws Exception {
        try(EduNoorDatabase helper=new EduNoorDatabase(context)){
            Madrassa school=new MadrassaRepository(helper).findById(id);
            if(school==null)throw new SecurityException();
            if(school.approvalStatus==ApprovalStatus.ACTIVE){
                AccountCredential credential=new CredentialRepository(helper).findByAccount(school.headUstadhId,AccountRole.USTADH);
                if(credential==null || !credential.active || !id.equals(credential.madrassaId)
                        || !new Pbkdf2PasswordVerifier().matches(password,credential.passwordHash,credential.passwordSalt))throw new SecurityException();
            }else{
                PendingRegistrationCredential pending=new PendingRegistrationCredentialRepository(helper).findByMadrassaAndRole(id,AccountRole.USTADH);
                if(pending==null || !new Pbkdf2PasswordVerifier().matches(password,pending.passwordHash,pending.passwordSalt))throw new SecurityException();
            }
            try(Cursor cursor=helper.getReadableDatabase().query("madrassas",null,"id=?",new String[]{id},null,null,null)){
                if(!cursor.moveToFirst())throw new SecurityException();JSONObject row=new JSONObject();
                for(int i=0;i<cursor.getColumnCount();i++){
                    Object value=cursor.isNull(i)?JSONObject.NULL:cursor.getType(i)==Cursor.FIELD_TYPE_INTEGER?cursor.getLong(i):cursor.getString(i);
                    row.put(cursor.getColumnName(i),value);
                }return row;
            }
        }
    }
    static void activateApproved(Context context,String id,JSONObject approval,String password) throws Exception {
        if(!"APPROVED".equals(approval.getString("status")) || !id.equals(approval.getString("schoolId")))throw new SecurityException();
        try(EduNoorDatabase helper=new EduNoorDatabase(context)){
            android.database.sqlite.SQLiteDatabase db=helper.getWritableDatabase();db.beginTransaction();
            try{
                Madrassa school=new MadrassaRepository(helper).findById(id);
                if(school==null || !school.phone.equals(approval.getString("phone")) || !school.name.equals(approval.getString("name")))throw new SecurityException();
                if(school.approvalStatus==ApprovalStatus.ACTIVE){
                    AccountCredential current=new CredentialRepository(helper).findByAccount(school.headUstadhId,AccountRole.USTADH);
                    if(current==null || !current.active || !id.equals(current.madrassaId)
                            || !new Pbkdf2PasswordVerifier().matches(password,current.passwordHash,current.passwordSalt))throw new SecurityException();
                    db.setTransactionSuccessful();return;
                }
                PendingRegistrationCredential pending=new PendingRegistrationCredentialRepository(helper).findByMadrassaAndRole(id,AccountRole.USTADH);
                if(pending==null || !new Pbkdf2PasswordVerifier().matches(password,pending.passwordHash,pending.passwordSalt))throw new SecurityException();
                RegistrationService service=new RegistrationService(new MadrassaRepository(helper),new PendingRegistrationCredentialRepository(helper),
                        new RegistrationTransactionRepository(helper),new Pbkdf2PasswordVerifier());
                if(school.approvalStatus==ApprovalStatus.SUBMITTED && !service.startReview(id).isSuccess())throw new SecurityException();
                if(school.approvalStatus!=ApprovalStatus.APPROVED && !service.approve(id).isSuccess())throw new SecurityException();
                if(!service.activate(id).isSuccess())throw new SecurityException();
                new com.zamcan.madrassa.domain.programme.ProgrammeSetupService(new ProgrammeRepository(helper)).ensureMadrassaDefaults(id);
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
    }
    static JSONObject export(Context context,String id,String password) throws Exception {
        try(EduNoorDatabase helper=new EduNoorDatabase(context)){
            Madrassa school=new MadrassaRepository(helper).findById(id);if(school==null)throw new SecurityException();
            return SchoolArchive.export(helper,id,school.headUstadhId,password);
        }
    }
    static void restore(Context context,JSONObject packet,String password) throws Exception {
        try(EduNoorDatabase helper=new EduNoorDatabase(context)){SchoolArchive.restore(helper,packet,password);}
    }
}
