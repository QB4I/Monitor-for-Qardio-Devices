package org.qardiocore.lab;

/** Valid-envelope watchdog policy only. Never performs GATT operations or alters recorded data. */
public final class CoreEnvelopeWatchdog {
 public static final long ESCALATE_AFTER_NS=30_000_000_000L, COOLDOWN_NS=120_000_000_000L;
 public enum Condition { NONE, CONNECTED_BUT_VALID_ECG_STALE, BLE_NOTIFICATIONS_PRESENT_BUT_ECG_FRAGMENT_INCOMPLETE }
 public static final class Decision {
  public final Condition condition;public final boolean reconnectRecommended;public final String reason;
  Decision(Condition c,boolean retry,String why){condition=c;reconnectRecommended=retry;reason=why;}
 }
 private long firstLiveObservedNs,lastReconnectNs,activeContactSinceNs;
 public void reset(){firstLiveObservedNs=lastReconnectNs=activeContactSinceNs=0;}
 /** Preserve retry cooldown but allow a new stream to assemble its first envelope. */
 public void connectionEstablished(long nowNs){activeContactSinceNs=nowNs>0?nowNs:0;}
 /** Call only after the transport accepts the local reconnect action; a busy GATT is not an attempt. */
 public void reconnectRequested(long nowNs){if(nowNs>0)lastReconnectNs=nowNs;}
 public Decision evaluate(CoreFreshness.Snapshot h,long nowNs,long recordingStartedNs,int contact,int deviceState,boolean liveRequested,boolean historyCollection){
  if(!liveRequested||historyCollection||h==null||nowNs<=0)return new Decision(Condition.NONE,false,"Not a live ECG recording");
  if(firstLiveObservedNs==0)firstLiveObservedNs=nowNs;
  if(h.state==CoreFreshness.State.DISCONNECTED||h.state==CoreFreshness.State.DISCONNECTED_RECONNECTING||h.state==CoreFreshness.State.NOT_RECORDING){activeContactSinceNs=0;return new Decision(Condition.NONE,false,"Existing connection policy owns reconnect");}
  if(contact>0&&deviceState==6){if(activeContactSinceNs==0)activeContactSinceNs=nowNs;}else activeContactSinceNs=0;
  long anchor=h.lastValidEcgEnvelopeNs>0?h.lastValidEcgEnvelopeNs:Math.max(firstLiveObservedNs,Math.max(0,recordingStartedNs));
  if(anchor>nowNs||nowNs-anchor<=CoreFreshness.VALID_ECG_STALE_AFTER_NS)return new Decision(Condition.NONE,false,"Valid ECG is fresh or startup grace is active");
  boolean fragments=h.lastEcgNotificationNs>0&&h.lastEcgNotificationNs<=nowNs&&nowNs-h.lastEcgNotificationNs<=CoreFreshness.ECG_NOTIFICATION_STALE_AFTER_NS;
  Condition condition=fragments?Condition.BLE_NOTIFICATIONS_PRESENT_BUT_ECG_FRAGMENT_INCOMPLETE:Condition.CONNECTED_BUT_VALID_ECG_STALE;
  if(contact<=0||deviceState!=6)return new Decision(condition,false,"Contact or active acquisition is not confirmed; retain connection and await signal");
  if(nowNs-anchor<ESCALATE_AFTER_NS||activeContactSinceNs<=0||nowNs<activeContactSinceNs||nowNs-activeContactSinceNs<ESCALATE_AFTER_NS)return new Decision(condition,false,"Sustained valid-envelope failure grace period");
  if(lastReconnectNs>0&&(nowNs<lastReconnectNs||nowNs-lastReconnectNs<COOLDOWN_NS))return new Decision(condition,false,"Reconnect cooldown; no tight retry loop");
  return new Decision(condition,true,fragments?"ECG notifications continue without a complete accepted envelope; request bounded local reconnect":"Active contact confirmed but valid ECG remains stale; request bounded local reconnect");
 }
}
