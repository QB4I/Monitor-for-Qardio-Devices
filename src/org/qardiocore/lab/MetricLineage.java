package org.qardiocore.lab;
import org.json.*;
/** Shared portable provenance. Clinical eligibility is explicit and fails closed. */
public final class MetricLineage {
 public final String deviceId,sessionId,algorithmId,algorithmVersion,inputQuality,confidence,sourceType; public final long startMs,endMs;public final boolean validated;
 public MetricLineage(String device,String session,long start,long end,String algorithm,String version,String quality,String confidence,String source,boolean validated){if(device==null||device.isEmpty()||session==null||session.isEmpty()||start<0||end<=start||algorithm==null||algorithm.isEmpty()||version==null||version.isEmpty()||quality==null||quality.isEmpty()||confidence==null||confidence.isEmpty()||source==null||source.isEmpty()||device.length()>512||session.length()>512||algorithm.length()>128||version.length()>64||quality.length()>64||confidence.length()>128||source.length()>64)throw new IllegalArgumentException("Incomplete metric lineage");deviceId=device;sessionId=session;startMs=start;endMs=end;algorithmId=algorithm;algorithmVersion=version;inputQuality=quality;this.confidence=confidence;sourceType=source;this.validated=validated;}
 public boolean eligible(){return validated&&"GOOD".equals(inputQuality)&&"REAL_DEVICE".equals(sourceType);}
 public JSONObject json(){JSONObject o=new JSONObject();Session.put(o,"device_id",deviceId);Session.put(o,"session_id",sessionId);Session.put(o,"start_wall_ms",startMs);Session.put(o,"end_wall_ms",endMs);Session.put(o,"algorithm_id",algorithmId);Session.put(o,"algorithm_version",algorithmVersion);Session.put(o,"input_quality",inputQuality);Session.put(o,"confidence",confidence);Session.put(o,"source_type",sourceType);Session.put(o,"reference_validated",validated);return o;}
}
