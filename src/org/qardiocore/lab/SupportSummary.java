package org.qardiocore.lab;
import org.json.*;import java.util.*;
/** Strict minimal support allowlist. Unknown/nested data cannot become default attachments. */
public final class SupportSummary {
 private static final Set<String> TEXT=new HashSet<>(Arrays.asList("app_name","app_version","build_channel","phone_model","recording_state","connection_state"));
 private static final Set<String> COUNTS=new HashSet<>(Arrays.asList("android_api","accepted_samples","reconnect_attempts","disconnects","battery_percent"));
 public static JSONObject create(Map<String,?> facts)throws Exception{JSONObject out=new JSONObject().put("schema_version",1).put("summary_kind","MINIMAL_LOCAL_SUPPORT").put("raw_ecg_included",false).put("device_identifiers_included",false).put("sensor_payloads_included",false).put("notes_included",false);for(Map.Entry<String,?> field:facts.entrySet()){String k=field.getKey();Object v=field.getValue();if(TEXT.contains(k)&&v instanceof String){String s=(String)v;s=s.replaceAll("(?i)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}","[identifier]").replaceAll("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}","[identifier]").replaceAll("[0-9]{7,}","[identifier]").replaceAll("[\\r\\n\\t]"," ");out.put(k,s.substring(0,Math.min(160,s.length())));}else if(COUNTS.contains(k)){if(v instanceof Number){double value=((Number)v).doubleValue();long count=((Number)v).longValue();out.put(k,!Double.isNaN(value)&&!Double.isInfinite(value)&&value==count&&count>=0&&( !k.equals("battery_percent")||count<=100)?count:JSONObject.NULL);}else out.put(k,JSONObject.NULL);}}return out;}
 private SupportSummary(){}
}
