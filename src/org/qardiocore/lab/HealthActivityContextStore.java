package org.qardiocore.lab;
import java.io.*;import org.json.*;

/** One bounded, app-private activity-context snapshot for explicit later time correlation. */
public final class HealthActivityContextStore {
 private static final String FILE="health-activity-context.json";
 private static final int MAX_BYTES=256*1024;
 private final File directory,file;
 public HealthActivityContextStore(File filesDir){directory=filesDir;file=new File(filesDir,FILE);}
 public synchronized void save(HealthActivityContextReader.Result result)throws Exception{
  if(result==null||result.steps.size()>HealthActivityContextReader.MAX_STEP_BUCKETS||result.exercises.size()>HealthActivityContextReader.MAX_EXERCISES)throw new IllegalArgumentException("Context snapshot exceeds supported bounds");
  JSONObject root=new JSONObject().put("schema_version",1).put("saved_wall_ms",System.currentTimeMillis()).put("start_ms",result.startMs).put("end_ms",result.endMs).put("status",result.status).put("truncated",result.truncated);JSONArray steps=new JSONArray();for(HealthActivityContextReader.StepBucket b:result.steps){JSONArray origins=new JSONArray();for(String source:b.origins)origins.put(source);steps.put(new JSONObject().put("start_ms",b.startMs).put("end_ms",b.endMs).put("count",b.count).put("data_origins",origins));}JSONArray exercises=new JSONArray();for(HealthActivityContextReader.Exercise e:result.exercises)exercises.put(new JSONObject().put("record_id",e.id).put("data_origin",e.origin).put("start_ms",e.startMs).put("end_ms",e.endMs).put("exercise_type_raw",e.rawType).put("activity_context",e.context));root.put("steps_24h_aggregates",steps).put("exercise_intervals",exercises).put("provenance","HEALTH_CONNECT_USER_READ_NO_ECG_NO_SLEEP_NO_CLINICAL_CLASSIFICATION");byte[] bytes=root.toString().getBytes("UTF-8");if(bytes.length>MAX_BYTES)throw new IOException("Health activity snapshot exceeds local size limit");if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Cannot create private activity-context directory");File tmp=new File(directory,FILE+".tmp");try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);out.getFD().sync();}if(!tmp.renameTo(file)){tmp.delete();throw new IOException("Cannot atomically replace local activity-context snapshot");}
 }
 public synchronized String contextAt(long timestampMs){try{JSONObject root=read();if(timestampMs<root.getLong("start_ms")||timestampMs>=root.getLong("end_ms"))return "Unknown";JSONArray rows=root.getJSONArray("exercise_intervals");for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(row.getLong("start_ms")<=timestampMs&&timestampMs<row.getLong("end_ms"))return "Active";}return "Unknown";}catch(Exception unavailable){return "Unknown";}}
 public synchronized JSONObject snapshot()throws Exception{return read();}
 public synchronized boolean clear(){File tmp=new File(directory,FILE+".tmp");boolean ok=true;if(tmp.exists())ok=tmp.delete();if(file.exists())ok=file.delete()&&ok;return ok;}
 private JSONObject read()throws Exception{if(!file.isFile()||file.length()>MAX_BYTES)throw new IOException("No bounded activity-context snapshot");try(FileInputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>MAX_BYTES)throw new IOException("Snapshot exceeds limit");out.write(b,0,n);}JSONObject root=new JSONObject(new String(out.toByteArray(),"UTF-8"));if(root.optInt("schema_version")!=1)throw new IOException("Unsupported context snapshot version");return root;}}
}
