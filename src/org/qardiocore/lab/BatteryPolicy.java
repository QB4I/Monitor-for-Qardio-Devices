package org.qardiocore.lab;
/** Device percentage only; unknown values never alert. Hysteresis prevents repeated alerts. */
public final class BatteryPolicy {
 private boolean armed=true;private int previousThreshold=-1;private boolean previouslyEnabled;
 public void reset(){armed=true;previousThreshold=-1;previouslyEnabled=false;}
 public boolean update(Integer value,boolean enabled,int threshold){if(threshold!=previousThreshold||enabled!=previouslyEnabled){armed=true;previousThreshold=threshold;previouslyEnabled=enabled;}if(!enabled||value==null||value<0||value>100)return false;if(value>=threshold+5)armed=true;if(value<threshold&&armed){armed=false;return true;}return false;}
 public static Integer parse(byte[] bytes,int status){return status==0&&bytes!=null&&bytes.length==1&&(bytes[0]&255)<=100?Integer.valueOf(bytes[0]&255):null;}
 public static boolean sound(String mode){return mode.equals("Sound")||mode.equals("Sound + vibration");}
 public static boolean vibration(String mode){return mode.equals("Vibration")||mode.equals("Sound + vibration");}
}
