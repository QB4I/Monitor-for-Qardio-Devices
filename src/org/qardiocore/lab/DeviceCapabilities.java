package org.qardiocore.lab;
/** Future adapters expose capabilities explicitly. No unsupported Health record writes. */
public interface DeviceCapabilities {
 enum Validation { VALIDATED, BETA, EXPERIMENTAL, UNSUPPORTED }
 String model();Validation transportValidation();boolean rawEcg();boolean physicallyCalibrated();boolean concurrentHistoryValidated();
 final class QardioCore implements DeviceCapabilities {public String model(){return "QardioCore C100";}public Validation transportValidation(){return Validation.VALIDATED;}public boolean rawEcg(){return true;}public boolean physicallyCalibrated(){return false;}public boolean concurrentHistoryValidated(){return false;}}
}
