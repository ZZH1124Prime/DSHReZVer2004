package io.github.dshrezver2004.phone;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

/** Local reminders only. No saved request contents or model-generated notification text. */
final class Notices {
    static final int REQUEST=606,APPROVAL=12;
    static final String CHANNEL="tool-review";
    private final Context owner;
    private final NotificationManager manager;
    private String shown;
    Notices(Context activity){
        owner=activity;manager=owner.getSystemService(NotificationManager.class);
        if(manager!=null){
            NotificationChannel channel=new NotificationChannel(CHANNEL,"工具审批",NotificationManager.IMPORTANCE_DEFAULT);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            manager.createNotificationChannel(channel);
            NotificationChannel done=new NotificationChannel("answers","回答完成",NotificationManager.IMPORTANCE_DEFAULT);
            done.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);manager.createNotificationChannel(done);
        }
    }
    private boolean granted(){
        return Build.VERSION.SDK_INT<33||owner.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;
    }
    boolean settings(boolean alerts){
        if(alerts&&!granted()&&Build.VERSION.SDK_INT>=33){
            SharedPreferences prefs=owner.getSharedPreferences("permission-ui",Context.MODE_PRIVATE);
            if(!prefs.getBoolean("review-requested",false)){
                prefs.edit().putBoolean("review-requested",true).apply();
                ((Activity)owner).requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},REQUEST);
                return true;
            }
        }
        Intent details=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",owner.getPackageName(),null));
        Intent intent=alerts?new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,owner.getPackageName()):details;
        try{owner.startActivity(intent);return true;}
        catch(ActivityNotFoundException|SecurityException problem){
            try{if(alerts){owner.startActivity(details);return true;}}catch(RuntimeException ignored){}
            Toast.makeText(owner,"无法打开系统设置。",Toast.LENGTH_SHORT).show();return false;
        }
    }
    // Only opaque session coordinates and a monotonic receipt survive process loss.
    // An exported Activity never trusts a caller-supplied Host or session ID.
    static final String OPEN="io.github.dshrezver2004.phone.OPEN_RESULT";
    static String consume(Context context,Intent intent){
        if(intent==null||!OPEN.equals(intent.getAction())||intent.getData()==null)return "";
        String token=intent.getData().getSchemeSpecificPart();intent.setAction(null);intent.setData(null);
        if(token==null||!token.matches("[a-f0-9-]{36}"))return "";
        SharedPreferences prefs=context.getSharedPreferences("results-v1",Context.MODE_PRIVATE);
        String key="open."+token,value=prefs.getString(key,"");
        prefs.edit().remove(key).apply();return value;
    }
    void complete(String route,long seq,boolean visible){
        if(route==null||route.isEmpty()||seq<0||manager==null)return;
        SharedPreferences prefs=owner.getSharedPreferences("results-v1",Context.MODE_PRIVATE);
        String ref=java.util.UUID.nameUUIDFromBytes(route.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        if(prefs.getLong("last."+ref,-1)>=seq)return;
        SharedPreferences.Editor edit=prefs.edit().putLong("last."+ref,seq);
        String previous=prefs.getString("token."+ref,"");
        if(!previous.isEmpty())edit.remove("open."+previous);
        if(visible||!granted()||!manager.areNotificationsEnabled()||manager.getNotificationChannel("answers")==null||
           manager.getNotificationChannel("answers").getImportance()==NotificationManager.IMPORTANCE_NONE){
            edit.apply();manager.cancel(ref,19);return;
        }
        String token=java.util.UUID.randomUUID().toString();
        edit.putString("open."+token,route).putString("token."+ref,token).apply();
        Intent jump=new Intent(owner,Phone.class).setAction(OPEN).setData(Uri.parse("rez-result:"+token))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent launch=PendingIntent.getActivity(owner,19,jump,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n=new Notification.Builder(owner,"answers").setSmallIcon(R.drawable.rez_notice)
            .setContentTitle("回答已完成").setContentText(route.startsWith("local#")?"独立聊天":"远程对话")
            .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(launch).setAutoCancel(true).setOnlyAlertOnce(true).build();
        try{manager.notify(ref,19,n);}catch(SecurityException ignored){}
    }
    void review(Follow.Approval request){
        if(manager==null)return;
        if(request==null){
            if(shown!=null)manager.cancel(APPROVAL);
            shown=null;return;
        }
        if(!granted()||!manager.areNotificationsEnabled()||request.event.isEmpty()||request.event.equals(shown))return;
        // This intent only returns to the app. Decisions require live Host state.
        Intent open=new Intent(owner,Phone.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent launch=PendingIntent.getActivity(owner,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n=new Notification.Builder(owner,CHANNEL)
            .setSmallIcon(R.drawable.rez_notice).setContentTitle("工具审批").setContentText("有待审核的工具请求")
            .setCategory(Notification.CATEGORY_STATUS).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(launch).setAutoCancel(true).setOnlyAlertOnce(true).setTimeoutAfter(300000).build();
        try{manager.notify(APPROVAL,n);shown=request.event;}catch(SecurityException revoked){/* In-app controls remain available. */}
    }
}
