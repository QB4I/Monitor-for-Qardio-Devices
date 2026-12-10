package org.qardiocore.lab;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Foreground owner for a single document operation. It never resumes after process death. */
public final class ArchiveService extends Service {
 public interface Task { void run(Progress progress) throws Exception; }
 public interface Progress {
  void update(String phase, long completed, long total) throws IOException;
  boolean cancelled();
 }
 private static final String CHANNEL="qardio_archive", CANCEL="org.qardiocore.lab.ARCHIVE_CANCEL";
 private static final int NOTIFICATION=4381;
 private static final Object LOCK=new Object();
 private static final AtomicBoolean cancellation=new AtomicBoolean();
 private static Task pending;
 private static volatile boolean running;
 private static volatile String status="Idle";
 private static volatile long done,total;
 private static volatile String error="";
 private static volatile long generation;
 private Thread worker;
 private long lastNotification;
 private String lastPhase="";

 public static void submit(Context context, Task task) { submit(context,"",task); }
 public static void submit(Context context, String document, Task task) {
  if(task==null)throw new IllegalArgumentException("Task required");
  synchronized(LOCK) {
   if(running || pending!=null)throw new IllegalStateException("An archive operation is already running");
   pending=task;running=true;cancellation.set(false);status="Starting";error="";done=0;total=0;generation++;
   if(!context.getSharedPreferences("archive_job_v1",0).edit().putBoolean("running",true).putString("phase","Starting").putString("destination",document==null?"":document).putBoolean("deletion_started",false).putString("receipt","").commit()){
    pending=null;running=false;status="Failed";error="Could not save archive job state. No operation was started.";
    throw new IllegalStateException(error);
   }
   Intent intent=new Intent(context,ArchiveService.class);
   try {
    if(Build.VERSION.SDK_INT>=26)context.startForegroundService(intent);else context.startService(intent);
   } catch(RuntimeException ex) {
    pending=null;running=false;error="Could not start the archive operation. Originals are unchanged.";
    context.getSharedPreferences("archive_job_v1",0).edit().putBoolean("running",false).apply();
    throw ex;
   }
  }
 }
 public static void recoverInterrupted(Context context) {
  synchronized(LOCK) {
   SharedPreferences p=context.getSharedPreferences("archive_job_v1",0);
   if(!running && pending==null && p.getBoolean("running",false)) {
    status="Failed";error="Archive operation was interrupted. Check the archive and local recordings before retrying.";
    p.edit().putBoolean("running",false).putString("error",error).apply();
   }
  }
 }
 public static void destination(Context context,String uri) {
  context.getSharedPreferences("archive_job_v1",0).edit().putString("destination",uri==null?"":uri).commit();
 }
 public static void deletionStarted(Context context,String receipt) throws IOException {
  if(receipt==null || receipt.isEmpty())throw new IOException("A verification receipt is required before removal");
  if(!context.getSharedPreferences("archive_job_v1",0).edit().putBoolean("deletion_started",true).putString("receipt",receipt).commit())
   throw new IOException("Could not persist removal receipt");
 }
 public static void deletionCompleted(Context context) throws IOException {
  if(!context.getSharedPreferences("archive_job_v1",0).edit().putString("phase","Removal completed").commit())
   throw new IOException("Could not persist removal status");
 }
 public static boolean running(){return running;}
 public static String status(){return status;}
 public static String error(){return error;}
 public static long completed(){return done;}
 public static long total(){return total;}
 public static long generation(){return generation;}
 public static void cancel(){cancellation.set(true);status="Cancelling";}
 @Override public void onCreate(){super.onCreate();if(Build.VERSION.SDK_INT>=26){NotificationManager n=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);n.createNotificationChannel(new NotificationChannel(CHANNEL,"Archive operations",NotificationManager.IMPORTANCE_LOW));}}
 private Notification notification() {
  Intent stop=new Intent(this,ArchiveService.class).setAction(CANCEL);
  int flags=PendingIntent.FLAG_UPDATE_CURRENT;
  if(Build.VERSION.SDK_INT>=23)flags|=PendingIntent.FLAG_IMMUTABLE;
  PendingIntent cancelIntent=PendingIntent.getService(this,1,stop,flags);
  Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
  b.setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("Qardio archive").setContentText(status)
   .setOngoing(true).setOnlyAlertOnce(true).addAction(android.R.drawable.ic_menu_close_clear_cancel,"Cancel",cancelIntent);
  if(total>0)b.setProgress(100,(int)Math.min(100,done*100.0/total),false);else b.setProgress(0,0,true);
  return b.build();
 }
 @Override public int onStartCommand(Intent intent,int flags,int startId) {
  if(intent!=null && CANCEL.equals(intent.getAction())){cancel();if(!running)stopSelf(startId);return START_NOT_STICKY;}
  startForeground(NOTIFICATION,notification());
  final Task task;
  synchronized(LOCK){task=pending;pending=null;}
  if(task==null) {
   running=false;error="Archive operation was interrupted. Check the archive and local recordings before retrying.";
   getSharedPreferences("archive_job_v1",0).edit().putBoolean("running",false).putString("error",error).apply();
   stopForeground(true);stopSelf(startId);return START_NOT_STICKY;
  }
  worker=new Thread(()->{
   try {
    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
    task.run(new Progress(){
     public void update(String phase,long completed,long expected)throws IOException{
      if(cancellation.get())throw new InterruptedIOException("Cancelled");
      status=phase;done=completed;total=expected;
      long now=SystemClock.elapsedRealtime();
      if(!phase.equals(lastPhase) || now-lastNotification>=500) {
       if(!phase.equals(lastPhase))getSharedPreferences("archive_job_v1",0).edit().putString("phase",phase).apply();
       lastPhase=phase;lastNotification=now;
       ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION,notification());
      }
     }
     public boolean cancelled(){return cancellation.get();}
    });
    status=cancellation.get()?"Cancelled":"Finished";
   } catch(Exception ex) {
    status=cancellation.get()?"Cancelled":"Failed";
    error=cancellation.get()?"Archive operation cancelled. Check the archive and local recordings before retrying.":ex.getMessage();
    if(error==null || error.isEmpty())error="Archive operation failed. Check the archive and local recordings before retrying.";
   } finally {
    synchronized(LOCK) {
     stopForeground(true);
     running=false;getSharedPreferences("archive_job_v1",0).edit().putBoolean("running",false).putString("error",error).commit();
    }
    stopSelf(startId);
   }
  },"qardio-archive");worker.start();return START_NOT_STICKY;
 }
 @Override public void onTimeout(int startId,int fgsType) {
  cancellation.set(true);status="Time limit reached";
  error="Archive operation timed out. Check the archive and local recordings before retrying.";
  stopForeground(true);stopSelf(startId);
 }
 @Override public void onDestroy(){if(running)cancellation.set(true);super.onDestroy();}
 @Override public IBinder onBind(Intent intent){return null;}
}

