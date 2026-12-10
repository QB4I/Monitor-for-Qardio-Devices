package org.qardiocore.lab;
import org.json.*;import java.security.MessageDigest;
/** Typed fact construction shared by the live transport and host regression tests. */
public final class ThermometerMeasurement {
 public static JSONObject record(ThermometerPacket t,String address,String session,long event,long wall)throws Exception{
  JSONObject values=new JSONObject().put("temperature",t.value).put("unit",t.unit).put("device_timestamp",t.deviceTime).put("device_timestamp_status","UNVERIFIED_DEVICE_CLOCK").put("freshness_status","UNKNOWN_DEVICE_MAY_REPLAY_STORED_RESULT").put("measurement_mode","UNRESOLVED_DEVICE_TYPE_RETAINED").put("temperature_type",t.type==null?JSONObject.NULL:t.type).put("raw_hex",ThermometerPacket.hex(t.original));
  String duplicateStatus="AMBIGUOUS_NO_DEVICE_EVENT_ID_PRESERVED";
  return new JSONObject().put("kind","TEMPERATURE").put("device_identity","TD1261:"+address).put("source_event_id",t.dedupeKey(session,event)).put("source_session",session).put("logical_session_id",session).put("observation_id",session+":"+event).put("duplicate_status",duplicateStatus).put("source_hash",ThermometerPacket.hex(MessageDigest.getInstance("SHA-256").digest(t.original))).put("timestamp_ms",wall).put("timestamp_basis","HOST_ARRIVAL").put("provenance","REAL_HEALTH_THERMOMETER_INDICATION").put("units_qualification","DEVICE_REPORTED_TEMPERATURE_NOT_PHYSICALLY_CALIBRATED").put("values",values);
 }
 private ThermometerMeasurement(){}
}
