package org.qardiocore.lab;
/** Physical instructions and conservative response classification; no Bluetooth operations. */
public final class GuidedQaPolicy {
 public static final class Step {
  public final String id,instruction,kind; public final int seconds;
  Step(String id,String instruction,String kind,int seconds){this.id=id;this.instruction=instruction;this.kind=kind;this.seconds=seconds;}
 }
 public static final Step[] STEPS={
  new Step("CHARGING","Place Core on its powered charger beside the phone. Check normal charge indication. Do not reset pairing.","CHARGING",20),
  new Step("UNPLUG","Remove only this Core from the charger. Leave it beside the phone, off your body.","STANDBY",20),
  new Step("ATTACH_BAND","Attach both chest-band anchors normally. Do not wear Core yet. Confirm only what you physically did; band sensing is not established.","OPERATOR",10),
  new Step("DESK_STILL","Lay Core flat and motionless on the table, off the charger.","STILL",20),
  new Step("HORIZONTAL","Hold Core securely and move it gently left and right horizontally for 15 seconds. Do not shake hard, strike or drop it.","MOTION",15),
  new Step("TILT_TOWARD_AWAY","Hold Core securely. Slowly tilt its top edge toward you and away from you for 15 seconds.","MOTION",15),
  new Step("TURN_SIDE_TO_SIDE","Slowly turn Core left and right in your hand for 15 seconds. This tests response, not a calibrated axis or gyroscope.","MOTION",15),
  new Step("STILL_AFTER_MOTION","Lay Core flat and still again. Missing desk sensor data does not prove a faulty sensor.","STILL",20),
  new Step("WEAR_OPTIONAL","Optional: wear Core normally with good electrode contact, off the charger. This records personal ECG. Skip if you do not consent or cannot wear it.","ECG",60),
  new Step("WORN_MOTION_OPTIONAL","Only if Core is worn comfortably: gently turn your upper body left and right, keeping good contact and the phone close. Otherwise skip.","MOTION",15),
  new Step("CONTACT_OPTIONAL","Only if Core is worn: gently lift one side briefly from skin, then restore contact during this interval. Do not detach the strap. Otherwise skip.","CONTACT",15),
  new Step("REMOVE_BAND","Remove Core from your body, then detach the band anchors normally. Lay Core beside the phone. Do not reset it.","OPERATOR",15),
  new Step("RECHARGE","Put this Core back on its powered charger beside the phone.","CHARGING",20),
  new Step("RECONNECT","Core should remain charging. Ready requests exactly one app-level disconnect and waits for the same serial to reinitialize. No Bluetooth toggle or pairing reset.","RECONNECT",30)
 };
 public static String result(String kind,long elapsedMs,int seconds,boolean interrupted,boolean changed,boolean data,boolean integrity){
  if(interrupted)return "INCOMPLETE_INTERRUPTED";
  if(elapsedMs<seconds*1000L)return "INCOMPLETE_SHORT_WINDOW";
  if(kind.equals("OPERATOR"))return "OPERATOR_ACTION_RECORDED_SENSOR_NOT_VERIFIED";
  if(kind.equals("MOTION"))return !data?"NO_DATA_NOT_TESTED":changed?(integrity?"RAW_RESPONSE_OBSERVED_CRC_PRESENT_NOT_CALIBRATED":"RAW_RESPONSE_OBSERVED_INTEGRITY_UNCONFIRMED"):"NO_CHANGE_OBSERVED_REVIEW";
  if(kind.equals("STILL"))return data?"RAW_STREAM_OBSERVED_STILLNESS_NOT_CERTIFIED":"NO_DATA_NOT_TESTED";
  if(kind.equals("ECG"))return data?"ECG_TRANSPORT_OBSERVED_NOT_MEDICAL_VALIDATION":"NO_ECG_OBSERVED_REVIEW";
  return changed?"EXPECTED_RESPONSE_OBSERVED":"NO_EXPECTED_RESPONSE_OBSERVED_REVIEW";
 }
 private GuidedQaPolicy(){}
}
