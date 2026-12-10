package org.qardiocore.lab;
import java.util.UUID;
/** Independent Arm profile. Direct 607/656 classes2.dex mobiledevice.b/a; no Core constants changed. */
public final class ArmProtocol {
 public static final UUID BP=u("1810"), INFO=u("180a"), BATTERY_SERVICE=u("180f"), MEASUREMENT=u("2a35"), MODEL=u("2a24"), SERIAL=u("2a25"), FIRMWARE=u("2a26"), HARDWARE=u("2a27"), SOFTWARE=u("2a28"), MANUFACTURER=u("2a29"), BATTERY=u("2a19"), CCCD=u("2902");
 public static final UUID PAIRING=UUID.fromString("712f6949-6ce1-4447-994c-d85e078f6bf5"),COMMAND=UUID.fromString("583cb5b3-875d-40ed-9098-c39eb0c1983d"),EXTRA_SERVICE=UUID.fromString("712f0001-6ce1-4447-994c-d85e078f6bf5"),EXTRA=UUID.fromString("712f0003-6ce1-4447-994c-d85e078f6bf5");
 public static byte[] start(){return new byte[]{(byte)0xf1,1};}public static byte[] stop(){return new byte[]{(byte)0xf1,2};}public static byte[] charging(){return new byte[]{5,1};}
 public static String hex(byte[] raw){char[] out=new char[raw.length*2];char[] digits="0123456789abcdef".toCharArray();for(int i=0;i<raw.length;i++){out[i*2]=digits[(raw[i]&255)>>>4];out[i*2+1]=digits[raw[i]&15];}return new String(out);}
 private static UUID u(String x){return UUID.fromString("0000"+x+"-0000-1000-8000-00805f9b34fb");}private ArmProtocol(){}
}
