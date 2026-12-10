package org.qardiocore.lab;
/** Original x93.Q: transition to state6 queues the measurement read. No invented final flag. */
public final class BaseLivePolicy {
 private int state=-1;private boolean pending;
 public boolean state(byte[] b){if(b==null||b.length!=1)throw new IllegalArgumentException("Expected one state byte");int next=b[0]&255;boolean read=next==6&&state!=6;state=next;if(read)pending=true;return read;}
 public int current(){return state;}public boolean takeRead(){if(!pending)return false;pending=false;return true;}
 public void reset(){state=-1;pending=false;}public boolean canExitConfiguration(){return state==1;}
 public static String serial(byte[] b){if(b==null||b.length==0||b.length>128)throw new IllegalArgumentException("Missing serial");int start=0; // Preserve textual serial, including leading zeros; reject unknown binary forms.
 String s=new String(b,start,b.length-start,java.nio.charset.StandardCharsets.UTF_8).replace("\u0000","").trim();if(!s.matches("[A-Za-z0-9._-]+"))throw new IllegalArgumentException("Unrecognized serial representation");return s;}
}
