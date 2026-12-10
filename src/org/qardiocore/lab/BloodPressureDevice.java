package org.qardiocore.lab;
import org.json.*;
/** Generation boundary shared by passive replay and the explicit ArmBleClient acquisition driver. */
public interface BloodPressureDevice {
 enum BatteryType { REPLACEABLE, RECHARGEABLE, UNKNOWN }
 String profileId();default boolean modelMatches(String model){return ArmAcquisitionState.modelMatches(batteryType()==BatteryType.RECHARGEABLE?"QARDIOARM2":"QARDIOARM_LEGACY",model);}BatteryType batteryType();boolean acquisitionValidated();JSONObject decode(String characteristicUuid,byte[] raw)throws Exception;
}
