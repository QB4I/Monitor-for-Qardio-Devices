package org.qardiocore.lab;
import java.util.*;
import org.json.*;

/** Bounded optional projection; the raw journal remains authoritative. */
public final class ResearchTimeline {
 private static final int RAW_LIMIT=256, DERIVED_LIMIT=64, POINTS=600, ECG_POINTS=6000, MARKERS=256, SELECTED=8, OUTPUT_POINTS=1000;
 private final LinkedHashMap<String,Trace> traces=new LinkedHashMap<>();
 private final ArrayDeque<JSONObject> markers=new ArrayDeque<>();
 private int rawCount,ecgRawCount,derivedCount; private long omittedRaw,omittedDerived,omittedBytes; private JSONObject thermalMetadata=new JSONObject(),qualityMetadata=new JSONObject();
 private static final class Point {final double v;final long wall,mono;final boolean gap;Point(double v,long w,long m,boolean g){this.v=v;wall=w;mono=m;gap=g;}}
 private static final class Trace {
  final String key;final ArrayDeque<Point> points=new ArrayDeque<>();double value,previous,min,max;long count,lastMono,changedMono,firstMono;
  Trace(String key){this.key=key;}
 }
 public synchronized void numeric(String key,double value,long wall,long mono){add(key,value,wall,mono,false);}
 private void add(String key,double value,long wall,long mono,boolean raw){add(key,value,wall,mono,raw,false);}
 private void add(String key,double value,long wall,long mono,boolean raw,boolean gap){
  if(key==null||key.length()==0||Double.isNaN(value)||Double.isInfinite(value))return;
  Trace t=traces.get(key);if(t==null){boolean ecg=false;if(raw?rawCount>=RAW_LIMIT:derivedCount>=DERIVED_LIMIT){if(raw)omittedRaw++;else omittedDerived++;return;}t=new Trace(key);traces.put(key,t);if(raw){rawCount++;if(ecg)ecgRawCount++;}else derivedCount++;}
  if(t.count==0){t.min=t.max=t.previous=value;t.firstMono=t.changedMono=mono;}else{t.previous=t.value;if(value!=t.value)t.changedMono=mono;t.min=Math.min(t.min,value);t.max=Math.max(t.max,value);}
  t.value=value;t.count++;t.lastMono=mono;t.points.addLast(new Point(value,wall,mono,gap));int cap=key.startsWith("ECG/")?ECG_POINTS:POINTS;while(t.points.size()>cap)t.points.removeFirst();
 }
 public synchronized void marker(JSONObject event){if(event==null)return;try{markers.addLast(new JSONObject(event.toString()));while(markers.size()>MARKERS)markers.removeFirst();}catch(JSONException ignored){}}
 private static void arrays(ResearchTimeline self,JSONObject d,String field,String key,long wall,long end,double step){JSONArray a=d.optJSONArray(field);if(a==null)return;int from=Math.max(0,a.length()-ECG_POINTS);for(int i=from;i<a.length();i++){Object n=a.opt(i);if(n instanceof Number){long offset=(long)((a.length()-1-i)*step*1000000d);self.add(key,((Number)n).doubleValue(),wall-offset/1000000L,end-offset,false,i==from&&d.optBoolean("break_before",false));}}}
 public synchronized void accept(JSONObject e){
  if(e==null)return;String type=e.optString("event_type");long wall=e.optLong("wall_ms"),mono=e.optLong("monotonic_ns");if(type.equals("research_marker")){marker(e);return;}JSONObject d=e.optJSONObject("diagnostics");
  if(d!=null){
   if(type.equals("research_channels")){Iterator<String> it=d.keys();while(it.hasNext()){String k=it.next();Object v=d.opt(k);if(v instanceof Number)add("Derived/"+k,((Number)v).doubleValue(),wall,mono,false);}return;}
   if(type.equals("research_ecg")||type.equals("display_trace_window")){long end=d.optLong(type.equals("display_trace_window")?"source_preview_ns":"source_monotonic_ns",mono);double step=d.optDouble("nominal_sample_interval_ms",5);if(Double.isNaN(step)||Double.isInfinite(step)||step<=0||step>1000)step=5;String prefix=type.equals("display_trace_window")?"ECG/foreground_":"ECG/block_projection_";arrays(this,d,"raw_counts",prefix+"raw_counts",wall,end,step);arrays(this,d,"display_counts",prefix+"display_counts",wall,end,step);JSONArray raw=d.optJSONArray("raw_counts"),display=d.optJSONArray("display_counts");if(raw!=null&&display!=null&&raw.length()==display.length()){try{JSONArray baseline=new JSONArray();for(int i=0;i<raw.length();i++)baseline.put(raw.optDouble(i)-display.optDouble(i));JSONObject projection=new JSONObject().put("baseline",baseline).put("break_before",d.optBoolean("break_before"));arrays(this,projection,"baseline",prefix+"baseline_counts",wall,end,step);}catch(JSONException ignored){}}return;}
   if(type.equals("beat_analysis_window")){String quality=d.optString("quality","");int ordinal=quality.equalsIgnoreCase("Poor")?0:quality.equalsIgnoreCase("Fair")?1:quality.equalsIgnoreCase("Good")?2:-1;if(ordinal>=0)add("Signal quality/ordinal",ordinal,wall,mono,false);try{qualityMetadata=new JSONObject().put("quality",d.optString("quality","UNKNOWN")).put("reason",d.optString("reason","")).put("host_monotonic_ns",mono).put("qualification","experimental quality label; separate from contact");}catch(JSONException ignored){}for(String k:new String[]{"estimated_hr_bpm","contact_value"}){Object v=d.opt(k);if(v instanceof Number)add("Beat/"+k,((Number)v).doubleValue(),wall,mono,false);}for(String k:new String[]{"rr_ms","peak_raw_counts"}){JSONArray a=d.optJSONArray(k);if(a!=null&&a.length()>0){Object v=a.opt(a.length()-1);if(v instanceof Number)add("Beat/"+k,((Number)v).doubleValue(),wall,mono,false);}}return;}
   if(type.equals("temperature_reference")){JSONObject v=d.optJSONObject("values");if(v!=null){Object n=v.opt("temperature");if(n instanceof Number){String unit=v.optString("unit","unknown");add("Temperature/device_reported_"+unit,((Number)n).doubleValue(),wall,mono,false);try{marker(new JSONObject().put("event_type","temperature_reference").put("wall_ms",wall).put("monotonic_ns",mono).put("diagnostics",new JSONObject().put("label","TD1261 "+n+" "+unit)));}catch(JSONException ignored){}}}return;}
   if(type.equals("thermal_observation")){for(String k:new String[]{"raw_uint8","uncorrected_experimental_c","user_offset_c","corrected_experimental_c"}){Object n=d.opt(k);if(n instanceof Number)add("Thermal/"+k,((Number)n).doubleValue(),d.optLong("host_wall_ms",wall),d.optLong("host_monotonic_ns",mono),false);}try{thermalMetadata=new JSONObject().put("serial",d.opt("serial")).put("calibration_version",d.opt("calibration_version")).put("qualification","experimental; no freshness or display eligibility inferred");}catch(JSONException ignored){}return;}
   if(type.equals("research_sensor_observations")){JSONArray rows=d.optJSONArray("rows");if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;long rowWall=row.optLong("host_wall_ms",wall),rowMono=row.optLong("host_monotonic_ns",mono);Object contact=row.opt("raw_contact_byte");if(contact instanceof Number)add("Contact/raw_value",((Number)contact).doubleValue(),rowWall,rowMono,false);JSONArray xyz=row.optJSONArray("raw_xyz");if(xyz!=null)for(int j=0;j<Math.min(3,xyz.length());j++){Object n=xyz.opt(j);if(n instanceof Number)add("ACC/"+new String[]{"X","Y","Z"}[j],((Number)n).doubleValue(),rowWall,rowMono,false);}Object mag=row.opt("raw_magnitude_counts");if(mag instanceof Number)add("ACC/magnitude",((Number)mag).doubleValue(),rowWall,rowMono,false);}return;}
  }
  if(!type.equals("notification")&&!type.equals("read_result"))return;
  if(e.optString("uuid").equalsIgnoreCase("3ec5fa1f-c015-4979-9c11-503527be3f76"))return; // ECG is available as decoded counts and remains complete in the raw archive.
  String hex=e.optString("value_hex"),prefix=e.optString("service_uuid")+"/"+e.optString("uuid")+"/byte";int length=hex.length()/2;if(length>256)omittedBytes+=length-256;for(int i=0;i<Math.min(length,256);i++){int h=Character.digit(hex.charAt(i*2),16),l=Character.digit(hex.charAt(i*2+1),16);if(h<0||l<0)break;add(prefix+i,(h<<4)|l,wall,mono,true);}
 }
 private static JSONObject point(Point p)throws JSONException{return new JSONObject().put("value",p.v).put("wall_ms",p.wall).put("monotonic_ns",p.mono).put("break_before",p.gap);}
 private static JSONArray decimate(ArrayDeque<Point> points)throws JSONException{
  ArrayList<Point> p=new ArrayList<>(points);JSONArray out=new JSONArray();if(p.size()<=OUTPUT_POINTS){for(Point x:p)out.put(point(x));return out;}
  int buckets=OUTPUT_POINTS/2;for(int b=0;b<buckets;b++){int from=b*p.size()/buckets,to=(b+1)*p.size()/buckets,mi=from,ma=from;boolean gap=false;for(int i=from;i<to;i++){gap|=p.get(i).gap;if(p.get(i).v<p.get(mi).v)mi=i;if(p.get(i).v>p.get(ma).v)ma=i;}JSONObject first=point(p.get(Math.min(mi,ma)));if(gap)first.put("break_before",true);out.put(first);if(mi!=ma){JSONObject second=point(p.get(Math.max(mi,ma)));if(gap)second.put("break_before",true);out.put(second);}}return out;
 }
 public synchronized JSONObject snapshot(){return snapshot(Collections.<String>emptySet());}
 public synchronized JSONObject snapshot(Collection<String> selected){
  HashSet<String> keys=new HashSet<>();if(selected!=null)for(String k:selected){if(keys.size()>=SELECTED)break;keys.add(k);}
  JSONObject result=new JSONObject();JSONArray channels=new JSONArray(),marks=new JSONArray();try{for(Trace t:traces.values()){JSONObject c=new JSONObject().put("key",t.key).put("value",t.value).put("previous",t.previous).put("delta",t.value-t.previous).put("min",t.min).put("max",t.max).put("count",t.count).put("last_monotonic_ns",t.lastMono).put("changed_monotonic_ns",t.changedMono).put("frequency_hz",t.count>1&&t.lastMono>t.firstMono?(t.count-1)*1e9/(t.lastMono-t.firstMono):JSONObject.NULL);if(keys.contains(t.key))c.put("points",decimate(t.points));channels.put(c);}for(JSONObject m:markers)marks.put(new JSONObject(m.toString()));result.put("channels",channels).put("markers",marks).put("omitted_raw",omittedRaw).put("omitted_derived",omittedDerived).put("omitted_bytes",omittedBytes).put("selected_limit",SELECTED).put("thermal_metadata",new JSONObject(thermalMetadata.toString())).put("signal_quality",new JSONObject(qualityMetadata.toString()));}catch(JSONException ignored){}return result;
 }
}
