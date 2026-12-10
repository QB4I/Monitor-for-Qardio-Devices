package org.qardiocore.lab;
public final class CoreEnvelopeWatchdogTest {
 static int checks;static final long S=1000000000L;
 static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static CoreFreshness.Snapshot snap(CoreFreshness f,long now){return f.snapshot(now,true,true,false,0,0,0,"");}
 public static void main(String[] args){
  CoreFreshness f=new CoreFreshness();f.recordingStarted(S);CoreEnvelopeWatchdog w=new CoreEnvelopeWatchdog();
  ok(!w.evaluate(snap(f,S),S,S,255,6,true,false).reconnectRecommended,"startup grace");
  f.notification("ACC",32*S);f.notification("SLOW",32*S);f.contactObservation(32*S);
  CoreEnvelopeWatchdog.Decision d=w.evaluate(snap(f,32*S),32*S,S,255,6,true,false);
  ok(d.condition==CoreEnvelopeWatchdog.Condition.CONNECTED_BUT_VALID_ECG_STALE&&d.reconnectRecommended,"ACC/SLOW do not mask absent valid ECG");
  f.notification("ECG",32*S);d=w.evaluate(snap(f,32*S),32*S,S,255,6,true,false);
  ok(d.condition==CoreEnvelopeWatchdog.Condition.BLE_NOTIFICATIONS_PRESENT_BUT_ECG_FRAGMENT_INCOMPLETE&&d.reconnectRecommended,"ECG fragments without complete envelope detected");
  w.reconnectRequested(32*S);ok(!w.evaluate(snap(f,33*S),33*S,S,255,6,true,false).reconnectRecommended,"cooldown");
  ok(!w.evaluate(snap(f,153*S),153*S,S,0,6,true,false).reconnectRecommended,"contact loss does not cycle GATT");
  ok(!w.evaluate(snap(f,153*S),153*S,S,255,3,true,false).reconnectRecommended,"standby is not treated as stream defect");
  ok(!w.evaluate(snap(f,153*S),153*S,S,255,2,true,false).reconnectRecommended,"charging stays connected");
  ok(!w.evaluate(snap(f,153*S),153*S,S,-1,6,true,false).reconnectRecommended,"unknown contact conservative");
  ok(!w.evaluate(snap(f,153*S),153*S,S,255,6,true,true).reconnectRecommended,"archive work excluded");
  ok(!w.evaluate(snap(f,153*S),153*S,S,255,6,false,false).reconnectRecommended,"manual stop excluded");
  ok(!w.evaluate(snap(f,153*S),153*S,S,255,6,true,false).reconnectRecommended,"reapplied contact gets assembly grace");
  ok(w.evaluate(snap(f,184*S),184*S,S,255,6,true,false).reconnectRecommended,"failure remains eligible after cooldown and contact grace");
  w.connectionEstablished(185*S);ok(!w.evaluate(snap(f,186*S),186*S,S,255,6,true,false).reconnectRecommended,"new connection receives assembly grace even after a long outage");
  f.acceptedEcg(196*S,1020);ok(w.evaluate(snap(f,196*S),196*S,S,255,6,true,false).condition==CoreEnvelopeWatchdog.Condition.NONE,"accepted ECG restores health");
  f.notification("ECG",202*S);f.rejectedEcg("malformed","missing fragments",204,124,202*S);
  ok(!w.evaluate(snap(f,202*S),202*S,S,255,6,true,false).reconnectRecommended,"one bad envelope does not instantly reconnect");
  ok(!w.evaluate(f.snapshot(242*S,true,false,true,8,243*S,220*S,"pending"),242*S,S,255,6,true,false).reconnectRecommended,"existing reconnect owner takes precedence");
  w.reset();ok(!w.evaluate(snap(new CoreFreshness(),500*S),500*S,S,255,6,true,false).reconnectRecommended,"late attachment gets startup grace despite old session start");
  for(long minutes:new long[]{5,15,60,540}){
   RecordingPolicy p=new RecordingPolicy();p.begin();p.connected();p.start();p.lost(1000);long end=1000+minutes*60000,at=1000;int attempts=0;
   while(p.nextAttempt<=end){at=p.nextAttempt;ok(p.due(at),"due across extended outage");p.attempting();attempts++;p.attemptFailed(at+1);ok(p.nextAttempt>at+1&&p.nextAttempt-at-1<=120000,"bounded positive backoff");}
   ok(p.requested&&p.reconnecting&&attempts>0&&!p.terminal,"logical recording preserved for "+minutes+" minutes");
   p.connected();ok(p.requested&&!p.reconnecting,"same policy session resumes");p.stop();ok(!p.lost(end+1),"manual stop prevents restart");
  }
  System.out.println("CoreEnvelopeWatchdogTest PASS checks="+checks+" outages_minutes=5,15,60,540 synthetic_clock=true");
 }
}
