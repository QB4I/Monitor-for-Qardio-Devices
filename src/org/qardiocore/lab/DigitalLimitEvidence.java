package org.qardiocore.lab;
/** Version 1: independent signed 16-bit native-word limit evidence; not a diagnosis. */
public final class DigitalLimitEvidence {
 public static final int UNKNOWN=-1,A_NEAR=1,B_NEAR=2,A_EXACT=4,B_EXACT=8;
 public static int classify(int a,int b){
  if(a < -32768 || a > 32767 || b < -32768 || b > 32767)return UNKNOWN;
  int result=0;
  if(a<=-32764||a>=32763)result|=A_NEAR;
  if(b<=-32764||b>=32763)result|=B_NEAR;
  if(a==-32768||a==32767)result|=A_EXACT;
  if(b==-32768||b==32767)result|=B_EXACT;
  return result;
 }
 private DigitalLimitEvidence(){}
}
