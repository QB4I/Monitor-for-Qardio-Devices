package org.qardiocore.lab;

/** Response-only degradation, never permission to skip required transport/security setup. */
public final class AuxiliaryCommandPolicy {
 public static final long FRESH_ECG_NS=5_000_000_000L;
 public static final int OPTIONAL_FAILURE_LIMIT=3;
 private AuxiliaryCommandPolicy(){}
 public static boolean mayDegradeInitialization(int opcode,boolean writeCompleted,boolean connected,
   boolean ecgSubscriptionAcknowledged,long acceptedAtStart,long acceptedNow,long lastEcgNs,long nowNs){
  return (opcode==0||opcode==13)&&writeCompleted&&connected&&ecgSubscriptionAcknowledged
    &&acceptedNow>acceptedAtStart&&lastEcgNs>=0&&nowNs>=lastEcgNs&&nowNs-lastEcgNs<=FRESH_ECG_NS;
 }
 public static boolean exhaustOptionalFailures(int failures){return failures>=OPTIONAL_FAILURE_LIMIT;}
}
