package org.qardiocore.lab;
/** Modern Direct onboarding: getIntValue(FORMAT_SINT8=33, 0), then status branches.
 * This is not the separate acquisition ReadPair UINT16 routine.
 */
public final class PairingPolicy {
 public static final String CREATE="CREATE_BOND",PROCEED="PROCEED",BLOCK="ORIGINAL_NON_PROCEED",INVALID="INVALID_READ";
 /** Android SINT8 reads only the first byte, sign-extended; trailing bytes remain raw evidence. */
 public static Integer parse(byte[] raw){return raw==null||raw.length==0?null:Integer.valueOf(raw[0]);}
 public static String originalAction(Integer status){if(status==null)return CREATE;if(status==1||status==2)return BLOCK;if(status==3||status==4)return PROCEED;return CREATE;}
 /** Deliberate safety deviation: no automatic bond from an empty/absent value. */
 public static String decide(Integer status){return status==null?INVALID:originalAction(status);}
 public static String explanation(Integer status){
  if(status==null)return "Empty auth response: original null fallback would request bonding; Lab stops without guessing.";
  if(status==1||status==2)return "Auth "+status+": original QardioDirect requests a manual reset. Stopped; reset requires separate approval.";
  if(status==3||status==4)return "Original onboarding proceeds without forcing a bond.";
  return "Original onboarding requests bonding (bounded in Lab). Device-state meaning unresolved.";
 }
 private PairingPolicy(){}
}
