package org.qardiocore.lab;

import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Logical owner for Arm/Arm2 sessions; each GATT and measurement journal is a replaceable generation. */
public final class ArmRecordingService extends Service {
    public static volatile boolean isSessionActive;
    public final class LocalBinder extends Binder { public ArmRecordingService service(){return ArmRecordingService.this;} }
    private final LocalBinder binder=new LocalBinder();
    private HandlerThread worker;
    private Handler io,main;
    private volatile ArmBleClient client;
    private volatile ArmSessionJournal journal;
    private final ExecutorService finalizer=Executors.newSingleThreadExecutor();
    public volatile boolean active,finalizing;
    public volatile String state="IDLE",detail="",family="",model="",serial="",firmware="",result="",lastResult="",importStatus="";
    public volatile Integer battery;
    public volatile File finalizedDirectory;
    public volatile long events,measurements;
    private volatile long batteryAt;
    private volatile boolean destroyed,logicalEnding;
    private volatile String measurementContext="UNKNOWN",monitorToken="",advertisedName="",advertisementHex="",address="",logicalSessionId="";
    private volatile int advertisementRssi,connectionGeneration,inflightFinalizers;
    private volatile PeripheralSessionPolicy sessionPolicy;
    private volatile PeripheralReconnectController reconnect;
    private Runnable sessionTick,retryRunnable;
    private BroadcastReceiver bonds;

