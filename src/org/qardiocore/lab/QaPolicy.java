package org.qardiocore.lab;
/** Service-owned technical-test deadline. No Activity lifecycle or medical verdict. */
public final class QaPolicy {
 public long deadlineMs; public int lowBattery=-1; public boolean armed;
 public void arm(long nowMs,long durationMs,int threshold){
  if(durationMs<0||durationMs>7L*86400000L||threshold < -1||threshold>100)throw new IllegalArgumentException("Invalid QA limits");
  if(nowMs<0||nowMs>Long.MAX_VALUE-durationMs)throw new IllegalArgumentException("Invalid monotonic time");
  deadlineMs=durationMs==0?0:nowMs+durationMs;lowBattery=threshold;armed=true;
 }
 public String due(long nowMs,Integer battery,boolean batteryFresh){
  if(!armed)return "";
  if(deadlineMs>0&&nowMs>=deadlineMs)return "qa_duration_completed";
  if(lowBattery>=0&&batteryFresh&&battery!=null&&battery>=0&&battery<=100&&battery<=lowBattery)return "qa_low_battery_completed";
  return "";
 }
 public void clear(){armed=false;deadlineMs=0;lowBattery=-1;}
}
