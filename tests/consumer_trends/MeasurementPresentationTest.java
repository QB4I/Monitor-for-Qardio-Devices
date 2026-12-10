package org.qardiocore.lab;
import org.json.JSONObject;
public final class MeasurementPresentationTest {
 static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  JSONObject ecg=new JSONObject().put("kind","ECG").put("source_type","real_device_gatt").put("values",new JSONObject().put("samples",400).put("nominal_ecg_seconds",2));
  require(MeasurementPresentation.details(ecg).contains("400"),"ECG samples");require(MeasurementCards.deviceLabel(ecg).equals("QardioCore"),"Core source");
  JSONObject pulse=new JSONObject().put("kind","PULSE").put("values",new JSONObject().put("pulse",72));require(MeasurementPresentation.details(pulse).contains("72")&&MeasurementPresentation.details(pulse).contains("unit not verified"),"Pulse units");
  JSONObject derived=new JSONObject().put("kind","PULSE").put("values",new JSONObject().put("mean_hr_bpm",70));require(MeasurementPresentation.details(derived).contains("Experimental"),"Derived pulse qualification");
  JSONObject note=new JSONObject().put("kind","USER_NOTE").put("values",new JSONObject().put("text","Example note"));require(MeasurementPresentation.details(note).equals("Example note"),"Note text");require(MeasurementCards.kindName("USER_NOTE").equals("Note"),"Note label");
  JSONObject time=new JSONObject().put("timestamp_ms",1000).put("timestamp_basis","SESSION_GROUP_ONLY_EVENT_TIME_UNRESOLVED");require(MeasurementCards.timeLabel(time).contains("unavailable"),"Unresolved time");time.put("timestamp_basis","APPROXIMATE_SESSION_POSITION");require(MeasurementCards.timeLabel(time).contains("Approximate"),"Approximate time");
  JSONObject other=new JSONObject().put("kind","UNRECOGNIZED").put("values",new JSONObject().put("secret_code","INTERNAL"));require(!MeasurementPresentation.details(other).contains("INTERNAL"),"Unknown fields hidden");System.out.println("MeasurementPresentationTest PASS");
 }
}