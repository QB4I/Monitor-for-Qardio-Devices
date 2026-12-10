package org.qardiocore.lab;
import org.json.*;
import java.util.*;
/** Exploratory projection of SLOW byte zero; no contact, freshness or display eligibility implied. */
public final class CoreThermalObservation {
 private CoreThermalObservation(){}
 public static JSONObject observation(String serial,String firmware,int rawbyte0,int offsetTenths,long wall,long mono)throws JSONException {
  if(rawbyte0<0||rawbyte0>255)throw new IllegalArgumentException("raw byte outside uint8");
  boolean identified=serial!=null&&serial.matches("[0-9]{8}");
  if(offsetTenths< -50||offsetTenths>50)throw new IllegalArgumentException("offset outside supported range");
  double uncorrected=ExperimentalTemperature.OFFSET+ExperimentalTemperature.SLOPE*rawbyte0;
  return new JSONObject().put("source_uuid","5031c367-ab91-497e-a0de-4cb33d9c1836").put("source_byte_index",0).put("raw_uint8",rawbyte0)
   .put("serial",identified?serial:JSONObject.NULL).put("firmware",firmware==null?JSONObject.NULL:firmware)
   .put("host_wall_ms",wall).put("host_monotonic_ns",mono).put("calibration_version",ExperimentalTemperature.VERSION)
   .put("uncorrected_experimental_c",uncorrected).put("user_offset_c",identified?offsetTenths/10.0:JSONObject.NULL)
   .put("corrected_experimental_c",identified?uncorrected+offsetTenths/10.0:JSONObject.NULL)
   .put("physical_calibration_validated",false).put("display_eligible",false)
   .put("qualification","EXPLORATORY_PROXY_NOT_PHYSICALLY_VALIDATED_NOT_DISPLAY_ELIGIBLE");
 }
 /** Export only supported settings, never unrelated preferences. */
 public static JSONObject correctionSnapshot(Map<String,?> preferences,long wall,long mono)throws JSONException {
  JSONObject corrections=new JSONObject();
  ArrayList<String> keys=new ArrayList<>(preferences.keySet());Collections.sort(keys);
  for(String key:keys){if(!key.matches("temperature_correction_[0-9]{8}"))continue;Object value=preferences.get(key);if(!(value instanceof Integer))continue;int offset=(Integer)value;if(offset< -50||offset>50)continue;corrections.put(key.substring("temperature_correction_".length()),offset/10.0);}
  return new JSONObject().put("schema_version",1).put("snapshot_wall_ms",wall).put("snapshot_monotonic_ns",mono).put("scope","CURRENT_SETTINGS_AT_EXPORT_NOT_HISTORICAL_CALIBRATION").put("calibration_version",ExperimentalTemperature.VERSION).put("offset_unit","celsius").put("per_core_corrections",corrections);
 }
}
