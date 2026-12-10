package org.qardiocore.lab;
import org.json.*;import java.util.*;
/** Passive SIG 0x2A35/0x2A36 format reader; not evidence every Arm generation uses it. */
public final class StandardBloodPressure {
 public static final String MEASUREMENT="00002a35-0000-1000-8000-00805f9b34fb",CUFF="00002a36-0000-1000-8000-00805f9b34fb";
 private static int u16(byte[]b,int i){return(b[i]&255)|((b[i+1]&255)<<8);}
 public static Double sfloat(int raw){int m=raw&4095;if(m>=2046&&m<=2050)return null;int exponent=(raw>>12)&15;if(exponent>=8)exponent-=16;if(m>=2048)m-=4096;return m*Math.pow(10,exponent);}
 public static JSONObject decode(String characteristic,byte[] bytes)throws Exception{if(bytes==null)throw new IllegalArgumentException("null payload");boolean cuff=CUFF.equalsIgnoreCase(characteristic);if(!cuff&&!MEASUREMENT.equalsIgnoreCase(characteristic))throw new IllegalArgumentException("Unsupported BP characteristic");if(bytes.length<7)throw new IllegalArgumentException("Truncated BP compound value");byte[] b=bytes.clone();int flags=b[0]&255,required=7+((flags&2)!=0?7:0)+((flags&4)!=0?2:0)+((flags&8)!=0?1:0)+((flags&16)!=0?2:0);if(b.length<required)throw new IllegalArgumentException("Truncated BP optional fields");JSONObject o=new JSONObject().put("schema_version",1).put("parser_id","sig-bp-passive-1").put("raw_hex",Protocol.hex(b)).put("flags",flags).put("unit",(flags&1)==0?"mmHg":"kPa").put("physical_validation",false).put("unknown_flag_bits",flags&224);
 if(cuff){o.put("current_cuff_pressure",nullable(sfloat(u16(b,1))));o.put("unused_compound_words_raw",new JSONArray(Arrays.asList(u16(b,3),u16(b,5))));}else{o.put("systolic",nullable(sfloat(u16(b,1))));o.put("diastolic",nullable(sfloat(u16(b,3))));o.put("map",nullable(sfloat(u16(b,5))));}int i=7;
 if((flags&2)!=0){o.put("device_timestamp_fields",new JSONObject().put("year",u16(b,i)).put("month",b[i+2]&255).put("day",b[i+3]&255).put("hour",b[i+4]&255).put("minute",b[i+5]&255).put("second",b[i+6]&255).put("timezone","UNSPECIFIED"));i+=7;}
 if((flags&4)!=0){o.put("pulse_bpm",nullable(sfloat(u16(b,i))));i+=2;}if((flags&8)!=0)o.put("user_id",b[i++]&255);
 if((flags&16)!=0){int status=u16(b,i);i+=2;o.put("device_measurement_status",status).put("body_movement_detected",(status&1)!=0).put("cuff_too_loose",(status&2)!=0).put("irregular_pulse_detected",(status&4)!=0).put("pulse_range_code",(status>>3)&3).put("improper_measurement_position",(status&32)!=0).put("unknown_status_bits",status&65472);}o.put("extra_bytes_hex",Protocol.hex(Arrays.copyOfRange(b,i,b.length)));return o;
 }
 private static Object nullable(Double d){return d==null?JSONObject.NULL:d;}
 private StandardBloodPressure(){}
}
