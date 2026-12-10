package org.qardiocore.lab;

/** User-facing descriptions keep missing timestamps distinct from elapsed durations. */
public final class CoreFreshnessUi {
 private static String lastValid(long ms){return ms==Long.MAX_VALUE?"time unavailable":ConsumerCopy.age(ms);}
 private static String duration(long ms){
  long seconds=ms/1000+(ms%1000==0?0:1);
  if(seconds<60)return seconds+" sec";
  long minutes=seconds/60+(seconds%60==0?0:1);
  if(minutes<60)return minutes+" min";
  long hours=minutes/60+(minutes%60==0?0:1);
  return hours<24?hours+" h":(hours/24+(hours%24==0?0:1))+" days";
 }
 public static String description(CoreFreshness.Snapshot fresh){
  String last=lastValid(fresh.validEcgAgeMs);
  switch(fresh.state){
   case WAITING_FOR_FIRST_VALID_ECG:return "Connected · waiting for a valid ECG envelope.";
   case SIGNAL_STALE:return "No recent valid ECG. Last valid ECG: "+last+". Bluetooth notifications may continue without usable ECG.";
   case NOTIFICATIONS_WITHOUT_VALID_ECG:return "Recent ECG data failed integrity checks or is incomplete. Last valid ECG: "+last+".";
   case DISCONNECTED_RECONNECTING:return (fresh.disconnectedForMs>0?"Disconnected for "+duration(fresh.disconnectedForMs):"Disconnected")+" · "+(fresh.nextRetryInMs>0?"next retry in "+duration(fresh.nextRetryInMs):"retry timing unavailable")+" · attempt "+fresh.reconnectAttempts+". Last valid ECG: "+last+".";
   case DISCONNECTED:return "Core disconnected · last valid ECG: "+last+".";
   case HEALTHY:return fresh.validEcgAgeMs>0?"Last valid ECG: "+last+".":"";
   default:return "";
  }
 }
 private CoreFreshnessUi(){}
}
