package org.qardiocore.lab;
/** Direct 607 GenericBLEDevice.x0 + iw3.b; 656 x0 + nh4.b. No MAC-derived persistent identity. */
public final class ArmIdentity {
 public static String serial(byte[] raw){if(raw==null||raw.length==0||raw.length>64)throw new IllegalArgumentException("Serial payload length");String text=new String(raw,java.nio.charset.StandardCharsets.UTF_8);if(text.matches("[0-9]{1,32}"))return text;if(raw.length<4)throw new IllegalArgumentException("Binary serial requires at least four bytes in original profile");long value=(raw[0]&255L)|((raw[1]&255L)<<8)|((raw[2]&255L)<<16);return Long.toString(value);}
 private ArmIdentity(){}
}
