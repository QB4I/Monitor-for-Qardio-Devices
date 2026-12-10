package org.qardiocore.lab;
import org.json.*;
/** Legacy A100 fixed-integer adapter. ArmBleClient handles explicit acquisition; physical validation is pending. */
public final class QardioArmLegacyAdapter implements BloodPressureDevice {
 public String profileId(){return "QARDIO_ARM_LEGACY_DIRECT_INTEGER_1";}public BatteryType batteryType(){return BatteryType.REPLACEABLE;}public boolean acquisitionValidated(){return false;}
 public JSONObject decode(String uuid,byte[] raw)throws Exception{return QardioArmIntegerProfile.decode(uuid,raw).put("adapter",profileId()).put("generation_match_required",true);}
}
