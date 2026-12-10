package org.qardiocore.lab;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Archive navigation; operations are provided by the archive controller. */
public final class ArchiveActivity extends Activity {
 interface Controller {
  void export(Uri destination,int flags,List<String> ids,boolean move);
  void open(Uri source,int flags,boolean importRequested);
  void openLinked(ArchiveLinks.Link link);
  void locate(String expectedArchiveId,Uri source,int flags);
  void inspect(Uri source,String recordingId);
  void startCounterPrefetch(Uri source,String recordingId);
  void cancelCounterPrefetch(Uri source,String recordingId);
  void trends(Uri source);
  void trendsPage(Uri source,int offset);
  void researchList(Uri source,String recordingId);
  void researchPage(Uri source,String recordingId,String path,long offset);
  void importRecords(Uri source,List<String> ids);
  void removeImported(ArchiveLinks.Link local);
  void resumeCleanup(String receiptName);
  void saveImportedCopy(Uri local,Uri destination,int flags);
  void waveform(Uri source,String recordingId,double start,boolean recovered);
 }
 private static final int SAVE=701,OPEN=702,IMPORT=703,LOCATE=704,SAVE_IMPORTED=705;
 private final ExecutorService io=Executors.newSingleThreadExecutor();
 private final Handler main=new Handler(Looper.getMainLooper());
 private final LinkedHashSet<String> selected=new LinkedHashSet<>();
 private static final class Other {
  final String id,label;final long started,ended,bytes;
  Other(String id,String label,long started,long ended,long bytes){this.id=id;this.label=label;this.started=started;this.ended=ended;this.bytes=bytes;}
 }
 private final ArrayList<RecordingStore.Entry> entries=new ArrayList<>();
 private final ArrayList<Other> others=new ArrayList<>();
 private final HashMap<String,Long> entryBytes=new HashMap<>();
 private Controller controller;
 private DesignTokens theme;
 private LinearLayout root,records,linked,cleanupRows;
 private TextView selectedInfo,job,housekeeping;
 private Button cancelButton,selectAllButton,clearButton,moveButton,copyButton,removePartialButton,retryLinkRecovery,deferLinkRecovery,cancelLinkRecovery;
 private volatile boolean linkRecoveryRunning;private final java.util.concurrent.atomic.AtomicBoolean cancelLinkScan=new java.util.concurrent.atomic.AtomicBoolean(),recoveryRequested=new java.util.concurrent.atomic.AtomicBoolean();
 private AlertDialog moveDialog;
 private boolean move,previousRunning;private final java.util.concurrent.atomic.AtomicInteger loads=new java.util.concurrent.atomic.AtomicInteger();
 private String locateId="",saveLocalUri="";
 private int archiveOffset,localOffset;
 private static void visible(View view,boolean show){if(view==null)return;int target=show?View.VISIBLE:View.GONE;if(view.getVisibility()!=target)view.setVisibility(target);}
 private static void setTextIfChanged(TextView view,String value){if(view!=null&&!android.text.TextUtils.equals(view.getText(),value))view.setText(value);}
 private final Runnable refreshJob=new Runnable(){public void run(){
  boolean currentRunning=ArchiveService.running();
  if(previousRunning&&!currentRunning)load();
  previousRunning=currentRunning;
  visible(cancelButton,currentRunning);
  boolean linkRecovery=getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_recovery_needed",false),deferred=getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_deferred",false);
  visible(cancelLinkRecovery,linkRecoveryRunning);
  visible(retryLinkRecovery,linkRecovery&&!currentRunning&&loads.get()==0);
  visible(deferLinkRecovery,linkRecovery&&!deferred&&!currentRunning&&loads.get()==0);
  visible(removePartialButton,!currentRunning&&!getSharedPreferences("archive_job_v1",0).getString("partial_export_uri","").isEmpty());
  if(job!=null) {
   visible(job,currentRunning||!ArchiveService.error().isEmpty()||!ArchiveService.status().equals("Idle"));
   String message=currentRunning?ArchiveService.status()+" · "+ArchiveService.completed()+(ArchiveService.total()>0?" / "+ArchiveService.total():""):!ArchiveService.error().isEmpty()?ArchiveService.error():ArchiveService.status();
   setTextIfChanged(job,message);
  }
  main.postDelayed(this,1000);
 }};
 @Override protected void onCreate(Bundle state){
  super.onCreate(state);
  String mode=getSharedPreferences("product",0).getString("appearance","System");
  boolean dark=mode.equals("Dark")||mode.equals("System")&&(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
  theme=new DesignTokens(dark);
  getWindow().setStatusBarColor(android.os.Build.VERSION.SDK_INT<23&&!dark?0xff12432d:theme.background);
  getWindow().setNavigationBarColor(android.os.Build.VERSION.SDK_INT<26&&!dark?0xff12432d:theme.background);
  int system=getWindow().getDecorView().getSystemUiVisibility();
  if(android.os.Build.VERSION.SDK_INT>=23)system=dark?system&~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR:system|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
  if(android.os.Build.VERSION.SDK_INT>=26)system=dark?system&~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:system|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
  getWindow().getDecorView().setSystemUiVisibility(system);
  if(state!=null){archiveRaw=state.getBoolean("archive_raw",false);ArrayList<String> saved=state.getStringArrayList("selection");if(saved!=null)selected.addAll(saved);move=state.getBoolean("move");locateId=state.getString("locate","");saveLocalUri=state.getString("save_local_uri","");archiveOffset=state.getInt("archive_offset",0);localOffset=state.getInt("local_offset",0);}
  controller=ArchiveUiBridge.create(getApplicationContext(),this);
  ArchiveService.recoverInterrupted(this);
  draw();load();main.post(refreshJob);
  String source=getIntent().getStringExtra("archive_uri"),record=getIntent().getStringExtra("archive_record"),locate=getIntent().getStringExtra("locate_archive");
  if(locate!=null&&!locate.isEmpty()){locateId=locate;main.post(()->pick(LOCATE));}
  else if(source!=null&&record!=null)main.post(()->{try{controller.inspect(Uri.parse(source),record);}catch(Exception e){message("This archive is unavailable. Use Locate archive to choose its current location.");}});

 }
 private int dp(int value){return DesignTokens.dp(this,value);}
 private TextView text(LinearLayout parent,String value,int size,boolean bold){
  TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(theme.text);
  if(bold)v.setTypeface(null,android.graphics.Typeface.BOLD);v.setPadding(0,dp(6),0,dp(6));parent.addView(v);return v;
 }
 private Button button(LinearLayout parent,String label,Runnable action){
  Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(16);b.setTextColor(new android.content.res.ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{theme.disabled,theme.text}));
  b.setMinHeight(dp(48));b.setBackground(theme.shape(theme.raised,dp(12),true));
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(8);parent.addView(b,p);
  b.setOnClickListener(v->action.run());return b;
 }
 private void draw(){
  ScrollView scroll=new ScrollView(this);if(android.os.Build.VERSION.SDK_INT>=35){scroll.setBackgroundColor(theme.background);scroll.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});}root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
  root.setPadding(dp(20),dp(20),dp(20),dp(24));root.setBackgroundColor(theme.background);scroll.addView(root);setContentView(scroll);
  button(root,"Back to History",this::finish);
  text(root,"Archives",28,true);
  text(root,"Choose completed recordings. Opening an archive is read-only; importing is a separate action.",16,false);
  button(root,"Open Archive",()->pick(OPEN));
  job=text(root,"",14,false);
  cancelButton=button(root,"Cancel current operation",()->ArchiveService.cancel());cancelButton.setVisibility(ArchiveService.running()?View.VISIBLE:View.GONE);
  removePartialButton=button(root,"Remove incomplete export",this::removePartialExport);removePartialButton.setVisibility(View.GONE);
  housekeeping=text(root,"",14,false);housekeeping.setVisibility(View.GONE);
  cancelLinkRecovery=button(root,"Cancel link recovery",()->cancelLinkScan.set(true));cancelLinkRecovery.setVisibility(View.GONE);
  retryLinkRecovery=button(root,"Recover missing links",()->{if(ArchiveService.running()||loads.get()>0){message("Wait for the current operation.");return;}android.content.SharedPreferences prefs=getSharedPreferences("archive_job_v1",0);android.content.SharedPreferences.Editor edit=prefs.edit().putBoolean("import_catalog_deferred",false);if(prefs.getBoolean("import_recovery_pass_complete",false))edit.remove("import_recovery_skipped").putBoolean("import_recovery_unresolved",false).putBoolean("import_recovery_pass_complete",false);edit.commit();recoveryRequested.set(true);load();});retryLinkRecovery.setVisibility(View.GONE);
  deferLinkRecovery=button(root,"Defer link recovery",()->{if(ArchiveService.running()||loads.get()>0){message("Wait for the current operation.");return;}getSharedPreferences("archive_job_v1",0).edit().putBoolean("import_catalog_deferred",true).commit();housekeeping.setText("Link recovery deferred. Local files are kept; retry when ready.");housekeeping.setVisibility(View.VISIBLE);});deferLinkRecovery.setVisibility(View.GONE);
  cleanupRows=new LinearLayout(this);cleanupRows.setOrientation(LinearLayout.VERTICAL);root.addView(cleanupRows);
  selectedInfo=text(root,"Loading recordings…",16,true);
  selectAllButton=button(root,"Select all original recordings",()->{for(RecordingStore.Entry e:entries)selected.add(e.id);for(Other e:others)selected.add(e.id);renderRecords();});
  clearButton=button(root,"Clear selection",()->{selected.clear();renderRecords();});
  records=new LinearLayout(this);records.setOrientation(LinearLayout.VERTICAL);root.addView(records);
  moveButton=button(root,"Export & Free Space",()->chooseDestination(true));
  copyButton=button(root,"Export Copy",()->chooseDestination(false));
  button(root,"Import from ZIP",()->pick(IMPORT));
  text(root,"Linked archives",19,true);
  linked=new LinearLayout(this);linked.setOrientation(LinearLayout.VERTICAL);root.addView(linked);
 }
 private void load(){
  loads.incrementAndGet();
  io.execute(()->{
   String cleanup="";try{ArchiveImport.StageRecovery recovered=ArchiveImport.recoverAbandonedStages(getFilesDir());if(recovered.removedStages>0)cleanup="Removed "+recovered.removedStages+" interrupted temporary import(s).";if(recovered.preservedStages>0)cleanup+=" Some temporary import data needs attention.";}catch(Exception ex){cleanup="Temporary import cleanup needs attention.";}
   if(recoveryRequested.getAndSet(false)&&getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_recovery_needed",false)&&!getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_deferred",false))try{ synchronized(ArchiveLinks.RECOVERY_LOCK){
    if(getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_recovery_needed",false)&&!getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_deferred",false)){
     cancelLinkScan.set(false);linkRecoveryRunning=true;main.post(()->{housekeeping.setText("Checking one imported archive; this may take time.");housekeeping.setVisibility(View.VISIBLE);});
     final int[] restored={0};java.util.Set<String> known=new java.util.HashSet<>();
     for(ArchiveLinks.Link link:new ArchiveLinks(getApplicationContext()).all())if(link.uri.startsWith("file:"))try{
      Uri uri=Uri.parse(link.uri);new SafDocumentAccess(getApplicationContext(),uri);known.add(new File(uri.getPath()).getCanonicalPath());
     }catch(Exception ignored){}
     android.content.SharedPreferences recoveryPrefs=getSharedPreferences("archive_job_v1",0);
     org.json.JSONArray skipped=new org.json.JSONArray(recoveryPrefs.getString("import_recovery_skipped","[]"));
     if(skipped.length()>10000)throw new java.io.IOException("Recovery skip list is too large");
     for(int i=0;i<skipped.length();i++)known.add(skipped.getString(i));
     ImportedArchiveRecovery.Result result=ImportedArchiveRecovery.scan(getFilesDir(),known,0,1,
      new ImportedArchiveRecovery.Progress(){public boolean cancelled(){return Thread.currentThread().isInterrupted()||cancelLinkScan.get();}public void update(int checked,int total){}},candidate->{
       PortableArchiveManifest.Recording r=candidate.recording;ArrayList<ArchiveLinks.Recording> records=new ArrayList<>();
       records.add(new ArchiveLinks.Recording(r.id,r.deviceType,r.deviceIdentity,r.startedWallMs,r.endedWallMs,-1,"",candidate.manifestHash));
       String localId=candidate.archive.getParentFile().getName();
       if(new ArchiveLinks(getApplicationContext()).saveIfAbsent(new ArchiveLinks.Link(candidate.manifestHash+"_local_"+localId,Uri.fromFile(candidate.archive).toString(),"Imported recording",candidate.importedWallMs,records)))restored[0]++;
      });
     boolean unresolved=recoveryPrefs.getBoolean("import_recovery_unresolved",false);
     if(result.failed>0&&!result.firstFailedPath.isEmpty()){
      String failedArchive=new File(result.firstFailedPath,"archive.zip").getAbsolutePath();skipped.put(failedArchive);unresolved=true;
      recoveryPrefs.edit().putString("import_recovery_skipped",skipped.toString()).putBoolean("import_recovery_unresolved",true).commit();
     }
     if(result.failed==0&&result.remaining==0&&!unresolved&&!cancelLinkScan.get()&&!Thread.currentThread().isInterrupted()){
      recoveryPrefs.edit().putBoolean("import_catalog_recovery_needed",false).putBoolean("import_catalog_deferred",false).remove("import_recovery_skipped").putBoolean("import_recovery_pass_complete",false).commit();
      if(restored[0]>0)cleanup+=" Restored "+restored[0]+" imported recording link(s).";
     }else{
      recoveryPrefs.edit().putBoolean("import_catalog_deferred",true).putBoolean("import_recovery_pass_complete",result.remaining==0&&unresolved).commit();
      cleanup+=" Imported link recovery paused; local files were kept."+(result.firstFailedPath.isEmpty()?(unresolved?" Some links remain unresolved.":" More entries may remain."):" First location needing attention: "+result.firstFailedPath);
     }
    }
   }}catch(Exception failure){getSharedPreferences("archive_job_v1",0).edit().putBoolean("import_catalog_deferred",true).commit();cleanup+=" Imported link recovery paused; local files were kept.";}finally{linkRecoveryRunning=false;}
   if(getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_recovery_needed",false)&&cleanup.isEmpty())cleanup="Some imported recording links may need recovery. Local files are kept.";
   final String cleanupNotice=cleanup;
   ArrayList<String> pendingReceipts=new ArrayList<>();int unreadableReceipts=0;
   try{for(File receipt:ArchivePruner.pendingReceipts(getFilesDir()))pendingReceipts.add(receipt.getName());}
   catch(Exception invalid){unreadableReceipts=1;}
   final int receiptWarnings=unreadableReceipts;
   List<RecordingStore.Entry> all=RecordingStore.list(getFilesDir());String active="";
   try{File f=new File(getFilesDir(),"active-recording.json");if(f.isFile())active=RecordingStore.json(f).optString("session_id");}catch(Exception ignored){}
   final String activeId=active;ArrayList<RecordingStore.Entry> ready=new ArrayList<>();HashMap<String,Long> sizes=new HashMap<>();
   for(RecordingStore.Entry e:all){
    boolean finalState=e.summary.optLong("ended_wall_ms",0)>0;
    if(!e.id.equals(activeId)&&e.zip.isFile()&&finalState){ready.add(e);sizes.put(e.id,RecordingStore.bytes(e.dir));}
   }
   ArrayList<Other> auxiliary=new ArrayList<>();
   for(String kind:new String[]{"arm_sessions","aux_sessions","base_sessions"}){
    File[] dirs=new File(getFilesDir(),kind).listFiles(File::isDirectory);if(dirs==null)continue;
    for(File dir:dirs)try{
     String name=dir.getName();if(!name.matches("[A-Za-z0-9_-]{1,80}"))continue;
     org.json.JSONObject m=RecordingStore.json(new File(dir,"metadata.json"));
     boolean arm=kind.equals("arm_sessions"),base=kind.equals("base_sessions");
     long start=arm?m.optLong("started_ms"):m.optLong("started_wall_ms");
     long end=arm?m.optLong("ended_ms"):RecordingStore.json(new File(dir,"outcome.json")).optLong("ended_wall_ms");
     if(start<=0||end<start)continue;
     String family=m.optString("family",arm?"Arm":"Device");
     auxiliary.add(new Other((arm?"arm_":base?"base_":"aux_")+name,family,start,end,RecordingStore.bytes(dir)));
    }catch(Exception ignored){}
   }
   try{new ConsumerMeasurementStore(getFilesDir()).visit(event->{
    String id=event.optString("event_id"),kind=event.optString("kind"),device=event.optString("device_identity");
    long timestamp=event.optLong("timestamp_ms");
    if(id.matches("[0-9a-f]{64}")&&timestamp>0){
     File file=new File(getFilesDir(),"typed_measurements_v1/"+id+".json");
     auxiliary.add(new Other("typed_"+id,kind+(device.isEmpty()?"":" · "+device),timestamp,timestamp,file.length()));
    }
   });}catch(Exception ignored){}
   Collections.sort(auxiliary,(a,b)->Long.compare(b.started,a.started));
   List<ArchiveLinks.Link> links;String failure="";
   try{links=new ArchiveLinks(getApplicationContext()).all();}catch(Exception e){links=Collections.emptyList();failure="The archive catalog could not be read.";}
   final List<ArchiveLinks.Link> result=links;final String problem=failure;
   main.post(()->{loads.decrementAndGet();if(isFinishing()||isDestroyed())return;housekeeping.setText(cleanupNotice);housekeeping.setVisibility(cleanupNotice.isEmpty()?View.GONE:View.VISIBLE);renderCleanup(pendingReceipts,receiptWarnings);entries.clear();entries.addAll(ready);others.clear();others.addAll(auxiliary);entryBytes.clear();entryBytes.putAll(sizes);renderRecords();renderLinks(result,problem);});
  });
 }
 private void renderCleanup(List<String> receipts,int warnings){
  cleanupRows.removeAllViews();if(receipts.isEmpty()&&warnings==0)return;
  text(cleanupRows,"Incomplete archive cleanup",19,true);
  if(warnings>0)smallCleanup(warnings+" cleanup receipt(s) could not be read; no further files were removed.");
  smallCleanup("The verified archive must remain available. Remaining local files are kept until cleanup is explicitly resumed.");
  for(String name:receipts)button(cleanupRows,"Review cleanup · "+name,()->{
   if(!ArchiveUiBridge.MOVE_READY){message("Cleanup recovery is not available in this development build. Keep the verified archive and remaining local files.");return;}
   new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Resume archive cleanup?")
    .setMessage("The app will reopen and verify the linked archive, recheck the remaining source files and resume the earlier removal. If validation fails, remaining files are kept.")
    .setNegativeButton("Cancel",null).setPositiveButton("Verify and resume",(d,w)->controller.resumeCleanup(name)).show();
  });
 }
 private void smallCleanup(String value){text(cleanupRows,value,14,false);}
 private void tintCheckBox(CheckBox check){
  check.setButtonTintList(new android.content.res.ColorStateList(
   new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{android.R.attr.state_checked},new int[]{}},
   new int[]{theme.disabled,theme.accent,theme.secondary}));
 }
 private void updateSelectionSummary(){
  long bytes=0,first=Long.MAX_VALUE,last=0;
  for(RecordingStore.Entry e:entries)if(selected.contains(e.id)){
   bytes+=entryBytes.containsKey(e.id)?entryBytes.get(e.id):0;
   first=Math.min(first,e.wall);last=Math.max(last,e.endedWall);
  }
  for(Other e:others)if(selected.contains(e.id)){bytes+=e.bytes;first=Math.min(first,e.started);last=Math.max(last,e.ended);}
  if(selectAllButton!=null)selectAllButton.setEnabled(!entries.isEmpty()||!others.isEmpty());
  if(clearButton!=null)clearButton.setEnabled(!selected.isEmpty());
  if(moveButton!=null)moveButton.setEnabled(!selected.isEmpty());
  if(copyButton!=null)copyButton.setEnabled(!selected.isEmpty());
  selectedInfo.setText(selected.size()+" selected · Selected data: "+android.text.format.Formatter.formatFileSize(this,bytes)
   +(selected.isEmpty()?"":" · "+DateFormat.getDateInstance().format(new Date(first))+" – "+DateFormat.getDateInstance().format(new Date(last))));
 }
 private void renderRecords(){
  if(records==null)return;records.removeAllViews();
  Set<String> existing=new HashSet<>();for(RecordingStore.Entry e:entries)existing.add(e.id);for(Other e:others)existing.add(e.id);selected.retainAll(existing);
  updateSelectionSummary();
  int count=entries.size()+others.size();
  localOffset=Math.max(0,Math.min(localOffset,Math.max(0,count-1)));
  int end=Math.min(count,localOffset+20);
  for(int position=localOffset;position<end;position++){
   if(position>=entries.size()){
    Other e=others.get(position-entries.size());
    CheckBox check=new CheckBox(this);tintCheckBox(check);check.setText(DateFormat.getDateTimeInstance().format(new Date(e.started))+" · "+e.label+" · verification needed");
    check.setTextColor(theme.text);check.setMinHeight(dp(48));check.setChecked(selected.contains(e.id));
    check.setOnCheckedChangeListener((b,value)->{if(value)selected.add(e.id);else selected.remove(e.id);updateSelectionSummary();});
    records.addView(check);continue;
   }
   RecordingStore.Entry e=entries.get(position);
   CheckBox check=new CheckBox(this);tintCheckBox(check);
   check.setText(DateFormat.getDateTimeInstance().format(new Date(e.wall))+" · "+(e.deviceLabel.isEmpty()?"Core":e.deviceLabel)
    +" · "+e.samples+" samples"+(e.archiveVerified?"":" · verification needed"));
   check.setTextColor(theme.text);check.setMinHeight(dp(48));check.setChecked(selected.contains(e.id));
   check.setOnCheckedChangeListener((b,value)->{if(value)selected.add(e.id);else selected.remove(e.id);updateSelectionSummary();});records.addView(check);
  }
  if(count==0)text(records,"No completed recordings are currently available.",16,false);
  if(localOffset>0)button(records,"Previous recordings",()->{localOffset=Math.max(0,localOffset-20);renderRecords();});
  if(end<count)button(records,"More recordings",()->{localOffset+=20;renderRecords();});
 }
 private void renderLinks(List<ArchiveLinks.Link> links,String problem){
  linked.removeAllViews();if(!problem.isEmpty())text(linked,problem,16,false);
  if(links.isEmpty())text(linked,"No archives linked yet.",16,false);
  archiveOffset=Math.max(0,Math.min(archiveOffset,Math.max(0,links.size()-1)));
  int end=Math.min(links.size(),archiveOffset+20);
  for(int position=archiveOffset;position<end;position++){
   ArchiveLinks.Link link=links.get(position);
   boolean retained=false;
   for(android.content.UriPermission permission:getContentResolver().getPersistedUriPermissions())
    if(permission.isReadPermission()&&permission.getUri().toString().equals(link.uri)){retained=true;break;}
   boolean local=link.uri.startsWith("file:");
   text(linked,(local?"On This Device · ":"Archived · ")+link.label+" · "+link.recordings.size()+(link.recordings.size()==1?" recording":" recordings"),16,true);
   text(linked,local?"Imported to this device.":retained?"Access retained; availability is checked when opened.":"Access not retained; you may need to locate this archive.",14,false);
   int shown=0;
   for(ArchiveLinks.Recording r:link.recordings){if(shown++>=10)break;text(linked,(r.deviceLabel.isEmpty()?ArchiveUiBridge.friendlyDeviceType(r.deviceType):r.deviceLabel)+" · "+DateFormat.getDateInstance().format(new Date(r.started))+(r.metricSummary.isEmpty()?"":" · "+r.metricSummary),14,false);}
   if(link.recordings.size()>10)text(linked,"More recordings appear when the archive is opened.",14,false);
   button(linked,"Open archive",()->{if(controller!=null)controller.openLinked(link);else unavailable();});
   if(!local)button(linked,"Locate archive",()->{locateId=link.id;pick(LOCATE);});
   else {button(linked,"Save a copy",()->{
    if(ArchiveService.running()){message("Wait for the current archive operation.");return;}
    if(!getSharedPreferences("archive_job_v1",0).getString("partial_export_uri","").isEmpty()){message("First choose whether to keep or remove the previous possibly incomplete export.");return;}
    saveLocalUri=link.uri;Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
     .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
     .putExtra(Intent.EXTRA_TITLE,"qardio-import-copy.zip");startActivityForResult(save,SAVE_IMPORTED);
   });
   button(linked,"Remove local import",()->new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Remove local import?")
    .setMessage("The app will verify the linked source archive first. If it is unavailable or verification fails, this local copy is kept. The external archive will not be deleted.")
    .setNegativeButton("Cancel",null).setPositiveButton("Verify and remove",(d,w)->controller.removeImported(link)).show());}
  }
  if(archiveOffset>0)button(linked,"Previous archives",()->{archiveOffset=Math.max(0,archiveOffset-20);renderLinks(links,problem);});
  if(end<links.size())button(linked,"More archives",()->{archiveOffset+=20;renderLinks(links,problem);});
 }
 private void removePartialExport(){
  String value=getSharedPreferences("archive_job_v1",0).getString("partial_export_uri","");
  if(value.isEmpty()||ArchiveService.running())return;
  new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Remove incomplete export?")
   .setMessage("Remove the possibly incomplete or unverified document at this location? It may be complete if the app was interrupted after writing.\n\n"+value+"\n\nOriginal recordings on this device will remain.")
   .setNegativeButton("Keep",(d,w)->getSharedPreferences("archive_job_v1",0).edit().remove("partial_export_uri").apply()).setPositiveButton("Remove document",(d,w)->io.execute(()->{
    boolean removed;try{removed=new SafDocumentAccess(getApplicationContext(),Uri.parse(value)).removePartial();}catch(Exception e){removed=false;}
    final boolean result=removed;main.post(()->{
     if(result){getSharedPreferences("archive_job_v1",0).edit().remove("partial_export_uri").apply();message("Incomplete export removed.");}
     else message("The provider did not remove the document. Remove it using your file manager if you wish. Location: "+value);
    });
   })).show();
 }
 private void chooseDestination(boolean offload){
  if(selected.isEmpty()){message("Choose at least one completed recording.");return;}
  if(ArchiveService.running()){message("Wait for the current archive operation.");return;}
  if(!getSharedPreferences("archive_job_v1",0).getString("partial_export_uri","").isEmpty()){message("First choose whether to keep or remove the previous possibly incomplete export.");return;}
  if(offload&&!ArchiveUiBridge.MOVE_READY){message("Freeing space is not available in this development build. Originals remain on this device.");return;}
  move=offload;
  new AlertDialog.Builder(theme.dialogContext(this)).setTitle(offload?"Export & Free Space":"Export Copy")
   .setMessage(offload?"Choose where to save the archive. After it is closed and reopened for verification, you will be asked to confirm removal from app storage. If verification fails, originals remain. Providers may later be offline; verification does not prove cloud synchronization. The estimate covers session folders and may exclude research data.":"Choose where to save a copy. Recordings remain in app storage.")
   .setNegativeButton("Cancel",null).setPositiveButton("Choose destination",(d,w)->{
    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
     .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
     .putExtra(Intent.EXTRA_TITLE,"qardio-archive.zip");startActivityForResult(i,SAVE);
   }).show();
 }
 private void pick(int request){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
  .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,request);}
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;
  if(controller==null){unavailable();return;}
  if(request==SAVE)controller.export(data.getData(),data.getFlags(),new ArrayList<>(selected),move);
  else if(request==OPEN||request==IMPORT)controller.open(data.getData(),data.getFlags(),request==IMPORT);
  else if(request==LOCATE)controller.locate(locateId,data.getData(),data.getFlags());
  else if(request==SAVE_IMPORTED&&!saveLocalUri.isEmpty())controller.saveImportedCopy(Uri.parse(saveLocalUri),data.getData(),data.getFlags());
 }
 private void unavailable(){message("Archive operations are not available in this development build.");}
 void showMoveConfirmation(ArchiveUiBridge.MovePrompt prompt){
  if(prompt.done.getCount()==0||(moveDialog!=null&&moveDialog.isShowing()))return;
  moveDialog=new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Remove originals from this device?")
   .setMessage("Verified archive: "+prompt.destination+". Remove "+prompt.count+(prompt.count==1?" recording":" recordings")+" (about "+android.text.format.Formatter.formatFileSize(this,prompt.bytes)+") from this device? You will need this archive to view it later.")
   .setNegativeButton("Keep originals",(d,w)->prompt.decide(false)).setPositiveButton("Remove originals",(d,w)->prompt.decide(true))
   .setOnCancelListener(d->prompt.decide(false)).show();
 }
 private View archivePreviewHeading(String heading,String detail){
  LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(24),dp(20),dp(24),dp(8));
  TextView label=new TextView(this);label.setText(heading);label.setTextSize(20);label.setTextColor(theme.text);label.setTypeface(null,android.graphics.Typeface.BOLD);box.addView(label,new LinearLayout.LayoutParams(-1,-2));
  TextView status=new TextView(this);status.setText(detail);status.setTextSize(14);status.setTextColor(theme.secondary);status.setPadding(0,dp(6),0,0);box.addView(status,new LinearLayout.LayoutParams(-1,-2));return box;
 }
 void showArchivePreview(String title,List<String> rows,List<String> ids,Uri source){
  String[] items=rows.toArray(new String[0]);
  new AlertDialog.Builder(theme.dialogContext(this)).setCustomTitle(archivePreviewHeading("Archive preview",title+" · Read-only preview")).setItems(items,(d,w)->{if(w<ids.size()&&!ids.get(w).isEmpty())controller.inspect(source,ids.get(w));else showMessage(items[w]);}).setPositiveButton("Done",null).setNeutralButton("Measurement graphs",(d,w)->controller.trends(source)).show();
 }
 void showImportPreview(String title,List<String> rows,List<String> ids,Uri source){
  String[] labels=rows.toArray(new String[0]);boolean[] selected=new boolean[ids.size()];
  new AlertDialog.Builder(theme.dialogContext(this)).setCustomTitle(archivePreviewHeading("Import preview",title))
   .setMultiChoiceItems(labels,selected,(dialog,which,value)->selected[which]=value)
   .setNeutralButton("Browse",(d,w)->controller.open(source,0,false))
   .setNegativeButton("Import all",(d,w)->controller.importRecords(source,new ArrayList<>(ids)))
   .setPositiveButton("Import selected",(d,w)->{
    ArrayList<String> chosen=new ArrayList<>();for(int i=0;i<selected.length;i++)if(selected[i])chosen.add(ids.get(i));
    if(chosen.isEmpty())message("Select at least one recording.");else controller.importRecords(source,chosen);
   }).show();
 }
 void showTrendGroups(Uri source,java.util.LinkedHashMap<String,java.util.ArrayList<org.json.JSONObject>> groups,int offset,int next){
  if(groups.isEmpty()){message(offset==0?"No supported typed temperature, blood-pressure or body-composition measurements were found in this archive.":"No more compatible measurements were found.");return;}
  String[] labels=groups.keySet().toArray(new String[0]);
  AlertDialog.Builder b=new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Measurement graphs · page from "+(offset+1))
   .setItems(labels,(d,w)->showTrendCharts(groups.get(labels[w]))).setNeutralButton("Done",null);
  if(offset>0)b.setNegativeButton("First page",(d,w)->controller.trendsPage(source,0));
  if(next>=0)b.setPositiveButton("Next page",(d,w)->controller.trendsPage(source,next));
  b.show();
 }
 private void showTrendCharts(java.util.List<org.json.JSONObject> facts){
  if(facts==null||facts.isEmpty())return;String kind=facts.get(0).optString("kind");
  String[] metrics=kind.equals("TEMPERATURE")?new String[]{"temperature"}:kind.equals("WEIGHT")?new String[]{"weight","fat","tbw","sm","bmc","impedance_ohm"}:new String[]{"systolic","diastolic","pulse"};
  ScrollView scroll=new ScrollView(this);LinearLayout charts=new LinearLayout(this);charts.setOrientation(LinearLayout.VERTICAL);charts.setPadding(dp(16),dp(12),dp(16),dp(12));scroll.addView(charts);
  text(charts,"Device-reported observations. Only compatible units are plotted; other values remain in recording details. Experimental qualifications follow the saved source.",14,false);
  int shown=0;
  for(String metric:metrics){
   UnifiedTrendModel.Series series=ConsumerMeasurementTrends.series(facts,kind,metric);if(series.points.isEmpty())continue;
   shown++;text(charts,series.title+" · "+series.unit,16,true);
   UnifiedTrendChartView chart=new UnifiedTrendChartView(this);chart.setTheme(theme.background,theme.gridMinor,theme.secondary,theme.accent);
   chart.setData(series,ConsumerMeasurementTrends.start(series),ConsumerMeasurementTrends.end(series),point->message(point.details));
   charts.addView(chart,new LinearLayout.LayoutParams(-1,dp(205)));
  }
  if(shown==0)text(charts,"No compatible values and units are available for a graph.",16,false);
  new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Archived measurement graphs").setView(scroll).setPositiveButton("Done",null).show();
 }
 void showRecordDetail(String detail,Uri source,String id,boolean hasWave,boolean hasRecovery,boolean hasResearch){
  ScrollView scroll=new ScrollView(this);LinearLayout body=new LinearLayout(this);body.setPadding(dp(16),dp(12),dp(16),dp(12));body.setOrientation(LinearLayout.VERTICAL);scroll.addView(body);
  text(body,detail,14,false);final AlertDialog[] current=new AlertDialog[1];
  final boolean[] waveformRequested={false};
  if(hasWave)button(body,"View original ECG",()->{waveformRequested[0]=true;current[0].dismiss();controller.waveform(source,id,0,false);});
  if(hasRecovery)button(body,"View recovered ECG",()->{waveformRequested[0]=true;controller.cancelCounterPrefetch(source,id);current[0].dismiss();controller.waveform(source,id,0,true);});
  if(hasResearch)button(body,"Browse research data",()->{current[0].dismiss();controller.researchList(source,id);});
  current[0]=new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Archived recording").setView(scroll).setPositiveButton("Done",null).show();
  controller.startCounterPrefetch(source,id);
  current[0].setOnDismissListener(dialog->{if(!waveformRequested[0])controller.cancelCounterPrefetch(source,id);});
 }
 void showResearchList(Uri source,String id,List<String> paths){
  if(paths.isEmpty()){message("No research files are available in this recording.");return;}
  String[] labels=paths.toArray(new String[0]);new AlertDialog.Builder(theme.dialogContext(this)).setTitle("Research files")
   .setItems(labels,(d,w)->controller.researchPage(source,id,labels[w],0)).setPositiveButton("Done",null).show();
 }
 void showResearchPage(Uri source,String id,String path,long offset,String text,boolean more){
  ScrollView scroll=new ScrollView(this);LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(16),dp(12),dp(16),dp(12));scroll.addView(content);
  text(content,"Research source excerpt, not fully integrity-verified · byte offset "+offset+". A page may begin or end within a text record.",14,false);text(content,text,14,false);
  AlertDialog.Builder b=new AlertDialog.Builder(theme.dialogContext(this)).setTitle(path).setView(scroll).setNeutralButton("Done",null);
  if(offset>0)b.setNegativeButton("Previous",(d,w)->controller.researchPage(source,id,path,Math.max(0,offset-4096)));
  if(more)b.setPositiveButton("Next",(d,w)->controller.researchPage(source,id,path,offset+4096));
  b.show();
 }
 private boolean archiveRaw;
 void showWaveform(ArchiveWaveform.Window window,Uri source,String id,double start,boolean recovered){
  ScrollView scroll=new ScrollView(this);LinearLayout content=new LinearLayout(this);content.setPadding(dp(16),dp(8),dp(16),dp(8));content.setOrientation(LinearLayout.VERTICAL);scroll.addView(content);
  text(content,(recovered?"Recovered ECG - nominal timing":"Original ECG - preview not fully verified")+" | "+Math.round(start)+"-"+Math.round(start+8)+" seconds. Gaps are not connected.",14,false);
  button(content,"Preview details",()->new AlertDialog.Builder(theme.dialogContext(this)).setTitle("ECG preview details").setMessage((id.equals("__legacy_core__")?"Legacy archive has no portable integrity manifest. ":"")+(recovered?"Recovered timeline uses nominal timing, not independently verified wall-clock placement.":"The original ECG preview may not be fully integrity-verified and excludes recovered samples.")+" Choose Raw or Display. Later windows may take time to scan; use Cancel current operation to stop.").setPositiveButton("Close",null).show());
  if(window.count==0)text(content,"No recorded ECG samples in this window; it may be a gap.",16,false);
  ArchiveWaveView graph=new ArchiveWaveView(this,window,start,8,theme,recovered);graph.setRaw(archiveRaw);content.addView(graph,new LinearLayout.LayoutParams(-1,dp(250)));
  TextView mode=text(content,archiveRaw?"Mode: Raw":"Mode: Display (baseline adjusted)",14,false);Button modeButton=button(content,archiveRaw?"Use Display":"Use Raw",()->{});modeButton.setOnClickListener(v->{archiveRaw=!archiveRaw;graph.setRaw(archiveRaw);mode.setText(archiveRaw?"Mode: Raw":"Mode: Display (baseline adjusted)");modeButton.setText(archiveRaw?"Use Display":"Use Raw");});
  EditText jump=new EditText(this);jump.setSingleLine(true);jump.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);jump.setHint("Time in seconds");jump.setTextColor(theme.text);jump.setHintTextColor(theme.secondary);content.addView(jump);
  final AlertDialog[] current=new AlertDialog[1];
  button(content,"Go to time",()->{try{double value=Double.parseDouble(jump.getText().toString());if(Double.isNaN(value)||Double.isInfinite(value)||value<0)throw new NumberFormatException();current[0].dismiss();controller.waveform(source,id,value,recovered);}catch(NumberFormatException ex){message("Enter a non-negative time in seconds.");}});
  button(content,"Next 8 seconds",()->{current[0].dismiss();controller.waveform(source,id,start+8,recovered);});
  if(start>0)button(content,"Previous 8 seconds",()->{current[0].dismiss();controller.waveform(source,id,Math.max(0,start-8),recovered);});
  current[0]=new AlertDialog.Builder(theme.dialogContext(this)).setTitle(recovered?"Recovered ECG":"Original ECG").setView(scroll).setPositiveButton("Done",null).show();
 }
 void showMessage(String value){load();message(value);}
 private void message(String value){new AlertDialog.Builder(theme.dialogContext(this)).setMessage(value).setPositiveButton("OK",null).show();}
 @Override protected void onResume(){super.onResume();main.post(ArchiveUiBridge::deliverPending);}
 @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putBoolean("archive_raw",archiveRaw);out.putStringArrayList("selection",new ArrayList<>(selected));out.putBoolean("move",move);out.putString("locate",locateId);out.putString("save_local_uri",saveLocalUri);out.putInt("archive_offset",archiveOffset);out.putInt("local_offset",localOffset);}
 @Override protected void onDestroy(){main.removeCallbacks(refreshJob);io.shutdownNow();super.onDestroy();}
}

