package org.qardiocore.lab;

import java.io.*;
import java.nio.channels.FileLock;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Additive local typed facts. Never reads or rewrites Core recording files. */
public final class ConsumerMeasurementStore {
 public enum Outcome { ADDED, DUPLICATE, CONFLICT }
 private static final Object LOCK=new Object();
 private static final int MAX_EVENT=262144, MAX_LIST=200;
 private final File root;
 public ConsumerMeasurementStore(File filesDir){root=new File(filesDir,"typed_measurements_v1");}
 public File directory(){return root;}
 private static final class PreparedEvent {final String id,content;final byte[] bytes;PreparedEvent(String id,String content,byte[] bytes){this.id=id;this.content=content;this.bytes=bytes;}}
 public Outcome put(JSONObject original)throws Exception {return publish(prepare(original));}
 private PreparedEvent prepare(JSONObject original)throws Exception {
  JSONObject e=new JSONObject(original.toString());
  String kind=required(e,"kind");
  if(!Arrays.asList("BLOOD_PRESSURE","WEIGHT","TEMPERATURE","ACTIVITY").contains(kind))throw new IOException("Unsupported typed kind");
  for(String k:new String[]{"device_identity","source_event_id","source_session","source_hash","provenance","units_qualification"})required(e,k);
  if(e.getLong("timestamp_ms")<=0||!(e.get("values") instanceof JSONObject))throw new IOException("Invalid typed facts");
  e.remove("event_id");e.remove("content_hash");e.put("schema_version",1);
  String id=hash((kind+"\n"+e.getString("device_identity").length()+":"+e.getString("device_identity")+"\n"+e.getString("source_event_id")).getBytes("UTF-8"));
  JSONObject semantic=new JSONObject(e.toString());
  // Re-observation time is not a new device measurement. Preserve first arrival in stored event.
  if("HOST_ARRIVAL".equals(e.optString("timestamp_basis"))){semantic.remove("timestamp_ms");semantic.remove("source_session");semantic.remove("source_hash");}
  normalizeObservationOnlyTemperatureFields(semantic);
  String content=hash(canonical(semantic).getBytes("UTF-8"));
  e.put("event_id",id).put("content_hash",content);
  byte[] bytes=e.toString().getBytes("UTF-8");if(bytes.length>MAX_EVENT)throw new IOException("Typed event too large");
  return new PreparedEvent(id,content,bytes);
 }
 private Outcome publish(PreparedEvent prepared)throws Exception {
  String id=prepared.id,content=prepared.content;byte[] bytes=prepared.bytes;
  synchronized(LOCK){if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot create typed store");
   try(RandomAccessFile lock=new RandomAccessFile(new File(root,".lock"),"rw");FileLock held=lock.getChannel().lock()){
    File target=new File(root,id+".json");
    if(target.exists()){JSONObject old=read(target);if(!validStoredHash(old))throw new IOException("Existing typed event integrity mismatch");return content.equals(semanticHash(old,true))?Outcome.DUPLICATE:Outcome.CONFLICT;}
    File archived=new File(new File(root,"archived-identities"),id+".json");
    if(archived.exists()){JSONObject prior=read(archived);if(!id.equals(prior.optString("event_id"))||!prior.optString("semantic_hash").matches("[0-9a-f]{64}"))throw new IOException("Archived measurement identity is invalid");return content.equals(prior.getString("semantic_hash"))?Outcome.DUPLICATE:Outcome.CONFLICT;}
    File tmp=new File(root,id+"."+UUID.randomUUID()+".partial");
    try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);out.getFD().sync();}if(!tmp.renameTo(target))throw new IOException("Cannot publish typed event");}finally{if(tmp.exists())tmp.delete();}
    return Outcome.ADDED;
   }
  }
 }
 /** Read a complete immutable fact for explicit archival; never treats invalid files as empty. */
 public JSONObject readVerified(String eventId)throws Exception{
  if(eventId==null||!eventId.matches("[0-9a-f]{64}"))throw new IOException("Invalid measurement identity");
  synchronized(LOCK){File file=new File(root,eventId+".json");
   if(!file.isFile()||!file.getCanonicalFile().equals(file.getAbsoluteFile()))throw new IOException("Measurement file is unavailable or linked");
   JSONObject value=read(file);if(!eventId.equals(value.optString("event_id"))||value.optInt("schema_version")!=1||!validStoredHash(value))throw new IOException("Measurement integrity mismatch");
   return value;
  }
 }
 /** Retain only dedupe identity, not health values, before verified archival removes a fact. */
 void preserveArchivedIdentity(String eventId,String expectedFileHash)throws Exception{
  synchronized(LOCK){
   if(!expectedFileHash.matches("[0-9a-f]{64}"))throw new IOException("Missing archived measurement hash");
   try(RandomAccessFile lock=new RandomAccessFile(new File(root,".lock"),"rw");FileLock held=lock.getChannel().lock()){
    JSONObject event=readVerified(eventId);File source=new File(root,eventId+".json");
    if(!fileHash(source).equals(expectedFileHash))throw new IOException("Measurement changed after verification");
    File folder=new File(root,"archived-identities");
    if(folder.exists()&&(!folder.isDirectory()||!folder.getCanonicalFile().equals(folder.getAbsoluteFile())))throw new IOException("Invalid archived identity directory");
    if(!folder.isDirectory()&&!folder.mkdir())throw new IOException("Cannot retain measurement identity");
    File target=new File(folder,eventId+".json"),temp=new File(folder,eventId+".partial");
    if(target.exists()){JSONObject prior=read(target);if(!eventId.equals(prior.optString("event_id"))||!semanticHash(event,true).equals(prior.optString("semantic_hash")))throw new IOException("Archived measurement identity conflict");return;}
    JSONObject receipt=new JSONObject().put("event_id",eventId).put("semantic_hash",semanticHash(event,true));
    if("BLOOD_PRESSURE".equals(event.optString("kind")))receipt.put("arm_replay_hash",armReplayHash(event.getJSONObject("values")));
    try{try(FileOutputStream out=new FileOutputStream(temp)){out.write(receipt.toString().getBytes("UTF-8"));out.getFD().sync();}if(!temp.renameTo(target))throw new IOException("Could not retain measurement dedupe identity");}finally{if(temp.exists())temp.delete();}
   }
  }
 }
 /** Validate the retained replay identity against a fully verified archived fact after a crash. */
 void verifyArchivedIdentity(String eventId,JSONObject archivedEvent)throws Exception{
  if(eventId==null||!eventId.matches("[0-9a-f]{64}")||archivedEvent==null)throw new IOException("Invalid archived measurement identity");
  synchronized(LOCK){
   if(!eventId.equals(archivedEvent.optString("event_id"))||!validStoredHash(archivedEvent))throw new IOException("Archived measurement integrity mismatch");
   File folder=new File(root.getCanonicalFile(),"archived-identities"),file=new File(folder,eventId+".json");
   if(!folder.getCanonicalFile().equals(folder.getAbsoluteFile())||!file.isFile()||!file.getCanonicalFile().equals(file.getAbsoluteFile()))throw new IOException("Archived identity receipt is unavailable");
   JSONObject receipt=read(file);
   if(!eventId.equals(receipt.optString("event_id"))||!semanticHash(archivedEvent,true).equals(receipt.optString("semantic_hash")))throw new IOException("Archived identity receipt differs from the verified measurement");
   if("BLOOD_PRESSURE".equals(archivedEvent.optString("kind"))&&!armReplayHash(archivedEvent.getJSONObject("values")).equals(receipt.optString("arm_replay_hash")))throw new IOException("Archived Arm replay identity mismatch");
  }
 }
 /** Serialize verified removal with readers and replay writers; retain the dedupe receipt. */
 void removeArchivedSource(String eventId,String expectedFileHash)throws Exception{
  synchronized(LOCK){
   try(RandomAccessFile lock=new RandomAccessFile(new File(root,".lock"),"rw");FileLock held=lock.getChannel().lock()){
    JSONObject original=readVerified(eventId);File source=new File(root,eventId+".json");
    File identity=new File(new File(root,"archived-identities"),eventId+".json");
    if(!identity.isFile()||!identity.getCanonicalFile().equals(identity.getAbsoluteFile()))throw new IOException("Archived measurement identity is missing");
    JSONObject receipt=read(identity);
    if(!eventId.equals(receipt.optString("event_id"))||!semanticHash(original,true).equals(receipt.optString("semantic_hash"))||!fileHash(source).equals(expectedFileHash))throw new IOException("Measurement no longer matches the verified archive");
    if(!source.delete())throw new IOException("Could not remove archived measurement");
   }
  }
 }
 /** Source-ID lookup reuses the existing event identity; no old record migration or rewrite. */
 public JSONObject findSource(String kind,String device,String source)throws Exception {
  String id=hash((kind+"\n"+device.length()+":"+device+"\n"+source).getBytes("UTF-8"));
  synchronized(LOCK){File f=new File(root,id+".json");return f.isFile()?read(f):null;}
 }
 public interface Visitor {void accept(JSONObject event)throws Exception;}
 /** Streams validated compact facts; caller must run off the UI thread. */
 public void visit(Visitor visitor)throws Exception {
  File[] files=root.listFiles();if(files==null)return;
  for(File f:files){if(!f.getName().matches("[0-9a-f]{64}\\.json"))continue;JSONObject e;
   try{e=read(f);if(!f.getName().equals(e.getString("event_id")+".json")||e.getInt("schema_version")!=1)continue;if(!validStoredHash(e))continue;}catch(Exception invalid){continue;}visitor.accept(e);
  }
 }
 public List<JSONObject> list(int requested)throws Exception {
  int limit=Math.max(0,Math.min(MAX_LIST,requested));if(limit==0)return new ArrayList<>();
  Comparator<JSONObject> order=(a,b)->{int c=Long.compare(a.optLong("timestamp_ms"),b.optLong("timestamp_ms"));return c!=0?c:a.optString("event_id").compareTo(b.optString("event_id"));};
  PriorityQueue<JSONObject> q=new PriorityQueue<>(limit,order);visit(e->{q.add(e);if(q.size()>limit)q.poll();});ArrayList<JSONObject> result=new ArrayList<>(q);Collections.sort(result,(a,b)->order.compare(b,a));return result;
 }
 public List<JSONObject> listForSession(String logicalSessionId,int requested)throws Exception {return listForSession("TEMPERATURE",logicalSessionId,requested);}
 public List<JSONObject> listForSession(String kind,String logicalSessionId,int requested)throws Exception {
  if(!Arrays.asList("TEMPERATURE","BLOOD_PRESSURE","WEIGHT").contains(kind))throw new IllegalArgumentException("Unsupported measurement kind");
  if(logicalSessionId==null||logicalSessionId.trim().isEmpty())throw new IllegalArgumentException("Logical session id required");
  int limit=Math.max(0,Math.min(MAX_LIST,requested));if(limit==0)return new ArrayList<>();
  Comparator<JSONObject> order=(a,b)->{int c=Long.compare(a.optLong("timestamp_ms"),b.optLong("timestamp_ms"));return c!=0?c:a.optString("event_id").compareTo(b.optString("event_id"));};
  PriorityQueue<JSONObject> q=new PriorityQueue<>(limit,order);
  visit(e->{if(kind.equals(e.optString("kind"))&&logicalSessionId.equals(e.optString("logical_session_id",e.optString("source_session")))){q.add(e);if(q.size()>limit)q.poll();}});
  ArrayList<JSONObject> result=new ArrayList<>(q);Collections.sort(result,(a,b)->order.compare(b,a));return result;
 }
 private static String armReplayHash(JSONObject values)throws Exception{
  StringBuilder signature=new StringBuilder();
  for(String key:new String[]{"raw_hex","systolic","diastolic","map","pulse","device_status_raw"}){String value=String.valueOf(values.opt(key));signature.append(value.length()).append(':').append(value).append('\n');}
  return hash(signature.toString().getBytes("UTF-8"));
 }
 private Outcome archivedArmOutcome(String device,String source,JSONObject terminal)throws Exception{
  String id=hash(("BLOOD_PRESSURE\n"+device.length()+":"+device+"\n"+source).getBytes("UTF-8"));
  synchronized(LOCK){File file=new File(new File(root,"archived-identities"),id+".json");if(!file.exists())return null;
   JSONObject receipt=read(file);if(!id.equals(receipt.optString("event_id")))throw new IOException("Archived Arm identity is invalid");
   return armReplayHash(terminal).equals(receipt.optString("arm_replay_hash"))?Outcome.DUPLICATE:Outcome.CONFLICT;
  }
 }
 public List<Outcome> ingestArmSession(File dir)throws Exception {
  JSONObject meta=read(new File(dir,"metadata.json"));
  if(!meta.optBoolean("completed")||!meta.has("ended_ms")||!"ARM_REAL".equals(meta.optString("source_type")))throw new IOException("Requires finalized real Arm journal");
  String serial=required(meta,"serial"),family=required(meta,"family"),session=required(meta,"session_id");
  File source=new File(dir,"measurements.jsonl");String sha=fileHash(source);
  if(!sha.equalsIgnoreCase(required(meta,"measurements_sha256")))throw new IOException("Arm measurement hash mismatch");
  if(source.length()>16*1024*1024)throw new IOException("Arm journal exceeds bounded import size");
  List<Outcome> out=new ArrayList<>();
  if(!"WORN".equals(meta.optString("measurement_context"))||!"MEASUREMENT_COMPLETED".equals(meta.optString("result"))||!meta.optBoolean("explicit_start_requested"))return out;
  JSONObject terminal=null;String signature=null;
  try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(source),"UTF-8"))){String line;while((line=in.readLine())!=null){if(line.trim().isEmpty())continue;if(line.length()>MAX_EVENT)throw new IOException("Arm fact too large");JSONObject m=new JSONObject(line);
   if(!m.optBoolean("last_reading_original_flag"))continue;
   if(m.optBoolean("original_error_path")||!"DECODED_STATIC_PROFILE_NOT_DEVICE_VALIDATED".equals(m.optString("status")))return out;
   JSONObject comparable=new JSONObject();for(String k:new String[]{"systolic","diastolic","map","pulse","device_status_raw","flags","units","raw_hex"})comparable.put(k,m.opt(k));
   String next=canonical(comparable);if(signature!=null&&!signature.equals(next))return out;signature=next;if(terminal==null)terminal=m;
  }}
  if(terminal!=null){synchronized(LOCK){JSONObject e=new JSONObject().put("kind","BLOOD_PRESSURE").put("device_identity",family+":"+serial).put("source_event_id",meta.optString("attempt_id",session+":terminal")).put("source_session",session).put("logical_session_id",meta.optString("logical_session_id",session)).put("connection_generation",meta.optInt("connection_generation",0)).put("source_hash",sha).put("timestamp_ms",terminal.optLong("timestamp_ms",terminal.optLong("wall_ms",meta.getLong("ended_ms")))).put("timestamp_basis","HOST_JOURNAL").put("provenance","FINALIZED_ARM_SESSION_JOURNAL_WORN_EXPLICIT_ATTEMPT").put("units_qualification","ORIGINAL_APP_INTEGER_BP_UNITS_NOT_PHYSICALLY_VERIFIED").put("family",family).put("serial",serial).put("firmware",meta.opt("firmware")).put("values",terminal);JSONObject prior=findSource("BLOOD_PRESSURE",family+":"+serial,e.getString("source_event_id"));if(prior!=null){JSONObject oldValues=prior.getJSONObject("values");boolean same=true;for(String k:new String[]{"raw_hex","systolic","diastolic","map","pulse","device_status_raw"})if(!String.valueOf(oldValues.opt(k)).equals(String.valueOf(terminal.opt(k))))same=false;out.add(same?Outcome.DUPLICATE:Outcome.CONFLICT);}else {Outcome archived=archivedArmOutcome(family+":"+serial,e.getString("source_event_id"),terminal);out.add(archived==null?put(e):archived);}}}return out;
 }

 public Outcome ingestBaseCandidate(BaseMeasurementCandidate c,String session,String sourceHash,boolean referenceVerified)throws Exception {
  JSONObject values=new JSONObject(new String(c.originalUtf8(),"UTF-8"));
  return put(new JSONObject().put("kind","WEIGHT").put("device_identity",c.deviceIdentity()).put("source_event_id",c.measurementId()).put("source_session",session).put("source_hash",sourceHash).put("timestamp_ms",c.hostArrivalEpochMs()).put("timestamp_basis","HOST_ARRIVAL").put("provenance","BASE_CANDIDATE_STATIC_CONSUMER_PARSER").put("units_qualification",referenceVerified?"USER_CONFIRMED_SINGLE_DISPLAY_MATCH_NOT_PHYSICAL_CALIBRATION":"REFERENCE_PENDING_STATIC_KG_INFERENCE").put("source_weight_unit",c.sourceWeightUnit()).put("device_timestamp_status",c.deviceTimestampStatus()).put("attribution_status",c.attributionStatus()).put("values",values));
 }
 /** Validate original legacy hashes before normalizing observation context for replay comparison. */
 private static boolean validStoredHash(JSONObject event)throws Exception {
  String stored=event.optString("content_hash","");
  return stored.equals(semanticHash(event,false))||stored.equals(semanticHash(event,true));
 }
 private static String semanticHash(JSONObject event,boolean normalize)throws Exception {
  JSONObject semantic=new JSONObject(event.toString());semantic.remove("event_id");semantic.remove("content_hash");
  if("HOST_ARRIVAL".equals(event.optString("timestamp_basis"))){semantic.remove("timestamp_ms");semantic.remove("source_session");semantic.remove("source_hash");}
  if(normalize)normalizeObservationOnlyTemperatureFields(semantic);
  return hash(canonical(semantic).getBytes("UTF-8"));
 }
 private static void normalizeObservationOnlyTemperatureFields(JSONObject semantic){if(!"TEMPERATURE".equals(semantic.optString("kind")))return;semantic.remove("logical_session_id");semantic.remove("duplicate_status");semantic.remove("observation_id");semantic.remove("host_callback_monotonic_ns");semantic.remove("core_context");} private static String required(JSONObject e,String key)throws Exception{if(e.isNull(key)||!e.has(key)||!(e.get(key) instanceof String)||e.getString(key).trim().isEmpty())throw new IOException("Missing "+key);return e.getString(key);}
 private static JSONObject read(File f)throws Exception {if(f.length()>MAX_EVENT)throw new IOException("Oversized typed metadata");ByteArrayOutputStream b=new ByteArrayOutputStream();try(InputStream in=new FileInputStream(f)){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(b.size()+n>MAX_EVENT)throw new IOException("Oversized metadata");b.write(buf,0,n);}}return new JSONObject(new String(b.toByteArray(),"UTF-8"));}
 private static String canonical(Object o)throws Exception{if(o instanceof JSONObject){JSONObject j=(JSONObject)o;ArrayList<String> keys=new ArrayList<>();Iterator<String> it=j.keys();while(it.hasNext())keys.add(it.next());Collections.sort(keys);StringBuilder s=new StringBuilder("{");for(String k:keys)s.append(JSONObject.quote(k)).append(':').append(canonical(j.get(k))).append(',');return s.append('}').toString();}if(o instanceof JSONArray){StringBuilder s=new StringBuilder("[");JSONArray a=(JSONArray)o;for(int i=0;i<a.length();i++)s.append(canonical(a.get(i))).append(',');return s.append(']').toString();}String one=new JSONArray().put(o).toString();return one.substring(1,one.length()-1);}
 private static String hash(byte[] bytes)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");return hex(md.digest(bytes));}
 private static String fileHash(File f)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}return hex(md.digest());}
 private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.US,"%02x",v&255));return s.toString();}
}
