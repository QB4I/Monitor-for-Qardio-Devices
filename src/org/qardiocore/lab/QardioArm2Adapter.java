package org.qardiocore.lab;
import org.json.*;
/** Separate A200 adapter; original Direct GenericBLEDevice explicitly shares the integer measurement routine. */
public final class QardioArm2Adapter implements BloodPressureDevice {
 public String profileId(){return "QARDIO_ARM2_A200_DIRECT_INTEGER_1";}public BatteryType batteryType(){return BatteryType.RECHARGEABLE;}public boolean acquisitionValidated(){return false;}
 public JSONObject decode(String uuid,byte[] raw)throws Exception{return QardioArmIntegerProfile.decode(uuid,raw).put("adapter",profileId()).put("generation_match_required",true);}
}
