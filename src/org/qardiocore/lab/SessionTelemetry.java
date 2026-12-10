package org.qardiocore.lab;
import org.json.*;
/** Bounded descriptive summaries. Contact is aggregate raw state; thermal byte has no Celsius conversion. */
public final class SessionTelemetry {
 public static final String VERSION="session-telemetry-1";private long rn,cn,tn;private double rsum,tsum;private int rmin=127,rmax=-128,tmin=255,tmax=0;private final long[] rssi=new long[9],contact=new long[256];
 public void rssi(int n){if(n>0||n< -127)return;rn++;rsum+=n;rmin=Math.min(rmin,n);rmax=Math.max(rmax,n);rssi[Math.max(0,Math.min(8,(-n)/15))]++;}
 public void contact(int n){if(n<0||n>255)return;cn++;contact[n]++;}
 public void thermal(int n){if(n<0||n>255)return;tn++;tsum+=n;tmin=Math.min(tmin,n);tmax=Math.max(tmax,n);}
 private static void put(JSONObject o,String k,Object v){try{o.put(k,v==null?JSONObject.NULL:v);}catch(Exception e){throw new IllegalArgumentException(e);}}
 public JSONObject snapshot(String bodyContext){JSONObject o=new JSONObject();put(o,"algorithm_version",VERSION);put(o,"rssi_count",rn);put(o,"rssi_min",rn>0?rmin:null);put(o,"rssi_max",rn>0?rmax:null);put(o,"rssi_mean",rn>0?rsum/rn:null);JSONObject bins=new JSONObject();for(int i=0;i<rssi.length;i++)put(bins,"negative_dbm_"+(i*15)+"_to_"+(i==8?127:i*15+14),rssi[i]);put(o,"rssi_distribution_json",bins.toString());put(o,"contact_count",cn);JSONObject states=new JSONObject();for(int i=0;i<contact.length;i++)if(contact[i]>0)put(states,Integer.toString(i),contact[i]);put(o,"contact_distribution_json",states.toString());put(o,"thermal_count",tn);put(o,"thermal_raw_min",tn>0?tmin:null);put(o,"thermal_raw_max",tn>0?tmax:null);put(o,"thermal_raw_mean",tn>0?tsum/tn:null);put(o,"body_context",bodyContext==null?"UNKNOWN":bodyContext);JSONObject semantics=new JSONObject();put(semantics,"thermal_unit","UNASSIGNED_RAW_U8");put(semantics,"temperature_celsius",null);put(semantics,"contact_state","AGGREGATE_RAW_NOT_PER_ELECTRODE");put(semantics,"body_context_source","USER_PROVIDED_OR_UNKNOWN");put(o,"payload_json",semantics.toString());return o;}
}
