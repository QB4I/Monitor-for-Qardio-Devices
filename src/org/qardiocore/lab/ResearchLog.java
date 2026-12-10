package org.qardiocore.lab;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
/** Independent optional telemetry. Never calls acquisition, never waits on producers. */
public final class ResearchLog {
 public static final String ECG="3ec5fa1f-c015-4979-9c11-503527be3f76";
 private static final Set<String> WRITING=Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>());
 public final File dir; public final String session;
 private final File sessionDir;
 public final ResearchTimeline timeline=new ResearchTimeline();
 private static final AtomicReference<ResearchLog> current=new AtomicReference<>();
 public static void observeTemperature(JSONObject record){ResearchLog target=current.get();if(target==null||!target.active())return;try{JSONObject e=new JSONObject().put("event_type","temperature_reference").put("wall_ms",record.optLong("timestamp_ms")).put("monotonic_ns",record.optLong("host_callback_monotonic_ns")).put("diagnostics",new JSONObject(record.toString()));target.offer(e);}catch(Exception ignored){}}
 private final ArrayBlockingQueue<String> queue=new ArrayBlockingQueue<>(512);
 private final AtomicLong queuedBytes=new AtomicLong();
 private final AtomicLong dropped=new AtomicLong();
 private final Map<String,JSONObject> channels=new TreeMap<>();
 private final Map<String,Long> indices=new HashMap<>();
 private final Thread worker; private volatile boolean closing,done; private volatile String problem="",summary="Starting optional research logger";
 private volatile String manifestSnapshot="{}";public String manifestSnapshot(){return manifestSnapshot;}
 private long records,bytes,lastSync,lastEcgSecond=-1,startedWall=System.currentTimeMillis(),endedWall,firstMono,lastMono,disconnects;
 private int chunk;private FileOutputStream stream;private BufferedWriter out;
 private String lastConnection="";
 private String serial="UNKNOWN",firmware="UNKNOWN",model="UNKNOWN";
 public ResearchLog(File files,String id)throws IOException{
  if(!id.matches("[A-Za-z0-9_-]{1,80}"))throw new IOException("Invalid session ID");
  session=id;sessionDir=new File(files,"sessions/"+id);dir=new File(files,"sensor-research/"+id);
  if(!Session.beginDirectoryMutation(sessionDir))throw new IOException("Recording is being archived or recovered");
  boolean writing=false;
  try{
   if(!dir.mkdirs())throw new IOException("Research directory exists or unavailable");
   current.set(this);WRITING.add(dir.getAbsolutePath());writing=true;
   worker=new Thread(this::work,"qcore-research");worker.setPriority(Thread.MIN_PRIORITY);worker.start();
  }catch(Throwable failure){
   if(writing){WRITING.remove(dir.getAbsolutePath());current.compareAndSet(this,null);dir.delete();}
   Session.endDirectoryMutation(sessionDir);
   if(failure instanceof IOException)throw(IOException)failure;
   if(failure instanceof RuntimeException)throw(RuntimeException)failure;
   if(failure instanceof Error)throw(Error)failure;
   throw new IOException("Could not start research writer",failure);
  }
 }
 public boolean done(){return done;}
 public boolean active(){return !closing&&!done&&problem.isEmpty();}
 public String status(){return summary+(problem.isEmpty()?"":"\nResearch stopped: "+problem+"; ECG ownership unchanged")+"\nDropped research events: "+dropped.get();}
 /** Event is owned by the raw-journal worker. Serialization happens before this method returns. */
 public void offer(JSONObject event){
  if(!active())return;
  try{
   String type=event.optString("event_type"),uuid=event.optString("uuid");
   if(type.equals("ui_timing")||type.startsWith("preview_"))return;
   JSONObject copy=event;
   String line=copy.toString();long cost=2L*line.length();
   if(cost>131072){disable("Oversized research event");return;}
   long count=queuedBytes.addAndGet(cost);
   if(count>2*1024*1024||!queue.offer(line)){queuedBytes.addAndGet(-cost);dropped.incrementAndGet();disable("Research queue overflow");}
  }catch(Exception ex){disable("Research event rejected: "+ex.getClass().getSimpleName());}
 }
 public void disable(String reason){problem=reason;closing=true;}
 public void close(){closing=true;}
 public boolean await(long ms)throws InterruptedException{worker.join(ms);return done;}
 private void work(){
  try{open();checkpoint("ACTIVE");while(!closing||!queue.isEmpty()){
   String line=queue.poll(250,TimeUnit.MILLISECONDS);if(line!=null){queuedBytes.addAndGet(-2L*line.length());JSONObject row=new JSONObject(line);enrich(row);try{timeline.accept(row);}catch(RuntimeException ignored){/* Optional view cannot stop the raw research writer. */}String saved=row.toString();out.write(saved);out.newLine();bytes+=saved.getBytes("UTF-8").length+1;records++;}
   if(System.nanoTime()-lastSync>=5000000000L){if(dir.getUsableSpace()<64L*1024*1024)throw new IOException("64 MiB reserve reached");checkpoint("ACTIVE");}
   if(stream.getChannel().position()>2*1024*1024){checkpoint("ACTIVE");out.close();chunk++;open();}
  }endedWall=System.currentTimeMillis();checkpoint(problem.isEmpty()?"CLOSED":"RESEARCH_INCOMPLETE");
  }catch(Exception ex){problem=ex.getClass().getSimpleName()+": "+ex.getMessage();try{checkpoint("RESEARCH_INCOMPLETE");}catch(Exception ignored){/* Disk failure may also prevent recording its own failure. */}}
  finally{try{if(out!=null)out.close();}catch(IOException ignored){}done=true;closing=true;current.compareAndSet(this,null);WRITING.remove(dir.getAbsolutePath());Session.endDirectoryMutation(sessionDir);}
 }
 private void open()throws IOException{stream=new FileOutputStream(new File(dir,String.format(Locale.ROOT,"events-%06d.jsonl",chunk)),true);out=new BufferedWriter(new OutputStreamWriter(stream,"UTF-8"),32768);}
 private void enrich(JSONObject row)throws Exception{
  row.put("research_event_number",records+1);
  if(row.optString("event_type").equals("research_ecg")){JSONObject d=row.optJSONObject("diagnostics");if(d!=null){JSONArray a=d.optJSONArray("raw_counts");if(a!=null&&a.length()<=6000){int[] raw=new int[a.length()];for(int i=0;i<raw.length;i++)raw[i]=a.getInt(i);float[] shown=DisplayBaseline.render(raw,null,false);JSONArray values=new JSONArray();for(float v:shown)values.put(v);d.put("display_counts",values).put("display_scope","Offline-style block-local display-only projection; actual foreground render windows logged separately").put("filter_version",DisplayBaseline.ALGORITHM);}}}if(row.has("connection_id")&&!row.optString("connection_id").isEmpty())lastConnection=row.optString("connection_id");else{row.put("connection_id",lastConnection);row.put("connection_id_source","Latest observed raw-journal connection; use monotonic boundaries for alignment");}
  long mono=row.optLong("monotonic_ns");if(mono>0){if(firstMono==0||mono<firstMono)firstMono=mono;lastMono=Math.max(lastMono,mono);}
  String uuid=row.optString("uuid",""),service=row.optString("service_uuid",""),type=row.optString("event_type");
  if(type.equals("disconnected"))disconnects++;
  if(type.equals("read_result")&&row.optInt("status",-1)==0){String hex=row.optString("value_hex");String v=new String(unhex(hex),"UTF-8").trim();if(uuid.startsWith("00002a25"))serial=v;if(uuid.startsWith("00002a26"))firmware=v;if(uuid.startsWith("00002a24"))model=v;}
  if(row.optString("service_uuid").isEmpty()||row.optString("service_uuid").equals("null"))row.put("service_uuid",JSONObject.NULL);row.put("payload_hex",row.optString("value_hex"));row.put("core_serial",serial);row.put("firmware",firmware);row.put("model",model);row.put("research_schema",1);
  if(!uuid.isEmpty()&&!uuid.equals("null")){
   String key=service+"/"+uuid;JSONObject ch=channels.get(key);if(ch==null){ch=new JSONObject();ch.put("channel_id",channel(uuid));ch.put("service_uuid",service);ch.put("uuid",uuid);ch.put("properties",JSONObject.NULL);ch.put("packets",0);channels.put(key,ch);}
   if(type.equals("gatt_structure"))ch.put("properties",row.opt("status"));
   row.put("channel_id",ch.optString("channel_id"));row.put("properties",ch.opt("properties"));
   if(type.equals("notification")||type.equals("read_result")){
    long n=ch.optLong("packets")+1;ch.put("packets",n);if(!ch.has("first_ns"))ch.put("first_ns",mono);ch.put("last_ns",mono);ch.put("last_hex",row.optString("value_hex"));ch.put("last_length",row.optInt("payload_length"));
    String generation=row.optString("connection_id")+"/"+key;long index=indices.containsKey(generation)?indices.get(generation)+1:1;indices.put(generation,index);row.put("notification_sequence_index",index);
    if(indices.size()>512){indices.clear();row.put("index_reset_reason","Bounded generation map");}
   }
  }
 }
 public static String channel(String uuid){String u=uuid.toLowerCase(Locale.ROOT);if(u.equals(ECG))return "ECG_REFERENCE";if(u.equals("4a24ebc1-bacc-4a44-b21b-5e22a9d192a2"))return "MOTION_RAW_01";if(u.equals("5031c367-ab91-497e-a0de-4cb33d9c1836"))return "SLOW_RAW_01";if(u.equals("14d93de6-5af8-4fd4-adde-02e8954106d2"))return "CONTROL_RAW_01";return "CHANNEL_"+u.replace("-","");}
 public static byte[] unhex(String h)throws IOException{if(h.length()%2!=0||h.length()>131072)throw new IOException("Malformed hex");byte[] b=new byte[h.length()/2];for(int i=0;i<b.length;i++){int a=Character.digit(h.charAt(i*2),16),c=Character.digit(h.charAt(i*2+1),16);if(a<0||c<0)throw new IOException("Malformed hex");b[i]=(byte)(a*16+c);}return b;}
 private void checkpoint(String state)throws Exception{
  if(out!=null){out.flush();stream.getFD().sync();}lastSync=System.nanoTime();JSONObject m=new JSONObject();m.put("format","QCORE_SENSOR_RESEARCH_V1");m.put("schema_version",1);m.put("app_version",BuildProfile.VERSION);m.put("session_id",session);m.put("core_serial",serial);m.put("firmware",firmware);m.put("model",model);m.put("state",state);m.put("started_wall_ms",startedWall);m.put("ended_wall_ms",endedWall);m.put("first_monotonic_ns",firstMono);m.put("last_monotonic_ns",lastMono);m.put("records",records);m.put("bytes",bytes);m.put("chunks",chunk+1);m.put("disconnects",disconnects);m.put("dropped_events",dropped.get());m.put("error",problem);m.put("ecg_reference_session",session);m.put("raw_ecg_included",true);m.put("raw_scope","Complete received notification/read payloads; optional queue loss is explicit; primary events.jsonl remains authoritative");m.put("new_ble_operations",0);m.put("time_basis","Host elapsedRealtimeNanos and wall arrival; raw callbacks preserved, nominal derived ECG alignment is not a device sample clock");m.put("channels",new JSONArray(channels.values()));int observed=0;for(JSONObject c:channels.values())if(c.optLong("packets")>0)observed++;m.put("observed_channels",observed);
  manifestSnapshot=m.toString();atomic(new File(dir,"manifest.json"),m.toString(2));summary=state+" · "+observed+" observed / "+channels.size()+" discovered channels · "+records+" research records · "+bytes+" bytes";
 }
 static void atomic(File f,String text)throws IOException{File tmp=new File(f.getPath()+".tmp");try(FileOutputStream s=new FileOutputStream(tmp)){s.write(text.getBytes("UTF-8"));s.getFD().sync();}if(!tmp.renameTo(f))throw new IOException("Cannot commit research manifest");}
 /** Explicit export only. A live source is rejected by caller; interrupted chunks retained verbatim. */
 public static File export(File dir,File cache)throws IOException{
  if(WRITING.contains(dir.getAbsolutePath()))throw new IOException("Research writer still active; stop research only or retry after finalization");
  if(!new File(dir,"manifest.json").isFile())throw new IOException("No research manifest");
  File result=new File(cache,"sensor-research-"+dir.getName()+"-"+UUID.randomUUID().toString().substring(0,8)+".zip"),partial=new File(result.getPath()+".partial");File[] files=dir.listFiles();if(files==null)throw new IOException("Unavailable directory");Arrays.sort(files);
  try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(partial)))){byte[] b=new byte[65536];for(File f:files){if(!f.getName().matches("manifest.json|events-[0-9]{6}.jsonl"))continue;zip.putNextEntry(new ZipEntry(f.getName()));try(InputStream in=new FileInputStream(f)){int n;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new IOException("Export cancelled");zip.write(b,0,n);}}zip.closeEntry();}ResearchByteExport.write(zip,files,cache);}
  if(!partial.renameTo(result))throw new IOException("Cannot finalize research export");return result;
 }
}
