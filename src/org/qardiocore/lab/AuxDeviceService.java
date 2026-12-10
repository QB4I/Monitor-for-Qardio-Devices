package org.qardiocore.lab;

import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Peripheral logical-session owner; physical GATT generations are replaceable and isolated from Core. */
public final class AuxDeviceService extends Service {
    private static final ConcurrentHashMap<String,String> states = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String,PeripheralSessionPolicy.Snapshot> snapshots = new ConcurrentHashMap<>();
    private static final java.util.Set<String> running = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>());
    private final Map<String,ActiveSession> sessions = new HashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private static AuxDeviceService instance;

    private static final class ActiveSession {
        final String family,address,token;
        final PeripheralSessionPolicy policy;
        final PeripheralReconnectController reconnect;
        AuxDeviceClient client;
        Runnable tick,retry;
        boolean ended;
        ActiveSession(String family,String address,String token,PeripheralSessionPolicy policy,Context context){this.family=family;this.address=address;this.token=token;this.policy=policy;reconnect=new PeripheralReconnectController(context);}
    }

    public static String state(String family){String s=states.get(family);return s==null?"Idle":s;}
    public static boolean active(String family){return running.contains(family);}
    public static PeripheralSessionPolicy.Snapshot snapshot(String family){return snapshots.get(family);}
    public static void stop(Context c,String family){c.startService(new Intent(c,AuxDeviceService.class).setAction("STOP").putExtra("family",family));}
    public static void finishSetup(Context c,String family){c.startService(new Intent(c,AuxDeviceService.class).setAction("EXIT_CONFIG").putExtra("family",family));}
    private AcquisitionCoordinator.Kind kind(String family){return family.equals("THERMOMETER")?AcquisitionCoordinator.Kind.THERMOMETER:AcquisitionCoordinator.Kind.BASE;}
    public IBinder onBind(Intent i){return new Binder();}

    private final BroadcastReceiver bonds = new BroadcastReceiver(){public void onReceive(Context c,Intent i){
        BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);if(d==null)return;
        try{for(ActiveSession s:new ArrayList<>(sessions.values()))if(d.getAddress().equals(s.address)&&s.client!=null)s.client.bond(i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,-1),i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,-1));}catch(SecurityException ignored){}
    }};

    public void onCreate(){super.onCreate();instance=this;IntentFilter filter=new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);if(Build.VERSION.SDK_INT>=33)registerReceiver(bonds,filter,Context.RECEIVER_EXPORTED);else registerReceiver(bonds,filter);}

    public int onStartCommand(Intent i,int flags,int startId){
        if(i==null)return START_NOT_STICKY;
        String family=i.getStringExtra("family");
        if(!"BASE".equals(family)&&!"THERMOMETER".equals(family))return START_NOT_STICKY;
        ActiveSession current=sessions.get(family);
        if("STOP".equals(i.getAction())){if(current!=null)endSession(current,PeripheralSessionPolicy.EndReason.USER_STOP,"User ended this device session");else if(sessions.isEmpty())stopSelf();return START_NOT_STICKY;}
        if("EXIT_CONFIG".equals(i.getAction())){if(current!=null&&current.client!=null)current.client.exitConfiguration();return START_NOT_STICKY;}
        final String token=i.getStringExtra(MonitorService.TOKEN),address=i.getStringExtra("address");
        if(current!=null||!MonitorService.owns(kind(family),token))return START_NOT_STICKY;
        final String logicalId=UUID.randomUUID().toString();
        PeripheralSessionPolicy policy=new PeripheralSessionPolicy(logicalId,family,()->SystemClock.elapsedRealtime());
        policy.begin();
        ActiveSession active=new ActiveSession(family,address,token,policy,this);
        sessions.put(family,active);publish(active);running.add(family);states.put(family,"Connecting…");
        try{
            active.client=new AuxDeviceClient(this,family,address,token,i.getByteArrayExtra("advertisement"),i.getIntExtra("rssi",0),i.getIntExtra("base_transaction",0),logicalId,new AuxDeviceClient.Listener(){
                public void state(String value){main.post(()->{if(isCurrent(active))states.put(family,value);});}
                public void ended(String reason){main.post(()->{if(isCurrent(active))finishSession(active,PeripheralSessionPolicy.EndReason.PROTOCOL_FAILURE,reason);});}
                public void transportConnected(){main.post(()->{if(isCurrent(active)&&!policy.snapshot().transportConnected){try{policy.transportConnected();publish(active);}catch(IllegalStateException ignored){}}});}
                public void ready(){main.post(()->{if(!isCurrent(active))return;if(policy.snapshot().transportConnected){policy.markReady();publish(active);}closeScan(active);});}
                public void activity(PeripheralSessionPolicy.Activity activity){main.post(()->{if(!isCurrent(active))return;try{policy.activity(activity);if(activity==PeripheralSessionPolicy.Activity.VALID_RESULT)policy.resultHandled();publish(active);}catch(IllegalStateException ignored){}});}
                public void transportLost(PeripheralSessionPolicy.EndReason reason,String detail){main.post(()->{if(!isCurrent(active))return;if(policy.transportLost(reason)){publish(active);states.put(family,"Waiting for device · reconnecting");scheduleReconnect(active);}else finishSession(active,reason,detail);});}
                public void ended(PeripheralSessionPolicy.EndReason reason,String detail){main.post(()->{if(isCurrent(active))finishSession(active,reason,detail);});}
            });
            active.client.start();
            startTimer(active);
        }catch(RuntimeException failure){finishSession(active,PeripheralSessionPolicy.EndReason.PROTOCOL_FAILURE,"Connection start failed: "+failure.getClass().getSimpleName());}
        return START_NOT_STICKY;
    }

    private void startTimer(ActiveSession active){
        active.tick=new Runnable(){public void run(){if(active.ended||sessions.get(active.family)!=active)return;if(active.policy.tick()){publish(active);endSession(active,PeripheralSessionPolicy.EndReason.IDLE_TIMEOUT,"Peripheral session inactivity timeout");return;}publish(active);main.postDelayed(this,1000);}};
        main.postDelayed(active.tick,1000);
    }

    private void scheduleReconnect(ActiveSession active){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->scheduleReconnect(active));return;}
        if(active.ended||sessions.get(active.family)!=active)return;
        closeScan(active);
        try{active.policy.beginReconnectAttempt();}catch(IllegalStateException terminal){return;}
        publish(active);
        long delay=PeripheralSessionPolicy.backoffMs(active.policy.snapshot().reconnectAttempt);
        active.retry=()->{
            if(active.ended||sessions.get(active.family)!=active)return;
            if(active.policy.tick()){publish(active);endSession(active,PeripheralSessionPolicy.EndReason.IDLE_TIMEOUT,"Peripheral session inactivity timeout");return;}
            try{active.reconnect.scan(active.address,new PeripheralReconnectController.Listener(){
                public void found(ScanResult result){if(active.ended||sessions.get(active.family)!=active)return;try{active.policy.connectAttemptStarted();publish(active);ScanRecord record=result.getScanRecord();byte[] bytes=record==null?null:record.getBytes();active.client.reconnect(result.getDevice(),bytes,result.getRssi());}catch(SecurityException denied){endSession(active,PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth permission revoked during rediscovery");}catch(RuntimeException error){if(active.policy.transportLost(PeripheralSessionPolicy.EndReason.CONNECT_REJECTED)){publish(active);scheduleReconnect(active);}else endSession(active,PeripheralSessionPolicy.EndReason.CONNECT_REJECTED,"Reconnect request rejected");}}
                public void windowEnded(int error){if(active.ended||sessions.get(active.family)!=active)return;if(error==-2){endSession(active,PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth scan permission denied");return;}active.policy.scanWindowEnded();publish(active);scheduleReconnect(active);}
            });}catch(SecurityException denied){endSession(active,PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth scan permission denied");}catch(RuntimeException unavailable){active.policy.scanWindowEnded();publish(active);scheduleReconnect(active);}
        };
        main.postDelayed(active.retry,delay);
    }

    private void closeScan(ActiveSession active){if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->closeScan(active));return;}if(active.retry!=null){main.removeCallbacks(active.retry);active.retry=null;}active.reconnect.cancelScan();}
    private void endSession(ActiveSession active,PeripheralSessionPolicy.EndReason reason,String detail){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->endSession(active,reason,detail));return;}
        if(!isCurrent(active))return;
        closeScan(active);
        PeripheralSessionPolicy.Snapshot before=active.policy.snapshot();
        if(before.state!=PeripheralSessionPolicy.State.SESSION_COMPLETE&&before.state!=PeripheralSessionPolicy.State.ERROR)try{active.policy.end(reason);}catch(IllegalArgumentException ignored){}
        publish(active);states.put(active.family,detail);
        if(active.client!=null)active.client.end(reason,detail);else finishSession(active,reason,detail);
    }
    private void finishSession(ActiveSession active,PeripheralSessionPolicy.EndReason reason,String detail){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->finishSession(active,reason,detail));return;}
        if(!isCurrent(active))return;active.ended=true;if(active.tick!=null)main.removeCallbacks(active.tick);closeScan(active);
        PeripheralSessionPolicy.Snapshot current=active.policy.snapshot();
        if(current.state!=PeripheralSessionPolicy.State.SESSION_COMPLETE&&current.state!=PeripheralSessionPolicy.State.ERROR)try{active.policy.end(reason);}catch(IllegalArgumentException ignored){}
        publish(active);active.reconnect.close();sessions.remove(active.family);running.remove(active.family);states.put(active.family,detail);
        MonitorService.release(kind(active.family),active.token);
        if(sessions.isEmpty())stopSelf();
    }
    private boolean isCurrent(ActiveSession active){return active!=null&&!active.ended&&sessions.get(active.family)==active;}
    private void publish(ActiveSession active){snapshots.put(active.family,active.policy.snapshot());}

    public void onDestroy(){try{unregisterReceiver(bonds);}catch(Exception ignored){}for(ActiveSession s:new ArrayList<>(sessions.values())){closeScan(s);if(!s.ended){s.ended=true;if(s.tick!=null)main.removeCallbacks(s.tick);try{s.policy.end(PeripheralSessionPolicy.EndReason.SERVICE_DESTROYED);}catch(Exception ignored){}publish(s);if(s.client!=null)s.client.end(PeripheralSessionPolicy.EndReason.SERVICE_DESTROYED,"Peripheral service destroyed");MonitorService.release(kind(s.family),s.token);running.remove(s.family);}}sessions.clear();if(instance==this)instance=null;super.onDestroy();}
}