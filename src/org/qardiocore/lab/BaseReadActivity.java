package org.qardiocore.lab;

import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.text.InputType;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.util.zip.*;
import java.util.concurrent.*;
import android.content.Intent;

/** An explicit foreground read workflow; merely opening this screen does not touch BLE. */
public final class BaseReadActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,BluetoothDevice> devices=new LinkedHashMap<>();
    private SharedBleScanner.Subscription scanLease;
    private int scanGeneration;
    private BaseReadClient client;
    private TextView status;
    private LinearLayout list;
    private Button scanButton,compareButton;
    private boolean scanning,visible;
    private BaseMeasurementCandidate candidate;
    private final ExecutorService files=Executors.newSingleThreadExecutor();
    private File pendingExport;
    private boolean exporting;
    public void onCreate(Bundle saved){super.onCreate(saved);getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,24,24,24);ScrollView scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
        TextView heading=new TextView(this);heading.setText("Base2 — read saved weight candidate\nHardware acceptance pending. No automatic weighing, setup or configuration writes. Keep this screen visible while reading. Other device recordings are not stopped.");root.addView(heading);
        status=new TextView(this);status.setText("Idle. Scan only when ready.");status.setTextIsSelectable(true);root.addView(status);
        scanButton=button(root,"Scan for Base2",this::scan);
        compareButton=button(root,"Compare with scale's kg display…",this::compare);compareButton.setEnabled(false);
        button(root,"Finish Base read / disconnect",()->{stopScan();closeClient();status.setText("Base read closed. Saved evidence retained; other connections untouched.");});
        button(root,"Export saved Base probe…",this::exportSaved);
        list=new LinearLayout(this);list.setOrientation(1);root.addView(list);
    }
    private Button button(LinearLayout parent,String label,Runnable action){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->action.run());parent.addView(b);return b;}
    private boolean permissions(){ArrayList<String> needed=new ArrayList<>();if(Build.VERSION.SDK_INT>=31){for(String p:new String[]{"android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT"})if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)needed.add(p);}else if(Build.VERSION.SDK_INT>=23&&checkSelfPermission("android.permission.ACCESS_FINE_LOCATION")!=PackageManager.PERMISSION_GRANTED)needed.add("android.permission.ACCESS_FINE_LOCATION");if(needed.isEmpty())return true;requestPermissions(needed.toArray(new String[0]),286);status.setText("Grant Bluetooth permissions, then press Scan again. No read has started.");return false;}
    private void scan(){if(!visible||client!=null||!permissions())return;
        try{BluetoothManager m=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);BluetoothAdapter a=m==null?null:m.getAdapter();if(a==null||!a.isEnabled()){status.setText("Bluetooth unavailable/disabled; no settings changed.");return;}stopScan();devices.clear();list.removeAllViews();scanning=true;scanLease=SharedBleScanner.get(this).subscribe(this,12000,createCallback(scanGeneration));main.postDelayed(stopScan,12000);status.setText("Scanning for 12 seconds. Select explicitly; advertised name is not identity proof.");}catch(Exception e){stopScan();status.setText("Scan error: "+e.getClass().getSimpleName());}}
    private final Runnable stopScan=()->stopScan();
    private void stopScan(){scanGeneration++;main.removeCallbacks(stopScan);if(scanLease!=null){scanLease.close();scanLease=null;}scanning=false;}
    private ScanCallback createCallback(final int generation){return new ScanCallback(){
        public void onScanResult(int type,ScanResult result){main.post(()->{
            if(!visible||!scanning||generation!=scanGeneration)return;BluetoothDevice d=result.getDevice();String name="";try{name=d.getName();}catch(Exception ignored){}
            boolean match=name!=null&&name.toLowerCase(Locale.ROOT).replace(" ","").contains("qardiobase");
            if(result.getScanRecord()!=null&&result.getScanRecord().getServiceUuids()!=null)for(ParcelUuid u:result.getScanRecord().getServiceUuids())if(u.getUuid().equals(BaseReadClient.SERVICE))match=true;
            if(!match)return;String address;try{address=d.getAddress();}catch(Exception e){return;}if(devices.containsKey(address)||devices.size()>=40)return;devices.put(address,d);
            button(list,String.valueOf(name)+" · "+address+" · "+result.getRssi()+" dBm",()->select(d));
        });}
        public void onScanFailed(int code){main.post(()->{if(visible&&generation==scanGeneration){stopScan();status.setText("Scan failed: "+code);}});}
    };}
    private void select(BluetoothDevice device){if(!visible||client!=null)return;stopScan();new AlertDialog.Builder(this).setTitle("Read selected Base2?").setMessage("Reads model, serial, firmware and one saved JSON measurement after B200 verification. It does not trigger weighing. The measurement may be old or belong to another scale user. No onboarding/configuration writes will be attempted.").setNegativeButton("Cancel",null).setPositiveButton("Read once",(dialog,which)->{
        if(!visible||client!=null)return;list.removeAllViews();scanButton.setEnabled(false);candidate=null;compareButton.setEnabled(false);
        client=new BaseReadClient(this,new BaseReadClient.Listener(){public void state(String value){status.setText(value);}public void result(BaseMeasurementCandidate value,String id){candidate=value;compareButton.setEnabled(true);status.setText("Read saved: "+value.sourceWeightText()+" raw weight units\nkg interpretation is static evidence only; reference pending.\nDevice "+value.deviceIdentity()+" · source ID "+value.measurementId()+"\nArrival is phone time, not measurement time. No person assigned.\nEvidence session "+id);}});client.connect(device,true);
    }).show();}
    private void compare(){if(candidate==null||client==null)return;EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);input.setHint("Weight shown in kg");new AlertDialog.Builder(this).setTitle("Confirm this same displayed measurement").setMessage("Only confirm if the scale display is in kg and this is the same measurement just read. A match applies only to this candidate; it does not validate physical accuracy or assign a person.").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Confirm same kg display",(d,w)->{try{double kg=Double.parseDouble(input.getText().toString());client.confirmDisplay(kg,true);}catch(Exception e){status.setText("Invalid comparison; no confirmation saved.");}}).show();}
    private void closeClient(){if(client!=null){client.close();client=null;}candidate=null;if(compareButton!=null)compareButton.setEnabled(false);if(scanButton!=null)scanButton.setEnabled(true);}
    protected void onStart(){super.onStart();visible=true;}
    protected void onStop(){visible=false;stopScan();if(client!=null)status.setText("Base foreground read closed; saved evidence retained. Other device sessions unchanged.");closeClient();super.onStop();}
    protected void onDestroy(){stopScan();closeClient();main.removeCallbacksAndMessages(null);files.shutdown();super.onDestroy();}
    private void exportSaved(){
        if(exporting)return;
        if(client!=null&&candidate==null){status.setText("Finish this Base attempt before exporting a saved probe.");return;}
        // The complete candidate has already closed its GATT; this releases its journal handle.
        if(client!=null)closeClient();
        exporting=true;status.setText("Listing finalized Base probes…");
        files.execute(()->{
            File[] dirs=new File(getFilesDir(),"base_sessions").listFiles(f->f.isDirectory()&&new File(f,"outcome.json").isFile());
            if(dirs==null)dirs=new File[0];Arrays.sort(dirs,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
            final File[] chosen=Arrays.copyOf(dirs,Math.min(100,dirs.length));
            main.post(()->{exporting=false;if(isFinishing()||isDestroyed())return;if(chosen.length==0){status.setText("No finalized Base probe. Incomplete storage failures are retained privately, not presented as complete.");return;}String[] labels=new String[chosen.length];for(int n=0;n<labels.length;n++)labels[n]=chosen[n].getName();new AlertDialog.Builder(this).setTitle("Export saved Base probe").setItems(labels,(dialog,which)->prepareExport(chosen[which])).setNegativeButton("Cancel",null).show();});
        });
    }
    private void prepareExport(File directory){if(exporting)return;exporting=true;status.setText("Preparing bounded Base evidence ZIP…");files.execute(()->{try{
        File zip=new File(getCacheDir(),"base-probe-"+directory.getName()+"-"+UUID.randomUUID()+".zip");Archive.create(directory,zip);
        main.post(()->{exporting=false;if(isFinishing()||isDestroyed())return;pendingExport=zip;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,zip.getName());try{startActivityForResult(i,287);}catch(Exception ex){status.setText("No system file-saving provider available; private probe retained.");}});
    }catch(Exception e){main.post(()->{exporting=false;status.setText("Export preparation failed: "+e.getClass().getSimpleName()+". Original retained.");});}});}
    protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=287)return;final File zip=pendingExport;pendingExport=null;if(result!=RESULT_OK||data==null||data.getData()==null||zip==null){status.setText("Export cancelled; original probe retained.");return;}final android.net.Uri uri=data.getData();exporting=true;files.execute(()->{try(InputStream in=new FileInputStream(zip);OutputStream out=getContentResolver().openOutputStream(uri,"w")){if(out==null)throw new IOException("No output stream");byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);out.flush();}catch(Exception e){main.post(()->{exporting=false;status.setText("Export failed or partial destination; original retained. Retry with a new file.");});return;}main.post(()->{exporting=false;status.setText("Base probe exported. Contains private device identity and measurement bytes; original retained.");});});}

    /** Bounded exact-byte archive; no parsing/rewrite of source evidence. */
    public static final class Archive {
        public static void create(File directory,File target)throws IOException{
            String[] names={"metadata.json","events.jsonl","candidate.json","outcome.json","display-comparison.json","timeline-ingestion.json"};
            if(!new File(directory,"outcome.json").isFile())throw new IOException("Session not finalized");
            if(target.exists())throw new IOException("Refusing existing destination");
            long total=0;String root=directory.getCanonicalPath()+File.separator;
            try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(target))){byte[] buffer=new byte[8192];for(String name:names){File file=new File(directory,name);if(!file.exists())continue;if(!file.isFile()||!file.getCanonicalPath().startsWith(root))throw new IOException("Invalid evidence path");long expected=file.length();if(expected>24L*1024*1024||(total+=expected)>32L*1024*1024)throw new IOException("Probe exceeds export bound");zip.putNextEntry(new ZipEntry(name));long read=0;try(InputStream in=new FileInputStream(file)){int n;while((n=in.read(buffer))!=-1){read+=n;if(read>expected)throw new IOException("Source changed during export");zip.write(buffer,0,n);}}if(read!=expected)throw new IOException("Source changed during export");zip.closeEntry();}}
        }
    }

}
