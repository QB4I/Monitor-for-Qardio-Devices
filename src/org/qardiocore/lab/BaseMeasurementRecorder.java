package org.qardiocore.lab;
import java.io.*;import org.json.*;import java.security.*;
/** B200 facts use the existing typed store and preserve its first source-ID record. */
public final class BaseMeasurementRecorder {
 public static JSONObject record(BaseWire.Reading reading,String serial,String model,String firmware,int battery,String session,int profileId,boolean guest,boolean offline,long wall)throws Exception {
  if(reading.id.isEmpty())throw new IOException("B200 result lacks persistent identity");
  byte[] digest=MessageDigest.getInstance("SHA-256").digest(reading.reported.toString().getBytes("UTF-8"));StringBuilder hash=new StringBuilder();for(byte v:digest)hash.append(String.format(java.util.Locale.ROOT,"%02x",v&255));
  return new JSONObject().put("kind","WEIGHT").put("device_identity",serial).put("source_event_id",reading.id).put("source_session",session).put("source_hash",hash.toString()).put("timestamp_ms",reading.time>0?reading.time:wall).put("timestamp_basis",reading.time>0?"DEVICE_RESULT_ID":"HOST_ARRIVAL").put("provenance","B200_LOCAL_BLE_PROTOCOL_REFERENCE_PENDING_OWNER_ACCEPTANCE").put("units_qualification","WEIGHT_KG_IMPEDANCE_OHM_DEVICE_REPORTED; COMPOSITION_SEMANTICS_QUALIFIED").put("attribution_status",guest?"GUEST_UNASSIGNED":"CURRENT_LOCAL_PROFILE").put("profile_id",guest?JSONObject.NULL:profileId).put("model",model).put("firmware",firmware).put("source_weight_unit","kg").put("offline_result",offline).put("battery_percent",battery).put("values",reading.values);
 }
 public static ConsumerMeasurementStore.Outcome save(ConsumerMeasurementStore store,JSONObject record)throws Exception{if(store.findSource("WEIGHT",record.getString("device_identity"),record.getString("source_event_id"))!=null)return ConsumerMeasurementStore.Outcome.DUPLICATE;return store.put(record);}
 private BaseMeasurementRecorder(){}
}
