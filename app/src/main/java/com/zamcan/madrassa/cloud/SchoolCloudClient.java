package com.zamcan.madrassa.cloud;

import android.content.Context;
import android.net.Uri;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Keyless Appwrite client. Server keys and administrative labels never originate in the APK. */
public final class SchoolCloudClient {
    private static final int MAXIMUM=2_000_000;
    private static final Object SESSION_LOCK=new Object();
    private String epoch;
    private final Context context;
    private final CloudVault vault;
    private final Uri link;
    private final String endpoint,project,function;
    public static final class ApiException extends IOException {
        public final int status; public final String code;
        ApiException(int status,String code) { super(code);this.status=status;this.code=code; }
    }
    public static void configure(Context context,String connection) throws Exception {
        Uri link=validate(connection);
        synchronized(SESSION_LOCK){
            new CloudVault(context).clear();
            context.getSharedPreferences("school_cloud",0).edit().clear().putString("connection",link.toString())
                    .putString("epoch",UUID.randomUUID().toString()).commit();
            InboxJob.cancel(context);
        }
    }
    public static boolean configured(Context context) { return context.getSharedPreferences("school_cloud",0).contains("connection"); }
    private static Uri validate(String value) throws Exception {
        Uri link=Uri.parse(value==null?"":value.trim());
        if(!"madrassa".equals(link.getScheme()) || !"connect".equals(link.getHost()))throw new IOException("Invalid connection link");
        URI endpoint=new URI(link.getQueryParameter("endpoint"));
        if(!"https".equals(endpoint.getScheme()) || endpoint.getHost()==null || endpoint.getUserInfo()!=null || endpoint.getQuery()!=null || endpoint.getFragment()!=null
                || !endpoint.getPath().endsWith("/v1"))throw new IOException("Invalid endpoint");
        for(String key:new String[]{"project","function"}) if(link.getQueryParameter(key)==null || !link.getQueryParameter(key).matches("[A-Za-z0-9][A-Za-z0-9._-]{0,35}"))throw new IOException("Invalid service ID");
        String redirect=link.getQueryParameter("return");
        if(redirect!=null) { URI url=new URI(redirect);if(!"https".equals(url.getScheme())||url.getHost()==null||url.getUserInfo()!=null||url.getQuery()!=null||url.getFragment()!=null)throw new IOException("Invalid return URL"); }
        return link;
    }
    public SchoolCloudClient(Context context) throws Exception {
        this.context=context.getApplicationContext();vault=new CloudVault(context);
        link=validate(context.getSharedPreferences("school_cloud",0).getString("connection",null));
        epoch=context.getSharedPreferences("school_cloud",0).getString("epoch","");
        endpoint=link.getQueryParameter("endpoint");project=link.getQueryParameter("project");function=link.getQueryParameter("function");
    }
    public String serverName() { return Uri.parse(endpoint).getHost(); }
    public JSONObject account() throws Exception { return request("GET","/account",null); }
    public void signUp(String name,String email,String password) throws Exception {
        request("POST","/account",new JSONObject().put("userId","unique()").put("email",email).put("password",password).put("name",name));
    }
    public void login(String email,String password) throws Exception {
        synchronized(SESSION_LOCK){
            vault.clear();epoch=UUID.randomUUID().toString();context.getSharedPreferences("school_cloud",0).edit().putString("epoch",epoch).commit();
            InboxJob.cancel(context);
        }
        request("POST","/account/sessions/email",new JSONObject().put("email",email).put("password",password));
        if(vault.get("cookie")==null)throw new IOException("Session cookie missing");
    }
    public void logout() {
        try { request("DELETE","/account/sessions/current",null); } catch(Exception ignored) { }
        invalidate();
    }
    public JSONObject verifyEmail() throws Exception {
        return request("POST","/account/verifications/email/otp",new JSONObject().put("phrase",true));
    }
    public void finishVerification(String userId,String secret) throws Exception {
        request("PUT","/account/verifications/email/otp",new JSONObject().put("userId",userId).put("secret",secret));
    }
    public JSONObject recoveryEmail(String email) throws Exception {
        return request("POST","/account/recovery/otp",new JSONObject().put("email",email).put("phrase",true));
    }
    public void finishRecovery(String userId,String secret,String password) throws Exception {
        request("PUT","/account/recovery/otp",new JSONObject().put("userId",userId).put("secret",secret).put("password",password));
        invalidate();
    }
    public JSONObject call(JSONObject command) throws Exception {
        JSONObject jwt=request("POST","/account/jwts",new JSONObject());
        JSONObject execution=request("POST","/functions/"+function+"/executions",new JSONObject()
                .put("body",command.toString()).put("async",false).put("method","POST").put("path","/")
                .put("headers",new JSONObject().put("x-appwrite-user-jwt",jwt.getString("jwt"))));
        int status=execution.optInt("responseStatusCode",0);
        JSONObject response;
        try { response=new JSONObject(execution.getString("responseBody")); } catch(JSONException invalid) { throw new ApiException(502,"service_response_invalid"); }
        if(status<200 || status>=300 || !response.optBoolean("ok"))throw new ApiException(status,response.optString("error","service_failed"));
        return response.getJSONObject("result");
    }
    private String issuer() { return endpoint+"|"+project+"|"+function; }
    public void bindSchool(String school) {
        context.getSharedPreferences("school_cloud_bindings",0).edit().putString(school,issuer()).commit();
    }
    public void requireRecoveryLink(String school) throws Exception {
        try(com.zamcan.madrassa.data.local.EduNoorDatabase helper=new com.zamcan.madrassa.data.local.EduNoorDatabase(context)) {
            if(new com.zamcan.madrassa.data.repository.MadrassaRepository(helper).findById(school)!=null
                    && !issuer().equals(context.getSharedPreferences("school_cloud_bindings",0).getString(school,null)))
                throw new ApiException(403,"local_link_required");
        }
    }
    private void checkEpoch() throws ApiException {
        if(!epoch.equals(context.getSharedPreferences("school_cloud",0).getString("epoch","")))throw new ApiException(401,"session_changed");
    }
    private void invalidate(){
        synchronized(SESSION_LOCK){
            if(!epoch.equals(context.getSharedPreferences("school_cloud",0).getString("epoch","")))return;
            vault.clear();context.getSharedPreferences("school_cloud",0).edit().putString("epoch",UUID.randomUUID().toString()).commit();InboxJob.cancel(context);
        }
    }
    public static final class VerifiedSnapshot {
        private final Context context;
        private final String packet,school,issuer,epoch;
        private final long revision;
        private VerifiedSnapshot(Context context,String issuer,String epoch,String school,long revision,JSONObject packet) {
            this.context=context;this.issuer=issuer;this.epoch=epoch;this.school=school;this.revision=revision;this.packet=packet.toString();
        }
        public JSONObject packet() throws JSONException { return new JSONObject(packet); }
        public long revision() { return revision; }
        public void authorizeExisting(com.zamcan.madrassa.data.model.Madrassa existing) throws Exception {
            if(!epoch.equals(context.getSharedPreferences("school_cloud",0).getString("epoch","")))throw new SecurityException("Session changed");
            if(existing==null)return;
            JSONObject root=packet().getJSONObject("tables").getJSONArray("madrassas").getJSONObject(0);
            if(!school.equals(existing.id) || !issuer.equals(context.getSharedPreferences("school_cloud_bindings",0).getString(school,null))
                    || !existing.name.equals(root.getString("name")) || !existing.phone.equals(root.getString("phone"))
                    || !existing.email.equalsIgnoreCase(root.getString("email")))throw new SecurityException("Linked school required");
        }
    }
    public VerifiedSnapshot verifiedSnapshot(String school) throws Exception {
        requireRecoveryLink(school);
        JSONObject approved=call(new JSONObject().put("action","school.status").put("schoolId",school));
        JSONObject result=call(new JSONObject().put("action","snapshot.get").put("schoolId",school));
        JSONObject packet=result.getJSONObject("packet"), root=packet.getJSONObject("tables").getJSONArray("madrassas").getJSONObject(0);
        if(!"HEAD".equals(result.getString("role")) || !"APPROVED".equals(approved.getString("status"))
                || !school.equals(packet.getString("school_id")) || !school.equals(root.getString("id"))
                || !root.getString("phone").equals(approved.getString("phone")) || !root.getString("name").equals(approved.getString("name"))
                || !root.getString("email").equalsIgnoreCase(approved.getString("email")))throw new ApiException(403,"school_access_denied");
        return new VerifiedSnapshot(context,issuer(),epoch,school,result.getLong("revision"),packet);
    }
    public void cache(String name,JSONObject value) throws Exception {
        synchronized(SESSION_LOCK){checkEpoch();vault.put(name,new JSONObject().put("savedAt",System.currentTimeMillis()).put("value",value).toString());}
    }
    public JSONObject cached(String name) throws Exception {
        String raw;
        synchronized(SESSION_LOCK){checkEpoch();raw=vault.get(name);}
        if(raw==null)return null;JSONObject entry=new JSONObject(raw);
        long age=System.currentTimeMillis()-entry.getLong("savedAt");
        return age>=0 && age<=7L*86400000?entry.getJSONObject("value"):null;
    }
    private JSONObject request(String method,String path,JSONObject body) throws Exception {
        checkEpoch();
        HttpURLConnection connection=(HttpURLConnection)new URL(endpoint+path).openConnection();
        connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(30000);
        connection.setRequestMethod(method);connection.setRequestProperty("X-Appwrite-Project",project);
        connection.setRequestProperty("X-Appwrite-Response-Format","2.3.0");
        connection.setRequestProperty("Accept","application/json");connection.setRequestProperty("Content-Type","application/json");
        String cookie=vault.get("cookie");if(cookie!=null)connection.setRequestProperty("Cookie",cookie);
        try {
            if(body!=null){byte[] raw=body.toString().getBytes(StandardCharsets.UTF_8);if(raw.length>1_500_000)throw new ApiException(413,"payload_too_large");connection.setDoOutput(true);connection.setFixedLengthStreamingMode(raw.length);
                try(OutputStream output=connection.getOutputStream()){output.write(raw);}}
            int status=connection.getResponseCode();
            List<String> cookies=new ArrayList<>();
            for(Map.Entry<String,List<String>> header:connection.getHeaderFields().entrySet()) if("Set-Cookie".equalsIgnoreCase(header.getKey())) for(String raw:header.getValue()) {
                for(HttpCookie item:HttpCookie.parse(raw)) if(item.getName().startsWith("a_session_"))cookies.add(item.getName()+"="+item.getValue());
            }
            synchronized(SESSION_LOCK){checkEpoch();if(!cookies.isEmpty())vault.put("cookie",android.text.TextUtils.join("; ",cookies));}
            InputStream stream=status>=200 && status<300?connection.getInputStream():connection.getErrorStream();
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            if(stream!=null)try(InputStream input=stream){byte[] buffer=new byte[8192];int count;
                while((count=input.read(buffer))!=-1){if(output.size()+count>MAXIMUM)throw new IOException("Response too large");output.write(buffer,0,count);}}
            JSONObject response=output.size()==0?new JSONObject():new JSONObject(new String(output.toByteArray(),StandardCharsets.UTF_8));
            if(status<200 || status>=300){if(status==401)invalidate();throw new ApiException(status,response.optString("type","request_failed"));}
            checkEpoch();return response;
        } finally {connection.disconnect();}
    }
}
