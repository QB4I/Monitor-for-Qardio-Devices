package org.qardiocore.lab;
import android.content.Context;
import android.net.Uri;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
/** UI controller; preview reads archive metadata without importing recordings. */
final class ArchiveUiBridge implements ArchiveActivity.Controller {
 static String friendlyDeviceType(String type){return "QARDIOCORE".equalsIgnoreCase(type)?"QardioCore":type;}
 static final boolean MOVE_READY=true; // Enabled only after cleanup/recovery acceptance.
 private final Context context;
 private static volatile WeakReference<ArchiveActivity> activity=new WeakReference<>(null);
 private static String pendingTitle,pendingMessage;
 private static ArrayList<String> pendingRows,pendingIds;
 private static Uri pendingUri;
 private static boolean pendingImport;
 private static String pendingDetail,pendingRecord;
 private static Uri pendingDetailUri;
 private static boolean pendingHasWave,pendingHasRecovery,pendingHasResearch;
 private static ArchiveWaveform.Window pendingWave;
 private static Uri pendingWaveUri;
 private static String pendingWaveRecord;
 private static double pendingWaveStart;
 private static boolean pendingWaveRecovered;
 private static String verifiedRecoveryStamp="";
 private static final java.util.concurrent.ExecutorService indexExecutor=java.util.concurrent.Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"archive-index");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;});
 private static java.util.concurrent.Future<?> indexTask;
 private static String indexTaskKey="", indexTaskSource="";

 static final class MovePrompt {
  final String destination;final int count;final long bytes;
  final java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
  volatile boolean accepted;
  MovePrompt(String destination,int count,long bytes){this.destination=destination;this.count=count;this.bytes=bytes;}
  synchronized void decide(boolean yes){if(done.getCount()==0)return;accepted=yes;done.countDown();}
 }
 private static MovePrompt pendingMove;
 private ArchiveUiBridge(Context context,ArchiveActivity activity){this.context=context.getApplicationContext();this.activity=new WeakReference<>(activity);}
 static ArchiveActivity.Controller create(Context context,ArchiveActivity activity){return new ArchiveUiBridge(context,activity);}
 public void export(Uri destination,int flags,List<String> ids,boolean move){
  if(move&&!MOVE_READY){show("Freeing space is not available in this development build. Originals remain on this device.");return;}
  final ArrayList<String> selected=new ArrayList<>(ids);
  for(String id:selected)if(!id.matches("[0-9a-fA-F-]{36}")&&!id.matches("(?:arm|aux|base)_[A-Za-z0-9_-]{1,80}")&&!id.matches("typed_[0-9a-f]{64}")){show("A selected recording identity is invalid.");return;}
  if(selected.isEmpty()){show("Choose recordings first.");return;}
  SafDocumentAccess access=new SafDocumentAccess(context,destination);access.retain(flags);
  try{ArchiveService.submit(context,destination.toString(),progress->{
   ArrayList<ArchiveSnapshot> snapshots=new ArrayList<>();boolean[] writeStarted={false},verifiedSaved={false},deletionStarted={false};long[] removedTotal={0};String[] preflightExplanation={""};long freeBefore=context.getFilesDir().getUsableSpace();
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){
    public boolean cancelled(){return progress.cancelled();}
    public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
   };
   try {
    ArrayList<PortableArchiveWriter.Recording> recordings=new ArrayList<>();
    for(String id:selected){
     ArchiveSnapshot snapshot;
     if(id.startsWith("typed_"))snapshot=ArchiveSnapshot.captureTyped(context.getFilesDir(),context.getCacheDir(),id,adapter);
     else if(id.startsWith("arm_")||id.startsWith("aux_")||id.startsWith("base_"))snapshot=ArchiveSnapshot.captureDevice(context.getFilesDir(),context.getCacheDir(),id,adapter);
     else{boolean blocked=RecoveryJob.archiveBlocked(context,id);preflightExplanation[0]=blocked?RecoveryJob.archiveBlockExplanation(context,id):"";snapshot=ArchiveSnapshot.captureCore(context.getFilesDir(),context.getCacheDir(),id,"",blocked,adapter);preflightExplanation[0]="";}
     snapshots.add(snapshot);recordings.add(snapshot.recording());
    }
    PortableArchiveManifest written;
    if(!context.getSharedPreferences("archive_job_v1",0).edit().putString("partial_export_uri",destination.toString()).commit())throw new java.io.IOException("Could not save export recovery state");
    writeStarted[0]=true;try(java.io.OutputStream out=access.openWrite()){written=PortableArchiveWriter.write(out,recordings,adapter);}
    PortableArchiveReader.SeekableSource seek=access.openSeekable();
    try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
     PortableArchiveReader.Verification verification=seek!=null?reader.verify(adapter):reader.verification();
     if(verification==null||!verification.portable())throw new java.io.IOException("Could not verify the saved archive");
     for(ArchiveSnapshot snapshot:snapshots)snapshot.verifyManifest(verification.manifest,adapter);
     java.security.MessageDigest actual=java.security.MessageDigest.getInstance("SHA-256");
     try(java.io.InputStream in=reader.openEntry("manifest.json")){byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){if(progress.cancelled())throw new java.io.InterruptedIOException("Cancelled");actual.update(buffer,0,n);}}
     byte[] actualHash=actual.digest(),expectedHash=java.security.MessageDigest.getInstance("SHA-256").digest(written.encode());
     if(!java.security.MessageDigest.isEqual(actualHash,expectedHash))throw new java.io.IOException("Destination manifest differs from the written archive");
     StringBuilder hex=new StringBuilder();for(byte b:actualHash)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
     ArrayList<ArchiveLinks.Recording> summaries=new ArrayList<>();
     for(PortableArchiveManifest.Recording r:verification.manifest.recordings)
      summaries.add(new ArchiveLinks.Recording(r.id,r.deviceType,r.deviceIdentity,r.startedWallMs,r.endedWallMs,-1,"",hex.toString()));
     String label="Qardio archive";
     try(android.database.Cursor cursor=context.getContentResolver().query(destination,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
      if(cursor!=null&&cursor.moveToFirst()){String value=cursor.getString(0);if(value!=null&&!value.isEmpty())label=value.length()>512?value.substring(0,512):value;}
     }catch(Exception ignored){}
     final ArchiveLinks.Link link=new ArchiveLinks.Link(hex.toString(),destination.toString(),label,verification.manifest.createdWallMs,summaries);
     boolean linked=true;
     try{new ArchiveLinks(context).save(link);}
     catch(Exception catalogFailure){linked=false;if(move)throw new java.io.IOException("Could not save the archive link; originals remain",catalogFailure);}
     if(!context.getSharedPreferences("archive_job_v1",0).edit().putString("verified_destination_uri",destination.toString()).putString("verified_manifest_sha256",hex.toString()).putLong("verified_free_before",freeBefore).remove("partial_export_uri").commit())
      throw new java.io.IOException("Could not persist verified destination state; originals remain");
     verifiedSaved[0]=true;
     if(move){
      long planned=0;for(ArchiveSnapshot snapshot:snapshots){long n=snapshot.reclaimableBytes();if(n<0||planned>Long.MAX_VALUE-n)throw new java.io.IOException("Source size overflow");planned+=n;}
      MovePrompt prompt=new MovePrompt(label,selected.size(),planned);
      synchronized(ArchiveUiBridge.class){pendingMove=prompt;}
      ArchiveActivity current=activity.get();if(current!=null)current.runOnUiThread(ArchiveUiBridge::deliverPending);
      while(!prompt.done.await(250,java.util.concurrent.TimeUnit.MILLISECONDS))if(progress.cancelled())break;
      synchronized(ArchiveUiBridge.class){if(pendingMove==prompt)pendingMove=null;}
      if(progress.cancelled()||!prompt.accepted){
       context.getSharedPreferences("archive_job_v1",0).edit().remove("partial_export_uri").commit();
       synchronized(ArchiveUiBridge.class){pendingMessage="Archive saved. Originals remain on this device.";}
       ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
       return;
      }
      long removed=0;boolean complete=true;
      PortableArchiveReader.SeekableSource fresh=access.openSeekable();
      try(PortableArchiveReader finalReader=fresh!=null?PortableArchiveReader.open(fresh):PortableArchiveReader.scan(access::openRead,adapter)){
       PortableArchiveReader.Verification finalVerification=fresh!=null?finalReader.verify(adapter):finalReader.verification();
       if(finalVerification==null||!finalVerification.portable()||!hex.toString().equals(finalVerification.manifestSha256))throw new java.io.IOException("Archive changed before removal; originals remain");
       for(ArchiveSnapshot snapshot:snapshots){
        String id=snapshot.recordingId();if(id.matches("[0-9a-fA-F-]{36}")&&RecoveryJob.archiveBlocked(context,id))throw new java.io.IOException("Recovery is pending; no further data will be removed");
        ArchiveService.deletionStarted(context,finalVerification.manifestSha256);deletionStarted[0]=true;
        ArchivePruner.Result result=ArchivePruner.prune(snapshot,finalVerification,v->new ArchiveLinks(context).save(link),adapter);
        removed+=result.bytesRemoved;removedTotal[0]=removed;if(!result.complete){complete=false;break;}
       }
      }
      context.getSharedPreferences("archive_job_v1",0).edit().remove("partial_export_uri").commit();
      if(complete)ArchiveService.deletionCompleted(context);
      long freeAfter=context.getFilesDir().getUsableSpace(),delta=freeAfter-freeBefore;
      String observed=delta>=0?"Observed device available-space increase: "+android.text.format.Formatter.formatFileSize(context,delta):"Observed device available-space decrease: "+android.text.format.Formatter.formatFileSize(context,-delta);
      synchronized(ArchiveUiBridge.class){pendingMessage=(complete?"Archive saved and verified. App data removed: ":"Archive saved and verified; cleanup incomplete. App data removed so far: ")+android.text.format.Formatter.formatFileSize(context,removed)+". "+observed+". Other storage activity can affect this measurement.";}
     }
     context.getSharedPreferences("archive_job_v1",0).edit().remove("partial_export_uri").commit();
     if(!move){String suffix=linked?" Find it under Archives.":" The archive could not be linked; open it later using the file picker.";
      synchronized(ArchiveUiBridge.class){pendingMessage="Archive saved and verified. Originals remain on this device."+suffix;}}
    }
    ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }catch(Exception failure){android.content.SharedPreferences.Editor receipt=context.getSharedPreferences("archive_job_v1",0).edit().putString("diagnostic_error_type",failure.getClass().getSimpleName());if(writeStarted[0]&&!verifiedSaved[0])receipt.putString("partial_export_uri",destination.toString());receipt.commit();
    String message=deletionStarted[0]?"Cleanup interrupted. Confirmed app data removed so far: "+android.text.format.Formatter.formatFileSize(context,removedTotal[0])+"; additional removal may require receipt reconciliation. Keep the verified archive.":verifiedSaved[0]?"Archive was verified. Originals remain on this device.":!writeStarted[0]&&!preflightExplanation[0].isEmpty()?preflightExplanation[0]:"Archive was not verified. Original recordings remain; a partial or unverified document may remain at the chosen location.";
    throw new java.io.IOException(message,failure);}
   finally {for(ArchiveSnapshot snapshot:snapshots)try{snapshot.close();}catch(Exception ignored){}}
  });}catch(Exception ex){show("Could not start export: "+ex.getMessage());}
 }
 public void locate(String id,Uri source,int flags){
  SafDocumentAccess access=new SafDocumentAccess(context,source);access.retain(flags);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){
    public boolean cancelled(){return progress.cancelled();}
    public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
   };
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveReader.Verification verified=seek!=null?reader.verify(adapter):reader.verification();
    if(verified==null||!verified.portable())throw new java.io.IOException("This file is not a verified Qardio archive");
    java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
    try(java.io.InputStream in=reader.openEntry("manifest.json")){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(progress.cancelled())throw new java.io.InterruptedIOException("Cancelled");digest.update(b,0,n);}}
    StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
    if(!hex.toString().equals(id))throw new java.io.IOException("This is a different archive. The previous link is unchanged.");
    ArchiveLinks links=new ArchiveLinks(context);ArchiveLinks.Link old=null;for(ArchiveLinks.Link link:links.all())if(link.id.equals(id)){old=link;break;}
    if(old==null)throw new java.io.IOException("The saved archive link no longer exists");
    links.save(new ArchiveLinks.Link(old.id,source.toString(),old.label,old.created,old.recordings));
    synchronized(ArchiveUiBridge.class){pendingMessage="Archive location updated.";}
    ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }
  });}catch(Exception ex){show("Could not locate archive: "+ex.getMessage());}
 }
 public void openLinked(ArchiveLinks.Link link){open(Uri.parse(link.uri),0,false);}
 public void open(Uri source,int flags,boolean importRequested){
  SafDocumentAccess access=new SafDocumentAccess(context,source);access.retain(flags);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){
    public boolean cancelled(){return progress.cancelled();}
    public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
   };
   PortableArchiveReader.SeekableSource seekable=access.openSeekable();
   try(PortableArchiveReader reader=seekable!=null?PortableArchiveReader.open(seekable):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveManifest manifest=reader.manifest();ArrayList<String> rows=new ArrayList<>(),ids=new ArrayList<>();
    if(manifest!=null)for(PortableArchiveManifest.Recording r:manifest.recordings){
     rows.add(friendlyDeviceType(r.deviceType)+(r.deviceIdentity.isEmpty()?"":" · "+r.deviceIdentity)+" · "+java.text.DateFormat.getDateInstance().format(new java.util.Date(r.startedWallMs))+" · "+r.members.size()+" files");ids.add(r.id);
    }else {
     boolean samples=false,envelopes=false,metadata=false;
     for(PortableArchiveReader.EntryInfo e:reader.entries()){samples|=e.path.equals("samples.jsonl")||e.path.equals("samples.qchunk");envelopes|=e.path.equals("envelopes.jsonl");metadata|=e.path.equals("metadata.json");}
     if(samples&&envelopes&&metadata){rows.add("Legacy Core recording · original ECG");ids.add("__legacy_core__");}
     for(PortableArchiveReader.EntryInfo e:reader.entries()){rows.add(e.path+" · "+e.bytes+" bytes");ids.add("");}
    }
    if(importRequested&&manifest==null)throw new java.io.IOException("This ZIP has no supported Qardio portable manifest.");
    String title=(manifest==null?"Legacy ZIP · no portable integrity manifest":"Qardio archive · "+manifest.recordings.size()+(manifest.recordings.size()==1?" recording":" recordings"))+(seekable==null?"":" · integrity not yet verified");
    synchronized(ArchiveUiBridge.class){pendingTitle=title;pendingRows=rows;pendingIds=ids;pendingUri=source;pendingImport=importRequested;}
    ArchiveActivity target=activity.get();
    if(target!=null)target.runOnUiThread(()->deliverPending());
   }
  });}catch(Exception e){show("Could not open this archive: "+e.getMessage());}
 }
 public void inspect(Uri source,String recordingId){
  clearCounterPrefetch();
  SafDocumentAccess access=new SafDocumentAccess(context,source);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){
    public boolean cancelled(){return progress.cancelled();}
    public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
   };
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveManifest m=reader.manifest();PortableArchiveManifest.Recording chosen=null;
    if(m==null&&recordingId.equals("__legacy_core__")){
     StringBuilder legacy=new StringBuilder("Legacy Core archive · no portable integrity manifest. Read-only; this archive cannot authorize removal.");
     for(PortableArchiveReader.EntryInfo entry:reader.entries())if((entry.path.equals("metadata.json")||entry.path.equals("summary.json")||entry.path.equals("user-notes.jsonl")||entry.path.equals("annotations-overlay.jsonl"))&&entry.bytes<=262144){
      legacy.append("\n\n").append(entry.path).append(":\n").append(readSmall(reader,entry.path,262144));
     }
     ArchiveActivity target=activity.get();
     String detail=legacy.toString();synchronized(ArchiveUiBridge.class){pendingDetail=detail;pendingDetailUri=source;pendingRecord=recordingId;pendingHasWave=true;pendingHasRecovery=false;pendingHasResearch=false;}
     if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);return;
    }
    if(m!=null)for(PortableArchiveManifest.Recording r:m.recordings)if(r.id.equals(recordingId)){chosen=r;break;}
    if(chosen==null)throw new java.io.IOException("Recording no longer exists in this archive");
    StringBuilder detail=new StringBuilder(friendlyDeviceType(chosen.deviceType)).append(" · ").append(chosen.deviceIdentity)
     .append("\nStarted: ").append(new java.util.Date(chosen.startedWallMs)).append("\nEnded: ").append(new java.util.Date(chosen.endedWallMs));
    boolean hasSamples=false,hasEnvelopes=false;
    for(PortableArchiveManifest.Member member:chosen.members){if(member.path.equals("recordings/"+recordingId+"/samples.jsonl")||member.path.equals("recordings/"+recordingId+"/samples.qchunk"))hasSamples=true;if(member.path.equals("recordings/"+recordingId+"/envelopes.jsonl"))hasEnvelopes=true;}
    final boolean hasWave=hasSamples&&hasEnvelopes;
    ArchiveActivity target=activity.get();
    boolean recoveryAvailable;try{recoveryAvailable=recovery(reader,chosen)!=null;}catch(Exception invalid){recoveryAvailable=false;}
    final boolean hasRecovery=recoveryAvailable;
    int shown=0,researchShown=0,researchTotal=0;
    for(PortableArchiveManifest.Member member:chosen.members)if(member.path.contains("sensor-research/"))researchTotal++;
    for(PortableArchiveManifest.Member member:chosen.members){
     if(progress.cancelled())throw new java.io.InterruptedIOException("Cancelled");
     if(member.path.contains("sensor-research/")&&member.path.endsWith(".jsonl")){
      if(researchShown<5){byte[] preview=new byte[4096];int used=0;
       try(java.io.InputStream in=reader.openEntry(member.path)){int n;while(used<preview.length&&(n=in.read(preview,used,preview.length-used))!=-1)used+=n;}
       detail.append("\n\nResearch preview · ").append(member.path).append(" (first ").append(used).append(" bytes; selected excerpt may be incomplete):\n").append(new String(preview,0,used,"UTF-8"));researchShown++;
      }
      continue;
     }
     if((member.path.endsWith("user-notes.jsonl")||member.path.endsWith("annotations-overlay.jsonl")||member.path.matches(".*/annotations-export-[0-9a-fA-F-]+[.]jsonl")||member.path.endsWith("timeline.jsonl"))&&member.bytes<=262144){
      java.io.ByteArrayOutputStream notes=new java.io.ByteArrayOutputStream();
      try(java.io.InputStream in=reader.openEntry(member.path)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(notes.size()+n>262144)throw new java.io.IOException("Notes are too large");notes.write(b,0,n);}}
      if(detail.length()+notes.size()<=524288)detail.append("\n\nRaw notes and markers (").append(member.path).append("):\n").append(new String(notes.toByteArray(),"UTF-8"));
      continue;
     }
     if(!member.path.endsWith(".json")||member.bytes>262144)continue;
     java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
     try(java.io.InputStream in=reader.openEntry(member.path)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(bytes.size()+n>262144)throw new java.io.IOException("Measurement is too large");bytes.write(b,0,n);}}
     try{org.json.JSONObject item=new org.json.JSONObject(new String(bytes.toByteArray(),"UTF-8"));
      if(item.has("kind")&&item.optJSONObject("values")!=null){
       if(detail.length()+bytes.size()>524288){detail.append("\nAdditional measurements are not displayed in this preview.");break;}
       detail.append("\n\n").append(MeasurementPresentation.details(item)).append("\nDiagnostic data: ").append(item.toString());shown++;
       if(shown>=100){detail.append("\nAdditional measurements are not displayed in this preview.");break;}
      }
     }catch(org.json.JSONException ignored){}
    }
    if(researchTotal>researchShown)detail.append("\nAdditional research files are present but not displayed in this limited preview: "+(researchTotal-researchShown));
    if(shown==0)detail.append("\nNo typed measurements were found in the supported preview.");
    String value=detail.toString();
    synchronized(ArchiveUiBridge.class){pendingDetail=value;pendingDetailUri=source;pendingRecord=recordingId;pendingHasWave=hasWave;pendingHasRecovery=hasRecovery;pendingHasResearch=researchTotal>0;}
    if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }
  });}catch(Exception ex){show("Could not open recording: "+ex.getMessage());}
 }
 public void trends(Uri source){trendsPage(source,0);}
 private static final class TrendPage {
  final java.util.LinkedHashMap<String,java.util.ArrayList<org.json.JSONObject>> groups=new java.util.LinkedHashMap<>();
  final int offset;int seen,count,next=-1;long retainedBytes;
  TrendPage(int offset){this.offset=offset;}
  boolean add(byte[] data)throws java.io.IOException{
   try{org.json.JSONObject fact=new org.json.JSONObject(new String(data,"UTF-8"));String kind=fact.optString("kind");
    if(!(kind.equals("TEMPERATURE")||kind.equals("BLOOD_PRESSURE")||kind.equals("WEIGHT"))||fact.optJSONObject("values")==null)return true;
    if(seen++<offset)return true;
    if(count>=1000||retainedBytes>8L*1024*1024-data.length){next=seen-1;return false;}
    String device=fact.optString("device_identity"),key=(kind.equals("TEMPERATURE")?"Temperature":kind.equals("WEIGHT")?"Body composition":"Blood pressure")+(device.isEmpty()?"":" · "+device);
    java.util.ArrayList<org.json.JSONObject> list=groups.get(key);if(list==null){list=new java.util.ArrayList<>();groups.put(key,list);}list.add(fact);count++;retainedBytes+=data.length;return true;
   }catch(org.json.JSONException ignored){return true;}
  }
 }
 public void trendsPage(Uri source,int offset){
  if(offset<0){show("Invalid graph page.");return;}
  SafDocumentAccess access=new SafDocumentAccess(context,source);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){public boolean cancelled(){return progress.cancelled();}public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException e){throw new java.util.concurrent.CancellationException();}}};
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveManifest manifest=reader.manifest();if(manifest==null)throw new java.io.IOException("This ZIP has no supported Qardio portable manifest");
    java.util.LinkedHashMap<String,PortableArchiveManifest.Member> desired=new java.util.LinkedHashMap<>();
    for(PortableArchiveManifest.Recording r:manifest.recordings)for(PortableArchiveManifest.Member m:r.members)
     if(m.path.endsWith(".json")&&m.bytes>=0&&m.bytes<=262144)desired.put(m.path,m);
    TrendPage page=new TrendPage(offset);long processed=0;
    if(seek!=null){
     for(PortableArchiveManifest.Member member:desired.values()){
      if(progress.cancelled())throw new java.io.InterruptedIOException("Graph preparation cancelled");
      java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();
      try(java.io.InputStream in=reader.openEntry(member.path)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(data.size()+n>262144)throw new java.io.IOException("Measurement is too large");data.write(b,0,n);}}
      processed+=data.size();progress.update("Reading archived measurements",processed,0);if(!page.add(data.toByteArray()))break;
     }
    }else{
     java.util.HashSet<String> seenPaths=new java.util.HashSet<>();byte[] buffer=new byte[65536];boolean stopped=false;
     try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(access.openRead())){
      java.util.zip.ZipEntry entry;
      while((entry=zip.getNextEntry())!=null){
       if(progress.cancelled())throw new java.io.InterruptedIOException("Graph preparation cancelled");
       PortableArchiveManifest.Member member=desired.get(entry.getName());
       java.io.ByteArrayOutputStream data=member==null?null:new java.io.ByteArrayOutputStream();
       if(member!=null&&!seenPaths.add(entry.getName()))throw new java.io.IOException("Archive member changed during graph reading");
       java.security.MessageDigest digest=member==null?null:java.security.MessageDigest.getInstance("SHA-256");long size=0;int n;
       while((n=zip.read(buffer))!=-1){
        if(progress.cancelled())throw new java.io.InterruptedIOException("Graph preparation cancelled");
        if(processed>Long.MAX_VALUE-n||size>Long.MAX_VALUE-n)throw new java.io.IOException("Archive is too large");processed+=n;size+=n;
        if(member!=null){if(size>262144)throw new java.io.IOException("Measurement is too large");data.write(buffer,0,n);digest.update(buffer,0,n);}
        progress.update("Scanning archive for measurements",processed,0);
       }
       zip.closeEntry();
       if(member!=null){StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        if(size!=member.bytes||!hash.toString().equals(member.sha256))throw new java.io.IOException("Archived measurement changed during reading");
        if(!page.add(data.toByteArray())){stopped=true;break;}
       }
      }
     }
     if(!stopped&&seenPaths.size()!=desired.size())throw new java.io.IOException("Archive members changed during graph reading");
    }
    final int next=page.next;ArchiveActivity target=activity.get();
    if(target!=null)target.runOnUiThread(()->{ArchiveActivity a=activity.get();if(a!=null&&!a.isFinishing()&&!a.isDestroyed())a.showTrendGroups(source,page.groups,offset,next);});
   }
  });}catch(Exception ex){show("Could not prepare graphs: "+ex.getMessage());}
 }
 public void researchList(Uri source,String recordingId){
  SafDocumentAccess access=new SafDocumentAccess(context,source);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){public boolean cancelled(){return progress.cancelled();}public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException e){throw new java.util.concurrent.CancellationException();}}};
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveManifest manifest=reader.manifest();PortableArchiveManifest.Recording selected=null;
    if(manifest!=null)for(PortableArchiveManifest.Recording r:manifest.recordings)if(r.id.equals(recordingId)){selected=r;break;}
    if(selected==null)throw new java.io.IOException("Recording is unavailable");
    ArrayList<String> paths=new ArrayList<>();for(PortableArchiveManifest.Member m:selected.members)if(m.path.contains("sensor-research/"))paths.add(m.path);
    ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(()->{ArchiveActivity a=activity.get();if(a!=null&&!a.isFinishing()&&!a.isDestroyed())a.showResearchList(source,recordingId,paths);});
   }
  });}catch(Exception ex){show("Could not open research: "+ex.getMessage());}
 }
 public void researchPage(Uri source,String recordingId,String path,long offset){
  if(offset<0||offset>Long.MAX_VALUE-4096){show("Invalid research position.");return;}
  SafDocumentAccess access=new SafDocumentAccess(context,source);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){public boolean cancelled(){return progress.cancelled();}public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException e){throw new java.util.concurrent.CancellationException();}}};
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveManifest manifest=reader.manifest();PortableArchiveManifest.Member member=null;
    if(manifest!=null)for(PortableArchiveManifest.Recording r:manifest.recordings)if(r.id.equals(recordingId))for(PortableArchiveManifest.Member m:r.members)if(m.path.equals(path)&&path.contains("sensor-research/"))member=m;
    if(member==null)throw new java.io.IOException("Research file is unavailable");
    if(!(path.endsWith(".json")||path.endsWith(".jsonl")||path.endsWith(".txt")))throw new java.io.IOException("This research file is binary; export it to inspect with a compatible tool");
    byte[] page=new byte[4096],skip=new byte[65536];int used=0;long skipped=0;
    try(java.io.InputStream in=reader.openEntry(path)){
     while(skipped<offset){if(progress.cancelled())throw new java.io.InterruptedIOException("Research reading cancelled");int n=in.read(skip,0,(int)Math.min(skip.length,offset-skipped));if(n<0)break;skipped+=n;progress.update("Reading research data",skipped,member.bytes);}
     while(used<page.length){int n=in.read(page,used,page.length-used);if(n<0)break;used+=n;}
    }
    String value=new String(page,0,used,"UTF-8");boolean more=offset+used<member.bytes;
    ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(()->{ArchiveActivity a=activity.get();if(a!=null&&!a.isFinishing()&&!a.isDestroyed())a.showResearchPage(source,recordingId,path,offset,value,more);});
   }
  });}catch(Exception ex){show("Could not read research: "+ex.getMessage());}
 }
 public void importRecords(Uri source,List<String> ids){
  if(context.getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_recovery_needed",false)&&!context.getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_deferred",false)){show("Imported recording link recovery must finish before another import. Local files remain safe.");return;}
  final ArrayList<String> selected=new ArrayList<>(new java.util.LinkedHashSet<>(ids));
  if(selected.isEmpty()){show("Choose recordings to import.");return;}
  SafDocumentAccess access=new SafDocumentAccess(context,source);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){
    public boolean cancelled(){return progress.cancelled();}
    public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
   };
   synchronized(ArchiveLinks.RECOVERY_LOCK){
   if(context.getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_recovery_needed",false)&&!context.getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_deferred",false))throw new java.io.IOException("Imported link recovery must finish before another import");
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveReader.Verification verified=seek!=null?reader.verify(adapter):reader.verification();
    if(verified==null||!verified.portable())throw new java.io.IOException("The selected archive could not be verified");
    ArrayList<ArchiveLinks.Recording> externalSummaries=new ArrayList<>();
    for(PortableArchiveManifest.Recording r:verified.manifest.recordings)externalSummaries.add(new ArchiveLinks.Recording(r.id,r.deviceType,r.deviceIdentity,r.startedWallMs,r.endedWallMs,-1,"",verified.manifestSha256));
    try{new ArchiveLinks(context).save(new ArchiveLinks.Link(verified.manifestSha256,source.toString(),"Source archive",verified.manifest.createdWallMs,externalSummaries));}catch(Exception ignored){}
    long estimate=0;
    for(String id:selected){PortableArchiveManifest.Recording found=null;for(PortableArchiveManifest.Recording r:verified.manifest.recordings)if(r.id.equals(id)){found=r;break;}
     if(found==null)throw new java.io.IOException("A selected recording is unavailable");
     for(PortableArchiveManifest.Member m:found.members){if(estimate>Long.MAX_VALUE-m.bytes)throw new java.io.IOException("Selected data is too large");estimate+=m.bytes;}
    }
    long reserve=128L*1024*1024,needed=estimate>Long.MAX_VALUE-reserve?Long.MAX_VALUE:estimate+reserve;
    if(context.getFilesDir().getUsableSpace()<needed)throw new java.io.IOException("Not enough app storage to import the selection");
    int imported=0,duplicates=0;boolean linkFailed=false;
    for(String id:selected){
     if(progress.cancelled())throw new java.io.InterruptedIOException("Import cancelled; already imported recordings remain on this device");
     if(!context.getSharedPreferences("archive_job_v1",0).edit().putBoolean("import_catalog_recovery_needed",true).commit())throw new java.io.IOException("Could not save import recovery state");
     ArchiveImport.Result result=ArchiveImport.importSelected(context,reader,id,adapter);
     if(result.imported)imported++;else duplicates++;
     PortableArchiveManifest.Recording metadata=null;for(PortableArchiveManifest.Recording r:verified.manifest.recordings)if(r.id.equals(id)){metadata=r;break;}
     if(metadata!=null&&result.manifestSha256!=null&&result.archive!=null){
      ArrayList<ArchiveLinks.Recording> summaries=new ArrayList<>();
      summaries.add(new ArchiveLinks.Recording(metadata.id,metadata.deviceType,metadata.deviceIdentity,metadata.startedWallMs,metadata.endedWallMs,-1,"",result.manifestSha256));
      try{new ArchiveLinks(context).save(new ArchiveLinks.Link(result.manifestSha256+"_local_"+result.localRecordId,Uri.fromFile(result.archive).toString(),"Imported recording",System.currentTimeMillis(),summaries));}
      catch(Exception failure){linkFailed=true;}
     }
     if(!linkFailed&&!context.getSharedPreferences("archive_job_v1",0).getBoolean("import_catalog_deferred",false))context.getSharedPreferences("archive_job_v1",0).edit().putBoolean("import_catalog_recovery_needed",false).commit();
    }
    String notice=imported+" imported · "+duplicates+" already on this device."+(linkFailed?" Some imported recordings could not be added to History; their local archives remain saved.":"");
    synchronized(ArchiveUiBridge.class){pendingMessage=notice;}
    ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }
   }
  });}catch(Exception ex){show("Could not start import: "+ex.getMessage());}
 }
 public void saveImportedCopy(Uri local,Uri destination,int flags){
  SafDocumentAccess source=new SafDocumentAccess(context,local),output=new SafDocumentAccess(context,destination);output.retain(flags);
  if(!"file".equals(local.getScheme())){show("Choose an imported local archive.");return;}
  try{ArchiveService.submit(context,destination.toString(),progress->{
   boolean[] started={false},verified={false},savedLink={false};
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){public boolean cancelled(){return progress.cancelled();}public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}};
   try{
    java.io.File sourceFile=new java.io.File(local.getPath());long length=sourceFile.length(),modified=sourceFile.lastModified();String manifestHash;
    try(PortableArchiveReader reader=PortableArchiveReader.open(source.openSeekable())){
     PortableArchiveReader.Verification checked=reader.verify(adapter);if(checked==null||!checked.portable())throw new java.io.IOException("Local archive failed verification");manifestHash=checked.manifestSha256;
    }
    if(!context.getSharedPreferences("archive_job_v1",0).edit().putString("partial_export_uri",destination.toString()).commit())throw new java.io.IOException("Could not save export recovery state");
    started[0]=true;java.security.MessageDigest original=java.security.MessageDigest.getInstance("SHA-256");long written=0;
    try(java.io.InputStream in=source.openRead();java.io.OutputStream out=output.openWrite()){
     byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(progress.cancelled())throw new java.io.InterruptedIOException("Cancelled");out.write(b,0,n);original.update(b,0,n);written+=n;progress.update("Saving archive copy",written,length);}
    }
    if(written!=length||sourceFile.length()!=length||sourceFile.lastModified()!=modified)throw new java.io.IOException("Local archive changed during save");
    java.security.MessageDigest saved=java.security.MessageDigest.getInstance("SHA-256");long count=0;
    try(java.io.InputStream in=output.openRead()){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(progress.cancelled())throw new java.io.InterruptedIOException("Cancelled");saved.update(b,0,n);count+=n;progress.update("Verifying archive copy",count,length);}}
    if(count!=length||!java.security.MessageDigest.isEqual(original.digest(),saved.digest()))throw new java.io.IOException("Saved copy differs from the local archive");
    PortableArchiveReader.SeekableSource seek=output.openSeekable();
    try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(output::openRead,adapter)){
     PortableArchiveReader.Verification checked=seek!=null?reader.verify(adapter):reader.verification();
     if(checked==null||!checked.portable()||!manifestHash.equals(checked.manifestSha256))throw new java.io.IOException("Saved copy failed archive verification");
     ArrayList<ArchiveLinks.Recording> summaries=new ArrayList<>();
     for(PortableArchiveManifest.Recording r:checked.manifest.recordings)summaries.add(new ArchiveLinks.Recording(r.id,r.deviceType,r.deviceIdentity,r.startedWallMs,r.endedWallMs,-1,"",checked.manifestSha256));
     try{new ArchiveLinks(context).save(new ArchiveLinks.Link(checked.manifestSha256,destination.toString(),"Saved archive copy",checked.manifest.createdWallMs,summaries));savedLink[0]=true;}catch(Exception ignored){}
    }
    if(!context.getSharedPreferences("archive_job_v1",0).edit().remove("partial_export_uri").commit())throw new java.io.IOException("Could not save export status");
    verified[0]=true;synchronized(ArchiveUiBridge.class){pendingMessage="Archive copy saved and verified. The imported copy remains on this device."+(savedLink[0]?" Find the saved copy under Archives.":" The copy could not be linked; open it later with the file picker.");}
    ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }catch(Exception failure){
    if(started[0]&&!verified[0])context.getSharedPreferences("archive_job_v1",0).edit().putString("partial_export_uri",destination.toString()).putString("diagnostic_error_type",failure.getClass().getSimpleName()).commit();
    throw new java.io.IOException("Archive copy was not verified. The imported copy remains; a partial document may remain at the chosen location.",failure);
   }
  });}catch(Exception ex){show("Could not start saving the archive: "+ex.getMessage());}
 }
 public void resumeCleanup(String receiptName){
  if(!MOVE_READY){show("Cleanup recovery is unavailable in this development build. Keep the verified archive and remaining local files.");return;}
  if(receiptName==null||!receiptName.endsWith(".json")||!receiptName.substring(0,receiptName.length()-5).matches("[A-Za-z0-9._-]{1,128}")){show("Invalid cleanup receipt.");return;}
  try{ArchiveService.submit(context,progress->{
   java.io.File root=new java.io.File(context.getFilesDir(),"archive-move-receipts").getCanonicalFile();
   java.io.File file=new java.io.File(root,receiptName).getAbsoluteFile();
   if(!file.getCanonicalFile().equals(file)||!root.equals(file.getParentFile())||!file.isFile()||file.length()>16L*1024*1024)throw new java.io.IOException("Cleanup receipt is unavailable");
   java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
   try(java.io.InputStream in=new java.io.FileInputStream(file)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(bytes.size()>16*1024*1024-n)throw new java.io.IOException("Cleanup receipt is too large");bytes.write(b,0,n);}}
   org.json.JSONObject receipt=new org.json.JSONObject(bytes.toString("UTF-8"));String hash=receipt.optString("manifest_sha256"),id=receipt.optString("recording_id");
   if(!hash.matches("[0-9a-f]{64}"))throw new java.io.IOException("Cleanup receipt is invalid");
   ArchiveLinks.Link archive=null;for(ArchiveLinks.Link link:new ArchiveLinks(context).all())if(hash.equals(link.id)&&link.uri.startsWith("content:")){archive=link;break;}
   if(archive==null)throw new java.io.IOException("Locate the verified archive before resuming cleanup");
   SafDocumentAccess access=new SafDocumentAccess(context,Uri.parse(archive.uri));
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){public boolean cancelled(){return progress.cancelled();}public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}};
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveReader.Verification checked=seek!=null?reader.verify(adapter):reader.verification();
    if(checked==null||!checked.portable()||!hash.equals(checked.manifestSha256))throw new java.io.IOException("The linked archive could not be verified; remaining files are kept");
    boolean blocked=id.matches("[0-9a-fA-F-]{36}")&&RecoveryJob.archiveBlocked(context,id);
    ArchiveService.deletionStarted(context,hash);
    ArchivePruner.Result result=ArchivePruner.resumeCleanup(context.getFilesDir(),context.getCacheDir(),file,blocked,reader,adapter);
    if(result.complete)ArchiveService.deletionCompleted(context);
    String notice=(result.complete?"Cleanup complete.":"Cleanup is incomplete; remaining files are kept.")+" Known app data removed across cleanup: "+android.text.format.Formatter.formatFileSize(context,result.totalBytesRemoved)+". Already-absent data not accounted as removed: "+android.text.format.Formatter.formatFileSize(context,result.totalBytesUnaccounted)+".";
    synchronized(ArchiveUiBridge.class){pendingMessage=notice;}ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }
  });}catch(Exception ex){show("Could not start cleanup: "+ex.getMessage());}
 }
 public void removeImported(ArchiveLinks.Link local){
  if(local==null||!local.uri.startsWith("file:")){show("This is not a local imported archive.");return;}
  try{ArchiveService.submit(context,local.uri,progress->{
   Uri localUri=Uri.parse(local.uri);new SafDocumentAccess(context,localUri);
   java.io.File archive=new java.io.File(localUri.getPath()).getCanonicalFile(),dir=archive.getParentFile();
   if(!Session.claimDirectoryArchive(dir))throw new java.io.IOException("This imported recording is in use");
   try{
    java.io.File origin=new java.io.File(dir,"import-origin.json");if(!origin.isFile()||origin.length()>65536)throw new java.io.IOException("Import provenance is unavailable");
    org.json.JSONObject info=RecordingStore.json(origin);String sourceHash=info.optString("source_manifest_sha256"),recordId=info.optString("source_recording_id");
    if(!sourceHash.matches("[0-9a-f]{64}")||recordId.isEmpty()||local.recordings.size()!=1||!local.recordings.get(0).integrityHash.equals(info.optString("archive_manifest_sha256")))throw new java.io.IOException("Import provenance is invalid");
    ArchiveLinks links=new ArchiveLinks(context);String localHash=local.recordings.get(0).integrityHash;
    PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){
     public boolean cancelled(){return progress.cancelled();}
     public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
    };
    ArrayList<PortableArchiveManifest.Recording> candidates=new ArrayList<>();ArrayList<String> candidateHashes=new ArrayList<>();
    for(ArchiveLinks.Link candidate:links.all())if((candidate.id.equals(sourceHash)||candidate.id.equals(localHash))&&candidate.uri.startsWith("content:")){
     if(progress.cancelled())throw new java.io.InterruptedIOException("Removal cancelled");
     try{
      SafDocumentAccess source=new SafDocumentAccess(context,Uri.parse(candidate.uri));PortableArchiveReader.SeekableSource seek=source.openSeekable();
      try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(source::openRead,adapter)){
       PortableArchiveReader.Verification verified=seek!=null?reader.verify(adapter):reader.verification();
       if(verified==null||!verified.portable()||!candidate.id.equals(verified.manifestSha256))continue;
       for(PortableArchiveManifest.Recording r:verified.manifest.recordings)if(r.id.equals(recordId)){candidates.add(r);candidateHashes.add(candidate.id);break;}
      }
     }catch(java.io.InterruptedIOException cancelled){throw cancelled;}catch(java.util.concurrent.CancellationException cancelled){throw cancelled;}catch(Exception unavailable){/* Try another linked verified copy. */}
    }
    if(candidates.isEmpty())throw new java.io.IOException("No linked external archive could be verified; local data was kept");
    if(progress.cancelled())throw new java.io.InterruptedIOException("Removal cancelled");
    long localBytes=archive.length(),localModified=archive.lastModified();
    SafDocumentAccess localAccess=new SafDocumentAccess(context,localUri);PortableArchiveManifest.Recording current=null;
    try(PortableArchiveReader reader=PortableArchiveReader.open(localAccess.openSeekable())){
     PortableArchiveReader.Verification verified=reader.verify(adapter);
     if(verified==null||!verified.portable()||!localHash.equals(verified.manifestSha256))throw new java.io.IOException("The local archive changed; no data removed");
     for(PortableArchiveManifest.Recording r:verified.manifest.recordings)if(r.id.equals(recordId)){current=r;break;}
    }
    String matchingHash=null;for(int i=0;i<candidates.size();i++)if(sameRecording(candidates.get(i),current)){matchingHash=candidateHashes.get(i);break;}
    if(matchingHash==null)throw new java.io.IOException("The local recording differs from every verified external archive; no data removed");
    final String externalHash=matchingHash;
    if(progress.cancelled())throw new java.io.InterruptedIOException("Removal cancelled");
    if(!archive.isFile()||archive.length()!=localBytes||archive.lastModified()!=localModified)throw new java.io.IOException("The local archive changed; no data removed");
    java.io.File[] children=dir.listFiles();if(children==null)throw new java.io.IOException("Imported directory is unavailable");
    java.io.File marker=new java.io.File(dir,".archive-stage-owner");
    for(java.io.File child:children)if(!child.isFile()||!child.getCanonicalFile().equals(child.getAbsoluteFile())||!(child.getName().equals("archive.zip")||child.getName().equals("import-origin.json")||child.getName().equals(".archive-stage-owner")))throw new java.io.IOException("Imported directory contains unexpected files; no data removed");
    if(marker.exists()){
     if(marker.length()>64)throw new java.io.IOException("Import ownership marker is invalid; no data removed");
     java.io.ByteArrayOutputStream markerBytes=new java.io.ByteArrayOutputStream();try(java.io.InputStream in=new java.io.FileInputStream(marker)){byte[] b=new byte[64];int n;while((n=in.read(b))!=-1){if(markerBytes.size()+n>64)throw new java.io.IOException("Import marker is too large");markerBytes.write(b,0,n);}}
     if(!new String(markerBytes.toByteArray(),"UTF-8").matches("import-[0-9a-fA-F-]{36}"))throw new java.io.IOException("Import ownership marker is invalid; no data removed");
    }
    long removed=archive.length();
    ArchiveService.deletionStarted(context,externalHash+":"+recordId);
    if(!archive.delete())throw new java.io.IOException("Could not remove the local archive; source archive is unchanged");
    boolean clean=origin.delete();if(marker.exists()&&!marker.delete())clean=false;if(!dir.delete())clean=false;
    if(clean)try{links.remove(local.id);}catch(Exception ignored){clean=false;}
    if(clean)ArchiveService.deletionCompleted(context);
    final String notice=clean?"Local import removed. App data removed: "+android.text.format.Formatter.formatFileSize(context,removed)+". The source archive remains at its chosen location.":"The local archive was removed, but its catalog or metadata needs attention. The verified source archive remains at its chosen location.";
    synchronized(ArchiveUiBridge.class){pendingMessage=notice;}ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }finally{Session.releaseDirectoryArchive(dir);}
  });}catch(Exception ex){show("Could not start removal: "+ex.getMessage());}
 }
 public void waveform(Uri source,String recordingId,double start,boolean recovered){
  SafDocumentAccess access=new SafDocumentAccess(context,source);
  try{ArchiveService.submit(context,source.toString(),progress->{
   PortableArchiveWriter.Progress adapter=new PortableArchiveWriter.Progress(){
    public boolean cancelled(){return progress.cancelled();}
    public void changed(String phase,long done,long total){try{progress.update(phase,done,total);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
   };
   PortableArchiveReader.SeekableSource seek=access.openSeekable();
   try(PortableArchiveReader reader=seek!=null?PortableArchiveReader.open(seek):PortableArchiveReader.scan(access::openRead,adapter)){
    PortableArchiveManifest m=reader.manifest();PortableArchiveManifest.Recording chosen=null;
    boolean legacy=m==null&&recordingId.equals("__legacy_core__");
    if(m!=null)for(PortableArchiveManifest.Recording r:m.recordings)if(r.id.equals(recordingId)){chosen=r;break;}
    if(chosen==null&&!legacy)throw new java.io.IOException("Recording is unavailable");
    if(legacy&&recovered)throw new java.io.IOException("Legacy recovered timeline is unavailable");
    ArchiveWaveform.Progress waveProgress=new ArchiveWaveform.Progress(){
     public boolean cancelled(){return progress.cancelled();}
     public void update(long count){try{progress.update(recovered?"Reading saved recovered ECG":"Reading original ECG samples",count,0);}catch(java.io.IOException ex){throw new java.util.concurrent.CancellationException();}}
    };
    ArchiveWaveform.Window result=null;
    if(recovered){
     RecoveryRef ref=recovery(reader,chosen);if(ref==null)throw new java.io.IOException("Current recovered timeline is unavailable");
     result=ArchiveWaveform.verifiedRecoveredWindow(()->reader.openEntry(ref.path),ref.bytes,start,8,waveProgress);
    }else{
     String samples=null,envelopes=legacy?"envelopes.jsonl":null;
     String prefix=legacy?"":"recordings/"+recordingId+"/";
     if(legacy){for(PortableArchiveReader.EntryInfo entry:reader.entries())if(entry.path.equals(prefix+"samples.jsonl")||entry.path.equals(prefix+"samples.qchunk")){if(samples!=null)throw new java.io.IOException("Ambiguous ECG sample members");samples=entry.path;}}
     else for(PortableArchiveManifest.Member member:chosen.members){
      if(member.path.equals(prefix+"samples.jsonl")||member.path.equals(prefix+"samples.qchunk")){if(samples!=null)throw new java.io.IOException("Ambiguous ECG sample members");samples=member.path;}
      if(member.path.equals(prefix+"envelopes.jsonl"))envelopes=member.path;
     }
     if(samples==null||envelopes==null)throw new java.io.IOException("Original ECG provenance is unavailable");
     final String samplePath=samples,envelopePath=envelopes;
      final String eventsPath=prefix+"events.jsonl";
      RecoveryRef eventRef=null;
      if(legacy){
       for(PortableArchiveReader.EntryInfo entry:reader.entries())if(entry.path.equals(eventsPath))
        eventRef=new RecoveryRef(entry.path,entry.bytes,Long.toString(entry.crc32));
      }else{
       for(PortableArchiveManifest.Member member:chosen.members)if(member.path.equals(eventsPath))
        eventRef=new RecoveryRef(member.path,member.bytes,member.sha256);
      }
      final RecoveryRef ref=eventRef;
      // Metadata-only stamps cannot authenticate counter proof after source mutation.
      ArchiveWaveform.CounterSource counterSource=ref==null?null:()->ArchiveWaveform.currentCounters(reader,eventsPath,waveProgress);
      if(start>0)awaitIndex(source,recordingId,waveProgress);
      result=null;
      boolean local="file".equals(source.getScheme());
      if(local&&start>0){
       java.io.File owner=new java.io.File(source.getPath()).getParentFile();
       if(Session.beginDirectoryMutation(owner))try{
        try(CacheLease.Token ignored=CacheLease.acquireRead()){
         String localKey=localIndexIdentity(source,recordingId,reader,samplePath,envelopePath,eventsPath,waveProgress);
         if(localKey!=null)result=VerifiedArchiveIndex.readPrechecked(context.getCacheDir(),localKey,()->localIndexIdentity(source,recordingId,reader,samplePath,envelopePath,eventsPath,waveProgress),start,8,waveProgress);
        }catch(java.io.InterruptedIOException cancelled){throw cancelled;}catch(Exception invalid){result=null;}
       }finally{Session.endDirectoryMutation(owner);}
      }else if(legacy&&start>0&&localExternalProvider(source)){
       try(CacheLease.Token ignored=CacheLease.acquireRead()){
        String externalKey=externalIndexIdentity(source,recordingId,waveProgress);
        if(externalKey!=null)result=VerifiedArchiveIndex.readPrechecked(context.getCacheDir(),externalKey,()->externalIndexIdentity(source,recordingId,waveProgress),start,8,waveProgress);
       }catch(java.io.InterruptedIOException cancelled){throw cancelled;}catch(Exception invalid){result=null;}
      }
      boolean indexMiss=result==null;
      if(indexMiss)result=ArchiveWaveform.window(()->reader.openEntry(samplePath),()->reader.openEntry(envelopePath),start,8,waveProgress,samplePath.endsWith(".qchunk"),counterSource);
      boolean fits=indexMiss&&indexFitsSummary(reader,prefix+"summary.json");
      if(local&&fits)startVerifiedIndex(source,recordingId,samplePath,envelopePath,eventsPath);
      if(legacy&&fits&&localExternalProvider(source))startExternalIndex(source,recordingId,samplePath,envelopePath,eventsPath);
    }
    synchronized(ArchiveUiBridge.class){pendingWave=result;pendingWaveUri=source;pendingWaveRecord=recordingId;pendingWaveStart=start;pendingWaveRecovered=recovered;}
    ArchiveActivity target=activity.get();if(target!=null)target.runOnUiThread(ArchiveUiBridge::deliverPending);
   }
  });}catch(Exception ex){show("Could not open ECG: "+ex.getMessage());}
 }



 private static void awaitIndex(Uri source,String recordingId,ArchiveWaveform.Progress progress)throws java.io.IOException{
  java.util.concurrent.Future<?> task;
  synchronized(ArchiveUiBridge.class){task=(source.toString()+"|"+recordingId).equals(indexTaskSource)?indexTask:null;}
  if(task==null||(task.isDone()&&!task.isCancelled()))return;
  long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(1);
  while(!task.isDone()&&System.nanoTime()<end){
   if(progress.cancelled())throw new java.io.InterruptedIOException("Archive opening cancelled");
   try{task.get(200,java.util.concurrent.TimeUnit.MILLISECONDS);}
   catch(java.util.concurrent.TimeoutException retry){}
   catch(java.util.concurrent.ExecutionException done){return;}catch(java.util.concurrent.CancellationException cancelled){break;}
   catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException("Archive opening interrupted");}
  }
  if(!task.isDone()||task.isCancelled()){
   task.cancel(true);
   java.util.concurrent.Future<?> barrier=indexExecutor.submit(()->{});
   long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
   while(!barrier.isDone()&&System.nanoTime()<until){
    if(progress.cancelled())throw new java.io.InterruptedIOException("Archive opening cancelled");
    try{barrier.get(200,java.util.concurrent.TimeUnit.MILLISECONDS);}
    catch(java.util.concurrent.TimeoutException retry){}
    catch(java.util.concurrent.ExecutionException|java.util.concurrent.CancellationException done){break;}
    catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException("Archive opening interrupted");}
   }
   if(!barrier.isDone())throw new java.io.IOException("Archive index is still stopping; retry opening");
  }
 }

 /** A declared over-quota count may only disable the optional cache, never validate it. */
 private static boolean indexFitsSummary(PortableArchiveReader reader,String path){
  try{
   boolean found=false;for(PortableArchiveReader.EntryInfo e:reader.entries())if(path.equals(e.path)){found=true;break;}
   if(!found)return true;
   org.json.JSONObject summary=new org.json.JSONObject(readSmall(reader,path,1000000));
   long count=summary.optLong("samples",-1);
   return count<0||count<=(VerifiedArchiveIndex.MAX_BYTES-VerifiedArchiveIndex.HEADER_BYTES-VerifiedArchiveIndex.FOOTER_BYTES)/VerifiedArchiveIndex.RECORD_BYTES;
  }catch(Exception unavailable){return true;}
 }
 private static boolean localExternalProvider(Uri uri){return uri!=null&&"content".equals(uri.getScheme())&&"com.android.externalstorage.documents".equals(uri.getAuthority());}
 static String hashSeekable(PortableArchiveReader.SeekableSource source,ArchiveWaveform.Progress progress)throws Exception{
  long size=source.size();if(size<=0||size>128L*1024*1024)throw new java.io.IOException("Archive exceeds hash cache limit");
  java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];long pos=0;
  while(pos<size){if(Thread.currentThread().isInterrupted()||(progress!=null&&progress.cancelled()))throw new java.io.InterruptedIOException("Archive hash cancelled");int n=source.readAt(pos,b,0,(int)Math.min(b.length,size-pos));if(n<=0)throw new java.io.IOException("Archive changed during hash");digest.update(b,0,n);pos+=n;}
  if(source.size()!=size)throw new java.io.IOException("Archive size changed");StringBuilder out=new StringBuilder();for(byte v:digest.digest())out.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return out.toString();
 }
 private String externalIndexIdentity(Uri uri,String recordingId,ArchiveWaveform.Progress progress)throws Exception{
  if(!localExternalProvider(uri))return null;
  try(PortableArchiveReader.SeekableSource source=new SafDocumentAccess(context,uri).openSeekable()){
   if(source==null)return null;return uri.toString()+"|"+recordingId+"|"+hashSeekable(source,progress);
  }
 }
 private void startExternalIndex(Uri uri,String recordingId,String samples,String envelopes,String events){
  synchronized(ArchiveUiBridge.class){
   String taskKey="external:"+uri+":"+recordingId;
   if(indexTask!=null&&!indexTask.isDone()&&taskKey.equals(indexTaskKey))return;
   if(indexTask!=null)indexTask.cancel(true);
   indexTaskKey=taskKey;indexTaskSource=uri.toString()+"|"+recordingId;
   indexTask=indexExecutor.submit(()->{
    try(CacheLease.Token ignored=CacheLease.acquireRead()){
     SafDocumentAccess access=new SafDocumentAccess(context,uri);
     PortableArchiveReader.SeekableSource seek=access.openSeekable();if(seek==null)return;
     String key;
     try{key=uri.toString()+"|"+recordingId+"|"+hashSeekable(seek,null);}catch(Exception failed){seek.close();return;}
     try(PortableArchiveReader independent=PortableArchiveReader.open(seek)){
      PortableArchiveReader.Verification verified=independent.verify(new PortableArchiveWriter.Progress(){
       public boolean cancelled(){return Thread.currentThread().isInterrupted();}
       public void changed(String phase,long done,long total){}
      });
      if(!verified.valid||!key.equals(externalIndexIdentity(uri,recordingId,null)))return;
      VerifiedArchiveIndex.build(context.getCacheDir(),key,()->externalIndexIdentity(uri,recordingId,null),sink->{
       CounterEvidence evidence=ArchiveWaveform.readCounters(()->independent.openEntry(events),null);
       ArchiveWaveform.buildIndex(()->independent.openEntry(samples),()->independent.openEntry(envelopes),null,samples.endsWith(".qchunk"),()->evidence,sink);
      });
     }
    }catch(Exception unavailable){/* Hash, verification or provider failure uses the original scan. */}
   });
  }
 }
 /** Only locally imported, catalogued portable archives qualify; provider URIs never do. */
 private String localIndexIdentity(Uri uri,String recordingId,PortableArchiveReader reader,String samples,String envelopes,String events,ArchiveWaveform.Progress progress)throws java.io.InterruptedIOException{
  if(!"file".equals(uri.getScheme())||reader.manifest()==null)return null;
  try{
   new SafDocumentAccess(context,uri);
   java.io.File file=new java.io.File(uri.getPath()),owner=file.getParentFile();
   org.json.JSONObject origin=RecordingStore.json(new java.io.File(owner,"import-origin.json"));
   if(!recordingId.equals(origin.optString("source_recording_id"))||file.length()!=origin.optLong("archive_bytes",-1))return null;
   String expected=origin.optString("archive_manifest_sha256");
   if(!expected.matches("[0-9a-f]{64}"))return null;
   java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
   try(java.io.InputStream in=reader.openEntry("manifest.json")){byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)digest.update(buffer,0,n);}
   StringBuilder actual=new StringBuilder();for(byte b:digest.digest())actual.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
   if(!expected.equals(actual.toString()))return null;
   PortableArchiveManifest.Recording match=null;for(PortableArchiveManifest.Recording r:reader.manifest().recordings)if(recordingId.equals(r.id))match=r;
   if(match==null)return null;RecoveryRef sample=null,envelope=null,event=null;
   for(PortableArchiveManifest.Member m:match.members){if(m.path.equals(samples))sample=new RecoveryRef(m.path,m.bytes,m.sha256);if(m.path.equals(envelopes))envelope=new RecoveryRef(m.path,m.bytes,m.sha256);if(m.path.equals(events))event=new RecoveryRef(m.path,m.bytes,m.sha256);}
   if(sample==null||envelope==null||event==null)return null;
   String a=documentStamp(uri,sample),b=documentStamp(uri,envelope),c=documentStamp(uri,event);
   if(a==null||b==null||c==null)return null;
   try(PortableArchiveReader.SeekableSource whole=new SafDocumentAccess(context,uri).openSeekable()){
    if(whole==null)return null;
    return recordingId+"|"+expected+"|"+a+"|"+b+"|"+c+"|"+hashSeekable(whole,progress);
   }
  }catch(java.io.InterruptedIOException cancelled){throw cancelled;}catch(Exception invalid){return null;}
 }
 private void startVerifiedIndex(Uri uri,String recordingId,String samples,String envelopes,String events){
  synchronized(ArchiveUiBridge.class){
   String taskKey="local:"+uri+":"+recordingId;
   if(indexTask!=null&&!indexTask.isDone()&&taskKey.equals(indexTaskKey))return;
   if(indexTask!=null)indexTask.cancel(true);
   indexTaskKey=taskKey;indexTaskSource=uri.toString()+"|"+recordingId;
   indexTask=indexExecutor.submit(()->{
    java.io.File owner=new java.io.File(uri.getPath()).getParentFile();
    if(!Session.beginDirectoryMutation(owner))return;
    try(CacheLease.Token ignored=CacheLease.acquireRead()){
     SafDocumentAccess access=new SafDocumentAccess(context,uri);
     PortableArchiveReader.SeekableSource seek=access.openSeekable();if(seek==null)return;
     try(PortableArchiveReader independent=PortableArchiveReader.open(seek)){
      String key=localIndexIdentity(uri,recordingId,independent,samples,envelopes,events,null);if(key==null)return;
      PortableArchiveReader.Verification verified=independent.verify(new PortableArchiveWriter.Progress(){
       public boolean cancelled(){return Thread.currentThread().isInterrupted();}
       public void changed(String phase,long done,long total){}
      });
      if(!verified.portable()||!key.equals(localIndexIdentity(uri,recordingId,independent,samples,envelopes,events,null)))return;
      VerifiedArchiveIndex.build(context.getCacheDir(),key,()->localIndexIdentity(uri,recordingId,independent,samples,envelopes,events,null),sink->{
       CounterEvidence evidence=ArchiveWaveform.readCounters(()->independent.openEntry(events),null);
       ArchiveWaveform.buildIndex(()->independent.openEntry(samples),()->independent.openEntry(envelopes),null,samples.endsWith(".qchunk"),()->evidence,sink);
      });
     }
    }catch(Exception unavailable){/* Optional cache fails closed; the original scan remains available. */}
    finally{Session.endDirectoryMutation(owner);}
   });
  }
 }
 public void startCounterPrefetch(Uri source,String recordingId){/* No metadata-only proof reuse. */}
 public void cancelCounterPrefetch(Uri source,String recordingId){}
 private void clearCounterPrefetch(){}
 private static boolean sameRecording(PortableArchiveManifest.Recording a,PortableArchiveManifest.Recording b){
  if(a==null||b==null||!a.id.equals(b.id)||!a.deviceType.equals(b.deviceType)||!a.deviceIdentity.equals(b.deviceIdentity)||a.startedWallMs!=b.startedWallMs||a.endedWallMs!=b.endedWallMs||a.members.size()!=b.members.size())return false;
  java.util.HashMap<String,PortableArchiveManifest.Member> map=new java.util.HashMap<>();for(PortableArchiveManifest.Member m:b.members)map.put(m.path,m);
  for(PortableArchiveManifest.Member m:a.members){PortableArchiveManifest.Member other=map.get(m.path);if(other==null||m.bytes!=other.bytes||m.modifiedWallMs!=other.modifiedWallMs||!m.sha256.equals(other.sha256))return false;}
  return true;
 }
 private static String readSmall(PortableArchiveReader reader,String path,int limit)throws java.io.IOException{
  java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
  try(java.io.InputStream in=reader.openEntry(path)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()>limit-n)throw new java.io.IOException("Archive detail exceeds preview limit");out.write(b,0,n);}}
  return new String(out.toByteArray(),"UTF-8");
 }
 private static final class RecoveryRef {final String path,hash;final long bytes;RecoveryRef(String path,long bytes,String hash){this.path=path;this.bytes=bytes;this.hash=hash;}}
 private String documentStamp(Uri uri,RecoveryRef ref){
  if("file".equals(uri.getScheme()))try{new SafDocumentAccess(context,uri);java.io.File file=new java.io.File(uri.getPath());long modified=file.lastModified();return file.isFile()&&modified>0?uri.toString()+"|"+file.length()+"|"+modified+"|"+ref.path+"|"+ref.hash:null;}catch(Exception invalid){return null;}
  String[] columns={android.provider.OpenableColumns.SIZE,android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED};
  try(android.database.Cursor cursor=context.getContentResolver().query(uri,columns,null,null,null)){
   if(cursor==null||!cursor.moveToFirst()||cursor.isNull(0)||cursor.isNull(1))return null;
   long size=cursor.getLong(0),modified=cursor.getLong(1);
   if(size<0||modified<=0)return null;
   return uri.toString()+"|"+size+"|"+modified+"|"+ref.path+"|"+ref.hash;
  }catch(Exception unavailable){return null;}
 }
 private static RecoveryRef recovery(PortableArchiveReader reader,PortableArchiveManifest.Recording record)throws Exception{
  String prefix="recordings/"+record.id+"/recoveries/"+record.id+"/";
  PortableArchiveManifest.Member pointer=null;
  for(PortableArchiveManifest.Member member:record.members)if(member.path.equals(prefix+"latest.json"))pointer=member;
  if(pointer==null)return null;if(pointer.bytes<0||pointer.bytes>1048576)throw new java.io.IOException("Recovery pointer is invalid");
  java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
  try(java.io.InputStream in=reader.openEntry(pointer.path)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(bytes.size()+n>1048576)throw new java.io.IOException("Recovery pointer is too large");bytes.write(b,0,n);}}
  org.json.JSONObject p=new org.json.JSONObject(new String(bytes.toByteArray(),"UTF-8"));
  String folder=p.getString("folder");long count=p.getLong("index_samples");
  if(!folder.matches("[0-9a-fA-F-]{36}")||count<0||count>Long.MAX_VALUE/16)throw new java.io.IOException("Recovery pointer is invalid");
  String path=prefix+folder+"/timeline.bin";
  for(PortableArchiveManifest.Member member:record.members)if(member.path.equals(path)){
   if(member.bytes!=count*16)throw new java.io.IOException("Recovery timeline does not match its pointer");
   return new RecoveryRef(path,member.bytes,member.sha256);
  }
  throw new java.io.IOException("Current recovered timeline is unavailable");
 }
 static void deliverPending(){
  ArchiveActivity a=activity.get();if(a==null||a.isFinishing()||a.isDestroyed())return;
  MovePrompt movePrompt; synchronized(ArchiveUiBridge.class){movePrompt=pendingMove;}if(movePrompt!=null&&movePrompt.done.getCount()>0){a.showMoveConfirmation(movePrompt);return;}
  String title,message,detail,record,waveRecord;ArrayList<String> rows,ids;Uri uri,detailUri,waveUri;boolean importing,hasWave,hasRecovery,hasResearch,waveRecovered;ArchiveWaveform.Window wave;double waveStart;
  synchronized(ArchiveUiBridge.class){
   title=pendingTitle;message=pendingMessage;rows=pendingRows;ids=pendingIds;uri=pendingUri;importing=pendingImport;
   detail=pendingDetail;detailUri=pendingDetailUri;record=pendingRecord;hasWave=pendingHasWave;hasRecovery=pendingHasRecovery;hasResearch=pendingHasResearch;
   wave=pendingWave;waveUri=pendingWaveUri;waveRecord=pendingWaveRecord;waveStart=pendingWaveStart;waveRecovered=pendingWaveRecovered;
   pendingMessage=null;pendingImport=false;pendingTitle=null;pendingRows=null;pendingIds=null;pendingUri=null;
   pendingDetail=null;pendingDetailUri=null;pendingRecord=null;pendingWave=null;pendingWaveUri=null;pendingWaveRecord=null;
  }
  if(message!=null)a.showMessage(message);
  else if(detail!=null&&detailUri!=null&&record!=null)a.showRecordDetail(detail,detailUri,record,hasWave,hasRecovery,hasResearch);
  else if(wave!=null&&waveUri!=null&&waveRecord!=null)a.showWaveform(wave,waveUri,waveRecord,waveStart,waveRecovered);
  else if(title!=null&&rows!=null&&ids!=null&&uri!=null){if(importing)a.showImportPreview(title,rows,ids,uri);else a.showArchivePreview(title,rows,ids,uri);}
 }
 private void show(String message){ArchiveActivity a=activity.get();if(a!=null&&!a.isFinishing()&&!a.isDestroyed())a.showMessage(message);}
}

