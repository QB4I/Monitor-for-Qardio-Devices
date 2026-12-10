package org.qardiocore.lab;
/** Presentation only: never determines BLE writes or decoder acceptance. */
public final class ProductState {
 public enum Phase { DISCONNECTED, SCANNING, ONBOARDING, CONNECTED, RECONNECTING, WAITING, RECORDING, STOPPING, SAVED, ERROR, EXPORTING, DIAGNOSTICS }
 public static Phase phase(String status,boolean active,boolean ready,boolean stopping,boolean scanning,boolean saved){
  if(status.startsWith("DISCONNECTED"))return Phase.DISCONNECTED;
  if(status.equals("RECONNECTING"))return Phase.RECONNECTING;
  if(stopping)return Phase.STOPPING;
  if(status.equals("Saved QardioCore not found"))return Phase.DISCONNECTED;
  if(status.startsWith("ERROR")||status.startsWith("RECORDING FAILURE")||status.startsWith("Cannot"))return Phase.ERROR;
  if(status.startsWith("WAITING_FOR_DEVICE_ACTIVE")||status.startsWith("INITIALIZING"))return Phase.WAITING;
  if(status.startsWith("CAPTURING"))return Phase.RECORDING;
  if(ready)return Phase.CONNECTED;
  if(active)return Phase.ONBOARDING;
  if(scanning)return Phase.SCANNING;
  return saved?Phase.SAVED:Phase.DISCONNECTED;
 }
 public static String contact(String counters){return counters.contains("Contact: poor/no contact")?"Poor contact":counters.contains("Contact: contact present")?"Good contact":"Contact unavailable";}
 public static boolean incomplete(String counters){return number(counters,"unresolved gaps ")>0||number(counters,"CRC failures ")>0||number(counters,"malformed ")>0;}
 public static long number(String s,String key){int i=s.indexOf(key);if(i<0)return 0;i+=key.length();int j=i;while(j<s.length()&&Character.isDigit(s.charAt(j)))j++;try{return Long.parseLong(s.substring(i,j));}catch(Exception e){return 0;}}
 public static long samples(String counters){return number(counters,"normal samples ")+number(counters,"recovered samples ");}
 public static Phase observedPhase(String status,boolean active,boolean ready,boolean stopping,boolean scanning,boolean saved,String counters){Phase p=phase(status,active,ready,stopping,scanning,saved);return p==Phase.RECORDING&&samples(counters)==0?Phase.WAITING:p;}
 public static boolean showContact(String counters){return !contact(counters).equals("Contact unavailable");}
 private ProductState(){}
}
