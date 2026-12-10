package org.qardiocore.lab;
import java.io.*;import java.security.*;import java.util.*;import org.json.*;
/** Additive local battery learning; old observations and raw recordings are never deleted by reset. */
public final class BatteryHealth {
 private static final long MAX_STATE=8L*1024*1024,MAX_FACT=65536;
 public static double percentPerHour(int first,int last,long elapsedMs){if(first<0||first>100||last<0||last>100||first-last<3||elapsedMs<1800000)return Double.NaN;return (first-last)*3600000.0/elapsedMs;}
 public static synchronized void save(File files,String session,String serial,Integer first,Integer last,long firstMs,long lastMs,int disconnects,boolean increasedDuringObservation)throws Exception{
  if(serial==null||serial.isEmpty()||first==null||last==null)return;legacySessionId(session);File dir=new File(files,"battery-health");mkdir(dir);
  JSONObject o=new JSONObject().put("session_id",session).put("serial",serial).put("first_percent",first).put("last_percent",last).put("first_wall_ms",firstMs).put("last_wall_ms",lastMs).put("disconnects",disconnects).put("charging_or_non_decreasing",last>=first||increasedDuringObservation).put("increase_observed",increasedDuringObservation);double rate=increasedDuringObservation?Double.NaN:percentPerHour(first,last,lastMs-firstMs);o.put("percent_per_hour",Double.isNaN(rate)?JSONObject.NULL:rate).put("interpretation","Legacy observed wall-span slope; not continuous runtime, comparable degradation or physical capacity");
  File fact=new File(dir,session+".json");if(!fact.exists())atomic(fact,o.toString());
  // A fallback session without accepted ECG remains unqualified, but its old history stays visible.
  JSONObject original=read(fact,MAX_FACT);JSONObject state=load(files,serial);merge(state,legacy(original,sha(fact)),false);persist(files,serial,state);
 }
 public static synchronized void saveDetailed(File files,JSONObject supplied)throws Exception{
  JSONObject fact=new JSONObject(supplied.toString());validate(fact);String serial=fact.getString("serial"),session=fact.getString("session_id");File dir=deviceDir(files,serial);mkdir(dir);JSONObject state=load(files,serial);
  if(fact.getLong("started_wall_ms")<=state.optLong("reset_cutoff_wall_ms",0))return;
  File archive=new File(new File(dir,"facts"),session+".json");fact.remove("fact_sha256");String canonical=canonical(fact);String hash=hash(canonical.getBytes("UTF-8"));
  if(archive.isFile()){
   JSONObject stored=read(archive,MAX_FACT);if(!hash.equals(stored.optString("fact_sha256")))throw new IOException("Conflicting battery session summary preserved for review");
   // Successful old commits are idempotent. Pending commits are repaired by load before this check.
   return;
  }
  fact.put("fact_sha256",hash);atomic(new File(dir,"pending.json"),fact.toString());repair(dir,state);persist(files,serial,state);
 }
 public static synchronized JSONObject snapshot(File files,String serial,long nowWallMs)throws Exception{
  JSONObject state=load(files,serial);JSONObject result=BatteryLearningModel.summarize(state.getJSONArray("observations"),serial,nowWallMs);result.put("generation",state.getString("generation")).put("reset_cutoff_wall_ms",state.optLong("reset_cutoff_wall_ms",0)).put("retained_compact_facts",state.getJSONArray("observations").length()).put("retained_fact_limit",BatteryLearningModel.MAX_FACTS).put("older_compact_facts_retained_separately",state.optLong("older_compact_facts",0)).put("longest_continuous_observed_hours",Math.max(result.optDouble("longest_continuous_observed_hours",0),state.optDouble("longest_continuous_ever_hours",0)));return result;
 }
 public static synchronized void reset(File files,String serial,long nowWallMs)throws Exception{
  if(nowWallMs<=0)throw new IllegalArgumentException("Reset requires wall timestamp");File dir=deviceDir(files,serial);mkdir(dir);JSONObject prior=load(files,serial);JSONObject fresh=empty(serial);fresh.put("reset_cutoff_wall_ms",nowWallMs).put("legacy_import_complete",true).put("previous_generation",prior.getString("generation")).put("reset_scope","DERIVED_BATTERY_LEARNING_ONLY_RAW_AND_OLD_OBSERVATIONS_RETAINED");atomic(new File(dir,"state.json"),fresh.toString());
 }
 public static String describe(File files,String serial,Integer current)throws Exception{
  JSONObject o=snapshot(files,serial,System.currentTimeMillis());StringBuilder out=new StringBuilder("Battery learning is local to this Core. No physical capacity is measured.\n");out.append("Observed sessions: ").append(o.optInt("observations")).append("; comparable sessions: ").append(o.optInt("comparable_sessions")).append("\nConfidence: ").append(copyConfidence(o.optString("confidence"))).append("\n");
  if(!o.isNull("selected_firmware"))out.append("Compared firmware: ").append(o.optString("selected_firmware")).append("; context: ").append(o.optString("selected_context")).append("; battery channel: ").append(o.optString("rate_source_channel","UNKNOWN")).append("\n");out.append(String.format(Locale.US,"Longest continuous observed recording: %.1f h\n",o.optDouble("longest_continuous_observed_hours",0)));
  if(!o.isNull("typical_observed_usable_runtime_hours"))out.append(String.format(Locale.US,"Typical observed usable runtime: %.1f h (%d observed spans from at least95%% to at most10%%)\n",o.getDouble("typical_observed_usable_runtime_hours"),o.optInt("usable_runtime_sessions")));
  if(!o.isNull("median_percent_per_hour")){double rate=o.getDouble("median_percent_per_hour");out.append(String.format(Locale.US,"Comparable median drain: %.1f percentage points/h\nFull-range extrapolation: %.1f h (not an observed full-charge runtime or physical capacity)\n",rate,o.getDouble("full_range_extrapolation_hours")));}
  else out.append("Battery baseline is still being learned. Need clean discharge observations with known firmware and recording load, at least30 minutes and three percentage points.\n");
  JSONObject t=o.getJSONObject("degradation_trend");if(t.optString("status").equals("OBSERVATIONAL_COMPARABLE_TREND"))out.append(String.format(Locale.US,"Earlier median drain: %.1f; recent median drain: %.1f percentage points/h\nObserved runtime extrapolation trend: %+.0f%% (%d earlier, %d recent comparable sessions). This is not true battery capacity.\n",t.getDouble("baseline_median_percent_per_hour"),t.getDouble("recent_median_percent_per_hour"),t.getDouble("full_range_extrapolation_change_percent"),t.optInt("baseline_sessions"),t.optInt("recent_sessions")));
  else out.append("Observed runtime trend: insufficient comparable history.\n");
  if(o.optInt("legacy_observations")>0)out.append("Earlier battery observations remain available; their wall spans do not prove continuous recording or comparable degradation.\n");if(!o.optBoolean("activity_context_known"))out.append("Activity mix is not qualified; confidence is limited.\n");out.append("Percentage estimates can change with load, firmware, environment and the device percentage mapping. No mAh or causal hardware-fault claim.");return out.toString();
 }
 private static String copyConfidence(String v){return v.equals("HIGH_CONFIDENCE")?"High observational confidence":v.equals("MEDIUM_CONFIDENCE")?"Medium observational confidence":v.equals("LOW_CONFIDENCE")?"Low":"Still learning";}
 private static JSONObject load(File files,String serial)throws Exception{
  File dir=deviceDir(files,serial);mkdir(dir);File file=new File(dir,"state.json");JSONObject state=file.isFile()?read(file,MAX_STATE):empty(serial);if(state.optInt("schema_version")!=1||!serial.equals(state.optString("serial")))throw new IOException("Unsupported or mismatched battery learning profile");repair(dir,state);
  if(!state.optBoolean("legacy_import_complete")){
   File[] old=new File(files,"battery-health").listFiles((d,n)->n.endsWith(".json"));if(old!=null)for(File f:old)try{JSONObject q=read(f,MAX_FACT);if(serial.equals(q.optString("serial")))merge(state,legacy(q,sha(f)),false);}catch(Exception invalid){state.put("legacy_unreadable_count",state.optInt("legacy_unreadable_count")+1);}
   state.put("legacy_import_complete",true);atomic(file,state.toString());
  }return state;
 }
 private static JSONObject empty(String serial)throws Exception{return new JSONObject().put("schema_version",1).put("model_version",BatteryLearningModel.VERSION).put("serial",serial).put("generation",UUID.randomUUID().toString()).put("reset_cutoff_wall_ms",0L).put("legacy_import_complete",false).put("observations",new JSONArray()).put("older_compact_facts",0).put("longest_continuous_ever_hours",0);}
 private static void repair(File dir,JSONObject state)throws Exception{
  File pending=new File(dir,"pending.json");if(!pending.isFile())return;JSONObject fact=read(pending,MAX_FACT);validate(fact);if(!state.getString("serial").equals(fact.getString("serial")))throw new IOException("Pending battery identity mismatch");
  File archive=new File(new File(dir,"facts"),fact.getString("session_id")+".json");mkdir(archive.getParentFile());if(archive.isFile()){if(!fact.getString("fact_sha256").equals(read(archive,MAX_FACT).optString("fact_sha256")))throw new IOException("Conflicting pending battery fact");}else atomic(archive,fact.toString());
  if(fact.optLong("started_wall_ms")>state.optLong("reset_cutoff_wall_ms",0))merge(state,fact,true);atomic(new File(dir,"state.json"),state.toString());if(!pending.delete())throw new IOException("Battery pending commit cleanup failed; retry remains idempotent");
 }
 private static void merge(JSONObject state,JSONObject fact,boolean detailed)throws Exception{
  String id=fact.optString("session_id");if(id.isEmpty()||fact.optLong("started_wall_ms")<=state.optLong("reset_cutoff_wall_ms",0))return;JSONArray old=state.optJSONArray("observations");ArrayList<JSONObject> rows=new ArrayList<>();boolean found=false;
  if(old!=null)for(int i=0;i<old.length();i++){JSONObject q=old.optJSONObject(i);if(q==null)continue;if(id.equals(q.optString("session_id"))){found=true;if(detailed&&q.optBoolean("legacy_observation"))rows.add(fact);else rows.add(q);}else rows.add(q);}
  if(!found)rows.add(fact);Collections.sort(rows,(a,b)->{int c=Long.compare(a.optLong("started_wall_ms"),b.optLong("started_wall_ms"));return c!=0?c:a.optString("session_id").compareTo(b.optString("session_id"));});
  while(rows.size()>BatteryLearningModel.MAX_FACTS){JSONObject removed=rows.remove(0);state.put("older_compact_facts",state.optLong("older_compact_facts")+1);state.put("longest_continuous_ever_hours",Math.max(state.optDouble("longest_continuous_ever_hours",0),removed.optDouble("longest_continuous_recording_hours",0)));}
  JSONArray result=new JSONArray();for(JSONObject q:rows)result.put(q);state.put("observations",result);
 }
 private static JSONObject legacy(JSONObject old,String sourceHash)throws Exception{
  String session=old.optString("session_id"),serial=old.optString("serial");legacySessionId(session);long first=old.optLong("first_wall_ms"),last=old.optLong("last_wall_ms");double hours=Math.max(0,last-first)/3600000.0;return new JSONObject().put("session_id",session).put("serial",serial).put("schema_version",1).put("model_version",BatteryLearningModel.VERSION).put("legacy_observation",true).put("source_type","LEGACY_0_8_2_UNQUALIFIED").put("source_hash",sourceHash).put("started_wall_ms",first).put("ended_wall_ms",last).put("legacy_wall_span_hours",hours).put("first_percent",old.opt("first_percent")).put("last_percent",old.opt("last_percent")).put("eligibility","LEGACY_NO_CONTINUITY_OR_PROFILE").put("degradation_eligible",false).put("eligible_percent_per_hour",JSONObject.NULL).put("continuous_runtime_known",false).put("longest_continuous_recording_hours",0);
 }
 private static void persist(File files,String serial,JSONObject state)throws Exception{atomic(new File(deviceDir(files,serial),"state.json"),state.toString());}
 private static File deviceDir(File files,String serial)throws Exception{if(serial==null||serial.trim().isEmpty()||serial.length()>128)throw new IllegalArgumentException("Stable battery device identity required");return new File(new File(new File(files,"learning-v1"),"battery"),hash(serial.getBytes("UTF-8")));}
 private static void validate(JSONObject fact)throws Exception{
  sessionId(fact.optString("session_id"));String serial=fact.optString("serial");if(serial.isEmpty()||serial.length()>128||fact.optInt("schema_version")!=1||!BatteryLearningModel.VERSION.equals(fact.optString("model_version"))||fact.optLong("started_wall_ms")<=0||fact.optLong("ended_wall_ms")<=0)throw new IOException("Unsupported battery summary");if(fact.toString().getBytes("UTF-8").length>MAX_FACT)throw new IOException("Battery summary exceeds compact bound");if(fact.has("fact_sha256")){JSONObject clean=new JSONObject(fact.toString());String expected=clean.getString("fact_sha256");clean.remove("fact_sha256");if(!expected.equals(hash(canonical(clean).getBytes("UTF-8"))))throw new IOException("Battery summary integrity mismatch");}
 }
 private static void legacySessionId(String s){if(s==null||!s.matches("[A-Za-z0-9_-]{1,128}"))throw new IllegalArgumentException("Invalid legacy battery session identity");}
 private static void sessionId(String s){if(s==null||!s.matches("[0-9a-fA-F-]{36}"))throw new IllegalArgumentException("Invalid battery session identity");}
 private static void mkdir(File dir)throws IOException{if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Battery learning directory unavailable");}
 private static JSONObject read(File file,long limit)throws Exception{if(file.length()>limit)throw new IOException("Battery model exceeds bounded size");try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;long size=0;while((n=in.read(b))!=-1){size+=n;if(size>limit)throw new IOException("Battery model size bound");out.write(b,0,n);}return new JSONObject(new String(out.toByteArray(),"UTF-8"));}}
 private static void atomic(File file,String value)throws Exception{mkdir(file.getParentFile());File tmp=new File(file.getParentFile(),file.getName()+".tmp");try(FileOutputStream out=new FileOutputStream(tmp)){out.write(value.getBytes("UTF-8"));out.getFD().sync();}if(!tmp.renameTo(file))throw new IOException("Cannot commit battery learning cache");}
 private static String canonical(Object value)throws Exception{if(value==null||value==JSONObject.NULL)return "null";if(value instanceof JSONObject){JSONObject o=(JSONObject)value;ArrayList<String> keys=new ArrayList<>();Iterator<String> i=o.keys();while(i.hasNext())keys.add(i.next());Collections.sort(keys);StringBuilder s=new StringBuilder("{");for(String k:keys){if(s.length()>1)s.append(',');s.append(JSONObject.quote(k)).append(':').append(canonical(o.get(k)));}return s.append('}').toString();}if(value instanceof JSONArray){JSONArray a=(JSONArray)value;StringBuilder s=new StringBuilder("[");for(int i=0;i<a.length();i++){if(i>0)s.append(',');s.append(canonical(a.get(i)));}return s.append(']').toString();}if(value instanceof Number||value instanceof Boolean)return value.toString();return JSONObject.quote(value.toString());}
 private static String hash(byte[] bytes)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] h=d.digest(bytes);StringBuilder out=new StringBuilder();for(byte b:h)out.append(String.format(Locale.US,"%02x",b&255));return out.toString();}
 private static String sha(File file)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}StringBuilder out=new StringBuilder();for(byte b:d.digest())out.append(String.format(Locale.US,"%02x",b&255));return out.toString();}
 private BatteryHealth(){}
}
