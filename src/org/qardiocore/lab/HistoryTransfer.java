package org.qardiocore.lab;
/** Counts unique trailers in a bounded request. Transport completion is not CRC acceptance. */
public final class HistoryTransfer {
 private final int start; private final boolean[] received; private int remaining;
 private boolean closed;
 public HistoryTransfer(int start,int count){
  if(start<1||count<1||count>16||start+count-1>65535)throw new IllegalArgumentException("Invalid bounded range");
  this.start=start;received=new boolean[count];remaining=count;
 }
 public String accept(int number){
  if(closed)return "closed";
  int index=number-start;if(index<0||index>=received.length)return "outside_requested_range";
  if(received[index])return "duplicate_trailer";
  received[index]=true;remaining--;return remaining==0?"transport_complete":"requested_trailer";
 }
 public int remaining(){return remaining;}
 public void close(){closed=true;}
}