    public void onCreate(){
        super.onCreate();
        worker=new HandlerThread("Arm-GATT-queue");worker.start();io=new Handler(worker.getLooper());main=new Handler(Looper.getMainLooper());
        bonds=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            ArmSessionJournal j=journal;if(j==null||!active)return;BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            try{if(d!=null&&!d.getAddress().equals(address))return;JSONObject e=new JSONObject().put("type",i.getAction()).put("wall_ms",System.currentTimeMillis()).put("monotonic_ns",SystemClock.elapsedRealtimeNanos()).put("bond_state",i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,-1)).put("previous_bond_state",i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,-1)).put("pairing_variant",i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT,-1));j.event(e);}catch(Exception ignored){}
        }};
        IntentFilter filter=new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);filter.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST);if(Build.VERSION.SDK_INT>=33)registerReceiver(bonds,filter,Context.RECEIVER_EXPORTED);else registerReceiver(bonds,filter);
    }

    public IBinder onBind(Intent i){return binder;}
    public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||!"CONNECT_ARM".equals(intent.getAction()))return START_NOT_STICKY;
        String selectedAddress=intent.getStringExtra("address"),selected=intent.getStringExtra("family");
        if(active||finalizing)return START_NOT_STICKY;
        String lease=intent.getStringExtra(MonitorService.TOKEN);
        if(!MonitorService.owns(AcquisitionCoordinator.Kind.ARM,lease)){state="FAILED";detail="Arm start requires Monitor foreground owner";return START_NOT_STICKY;}
        if(!"QARDIOARM_LEGACY".equals(selected)&&!"QARDIOARM2".equals(selected)){state="FAILED";detail="Choose Arm generation explicitly";MonitorService.release(AcquisitionCoordinator.Kind.ARM,lease);return START_NOT_STICKY;}
        if(!BluetoothAdapter.checkBluetoothAddress(selectedAddress)){state="FAILED";detail="Invalid selected BLE address";MonitorService.release(AcquisitionCoordinator.Kind.ARM,lease);return START_NOT_STICKY;}
        monitorToken=lease;address=selectedAddress;family=selected;logicalSessionId=UUID.randomUUID().toString();connectionGeneration=1;
        if(sessionTick!=null)main.removeCallbacks(sessionTick);model=serial=firmware="";battery=null;batteryAt=0;state="IDLE";detail="";result="";lastResult="";importStatus="";
        measurementContext=intent.getStringExtra("measurement_context");if(!"NO_BODY".equals(measurementContext)&&!"WORN".equals(measurementContext))measurementContext="UNKNOWN";
        advertisedName=intent.getStringExtra("advertised_name");advertisementHex=intent.getStringExtra("advertisement_hex");advertisementRssi=intent.getIntExtra("advertisement_rssi",0);
        logicalEnding=false;destroyed=false;inflightFinalizers=0;active=true;isSessionActive=true;finalizing=false;events=0;measurements=0;lastResult="";importStatus="";finalizedDirectory=null;
        sessionPolicy=new PeripheralSessionPolicy(logicalSessionId,family,()->SystemClock.elapsedRealtime());sessionPolicy.begin();
        reconnect=new PeripheralReconnectController(this);publishSnapshot();
        startSessionTimer();
        main.post(()->startTransport(null,null,advertisementRssi));
        return START_NOT_STICKY;
    }

    public PeripheralSessionPolicy.Snapshot sessionSnapshot(){PeripheralSessionPolicy p=sessionPolicy;return p==null?null:p.snapshot();}

    private void foreground(){
        String text=state.equals("MEASURING")||state.equals("STARTING")?"Measuring blood pressure…":state+(serial.isEmpty()?"":" · "+serial);
        MonitorService.update(AcquisitionCoordinator.Kind.ARM,monitorToken,text);
    }
    private void publishSnapshot(){if(sessionPolicy!=null)sessionPolicy.snapshot();}
    private boolean isCurrent(){return !logicalEnding&&active&&!destroyed;}

    private void startTransport(BluetoothDevice selectedDevice,byte[] advertisement,int rssi){
        if(Looper.myLooper()!=Looper.getMainLooper()){final BluetoothDevice d=selectedDevice;final byte[] a=advertisement;main.post(()->startTransport(d,a,rssi));return;}
        if(!isCurrent()||client!=null)return;
        if(selectedDevice==null){try{BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);if(manager==null||manager.getAdapter()==null)throw new IllegalStateException("Bluetooth unavailable");selectedDevice=manager.getAdapter().getRemoteDevice(address);}catch(SecurityException denied){finishLogical(PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth permission revoked");return;}catch(Exception failure){finishLogical(PeripheralSessionPolicy.EndReason.PROTOCOL_FAILURE,"Connection setup failed: "+failure.getClass().getSimpleName());return;}}
        if(journal==null&&!finalizing)try{createJournal();}catch(Exception failure){finishLogical(PeripheralSessionPolicy.EndReason.PERSISTENCE_FAILURE,"Arm journal setup failed: "+failure.getClass().getSimpleName());return;}
        state="CONNECTING";detail="";foreground();
        final BluetoothDevice device=selectedDevice;final int generation=connectionGeneration;final String logicalId=logicalSessionId;
        try{
            client=new ArmBleClient(this,io,family,generation,logicalSessionId,new ArmBleClient.Listener(){
                public void event(JSONObject e){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding)return;events++;try{e.put("core_context",CoreCorrelationContext.snapshot()).put("logical_session_id",logicalSessionId).put("connection_generation",generation);}catch(Exception ignored){}ArmSessionJournal j=journal;if(j!=null)j.event(e);});}
                public void state(String value,String explanation){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding)return;if("STARTING".equals(value)){try{PeripheralSessionPolicy.Snapshot s=sessionPolicy.snapshot();if(s.state==PeripheralSessionPolicy.State.READY){sessionPolicy.activity(PeripheralSessionPolicy.Activity.USER_ACTION);sessionPolicy.measurementStarted();publishSnapshot();}}catch(IllegalStateException ignored){}}if("READY".equals(value)){try{if(sessionPolicy.snapshot().measurementActive)sessionPolicy.measurementStartRejected();}catch(IllegalStateException ignored){}}if(finalizing&&"READY".equals(value))return;state=value;detail=explanation;foreground();});}
                public void identity(String m,String s,String f){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding)return;model=m;serial=s;firmware=f;});}
                public void battery(int b){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding)return;battery=b;batteryAt=SystemClock.elapsedRealtime();ArmSessionJournal j=journal;if(j!=null)try{j.event(new JSONObject().put("type","battery").put("battery",b).put("source","GATT_2A19").put("wall_ms",System.currentTimeMillis()).put("monotonic_ns",SystemClock.elapsedRealtimeNanos()).put("logical_session_id",logicalSessionId).put("connection_generation",generation));}catch(Exception ignored){}});}
                public void measurement(JSONObject m){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding||!sessionPolicy.snapshot().measurementActive)return;measurements++;try{m.put("core_context",CoreCorrelationContext.snapshot()).put("logical_session_id",logicalSessionId).put("connection_generation",generation);if(battery!=null&&batteryAt>0&&SystemClock.elapsedRealtime()-batteryAt<=300000)m.put("battery",battery).put("battery_age_ms",SystemClock.elapsedRealtime()-batteryAt).put("battery_source","GATT_2A19");}catch(Exception ignored){}lastResult=m.toString();ArmSessionJournal j=journal;if(j!=null)j.measurement(m);else detail="Arm result callback had no open per-attempt journal; integrity review required";});}
                public void transportConnected(){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||!isCurrent())return;try{if(!sessionPolicy.snapshot().transportConnected)sessionPolicy.transportConnected();publishSnapshot();}catch(IllegalStateException ignored){}});}
                public void ready(){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||!isCurrent())return;try{if(sessionPolicy.snapshot().transportConnected)sessionPolicy.markReady();publishSnapshot();}catch(IllegalStateException ignored){}if(journal==null&&!finalizing)try{createJournal();}catch(Exception failure){finishLogical(PeripheralSessionPolicy.EndReason.PERSISTENCE_FAILURE,"Arm journal setup failed after reconnect");return;}state="READY";detail="Identity verified. Measurement waits for explicit user confirmation.";foreground();});}
                public void attemptEnded(String reason){main.post(()->handleAttemptEnded(generation,logicalId,reason));}
                public void measurementCompleted(boolean deviceError){main.post(()->handleAttemptEnded(generation,logicalId,deviceError?"DEVICE_REPORTED_ERROR":"MEASUREMENT_COMPLETED"));}
                public void transportLost(PeripheralSessionPolicy.EndReason reason,String explanation){main.post(()->handleTransportLost(generation,logicalId,reason,explanation));}
                public void terminal(String why){terminal(PeripheralSessionPolicy.EndReason.PROTOCOL_FAILURE,why);}
                public void terminal(PeripheralSessionPolicy.EndReason reason,String explanation){main.post(()->{if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId))return;client=null;finishLogical(reason,explanation);});}
            });
            final ArmBleClient connecting=client;
            io.post(()->{if(!isCurrent()||generation!=connectionGeneration||client!=connecting)return;try{connecting.connect(device);}catch(SecurityException denied){main.post(()->{if(generation==connectionGeneration&&logicalSessionId.equals(logicalId))finishLogical(PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth permission revoked");});}catch(Exception failure){main.post(()->{if(generation==connectionGeneration&&logicalSessionId.equals(logicalId)&&client==connecting){client=null;handleTransportLost(generation,logicalId,PeripheralSessionPolicy.EndReason.CONNECT_REJECTED,"Connection rejected: "+failure.getClass().getSimpleName());}});}});
        }catch(SecurityException denied){finishLogical(PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth permission revoked");}
        catch(Exception failure){client=null;handleTransportLost(generation,logicalId,PeripheralSessionPolicy.EndReason.CONNECT_REJECTED,"Connection rejected: "+failure.getClass().getSimpleName());}
    }

    private void createJournal()throws Exception{
        if(journal!=null||logicalEnding)return;
        final int generation=connectionGeneration;final String journalLogicalId=logicalSessionId;
        journal=new ArmSessionJournal(this,family,address,logicalSessionId,generation,new ArmSessionJournal.Callback(){
            public void failed(String why){main.post(()->{if(!logicalSessionId.equals(journalLogicalId))return;detail=why;finishLogical(PeripheralSessionPolicy.EndReason.PERSISTENCE_FAILURE,"Arm journal failed: "+why);});}
            public void finalized(File dir,String failure){if(!Session.beginDirectoryMutation(dir))throw new IllegalStateException("Arm finalizer could not claim session");try{finalizer.execute(()->{String status;try{if(failure.isEmpty()){if(BuildProfile.FLEET){new FleetRepository(ArmRecordingService.this).ingestArm(dir);status="Imported into Fleet";}else{List<ConsumerMeasurementStore.Outcome> outcomes=new ConsumerMeasurementStore(getFilesDir()).ingestArmSession(dir);status=outcomes.contains(ConsumerMeasurementStore.Outcome.CONFLICT)?"Source conflict retained; review original Arm journal":"Saved qualified measurement summaries: "+outcomes.size();}}else status="Evidence incomplete; preserved for review";}catch(Exception ex){status="Arm import pending: "+ex.getMessage();}finally{Session.endDirectoryMutation(dir);}final String resultStatus=status;main.post(()->{if(!logicalSessionId.equals(journalLogicalId))return;finalizedDirectory=dir;inflightFinalizers=Math.max(0,inflightFinalizers-1);importStatus=resultStatus;finalizing=inflightFinalizers>0;if(logicalEnding){if(inflightFinalizers==0)completeLogicalEnd();return;}ArmBleClient c=client;if(active&&!finalizing&&journal==null&&c!=null&&c.policy.state==ArmAcquisitionState.State.READY)try{createJournal();}catch(Exception ex){detail="Arm journal setup failed: "+ex.getMessage();finishLogical(PeripheralSessionPolicy.EndReason.PERSISTENCE_FAILURE,detail);return;}if(active&&!finalizing){state=c!=null&&c.policy.state==ArmAcquisitionState.State.READY?"READY":state;detail=resultStatus;foreground();}});});}catch(RuntimeException rejected){Session.endDirectoryMutation(dir);throw rejected;}}
        });
        try{journal.event(new JSONObject().put("type","selected_advertisement").put("wall_ms",System.currentTimeMillis()).put("monotonic_ns",SystemClock.elapsedRealtimeNanos()).put("advertisement_wall_ms",System.currentTimeMillis()).put("advertised_name",advertisedName).put("advertisement_hex",advertisementHex).put("rssi",advertisementRssi).put("address",address).put("logical_session_id",logicalSessionId).put("connection_generation",connectionGeneration));}catch(Exception ignored){}
    }

    private void finalizeCurrentJournal(String reason){
        ArmSessionJournal ending=journal;if(ending==null)return;journal=null;inflightFinalizers++;finalizing=true;
        try{JSONObject end=new JSONObject().put("measurement_context",measurementContext).put("family",family).put("serial",serial.isEmpty()?JSONObject.NULL:serial).put("model",model.isEmpty()?JSONObject.NULL:model).put("firmware",firmware.isEmpty()?JSONObject.NULL:firmware).put("result",reason).put("battery_end",battery==null?JSONObject.NULL:battery).put("logical_session_id",logicalSessionId).put("connection_generation",connectionGeneration);ending.finish(end);}catch(Exception failure){inflightFinalizers=Math.max(0,inflightFinalizers-1);finalizing=inflightFinalizers>0;detail="Finalize error; journal preserved: "+failure.getMessage();}
    }

    private void handleAttemptEnded(int generation,String logicalId,String reason){
        if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding||!active)return;
        try{if(sessionPolicy.snapshot().measurementActive){sessionPolicy.measurementCompleted();sessionPolicy.resultHandled();publishSnapshot();}}catch(IllegalStateException ignored){}
        result=reason;state="FINALIZING_ATTEMPT";detail=reason.equals("MEASUREMENT_COMPLETED")?"Measurement received; saving this attempt":"Measurement attempt ended; saving evidence";foreground();
        finalizeCurrentJournal(reason);
        if(journal==null&&client!=null)try{createJournal();}catch(Exception failure){finishLogical(PeripheralSessionPolicy.EndReason.PERSISTENCE_FAILURE,"Arm journal rotation failed");}
    }

    private void handleTransportLost(int generation,String logicalId,PeripheralSessionPolicy.EndReason reason,String explanation){
        if(generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding||!active)return;
        client=null;
        boolean retry;
        try{retry=sessionPolicy.transportLost(reason);publishSnapshot();}catch(IllegalStateException endedSession){retry=false;}
        finalizeCurrentJournal(reason.name());
        if(!retry){finishLogical(reason,explanation);return;}
        state="WAITING_FOR_DEVICE";detail=explanation+"; logical session remains active";foreground();scheduleReconnect();
    }

    private void startSessionTimer(){
        sessionTick=new Runnable(){public void run(){if(!isCurrent())return;if(sessionPolicy.tick()){publishSnapshot();finishLogical(PeripheralSessionPolicy.EndReason.IDLE_TIMEOUT,"Arm session idle timeout");return;}publishSnapshot();main.postDelayed(this,1000);}};
        main.postDelayed(sessionTick,1000);
    }

    private void scheduleReconnect(){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(this::scheduleReconnect);return;}
        if(!isCurrent()||reconnect==null)return;
        cancelReconnect();try{sessionPolicy.beginReconnectAttempt();}catch(IllegalStateException ignored){return;}publishSnapshot();
        long delay=PeripheralSessionPolicy.backoffMs(sessionPolicy.snapshot().reconnectAttempt);
        final String reconnectLogicalId=logicalSessionId;
        retryRunnable=()->{if(!isCurrent()||!logicalSessionId.equals(reconnectLogicalId))return;if(sessionPolicy.tick()){publishSnapshot();finishLogical(PeripheralSessionPolicy.EndReason.IDLE_TIMEOUT,"Arm session idle timeout");return;}try{reconnect.scan(address,new PeripheralReconnectController.Listener(){
            public void found(ScanResult result){if(!isCurrent()||!logicalSessionId.equals(reconnectLogicalId))return;try{sessionPolicy.connectAttemptStarted();connectionGeneration++;publishSnapshot();createJournal();byte[] adv=result.getScanRecord()==null?null:result.getScanRecord().getBytes();advertisementRssi=result.getRssi();advertisementHex=adv==null?"":ArmProtocol.hex(adv);startTransport(result.getDevice(),adv,result.getRssi());}catch(SecurityException denied){finishLogical(PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth permission revoked during rediscovery");}catch(Exception failure){handleTransportLost(connectionGeneration,reconnectLogicalId,PeripheralSessionPolicy.EndReason.CONNECT_REJECTED,"Reconnect setup failed: "+failure.getClass().getSimpleName());}}
            public void windowEnded(int error){if(!isCurrent()||!logicalSessionId.equals(reconnectLogicalId))return;if(error==-2){finishLogical(PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth scan permission denied");return;}sessionPolicy.scanWindowEnded();publishSnapshot();scheduleReconnect();}
        });}catch(SecurityException denied){finishLogical(PeripheralSessionPolicy.EndReason.PERMISSION_REVOKED,"Bluetooth scan permission denied");}catch(RuntimeException unavailable){sessionPolicy.scanWindowEnded();publishSnapshot();scheduleReconnect();}};
        main.postDelayed(retryRunnable,delay);
    }
    private void cancelReconnect(){if(retryRunnable!=null){main.removeCallbacks(retryRunnable);retryRunnable=null;}PeripheralReconnectController scanner=reconnect;if(scanner!=null)scanner.cancelScan();}

    private void finishLogical(PeripheralSessionPolicy.EndReason reason,String explanation){
        if(logicalEnding)return;
        if(client!=null&&(client.policy.state==ArmAcquisitionState.State.MEASURING||client.policy.state==ArmAcquisitionState.State.STARTING||client.policy.state==ArmAcquisitionState.State.STOPPING)&&reason==PeripheralSessionPolicy.EndReason.USER_STOP){state="MEASURING";detail="Use Stop first; disconnect does not guarantee cuff deflation.";foreground();return;}
        logicalEnding=true;active=false;isSessionActive=false;result=explanation;
        cancelReconnect();if(reconnect!=null){reconnect.close();reconnect=null;}if(sessionTick!=null)main.removeCallbacks(sessionTick);
        try{PeripheralSessionPolicy.Snapshot s=sessionPolicy.snapshot();if(s.state!=PeripheralSessionPolicy.State.SESSION_COMPLETE&&s.state!=PeripheralSessionPolicy.State.ERROR)sessionPolicy.end(reason);}catch(Exception ignored){}
        publishSnapshot();ArmBleClient old=client;client=null;if(old!=null)io.post(()->old.abortLocal(explanation));
        state="FINALIZING";detail=explanation;foreground();finalizeCurrentJournal(reason.name());
        if(inflightFinalizers==0)completeLogicalEnd();
    }

    private void completeLogicalEnd(){
        if(inflightFinalizers>0)return;
        finalizing=false;state="SAVED";detail=result+(importStatus.isEmpty()?"":" · "+importStatus);foreground();releaseForeground();stopSelf();if(destroyed)finalizer.shutdown();
    }

    private void releaseForeground(){String token=monitorToken;monitorToken="";if(!token.isEmpty())MonitorService.release(AcquisitionCoordinator.Kind.ARM,token);}

    public void startMeasurement(){startConfirmedMeasurement(false);}
    public void startWornMeasurement(){startConfirmedMeasurement(true);}
    private void startConfirmedMeasurement(boolean worn){
        main.post(()->{ArmBleClient c=client;int generation=connectionGeneration;String logicalId=logicalSessionId;if(c==null||!active||finalizing||logicalEnding||!"READY".equals(state))return;try{if(journal==null)createJournal();if(worn)measurementContext="WORN";if(sessionPolicy.snapshot().state!=PeripheralSessionPolicy.State.READY)return;sessionPolicy.activity(PeripheralSessionPolicy.Activity.USER_ACTION);sessionPolicy.measurementStarted();publishSnapshot();io.post(()->{if(client==c&&generation==connectionGeneration&&logicalSessionId.equals(logicalId)&&isCurrent()){c.startMeasurement(true);if(c.policy.state!=ArmAcquisitionState.State.STARTING)main.post(()->rollbackRejectedStart(c,generation,logicalId));}else main.post(()->rollbackRejectedStart(c,generation,logicalId));});}catch(Exception failure){detail="Measurement start could not be prepared: "+failure.getMessage();foreground();}});
    }
    private void rollbackRejectedStart(ArmBleClient c,int generation,String logicalId){
        if(client!=c||generation!=connectionGeneration||!logicalSessionId.equals(logicalId)||logicalEnding||sessionPolicy==null)return;
        try{if(sessionPolicy.snapshot().measurementActive){sessionPolicy.measurementStartRejected();publishSnapshot();}}catch(IllegalStateException ignored){}
    }
    public void stopMeasurement(){main.post(()->{ArmBleClient c=client;int generation=connectionGeneration;if(c!=null&&active)io.post(()->{if(client==c&&generation==connectionGeneration)c.stopMeasurement();});});}
    public void disconnect(){main.post(()->{ArmBleClient c=client;int generation=connectionGeneration;if(c==null)finishLogical(PeripheralSessionPolicy.EndReason.USER_STOP,"USER_DISCONNECTED");else io.post(()->{if(client==c&&generation==connectionGeneration)c.disconnect();});});}

    public void onDestroy(){destroyed=true;cancelReconnect();if(sessionTick!=null&&main!=null)main.removeCallbacks(sessionTick);try{if(bonds!=null)unregisterReceiver(bonds);}catch(Exception ignored){}if(!logicalEnding&&(active||client!=null))finishLogical(PeripheralSessionPolicy.EndReason.SERVICE_DESTROYED,"SERVICE_DESTROYED_PARTIAL");if(!active&&!finalizing)finalizer.shutdown();if(worker!=null)io.postDelayed(()->worker.quitSafely(),2000);super.onDestroy();}
}