package org.qardiocore.lab;

/** Releases a failed GATT attempt before scheduling the next bounded retry. */
public final class ReconnectAttemptFailure {
 public enum Outcome { RETRY_SCHEDULED, USER_ACTION_REQUIRED, NO_RETRY }
 public interface Action { void run(); }
 public static Outcome handle(RecordingPolicy policy,long now,boolean userActionRequired,Action detach,Action close){
  detach.run();
  try{close.run();}catch(RuntimeException ignored){/* The next attempt owns a fresh client. */}
  if(userActionRequired){if(policy.requested)policy.blockForUserAction();return Outcome.USER_ACTION_REQUIRED;}
  return policy.lost(now)?Outcome.RETRY_SCHEDULED:Outcome.NO_RETRY;
 }
 private ReconnectAttemptFailure(){}
}
