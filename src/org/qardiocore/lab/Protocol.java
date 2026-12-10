package org.qardiocore.lab;
import java.util.UUID;
public final class Protocol {
 public static UUID id(String s){return UUID.fromString(s);}
 public static final UUID CORE=id("0e3c75d9-6545-4ee6-a651-402e73c709e8"), AUTH=id("5bdb282c-5361-4907-ba87-1293d2f7794b"), AUTH_STATUS=id("712f6949-6ce1-4447-994c-d85e078f6bf5"), INPUT=id("14d93de6-5af8-4fd4-adde-02e8954106d2"), OUTPUT=id("2ff7d084-38ae-493b-94ce-289052145416"), ECG=id("3ec5fa1f-c015-4979-9c11-503527be3f76"), ACC=id("4a24ebc1-bacc-4a44-b21b-5e22a9d192a2"), SLOW=id("5031c367-ab91-497e-a0de-4cb33d9c1836"), CCCD=id("00002902-0000-1000-8000-00805f9b34fb"), INFO=id("0000180a-0000-1000-8000-00805f9b34fb"), SERIAL=id("00002a25-0000-1000-8000-00805f9b34fb"), FW=id("00002a26-0000-1000-8000-00805f9b34fb"), MODEL=id("00002a24-0000-1000-8000-00805f9b34fb");
 public static final UUID[] CHANNELS={INPUT,OUTPUT,ACC,ECG,SLOW};
 public static byte[] timestamp(long millis){long t=millis/1000-1262304000L;return new byte[]{1,(byte)t,(byte)(t>>8),(byte)(t>>16),(byte)(t>>24)};}
 public static String hex(byte[] a){StringBuilder s=new StringBuilder(a.length*2);for(byte b:a)s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();}
 public static byte[] unhex(String s){if(s.length()%2!=0)throw new IllegalArgumentException("Odd hex length");byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++){int x=Character.digit(s.charAt(i*2),16),y=Character.digit(s.charAt(i*2+1),16);if(x<0||y<0)throw new IllegalArgumentException("Invalid hex");b[i]=(byte)(x*16+y);}return b;}
}
