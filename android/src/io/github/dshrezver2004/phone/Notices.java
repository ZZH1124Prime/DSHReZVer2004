package io.github.dshrezver2004.phone;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

/** Local reminders only. No background service or saved request contents. */
final class Notices {
    static final int REQUEST=606,APPROVAL=12;
    static final String CHANNEL="tool-review";
    private final Activity owner;
    private final NotificationManager manager;
    private String shown;
    Notices(Activity activity){
        owner=activity;manager=owner.getSystemService(NotificationManager.class);
        if(manager!=null){
            NotificationChannel channel=new NotificationChannel(CHANNEL,"工具审批",NotificationManager.IMPORTANCE_DEFAULT);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            manager.createNotificationChannel(channel);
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
                owner.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},REQUEST);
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
