package org.qardiocore.lab;
/** Original application error meanings, not root-cause or pressure-phase inference.
 * Direct2.8.8 im.a(int,boolean), APK5ab868dc...8b09; exact locators in autonomous research report.
 */
public final class ArmStatusCatalog {
 public static String originalError(int code){switch(code){case 8:return "ORIGINAL_OVERPRESSURE";case 6:case 9:return "ORIGINAL_NO_MEASUREMENT";case 11:return "ORIGINAL_UNRELIABLE_MEASUREMENT";case 1:case 2:case 3:case 5:case 7:case 10:return "ORIGINAL_GENERIC_MEASUREMENT_ERROR";default:return "UNKNOWN_ORIGINAL_ERROR";}}
 public static final String IHB_LABEL="Reported by QardioArm";
 public static final String PRESSURE_PHASE="NOT_OBSERVABLE_FROM_START_ACK_OR_FINAL_BP";
 private ArmStatusCatalog(){}
}
