package org.qardiocore.lab;

import android.bluetooth.*;
import android.content.Context;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/** Isolated foreground-only B200 read. No characteristic writes, bonding or subscriptions. */
public final class BaseReadClient {
    public static final UUID SERVICE=UUID.fromString("c8219e89-93e0-4169-a3dc-ea7959e866af");
    public static final UUID MEASUREMENT=UUID.fromString("b24f98be-9cd4-4f82-b935-01f18f104ede");
    private static final UUID INFO=uuid("180a"), MODEL=uuid("2a24"), SERIAL=uuid("2a25"), FIRMWARE=uuid("2a26");
    public interface Listener { void state(String value); void result(BaseMeasurementCandidate value, String sessionId); }
    private final Context context;
    private final Listener listener;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final HandlerThread thread=new HandlerThread("BaseRead");
    private final Handler worker;
    private final AtomicInteger pending=new AtomicInteger();
    private final java.util.concurrent.atomic.AtomicBoolean overflow=new java.util.concurrent.atomic.AtomicBoolean();
    private final State state=new State();
    private BluetoothGatt gatt;
    private UUID expected;
    private File directory;
    private FileOutputStream events;
    private boolean directoryMutationLease;
    private String monitorToken="";
    private void releaseMonitor(){MonitorService.release(AcquisitionCoordinator.Kind.BASE,monitorToken);monitorToken="";}
    private String sessionId, serial="", firmware="UNKNOWN";
    private long eventNumber;
    private int timeoutGeneration;
    private volatile boolean closed;
    private boolean terminal;
    private BaseMeasurementCandidate candidate;
    private Double confirmedDisplayKg;
    private boolean timelineSaved;

