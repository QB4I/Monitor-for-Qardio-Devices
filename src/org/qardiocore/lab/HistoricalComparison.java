package org.qardiocore.lab;
import java.io.*;import java.util.*;import org.json.*;
/** One-pass, provenance-deduplicated comparison. Comparable observations are not medical conclusions. */
public final class HistoricalComparison {
 public static final String VERSION="eligible-history-2";private static final int LIMIT=100000;
 public static JSONObject compare(HealthTimeline current,Iterable<HealthTimeline> history,String field)throws Exception{
  JSONObject out=new JSONObject().put("algorithm_version",VERSION).put("current_lineage",current.lineage.json()).put("field",field).put("medical_conclusion",false);
  String unit=units(current.data),context=current.data.optString("context","UNKNOWN"),firmware=current.data.optString("firmware","UNKNOWN");double value=current.data.optDouble(field,Double.NaN);
  if(!current.lineage.eligible()||!finite(value)||unit.isEmpty()||context.equalsIgnoreCase("UNKNOWN"))return out.put("status","NO_ELIGIBLE_CURRENT_METRIC");
  ArrayList<Double> a7=new ArrayList<>(),a30=new ArrayList<>(),a90=new ArrayList<>();HashMap<String,Observation> seen=new HashMap<>();JSONObject excluded=new JSONObject();int observed=0;
  for(HealthTimeline row:history){if(++observed>LIMIT)throw new IOException("Comparison observation bound100000; narrow selected device/range");MetricLineage a=current.lineage,b=row.lineage;String reason=null;
   if(!b.eligible())reason="UNVALIDATED_OR_BAD_QUALITY";else if(!a.deviceId.equals(b.deviceId))reason="OTHER_DEVICE";else if(a.sessionId.equals(b.sessionId))reason="CURRENT_SESSION";else if(row.kind!=current.kind)reason="OTHER_METRIC_KIND";else if(!a.algorithmId.equals(b.algorithmId)||!a.algorithmVersion.equals(b.algorithmVersion))reason="OTHER_ALGORITHM";else if(!unit.equals(units(row.data)))reason="OTHER_OR_UNKNOWN_UNITS";else if(!context.equals(row.data.optString("context","UNKNOWN")))reason="OTHER_CONTEXT";else if(!firmware.equals(row.data.optString("firmware","UNKNOWN")))reason="OTHER_FIRMWARE";else if(b.endMs>a.startMs)reason="OVERLAPPING_OR_FUTURE";else if(!finite(row.data.optDouble(field,Double.NaN)))reason="INVALID_VALUE";
   String key=b.sessionId+":"+b.startMs+":"+b.endMs+":"+b.algorithmId+":"+b.algorithmVersion+":"+row.kind+":"+field;
   if(reason==null&&seen.containsKey(key)){Observation prior=seen.get(key);if(prior.value!=row.data.getDouble(field)){prior.conflict=true;reason="CONFLICTING_ORIGIN";}else reason="DUPLICATE_ORIGIN";}
   if(reason!=null){excluded.put(reason,excluded.optInt(reason)+1);continue;}
   seen.put(key,new Observation(row.data.getDouble(field),b.endMs,b.sessionId));
  }
  Observation previous=null;Set<String> sessions7=new HashSet<>(),sessions30=new HashSet<>(),sessions90=new HashSet<>();for(Observation obs:seen.values()){if(obs.conflict)continue;if(previous==null||obs.end>previous.end)previous=obs;long age=current.lineage.startMs-obs.end;if(age<=90L*86400000L){a90.add(obs.value);sessions90.add(obs.session);}if(age<=30L*86400000L){a30.add(obs.value);sessions30.add(obs.session);}if(age<=7L*86400000L){a7.add(obs.value);sessions7.add(obs.session);}}
  out.put("status","COMPARISON_COMPLETE").put("current",value).put("units",unit).put("context",context).put("firmware",firmware).put("excluded",excluded).put("observations_examined",observed);
  out.put("previous",summary(previous==null?Collections.<Double>emptyList():Collections.singletonList(previous.value),value,previous==null?0:1));out.put("7_day",summary(a7,value,sessions7.size()));out.put("30_day",summary(a30,value,sessions30.size()));out.put("90_day",summary(a90,value,sessions90.size()));return out;
 }
 private static final class Observation {final double value;final long end;final String session;boolean conflict;Observation(double v,long e,String s){value=v;end=e;session=s;}}
 private static JSONObject summary(List<Double> values,double current,int sessions)throws Exception{ArrayList<Double> sorted=new ArrayList<>(values);Collections.sort(sorted);int n=sorted.size();JSONObject o=new JSONObject().put("n",n).put("status",n==0?"INSUFFICIENT_EVIDENCE":"ELIGIBLE_COMPARISON").put("distinct_sessions",sessions).put("confidence",sessions<3?"INSUFFICIENT":sessions<7?"LOW":"OBSERVATIONAL");if(n>0){double median=n%2==1?sorted.get(n/2):sorted.get(n/2-1)/2+sorted.get(n/2)/2;o.put("median",median).put("difference",current-median);}return o;}
 private static String units(JSONObject d){return d.optString("units",d.optString("unit","")).trim();}private static boolean finite(double v){return !Double.isNaN(v)&&!Double.isInfinite(v);}private HistoricalComparison(){}
}
