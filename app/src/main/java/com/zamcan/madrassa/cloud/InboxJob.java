package com.zamcan.madrassa.cloud;

import android.Manifest;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import com.zamcan.madrassa.R;
import com.zamcan.madrassa.core.LanguageManager;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in, network-constrained inbox refresh. The server authorizes every request anew. */
public final class InboxJob extends JobService {
    private static final int JOB=7812;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean stopped;
    public static boolean schedule(Context context,String school) {
        int result=context.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(JOB,new ComponentName(context,InboxJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15*60*1000).setPersisted(true).build());
        if(result==JobScheduler.RESULT_SUCCESS){context.getSharedPreferences("school_cloud",0).edit().putBoolean("alerts",true).putString("active_school",school).apply();return true;}
        return false;
    }
    public static void cancel(Context context) {
        context.getSystemService(JobScheduler.class).cancel(JOB);
        context.getSharedPreferences("school_cloud",0).edit().putBoolean("alerts",false).apply();
    }
    @Override public boolean onStartJob(JobParameters parameters) {
        stopped=false;
        worker.execute(()->{
            try {
                String school=getSharedPreferences("school_cloud",0).getString("active_school",null);
                if(school==null || !getSharedPreferences("school_cloud",0).getBoolean("alerts",false))return;
                SchoolCloudClient client=new SchoolCloudClient(this);
                JSONObject inbox=client.call(new JSONObject().put("action","inbox").put("schoolId",school));
                if(stopped)return;
                client.cache("inbox-"+school,inbox);
                Set<String> seen=new HashSet<>(getSharedPreferences("school_inbox_seen",0).getStringSet(school,Collections.emptySet()));
                JSONArray messages=inbox.getJSONArray("messages");int unread=0;
                for(int i=0;i<messages.length();i++)if(seen.add(messages.getJSONObject(i).getString("id")))unread++;
                if(unread>0 && (Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)){
                    Context local=LanguageManager.wrap(this);NotificationManager manager=getSystemService(NotificationManager.class);
                    manager.createNotificationChannel(new NotificationChannel("school_inbox",local.getString(R.string.cloud_inbox),NotificationManager.IMPORTANCE_DEFAULT));
                    Intent open=new Intent(this,CloudSchoolActivity.class);
                    PendingIntent view=PendingIntent.getActivity(this,7812,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                    manager.notify(7812,new Notification.Builder(this,"school_inbox").setSmallIcon(R.drawable.edunoor_icon)
                            .setContentTitle(local.getString(R.string.cloud_inbox)).setContentText(local.getString(R.string.cloud_new_messages,unread))
                            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(view).build());
                }
                getSharedPreferences("school_inbox_seen",0).edit().putStringSet(school,seen).apply();
            } catch(Exception unavailable) { /* No fabricated notifications or delivery success. */ }
            finally { if(!stopped)jobFinished(parameters,false); }
        });return true;
    }
    @Override public boolean onStopJob(JobParameters parameters) {stopped=true;return true;}
    @Override public void onDestroy(){stopped=true;worker.shutdownNow();super.onDestroy();}
}
