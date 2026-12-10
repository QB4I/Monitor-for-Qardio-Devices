package org.qardiocore.lab;
import java.util.Arrays;
/** Bounded UI/history coalescing heuristic, not proof of device measurement identity.
 * Every indication must be journaled before this filter is consulted.
 */
public final class ThermometerBurstFilter {
 private static final long WINDOW_NS=2_000_000_000L;
 private byte[] last; private long firstNs;
 public void reset(){last=null;firstNs=0;}
 public boolean coalesce(byte[] packet,long nowNs){
  if(packet==null)throw new IllegalArgumentException("Packet required");
  if(last!=null && nowNs>=firstNs && nowNs-firstNs<=WINDOW_NS && Arrays.equals(last,packet))return true;
  last=packet.clone();firstNs=nowNs;return false;
 }
}
