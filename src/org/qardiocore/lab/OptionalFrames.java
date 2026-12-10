package org.qardiocore.lab;
import java.security.*;
/** Independent optional-input resource policy, not a change to the validated ECG codec. */
public final class OptionalFrames {
 public static final int MAX_BYTES=512;
 public static byte[] value(String hex){if(hex==null||(hex.length()&1)!=0||hex.length()>MAX_BYTES*2)throw new IllegalArgumentException("Optional hex length outside supported bound");for(int i=0;i<hex.length();i++){char c=hex.charAt(i);if(!((c>='0'&&c<='9')||(c>='a'&&c<='f')||(c>='A'&&c<='F')))throw new IllegalArgumentException("Invalid optional hex character");}return Protocol.unhex(hex);}
 public static String sha(byte[] b){try{return Protocol.hex(MessageDigest.getInstance("SHA-256").digest(b));}catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
 private OptionalFrames(){}
}
