package org.qardiocore.lab;

/** Monotonic reconnect policy with bounded, indefinitely repeated backoff. */
public final class RecordingPolicy {
 public static final long MAX_RETRY_INTERVAL_MS=120_000L;
 private static final long[] RETRY_DELAYS_MS={5000,15000,30000,60000,120000};
 public boolean requested,manual,connected,reconnecting,terminal,attemptInFlight;
 public long disconnectedAt,nextAttempt;
 public int attempts,disconnects;
 public void begin(){requested=false;manual=false;connected=false;reconnecting=false;terminal=false;attemptInFlight=false;disconnectedAt=nextAttempt=0;attempts=disconnects=0;}
 public void start(){if(!manual&&!terminal)requested=true;}
 public void connected(){connected=true;reconnecting=false;terminal=false;attemptInFlight=false;disconnectedAt=nextAttempt=0;attempts=0;}
 public boolean lost(long now){
  connected=false;
  if(manual||terminal||!requested)return false;
  if(!reconnecting){reconnecting=true;disconnectedAt=now;attempts=0;disconnects++;attemptInFlight=false;schedule(now);}
  else if(attemptInFlight){attemptInFlight=false;schedule(now);}
  else if(nextAttempt==0)schedule(now);
  return true;
 }
 public void schedule(long now){if(!reconnecting||manual||terminal||!requested){nextAttempt=0;return;}nextAttempt=now+RETRY_DELAYS_MS[Math.min(attempts,RETRY_DELAYS_MS.length-1)];}
 public boolean due(long now){return reconnecting&&!manual&&!terminal&&requested&&!attemptInFlight&&now>=nextAttempt;}
 public void attempting(){if(reconnecting&&!manual&&!terminal&&requested){attemptInFlight=true;attempts++;nextAttempt=Long.MAX_VALUE;}}
 public void attemptFailed(long now){if(reconnecting&&!manual&&!terminal&&requested){attemptInFlight=false;schedule(now);}}
 public long retryIntervalMs(){return RETRY_DELAYS_MS[Math.min(Math.max(0,attempts),RETRY_DELAYS_MS.length-1)];}
 public long remaining(long now){return reconnecting&&nextAttempt>now&&nextAttempt!=Long.MAX_VALUE?nextAttempt-now:0;}
 public long disconnectedFor(long now){return reconnecting&&disconnectedAt>0?Math.max(0,now-disconnectedAt):0;}
 public void blockForUserAction(){terminal=true;reconnecting=false;attemptInFlight=false;nextAttempt=0;}
 public void allowRetry(){if(!manual){terminal=false;if(requested){reconnecting=true;attemptInFlight=false;nextAttempt=0;}}}
 public void retryNow(long now){if(manual||!requested)return;terminal=false;connected=false;if(!reconnecting){reconnecting=true;disconnectedAt=now;disconnects++;}attemptInFlight=false;nextAttempt=now;}
 public void stop(){manual=true;requested=false;connected=false;reconnecting=false;terminal=false;attemptInFlight=false;disconnectedAt=nextAttempt=0;}
}
