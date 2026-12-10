package org.qardiocore.lab;
/** Default-off scheduling policy. Emits decisions only: it never operates Bluetooth or assumes retention. */
public final class StoreSyncEngine {
 public enum State { LIVE, OFFLINE_CORE_STORAGE, SYNC_PENDING, SYNCING, RECONCILING, RESUMED, PARTIAL_RECOVERY, FAILED }
 public interface Scheduler { void schedule(long monotonicDeadlineNs); void cancel(); }
 private boolean configured,validated; private State state=State.LIVE; private String reason="Physical retention validation required"; private long offlineAt;
 public void configure(boolean enabled){configured=enabled; if(!enabled){validated=false;state=State.LIVE;reason="Disabled";}}
 public boolean configured(){return configured;} public State state(){return state;} public String reason(){return reason;}
 public boolean start(long nowNs,boolean retentionValidated){if(nowNs<0)throw new IllegalArgumentException("monotonic time");validated=retentionValidated;if(!configured||!validated){reason="No offline operation: experimental setting and per-device retention validation both required";return false;}state=State.LIVE;reason="Ready; no connection changed";return true;}
 public void disconnected(long nowNs){if(!configured||!validated){reason="Unexpected transport interruption; ordinary reconnect policy remains owner";return;}if(nowNs<0)throw new IllegalArgumentException("monotonic time");offlineAt=nowNs;state=State.OFFLINE_CORE_STORAGE;reason="Storage not presumed complete until reconciliation";}
 public boolean requestSync(long nowNs){if(!configured||!validated||state!=State.OFFLINE_CORE_STORAGE||nowNs<offlineAt)return false;state=State.SYNC_PENDING;return true;}
 public void syncing(){require(State.SYNC_PENDING);state=State.SYNCING;} public void reconciling(){require(State.SYNCING);state=State.RECONCILING;}
 public void reconciled(boolean complete){require(State.RECONCILING);state=complete?State.RESUMED:State.PARTIAL_RECOVERY;reason=complete?"Exact witnessed recovery complete":"Unresolved history remains; no interpolation";}
 public void fail(String why){state=State.FAILED;reason=why==null?"Unknown failure":why;}
 public long nextDueNs(long nowNs,long observedSafeRetentionNs){if(!configured||!validated||state!=State.OFFLINE_CORE_STORAGE||observedSafeRetentionNs<=0)return -1;long margin=Math.max(observedSafeRetentionNs/4,1000000000L);long usable=observedSafeRetentionNs-margin;if(usable<=0||offlineAt>Long.MAX_VALUE-usable)return -1;return Math.max(nowNs,offlineAt+usable);}
 public boolean arm(Scheduler scheduler,long nowNs,long observedSafeRetentionNs){long due=nextDueNs(nowNs,observedSafeRetentionNs);if(due<0){scheduler.cancel();return false;}scheduler.schedule(due);return true;}
 private void require(State expected){if(!configured||!validated||state!=expected)throw new IllegalStateException("Expected "+expected+"; got "+state);}
}
