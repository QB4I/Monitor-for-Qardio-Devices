package org.qardiocore.lab;
/** No billing SDK. A future trusted entitlement adapter must verify store/account proof. */
public final class SupportPolicy {
 public static final boolean AUTOMATIC_REMINDERS_ENABLED=false;
 public static boolean eligible(boolean enabled,int successfulRecordings,boolean optedOut,boolean verifiedQualifyingEntitlement,boolean busy,boolean error,boolean exporting,long now,long laterUntil){
  return enabled&&successfulRecordings>=3&&!optedOut&&!verifiedQualifyingEntitlement&&!busy&&!error&&!exporting&&now>=laterUntil;
 }
 public static boolean qualifyingVerifiedAmount(boolean verified,long euroEquivalentMinor){return verified&&euroEquivalentMinor>=1000;}
 private SupportPolicy(){}
}