    /** Pure transition gate: stale/duplicate callbacks cannot advance a read sequence. */
    public static final class State {
        public String phase="IDLE";
        public boolean start(boolean explicit){if(!explicit||!phase.equals("IDLE"))return false;phase="CONNECTING";return true;}
        public boolean advance(String from,String to){if(!phase.equals(from))return false;phase=to;return true;}
        public boolean model(String model){if(!phase.equals("MODEL"))return false;if(!"B200".equals(model)){phase="FAILED";return false;}phase="SERIAL";return true;}
        public void fail(){phase="FAILED";}
        public static boolean displayMatches(double raw,double displayed){return !Double.isNaN(raw)&&!Double.isInfinite(raw)&&!Double.isNaN(displayed)&&!Double.isInfinite(displayed)&&raw>0&&displayed>0&&Math.abs(raw-displayed)<=0.05;}
    }
    public BaseReadClient(Context c,Listener l){context=c.getApplicationContext();listener=l;thread.start();worker=new Handler(thread.getLooper());}
    private static UUID uuid(String shortId){return UUID.fromString("0000"+shortId+"-0000-1000-8000-00805f9b34fb");}
    private void tell(String text){MonitorService.update(AcquisitionCoordinator.Kind.BASE,monitorToken,text);main.post(()->{if(!closed)listener.state(text);});}
    public void connect(BluetoothDevice device,boolean explicit){worker.post(()->{
        if(closed||!state.start(explicit))return;
        try {
            sessionId=UUID.randomUUID().toString();directory=new File(context.getFilesDir(),"base_sessions/"+sessionId);
            if(!Session.beginDirectoryMutation(directory))throw new IOException("Recording is being archived or recovered");
            directoryMutationLease=true;
            if(!directory.mkdirs())throw new IOException("Cannot create unique Base session");
            events=new FileOutputStream(new File(directory,"events.jsonl"));
            JSONObject metadata=new JSONObject().put("schema_version",1).put("session_id",sessionId).put("family","QARDIOBASE2").put("started_wall_ms",System.currentTimeMillis()).put("address",device.getAddress()).put("source","REAL_DEVICE_GATT_READ").put("app_version",context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName).put("android_api",Build.VERSION.SDK_INT);
            save("metadata.json",metadata);monitorToken=MonitorService.beginBase(context,device.getAddress());if(!log("connect_request",null,null,-1,"Explicit user action"))return;tell("Connecting selected Base2; no measurement command is sent");
            deadline("foreground owner readiness");
            MonitorService.whenReady(monitorToken,new MonitorService.Ready(){public void available(){worker.post(()->{if(closed||terminal)return;try{gatt=Build.VERSION.SDK_INT>=23?device.connectGatt(context,false,callback,BluetoothDevice.TRANSPORT_LE):device.connectGatt(context,false,callback);if(gatt==null)fail("connectGatt returned null");else deadline("connection");}catch(RuntimeException ex){fail("Base GATT initiation failed: "+ex.getClass().getSimpleName());}});}public void failed(String why){worker.post(()->fail(why));}});
        }catch(Exception e){fail("Connection/storage error: "+e.getClass().getSimpleName());}
    });}
    private void deadline(String operation){final int generation=++timeoutGeneration;worker.postDelayed(()->{if(!terminal&&!closed&&generation==timeoutGeneration)fail("Timeout: "+operation+"; no automatic retry or onboarding write");},15000);}
    private void post(BluetoothGatt source,Runnable action){
        if(closed)return;
        if(pending.incrementAndGet()>64){pending.decrementAndGet();if(overflow.compareAndSet(false,true))worker.post(()->fail("Callback queue overflow; evidence incomplete"));return;}
        worker.post(()->{try{if(!closed&&!terminal&&source==gatt)action.run();}finally{pending.decrementAndGet();}});
    }
    private final BluetoothGattCallback callback=new BluetoothGattCallback(){
        public void onConnectionStateChange(BluetoothGatt g,int status,int newState){final long ns=SystemClock.elapsedRealtimeNanos(),wall=System.currentTimeMillis();post(g,()->{
            if(!logAt("connection",null,null,status,"new_state="+newState,ns,wall))return;
            if(status!=0||newState==BluetoothProfile.STATE_DISCONNECTED){fail("Disconnected/status "+status);return;}
            if(newState==BluetoothProfile.STATE_CONNECTED&&state.advance("CONNECTING","DISCOVERING"))try{if(!g.discoverServices())fail("Service discovery rejected");else deadline("service discovery");}catch(Exception e){fail("Discovery permission/error");}
        });}
        public void onServicesDiscovered(BluetoothGatt g,int status){post(g,()->{
            if(!log("services_discovered",null,null,status,""))return;
            if(status!=0||!state.advance("DISCOVERING","MODEL")){fail("Unexpected/failed service discovery");return;}
            if(characteristic(SERVICE,MEASUREMENT)==null){fail("B200 measurement service/characteristic absent");return;}
            read(INFO,MODEL);
        });}
        @Deprecated public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status){receive(g,c,c.getValue(),status);}
        public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int status){receive(g,c,value,status);}
    };
    private void receive(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] input,int status){
        final byte[] copy=input==null?new byte[0]:input.clone();final UUID id=c.getUuid();final long ns=SystemClock.elapsedRealtimeNanos(),wall=System.currentTimeMillis();
        post(g,()->{
            if(!logAt("read_result",id,copy,status,"",ns,wall))return;
            if(!id.equals(expected)){fail("Unexpected read callback; no partial result accepted");return;}expected=null;++timeoutGeneration;
            if(status!=0){fail("Read status "+status+"; authentication/onboarding unresolved; no writes sent");return;}
            String text=new String(copy,StandardCharsets.UTF_8).replace("\u0000","").trim();
            if(id.equals(MODEL)) {if(!state.model(text)){fail("Model mismatch: expected B200");return;}read(INFO,SERIAL);}
            else if(id.equals(SERIAL)) {
                if(text.isEmpty()||text.length()>128||!text.matches("[A-Za-z0-9._-]+")){fail("Stable serial unavailable; no identity guess");return;}serial=text;
                if(characteristic(INFO,FIRMWARE)!=null){state.advance("SERIAL","FIRMWARE");read(INFO,FIRMWARE);}else{state.advance("SERIAL","MEASUREMENT");read(SERVICE,MEASUREMENT);}
            }else if(id.equals(FIRMWARE)){firmware=text;state.advance("FIRMWARE","MEASUREMENT");read(SERVICE,MEASUREMENT);}
            else if(id.equals(MEASUREMENT)&&state.advance("MEASUREMENT","COMPLETE")){
                try{
                    candidate=BaseMeasurementCandidate.parse(serial,copy,wall);
                    JSONObject result=new JSONObject().put("schema_version",1).put("session_id",sessionId).put("family","QARDIOBASE2").put("serial",serial).put("model","B200").put("firmware",firmware).put("measurement_id",candidate.measurementId()).put("source_user_id",candidate.sourceUserId()).put("raw_weight",candidate.sourceWeightText()).put("unit_status","STATIC_KG_INFERENCE_UNVERIFIED").put("host_arrival_ms",wall).put("device_timestamp_status",candidate.deviceTimestampStatus()).put("attribution_status",candidate.attributionStatus()).put("deduplication_key",candidate.deduplicationKey()).put("content_fingerprint",candidate.contentFingerprint()).put("reference_comparison","PENDING");
                    save("candidate.json",result);if(!log("complete",null,null,0,"Candidate only; not physical validation"))return;save("outcome.json",new JSONObject().put("complete",true).put("outcome","CANDIDATE_SAVED").put("ended_wall_ms",System.currentTimeMillis()));terminal=true;closeGatt();worker.postDelayed(this::releaseMonitor,15000);tell("Saved read-only candidate. Compare with the scale display; no body composition interpreted.");main.post(()->{if(!closed)listener.result(candidate,sessionId);});
                }catch(Exception ex){fail("Candidate rejected/persistence error: "+ex.getMessage());}
            }
        });
    }
    private BluetoothGattCharacteristic characteristic(UUID service,UUID id){BluetoothGattService s=gatt==null?null:gatt.getService(service);return s==null?null:s.getCharacteristic(id);}
    private void read(UUID service,UUID id){
        if(terminal||closed)return;
        try{BluetoothGattCharacteristic c=characteristic(service,id);if(c==null||(c.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)==0){fail("Required readable characteristic missing: "+id);return;}
            expected=id;if(!log("read_request",id,null,-1,""))return;
            if(!gatt.readCharacteristic(c))fail("Android rejected GATT read");else{tell("Reading "+state.phase+"…");deadline("read "+id);}
        }catch(Exception e){fail("Read permission/error: "+e.getClass().getSimpleName());}
    }
    /** Explicit single-candidate comparison only, never a global units/calibration promotion. */
    public void confirmDisplay(double displayedKg,boolean explicit){worker.post(()->{
        if(closed||candidate==null||!explicit)return;
        if(timelineSaved){tell("This comparison is already saved to History.");return;}
        if(confirmedDisplayKg!=null&&Double.compare(confirmedDisplayKg,displayedKg)!=0){tell("A comparison already exists; it cannot be overwritten. Retry only the same confirmed value.");return;}
        if(!State.displayMatches(candidate.sourceWeight(),displayedKg)){tell("Display does not match this raw candidate; units remain unverified.");return;}
        try{if(confirmedDisplayKg==null){save("display-comparison.json",new JSONObject().put("session_id",sessionId).put("measurement_id",candidate.measurementId()).put("confirmed_wall_ms",System.currentTimeMillis()).put("displayed_weight",displayedKg).put("displayed_unit","kg").put("status","USER_CONFIRMED_SINGLE_DISPLAY_MATCH").put("physical_calibration","UNVERIFIED").put("scope","THIS_CANDIDATE_ONLY"));confirmedDisplayKg=displayedKg;}byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(candidate.originalUtf8());StringBuilder hash=new StringBuilder();for(byte b:digest)hash.append(String.format(java.util.Locale.ROOT,"%02x",b&255));ConsumerMeasurementStore.Outcome outcome=new ConsumerMeasurementStore(context.getFilesDir()).ingestBaseCandidate(candidate,sessionId,hash.toString(),true);save("timeline-ingestion.json",new JSONObject().put("outcome",outcome.name()).put("source_payload_sha256",hash.toString()));timelineSaved=true;tell("Same kg display comparison saved. History result: "+outcome+". Physical accuracy and future results remain unverified.");}catch(Exception e){tell("Comparison/history persistence did not fully complete; raw evidence retained. You may retry the identical confirmed value while this screen stays open; no new BLE read occurs.");}
    });}
    private boolean log(String type,UUID id,byte[] value,int status,String detail){return logAt(type,id,value,status,detail,SystemClock.elapsedRealtimeNanos(),System.currentTimeMillis());}
    private boolean logAt(String type,UUID id,byte[] value,int status,String detail,long ns,long wall){
        if(events==null)return false;
        try{StringBuilder hex=new StringBuilder();if(value!=null)for(byte b:value)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));JSONObject x=new JSONObject().put("event_number",++eventNumber).put("session_id",sessionId).put("event_type",type).put("monotonic_ns",ns).put("wall_ms",wall).put("uuid",id==null?JSONObject.NULL:id.toString()).put("service_uuid",id==null?JSONObject.NULL:(id.equals(MEASUREMENT)?SERVICE:INFO).toString()).put("direction",type.equals("read_result")?"IN":type.equals("read_request")?"OUT":"LOCAL").put("payload_length",value==null?0:value.length).put("value_hex",hex.toString()).put("status",status).put("detail",detail);events.write((x.toString()+"\n").getBytes(StandardCharsets.UTF_8));events.getFD().sync();return true;}catch(Exception e){terminal=true;state.fail();closeGatt();releaseMonitor();tell("Recording storage failed; Base read stopped, evidence incomplete");return false;}
    }
    private void save(String name,JSONObject value)throws Exception{File f=new File(directory,name);if(f.exists())throw new IOException("Evidence already exists");File pending=new File(directory,name+"."+UUID.randomUUID()+".partial");try(FileOutputStream out=new FileOutputStream(pending)){out.write(value.toString(2).getBytes(StandardCharsets.UTF_8));out.getFD().sync();}if(f.exists()||!pending.renameTo(f))throw new IOException("Cannot publish finalized evidence");}
    private void fail(String reason){
        if(terminal)return;state.fail();boolean saved=log("failure",null,null,-1,reason);
        if(saved)try{if(directory!=null)save("outcome.json",new JSONObject().put("complete",true).put("outcome","FAILED").put("reason",reason).put("ended_wall_ms",System.currentTimeMillis()));}catch(Exception e){saved=false;}
        terminal=true;++timeoutGeneration;closeGatt();tell(saved?reason:"Base stopped; journal/finalization storage failed. Evidence remains incomplete.");
    }
    private void closeGatt(){BluetoothGatt old=gatt;gatt=null;if(old!=null){try{old.disconnect();}catch(Exception ignored){}try{old.close();}catch(Exception ignored){}}}
    public void close(){if(closed)return;closed=true;releaseMonitor();worker.post(()->{if(!terminal){boolean saved=log("foreground_exit",null,null,0,"Only this Base connection stopped");if(saved)try{if(directory!=null)save("outcome.json",new JSONObject().put("complete",true).put("outcome","CANCELLED_FOREGROUND_EXIT").put("ended_wall_ms",System.currentTimeMillis()));}catch(Exception ignored){}}terminal=true;++timeoutGeneration;closeGatt();if(events!=null)try{events.close();}catch(IOException ignored){}if(directoryMutationLease){Session.endDirectoryMutation(directory);directoryMutationLease=false;}thread.quitSafely();});}
}
