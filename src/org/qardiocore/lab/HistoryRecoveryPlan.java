package org.qardiocore.lab;
/** Static-proven request builder and wrap arithmetic. Not a license to issue during active recording.
 * Direct 2.8.8 lg2.a / r73.I; Active q73.g stops the offline engine. */
public final class HistoryRecoveryPlan {
 public static final boolean CONCURRENT_LIVE_VALIDATED=false;
 public static byte[] query(int start,int count){if(start<1||start>65535||count<1||count>8111||start+count-1>65535)throw new IllegalArgumentException("Split wrap and limit each request to 8111");return new byte[]{5,(byte)start,(byte)(start>>8),(byte)count,(byte)(count>>8)};}
 public static int next(int value){if(value<1||value>65535)throw new IllegalArgumentException("Invalid counter");return value==65535?1:value+1;}
 /** Time + type + counter + payload digest required; counter alone repeats/wraps. */
 public static String key(int counter,long deviceSeconds,int type,String payloadSha256){return deviceSeconds+":"+type+":"+counter+":"+payloadSha256;}
 /** Most recent non-wrapping suffix of the advertised ring; next is exclusive. */
 public static int[] recent(int oldest,int next,int limit){
  if(oldest<1||oldest>65535||next<1||next>65535||limit<1||limit>16)throw new IllegalArgumentException("Invalid history bounds/limit");
  int available=(next-oldest+65535)%65535;if(available==0)return new int[]{0,0};
  int end=next==1?65535:next-1;int count=Math.min(Math.min(available,limit),end);
  return new int[]{end-count+1,count};
 }
 public static boolean contains(int oldest,int next,int start,int count){
  if(oldest<1||oldest>65535||next<1||next>65535||start<1||start>65535||count<1||count>16||start+count-1>65535)return false;
  int available=(next-oldest+65535)%65535,offset=(start-oldest+65535)%65535;
  return available>0&&offset+count<=available;
 }
 private HistoryRecoveryPlan(){}
}
