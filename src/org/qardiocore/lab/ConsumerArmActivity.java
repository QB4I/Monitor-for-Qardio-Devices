package org.qardiocore.lab;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanRecord;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Consumer shell around the existing Arm service. Never starts inflation from scan or connection. */
public final class ConsumerArmActivity extends Activity {
    public static final String EXTRA_FAMILY = "family";
    private static final int PERMISSIONS = 391, EXPORT = 392;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private final Map<String, Candidate> candidates = new LinkedHashMap<>();
    private ArmRecordingService arm;
    private boolean armBound, visible, destroyed, scanning, pendingScan, exportBusy;
    private int scanGeneration;
    private String family, lastStatus = "", scanNotice = "";
    private TextView status, identity, result, scanStatus, sessionStatus; private ConsumerDeviceStyle ui;
    private LinearLayout deviceList,nearbyCard,trendCard; private String trendMetric="systolic"; private long nextTrendRefresh,trendStoreStamp=Long.MIN_VALUE,trendCheckAt; private JSONObject latestSaved; private String trendDevice=""; private boolean trendWasActive;
    private Button scanButton, measureButton, stopButton, disconnectButton, exportButton;
    private SharedBleScanner.Subscription scanLease;
    private ScanCallback scanCallback;
    private volatile File pendingArchive;
    private final Runnable scanDeadline = this::stopScan;
    private final Runnable tick = new Runnable() {
        public void run() { if (visible && !destroyed) { refresh(); main.postDelayed(this, 500); } }
    };
    private final ServiceConnection armConnection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            arm = ((ArmRecordingService.LocalBinder) binder).service(); refresh();
        }
        public void onServiceDisconnected(ComponentName name) { arm = null; refresh(); }
    };
    private static final class Candidate {
        final String address, name, advertisementHex; final int rssi; final long advertisementWallMs;
        Candidate(String address, String name, int rssi, String advertisementHex, long advertisementWallMs) { this.address=address; this.name=name; this.rssi=rssi; this.advertisementHex=advertisementHex; this.advertisementWallMs=advertisementWallMs; }
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        family = getIntent().getStringExtra(EXTRA_FAMILY);
        if (!"QARDIOARM_LEGACY".equals(family) && !"QARDIOARM2".equals(family)) {
            new AlertDialog.Builder(ui==null?this:ui.t.dialogContext(this)).setTitle("Choose a device first")
                .setMessage("Choose QardioArm or QardioArm 2 from Add Qardio device. No connection was started.")
                .setPositiveButton("Close", (d,w)->finish()).setOnCancelListener(d->finish()).show();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui=new ConsumerDeviceStyle(this);LinearLayout root=ui.root();
        ui.text(root,"QARDIOARM2".equals(family)?"QardioArm 2":"QardioArm",28,true);
        ui.text(root,"Device-reported measurements · experimental",14,false);
        LinearLayout card=ui.card(root);status=ui.text(card,"Preparing…",19,true);identity=ui.text(card,"",14,false);sessionStatus=ui.text(card,"",14,false);LinearLayout readingCard=ui.card(root);ui.text(readingCard,"Latest blood pressure",19,true);result=ui.text(readingCard,"No completed measurement yet.",26,true);
        scanButton=button(card,"Find nearby Arm",this::scan);
        measureButton=button(card,"Start one measurement…",this::confirmMeasurement);
        stopButton=button(card,"Stop cuff measurement",()->{if(arm!=null&&measuring())arm.stopMeasurement();});
        disconnectButton=button(card,"End session / disconnect Arm",()->{if(arm!=null&&!measuring())arm.disconnect();});
        trendCard=ui.card(root);ui.text(trendCard,"Blood pressure and pulse trends",19,true);LinearLayout nearby=ui.card(root);nearbyCard=nearby;nearby.setVisibility(android.view.View.GONE);scanStatus=ui.text(nearby,"",14,false);deviceList=new LinearLayout(this);deviceList.setOrientation(1);nearby.addView(deviceList);
        button(root,"Device details and export",()->new AlertDialog.Builder(ui.t.dialogContext(this)).setTitle("Device details").setMessage((arm==null?"Service unavailable":"Model: "+shown(arm.model)+"\nSerial: "+shown(arm.serial)+"\nFirmware: "+shown(arm.firmware)+"\nBattery: "+(arm.battery==null?"Unavailable":arm.battery+"%")+"\n\n"+arm.detail)+"\n\nCompleted summaries are in History. Core recording continues independently.").setNegativeButton("Close",null).setPositiveButton("Export Arm attempts",(d,w)->chooseExport()).show());
        exportButton=new Button(this);button(root,"Back",this::finish);
        if (saved!=null) {
            String path=saved.getString("pending_archive");
            if(path!=null)try { File candidate=new File(path).getCanonicalFile(); File cache=getCacheDir().getCanonicalFile();
                if(candidate.getName().startsWith("consumer-arm-") && (UnifiedExportFiles.restore(getCacheDir(),candidate)||cache.equals(candidate.getParentFile())&&candidate.isFile())) pendingArchive=candidate;
            }catch(IOException ignored){ /* Original Arm session remains available for a new export. */ }
        }
        try{UnifiedExportFiles.cleanupStale(getCacheDir());}catch(IOException ignored){}
        armBound=bindService(new Intent(this,ArmRecordingService.class),armConnection,BIND_AUTO_CREATE);
        refresh();loadTrends();
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private TextView text(LinearLayout root,String value,int size){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setPadding(0,dp(6),0,dp(6));root.addView(t);return t;}
    private Button button(LinearLayout root,String label,Runnable action){return ui.button(root,label,action);}
    private void message(String value){if(!destroyed && visible)new AlertDialog.Builder(ui==null?this:ui.t.dialogContext(this)).setMessage(value).setPositiveButton("Done",null).show();}
    private boolean armActive(){return ArmRecordingService.isSessionActive || (arm!=null && (arm.active || arm.finalizing));}
    private boolean measuring(){return arm!=null && ("STARTING".equals(arm.state)||"MEASURING".equals(arm.state)||"STOPPING".equals(arm.state));}
    private String publicState(){
        if(arm==null)return "DISCONNECTED";
        if(arm.finalizing)return "SAVING";
        if("FAILED".equals(arm.state))return "ERROR";
        if("SAVED".equals(arm.state))return "MEASUREMENT_COMPLETED".equals(arm.result)?"RESULT":"USER_STOPPED".equals(arm.result)?"CANCELLED":"USER_DISCONNECTED".equals(arm.result)?"DISCONNECTED":"ERROR";
        if("READY".equals(arm.state))return "WAITING_FOR_USER";
        if("STARTING".equals(arm.state))return "MEASUREMENT_STARTING";
        if("MEASURING".equals(arm.state)||"STOPPING".equals(arm.state))return arm.state;
        if("CONNECTING".equals(arm.state)||"DISCOVERING".equals(arm.state)||"AUTH_WAIT".equals(arm.state)||"IDENTITY".equals(arm.state)||"SUBSCRIBING".equals(arm.state))return arm.state;
        return arm.active||ArmRecordingService.isSessionActive?"CONNECTING":"DISCONNECTED";
    }
    private void refresh(){
        if(status==null || destroyed)return;if(android.os.SystemClock.elapsedRealtime()>=nextTrendRefresh){nextTrendRefresh=android.os.SystemClock.elapsedRealtime()+10000;loadTrends();}if(nearbyCard!=null)nearbyCard.setVisibility(scanning||!candidates.isEmpty()||!scanNotice.isEmpty()?android.view.View.VISIBLE:android.view.View.GONE);
        String state=publicState();String detail=arm==null?"Waiting for the service":arm.detail;
        String value=stateLabel(state);
        if(!value.equals(lastStatus)){status.setText(value);lastStatus=value;}
        PeripheralSessionPolicy.Snapshot logical=arm==null?null:arm.sessionSnapshot();sessionStatus.setText(sessionStatusText(logical));
        identity.setText(arm!=null&&arm.battery!=null?"Battery · "+arm.battery+"%":"");
        String resultCopy=resultText();
        android.text.SpannableString styled=new android.text.SpannableString(resultCopy);
        int firstBreak=resultCopy.indexOf('\n');
        if(firstBreak>=0){styled.setSpan(new android.text.style.RelativeSizeSpan(.55f),firstBreak,resultCopy.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);styled.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.NORMAL),firstBreak,resultCopy.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
        result.setText(styled);
        scanButton.setEnabled(!armActive() && !scanning);
        measureButton.setEnabled(arm!=null && arm.active && "READY".equals(arm.state) && family.equals(arm.family));
        stopButton.setEnabled(measuring() && !"STOPPING".equals(arm.state));
        boolean logicalActive=logical!=null&&logical.state!=PeripheralSessionPolicy.State.IDLE&&logical.state!=PeripheralSessionPolicy.State.SESSION_COMPLETE&&logical.state!=PeripheralSessionPolicy.State.ERROR;
        disconnectButton.setEnabled(arm!=null && !measuring() && (arm.active||logicalActive));
        exportButton.setEnabled(!armActive() && !exportBusy);
        scanButton.setVisibility(!armActive()?android.view.View.VISIBLE:android.view.View.GONE);measureButton.setVisibility(measureButton.isEnabled()?android.view.View.VISIBLE:android.view.View.GONE);stopButton.setVisibility(measuring()?android.view.View.VISIBLE:android.view.View.GONE);disconnectButton.setVisibility(disconnectButton.isEnabled()?android.view.View.VISIBLE:android.view.View.GONE);
        scanStatus.setText(scanNotice);
    }
    private void loadTrends(){final boolean active=armActive();final String activeDevice=active&&arm!=null&&arm.serial!=null&&!arm.serial.isEmpty()?family+":"+arm.serial:"";files.execute(()->{try{ConsumerMeasurementStore store=new ConsumerMeasurementStore(getFilesDir());long stamp=store.directory().lastModified(),now=android.os.SystemClock.elapsedRealtime();if(stamp==trendStoreStamp&&activeDevice.equals(trendDevice)&&active==trendWasActive&&now-trendCheckAt<60000)return;final JSONObject[] latest={null};store.visit(item->{if("BLOOD_PRESSURE".equals(item.optString("kind"))&&family.equals(item.optString("family"))&&(!active||(!activeDevice.isEmpty()&&activeDevice.equals(item.optString("device_identity"))))&&(latest[0]==null||item.optLong("timestamp_ms")>latest[0].optLong("timestamp_ms")))latest[0]=item;});final int limit=500;java.util.Comparator<JSONObject> order=(a,b)->{int c=Long.compare(a.optLong("timestamp_ms"),b.optLong("timestamp_ms"));return c!=0?c:a.optString("event_id").compareTo(b.optString("event_id"));};java.util.PriorityQueue<JSONObject> recent=new java.util.PriorityQueue<>(limit,order);final int[] matches={0};if(latest[0]!=null){String device=latest[0].optString("device_identity");store.visit(fact->{if(!"BLOOD_PRESSURE".equals(fact.optString("kind"))||!family.equals(fact.optString("family"))||device.isEmpty()||!device.equals(fact.optString("device_identity")))return;matches[0]++;recent.add(fact);if(recent.size()>limit)recent.poll();});}java.util.List<JSONObject> same=new ArrayList<>(recent);java.util.Collections.sort(same,order);trendStoreStamp=store.directory().lastModified()==stamp?stamp:Long.MIN_VALUE;trendCheckAt=now;trendDevice=activeDevice;trendWasActive=active;main.post(()->{if(!destroyed){latestSaved=latest[0];renderTrends(same,matches[0]>limit);refresh();}});}catch(Exception ignored){}});}
    private void renderTrends(java.util.List<JSONObject> facts,boolean truncated){trendCard.removeAllViews();ui.text(trendCard,"Blood pressure and pulse trends",19,true);String[] keys={"systolic","diastolic","pulse"},labels={"Systolic","Diastolic","Pulse"};Spinner selector=new Spinner(ui.t.dialogContext(this));selector.setContentDescription("Trend measurement");selector.setAdapter(new android.widget.ArrayAdapter<String>(ui.t.dialogContext(this),android.R.layout.simple_spinner_dropdown_item,labels));int selected=0;for(int i=0;i<keys.length;i++)if(keys[i].equals(trendMetric))selected=i;selector.setSelection(selected);trendCard.addView(selector);selector.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> a){}public void onItemSelected(android.widget.AdapterView<?> a,android.view.View v,int index,long id){if(!trendMetric.equals(keys[index])){trendMetric=keys[index];renderTrends(facts,truncated);}}});UnifiedTrendModel.Series series=ConsumerMeasurementTrends.series(facts,"BLOOD_PRESSURE",trendMetric);UnifiedTrendChartView chart=new UnifiedTrendChartView(this);chart.setTheme(ui.t.background,ui.t.gridMinor,ui.t.secondary,ui.t.accent);chart.setData(series,ConsumerMeasurementTrends.start(series),ConsumerMeasurementTrends.end(series),point->{for(JSONObject fact:facts)if(!point.sourceId.isEmpty()&&point.sourceId.equals(fact.optString("event_id"))){MeasurementCards.showDetails(this,fact);return;}new AlertDialog.Builder(ui.t.dialogContext(this)).setTitle(point.label).setMessage(point.details).setPositiveButton("Close",null).show();});trendCard.addView(chart,new LinearLayout.LayoutParams(-1,ui.dp(205)));if(truncated)ui.text(trendCard,"Showing the latest 500 readings from this device. Full History remains available.",14,false);ui.text(trendCard,"Only readings with matching units are shown; all readings remain available in History.",14,false);if(!facts.isEmpty())button(trendCard,"View measurements",()->{String[] rows=new String[facts.size()];for(int i=0;i<facts.size();i++)rows[i]=MeasurementCards.timeLabel(facts.get(i))+" · "+MeasurementPresentation.bloodPressureSummary(facts.get(i));new AlertDialog.Builder(ui.t.dialogContext(this)).setTitle("Measurements").setItems(rows,(d,index)->MeasurementCards.showDetails(this,facts.get(index))).setNegativeButton("Close",null).show();});}
    private String sessionStatusText(PeripheralSessionPolicy.Snapshot x){if(x==null||x.state==PeripheralSessionPolicy.State.IDLE)return "";String state=x.state.name();if("SESSION_COMPLETE".equals(state))return "Session complete";if("ERROR".equals(state))return "Session needs attention";if("RECONNECTING".equals(state)||"TEMPORARILY_DISCONNECTED".equals(state))return "Reconnecting · measurement will not restart automatically";if("WAITING_FOR_DEVICE".equals(state))return "Waiting for device";if("MEASURING".equals(state))return "Measurement in progress";return x.transportConnected?"Ready for measurement":"Connecting";}
    private String stateLabel(String state){switch(state){case "WAITING_FOR_USER":return "Ready · Follow the cuff instructions, then start one measurement.";case "MEASUREMENT_STARTING":case "MEASURING":return "Measuring · Keep still and keep the physical stop control accessible.";case "STOPPING":return "Stopping measurement…";case "SAVING":return "Saving measurement…";case "RESULT":return "Measurement complete";case "ERROR":return "Connection or measurement needs attention";case "CANCELLED":return "Measurement stopped";case "DISCONNECTED":return "Not connected · Wake your Arm and find it nearby.";default:return "Connecting · Keep your Arm nearby.";}}
    private static String shown(String value){return value==null||value.trim().isEmpty()?"Not available":value;}
    private String resultText(){
        if(arm==null || arm.lastResult.isEmpty()){if(latestSaved==null)return "No completed measurement yet.";if(armActive()&&(arm==null||arm.serial==null||arm.serial.isEmpty()||!(family+":"+arm.serial).equals(latestSaved.optString("device_identity"))))return "No completed measurement for the connected device yet.";JSONObject values=latestSaved.optJSONObject("values");String pulseUnit=values==null?"":values.optString("pulse_units","");return MeasurementPresentation.bloodPressureSummary(latestSaved)+(values!=null&&values.has("pulse")&&!values.isNull("pulse")?"\nPulse · "+values.optString("pulse")+(knownUnit(pulseUnit)?" "+pulseUnit:" · unit not verified"):"")+"\n"+MeasurementCards.timeLabel(latestSaved);}
        try{JSONObject j=new JSONObject(arm.lastResult);
            if(j.optBoolean("original_error_path"))return "Device reported an error. No blood-pressure result is shown. The original response is retained in the saved export.";
            if(!j.optBoolean("last_reading_original_flag") || !j.has("systolic") || !j.has("diastolic"))return "Measurement in progress. Partial values are not a final result.";
            String pressureUnit=j.optString("pressure_units",j.optString("units",""));String value=j.getInt("systolic")+" / "+j.getInt("diastolic")+(knownUnit(pressureUnit)?" "+pressureUnit:"\nPressure unit not verified");
            if(j.has("pulse")&&!j.isNull("pulse"))value+="\nPulse · "+j.getInt("pulse")+(knownUnit(j.optString("pulse_units",""))?" "+j.optString("pulse_units"):" · unit not verified");
            if(j.optLong("timestamp_ms",0)>0)value+="\nReceived · "+DateFormat.getDateTimeInstance().format(new Date(j.getLong("timestamp_ms")));
            if(j.optBoolean("irregular_pulse_device_flag"))value+="\nDevice reported an irregular pulse flag";
            return value;
        }catch(Exception invalid){return "Result could not be presented safely. Raw response remains in the technical export.";}
    }
    private static boolean knownUnit(String unit){return unit!=null&&!unit.trim().isEmpty()&&!unit.equalsIgnoreCase("UNKNOWN")&&!unit.equalsIgnoreCase("NOT_REPORTED");}
    private boolean permissions(){
        if(Build.VERSION.SDK_INT<23)return true;
        ArrayList<String> needed=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=31){for(String p:new String[]{"android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT"})if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)needed.add(p);}
        else if(checkSelfPermission("android.permission.ACCESS_FINE_LOCATION")!=PackageManager.PERMISSION_GRANTED)needed.add("android.permission.ACCESS_FINE_LOCATION");
        if(needed.isEmpty())return true;
        requestPermissions(needed.toArray(new String[0]),PERMISSIONS);return false;
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] grants){
        super.onRequestPermissionsResult(request,names,grants);
        if(request!=PERMISSIONS)return;
        boolean allowed=grants.length>0;for(int grant:grants)if(grant!=PackageManager.PERMISSION_GRANTED)allowed=false;
        boolean resume=pendingScan;pendingScan=false;
        if(allowed&&resume&&visible)scan();else if(!allowed)message("Bluetooth discovery permission was not granted. No connection or cuff command was sent.");
    }
    private void scan(){
        if(armActive()){message("Finish the current Arm session before choosing another device.");return;}
        pendingScan=true;if(!permissions())return;pendingScan=false;stopScan();
        try{BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
            if(adapter==null||!adapter.isEnabled()){message("Bluetooth is unavailable or disabled. No setting was changed.");return;}
            candidates.clear();deviceList.removeAllViews();final int generation=++scanGeneration;
            scanCallback=new ScanCallback(){
                @Override public void onScanResult(int type,ScanResult scan){main.post(()->candidate(scan,generation));}
                @Override public void onBatchScanResults(java.util.List<ScanResult> scans){for(ScanResult scan:scans)main.post(()->candidate(scan,generation));}
                @Override public void onScanFailed(int code){main.post(()->{if(generation!=scanGeneration)return;stopScan();scanNotice="Scan failed ("+code+"). No connection was sent.";refresh();});}
            };
            scanning=true;scanNotice="Looking nearby for 12 seconds. Select your device; nothing connects automatically.";
            scanLease=SharedBleScanner.get(this).subscribe(this,12000,scanCallback);main.postDelayed(scanDeadline,12000);refresh();
        }catch(RuntimeException failure){stopScan();scanNotice="Scan unavailable: "+failure.getClass().getSimpleName();refresh();}
    }
    private void candidate(ScanResult scan,int generation){
        if(!scanning||generation!=scanGeneration||destroyed||!visible||scan==null)return;
        try{BluetoothDevice device=scan.getDevice();ScanRecord record=scan.getScanRecord();String name=record==null?null:record.getDeviceName();if(name==null)name=device.getName();
            boolean match=name!=null&&(name.toLowerCase(Locale.ROOT).contains("qardioarm")||name.toLowerCase(Locale.ROOT).contains("qardio arm"));
            if(!match&&record!=null&&record.getServiceUuids()!=null)for(ParcelUuid uuid:record.getServiceUuids())if(uuid.getUuid().equals(ArmProtocol.BP))match=true;
            if(!match)return;String address=device.getAddress();boolean newDevice=!candidates.containsKey(address);
            if(newDevice && candidates.size()>=40)return;
            byte[] advertisement=record==null?new byte[0]:record.getBytes();String rawHex=boundedAdvertisementHex(advertisement);
            String advertisedName=record==null?null:record.getDeviceName();
            candidates.put(address,new Candidate(address,advertisedName==null?(name==null?"Arm candidate":name):advertisedName,scan.getRssi(),rawHex,System.currentTimeMillis()));
            showCandidates();
        }catch(SecurityException denied){stopScan();scanNotice="Bluetooth permission changed. Scan stopped.";refresh();}
    }
    private static String boundedAdvertisementHex(byte[] raw){
        if(raw==null)return "";
        byte[] copy=raw.clone();int length=Math.min(copy.length,512);char[] hex=new char[length*2];final char[] digits="0123456789abcdef".toCharArray();
        for(int i=0;i<length;i++){int value=copy[i]&255;hex[i*2]=digits[value>>>4];hex[i*2+1]=digits[value&15];}
        return new String(hex);
    }
    private void stopScan(){main.removeCallbacks(scanDeadline);++scanGeneration;boolean was=scanning;scanning=false;
        if(scanLease!=null){scanLease.close();scanLease=null;}
        scanCallback=null;if(was)scanNotice=candidates.isEmpty()?"No Arm candidates found. Check that your device is awake; no reset is requested.":"Choose your Arm below. Name alone does not verify its identity.";
        refresh();
    }
    private void showCandidates(){deviceList.removeAllViews();ArrayList<Candidate> sorted=new ArrayList<>(candidates.values());java.util.Collections.sort(sorted,(a,b)->Integer.compare(b.rssi,a.rssi));for(final Candidate c:sorted){deviceList.addView(new SignalStrengthView(this,c.rssi,ui.t.dark));button(deviceList,c.name+" · "+ConsumerDeviceStyle.signal(c.rssi),()->confirmConnection(c));}}
    private void confirmConnection(Candidate selected){
        if(armActive()){message("Connection unavailable while another session is active or its state is unknown.");return;}
        new AlertDialog.Builder(ui==null?this:ui.t.dialogContext(this)).setTitle("Connect without starting the cuff?")
            .setMessage("Selected "+("QARDIOARM2".equals(family)?"QardioArm 2":"QardioArm")+" candidate: "+selected.name+". The app will check model, serial and services. Connection does not start a measurement.")
            .setNegativeButton("Cancel",null).setPositiveButton("Connect only",(dialog,which)->connectSelected(selected)).show();
    }
    private void connectSelected(Candidate selected){
        if(armActive()){message("State changed. No Arm connection was started.");return;}
        if(!permissions()){pendingScan=false;return;}stopScan();
        Intent intent=new Intent(this,ArmRecordingService.class).setAction("CONNECT_ARM").putExtra("address",selected.address).putExtra("family",family).putExtra("measurement_context","UNKNOWN").putExtra("advertised_name",selected.name).putExtra("advertisement_hex",selected.advertisementHex).putExtra("advertisement_rssi",selected.rssi).putExtra("advertisement_wall_ms",selected.advertisementWallMs);
        try{MonitorService.startArm(this,intent);scanNotice="Connection requested. No cuff start was sent.";refresh();}
        catch(RuntimeException rejected){message("Android could not start the Arm connection: "+rejected.getClass().getSimpleName());}
    }
    private void confirmMeasurement(){
        if(arm==null||!arm.active||!"READY".equals(arm.state)||!family.equals(arm.family)){message("Wait for the matching Arm to finish connecting and become ready.");return;}
        final ArmRecordingService expected=arm;
        final CheckBox cuffWorn=new CheckBox(this);
        cuffWorn.setText("The cuff is worn normally on my arm, following its device instructions.");
        cuffWorn.setPadding(dp(20),dp(8),dp(20),dp(8));
        final AlertDialog confirmation=new AlertDialog.Builder(ui==null?this:ui.t.dialogContext(this)).setTitle("Start one cuff measurement?")
            .setView(cuffWorn)
            .setMessage("This will request cuff inflation. Follow your device's normal cuff-placement and safety instructions and keep its physical stop control accessible. There is no automatic retry. One stop request is sent after 180 seconds without completion; a lost Bluetooth link cannot guarantee deflation.")
            .setNegativeButton("Cancel",null).setPositiveButton("Start one measurement",(dialog,which)->{
                if(!cuffWorn.isChecked()||arm!=expected||!arm.active||!"READY".equals(arm.state)||!family.equals(arm.family)){message("State changed. No measurement was started.");return;}
                arm.startWornMeasurement();refresh();
            }).create();
        confirmation.setOnShowListener(dialog->{
            final Button start=confirmation.getButton(AlertDialog.BUTTON_POSITIVE);
            start.setEnabled(false);
            cuffWorn.setOnCheckedChangeListener((button,checked)->start.setEnabled(checked));
        });
        confirmation.show();
    }
    private void chooseExport(){
        if(armActive()||exportBusy||pendingArchive!=null){message("Wait until the Arm session is finalized. No active session was changed.");return;}
        exportBusy=true;refresh();files.execute(()->{
            ArrayList<File> saved=new ArrayList<>();ArrayList<String> labels=new ArrayList<>();
            File root=new File(getFilesDir(),"arm_sessions");File[] dirs=root.listFiles(File::isDirectory);
            if(dirs!=null){Arrays.sort(dirs,(a,b)->Long.compare(b.lastModified(),a.lastModified()));for(File dir:dirs){if(saved.size()>=100)break;try{JSONObject m=RecordingStore.json(new File(dir,"metadata.json"));if(!m.has("ended_ms"))continue;saved.add(dir);String logicalId=m.optString("logical_session_id",m.optString("session_id",""));String shortLogical=logicalId.length()>8?logicalId.substring(0,8):shown(logicalId);int generation=m.optInt("connection_generation",0);labels.add("Attempt "+(generation>0?generation:"?")+" · logical "+shortLogical+" · "+shown(m.optString("serial",""))+" · "+DateFormat.getDateTimeInstance().format(new Date(m.optLong("started_ms")))+" · "+shown(m.optString("result","")));}catch(Exception ignored){ /* Do not label incomplete/corrupt journals as finalized. */ }}}
            main.post(()->{exportBusy=false;refresh();if(destroyed||!visible)return;if(saved.isEmpty()){message("No finalized Arm attempt journals are available yet.");return;}
                new AlertDialog.Builder(ui==null?this:ui.t.dialogContext(this)).setTitle("Export one saved Arm attempt").setItems(labels.toArray(new String[0]),(dialog,index)->prepareExport(saved.get(index))).setNegativeButton("Cancel",null).show();});
        });
    }
    private void prepareExport(File directory){
        if(exportBusy)return;exportBusy=true;refresh();files.execute(()->{
            File stage=null;try{UnifiedExportFiles.cleanupStale(getCacheDir());stage=UnifiedExportFiles.create(getCacheDir());File output=new File(stage,"consumer-arm-"+directory.getName()+"-"+UUID.randomUUID()+".zip");ArmSessionJournal.export(directory,output);pendingArchive=output;if(destroyed){UnifiedExportFiles.discard(getCacheDir(),output);pendingArchive=null;return;}
                main.post(()->{exportBusy=false;refresh();if(destroyed||!visible){UnifiedExportFiles.discard(getCacheDir(),output);pendingArchive=null;return;}
                    try{Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,output.getName());startActivityForResult(intent,EXPORT);}catch(RuntimeException unavailable){UnifiedExportFiles.discard(getCacheDir(),output);pendingArchive=null;message("No file-saving application is available. The original session is unchanged.");}});
            }catch(Exception failure){if(stage!=null)UnifiedExportFiles.discard(getCacheDir(),new File(stage,"consumer-arm-failed.zip"));main.post(()->{exportBusy=false;refresh();message("Could not prepare the export. The original session is unchanged: "+failure.getClass().getSimpleName());});}
        });
    }
    @Override protected void onActivityResult(int request,int resultCode,Intent data){
        super.onActivityResult(request,resultCode,data);if(request!=EXPORT)return;
        if(resultCode!=RESULT_OK||data==null||data.getData()==null){if(pendingArchive!=null)UnifiedExportFiles.discard(getCacheDir(),pendingArchive);pendingArchive=null;return;}
        final File source=pendingArchive;pendingArchive=null;final Uri destination=data.getData();
        if(source==null||!source.isFile()){message("Prepared export unavailable. Export the saved session again; its original files are unchanged.");return;}
        exportBusy=true;refresh();files.execute(()->{
            try{
                try(InputStream in=new FileInputStream(source);OutputStream out=getContentResolver().openOutputStream(destination,"w")){
                    if(out==null)throw new IOException("Output unavailable");
                    if(StreamExport.copy(in,out,source.length(),null)!=source.length())throw new IOException("Export length mismatch");
                }
                // Success is reported only after both streams close without error.
                main.post(()->{exportBusy=false;pendingArchive=null;refresh();message("Arm attempt exported. Other logical-session journals and the source are unchanged.");});
            }catch(Exception failure){main.post(()->{exportBusy=false;pendingArchive=null;refresh();message("Export failed; the destination may contain a partial file. The original session is unchanged.");});}finally{UnifiedExportFiles.discard(getCacheDir(),source);}
        });
    }
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);if(pendingArchive!=null)state.putString("pending_archive",pendingArchive.getAbsolutePath());}
    @Override protected void onStart(){super.onStart();visible=true;main.removeCallbacks(tick);if(status!=null)main.post(tick);}
    @Override protected void onStop(){visible=false;stopScan();main.removeCallbacks(tick);super.onStop();}
    @Override protected void onDestroy(){if(isFinishing()&&!exportBusy&&pendingArchive!=null)UnifiedExportFiles.discard(getCacheDir(),pendingArchive);destroyed=true;stopScan();main.removeCallbacksAndMessages(null);if(armBound)unbindService(armConnection);files.shutdown();super.onDestroy();}
}
