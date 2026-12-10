package org.qardiocore.lab;
/** Future distribution policy. Current engineering callers retain all existing functionality. */
public final class FeatureGate {
 public enum Feature { RECORD_LOCAL, VIEW_LOCAL, EXPORT_SHARE, DOCTOR_REPORT, HISTORICAL_COMPARISON, ADVANCED_ANALYTICS, HEALTH_INTEGRATION, FUTURE_WATCH }
 public static boolean allowed(Entitlements e,Feature f){if(e==null||f==null)return false;if(f==Feature.RECORD_LOCAL||f==Feature.VIEW_LOCAL)return true;return e.internalBuild()||e.pro();}
 public static String reason(Entitlements e,Feature f){return allowed(e,f)?"AVAILABLE":"VERIFIED_PRO_ENTITLEMENT_REQUIRED";}private FeatureGate(){}
}
