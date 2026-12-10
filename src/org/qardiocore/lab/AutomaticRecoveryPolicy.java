package org.qardiocore.lab;
/** Conservative scheduler: unverified live/archive coexistence means defer, never probe a live stream. */
public final class AutomaticRecoveryPolicy {
 public static final long SAVE_BUDGET_MS=25000;
 public enum Decision { NONE, DEFER_LIVE, DEFER_BUSY, CHECK_AFTER_SAVE }
 public static Decision decide(long gaps,boolean live,boolean busy){
  if(gaps<=0)return Decision.NONE;
  if(live)return Decision.DEFER_LIVE;
  if(busy)return Decision.DEFER_BUSY;
  return Decision.CHECK_AFTER_SAVE;
 }
 private AutomaticRecoveryPolicy(){}
}
