package org.qardiocore.lab;
import java.util.Locale;
/** Last qualified HR is presentation only: never fed to HRV, storage or learning. */
public final class HeartRateDisplay {
 public static final long HOLD_NS=15000000000L;private String identity="";private Double last;private long at;
 public String label(String session,LiveMeasurements value,long now){
  if(session==null||!session.equals(identity)){identity=session;last=null;at=0;}
  if(value.available){last=value.heartRate;at=now-value.ageMs*1000000L;return String.format(Locale.US,"%.0f bpm",last);}
  boolean eligible=value.status==LiveMeasurements.Status.LOW_SIGNAL_CONFIDENCE||value.status==LiveMeasurements.Status.HIGH_MOTION||value.status==LiveMeasurements.Status.WAITING_FOR_BEATS;
  if(eligible&&last!=null&&now>=at&&now-at<=HOLD_NS)return String.format(Locale.US,"%.0f bpm · signal limited",last);
  last=null;at=0;return "Heart rate unavailable";
 }
}
