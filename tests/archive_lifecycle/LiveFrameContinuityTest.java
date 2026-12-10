package org.qardiocore.lab;

import java.util.Arrays;

/** Ordered preview callbacks, right-padded packets, CRC failure and a shared counter. */
public class LiveFrameContinuityTest {
 static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
 static void feedCounterProof(CounterEvidence evidence,int number,int seconds){
  byte[] part=new byte[18];int crc=CoreDecoder.crc16(part);
  byte[] trailer={(byte)crc,(byte)(crc>>>8),1,18,(byte)number,(byte)(number>>>8),(byte)seconds,(byte)(seconds>>>8),(byte)(seconds>>>16),(byte)(seconds>>>24),(byte)128};
  evidence.feed(part);evidence.feed(trailer);
 }
 static CounterEvidence counterProof(String connection,int number,int seconds){
  CounterEvidence evidence=new CounterEvidence(true);evidence.connection(connection);feedCounterProof(evidence,number,seconds);return evidence;
 }
 static byte[] trailer(byte[] p,int useful,int count,int time,boolean corrupt){
  byte[] covered=new byte[20];System.arraycopy(p,0,covered,0,useful);
  int crc=CoreDecoder.crc16(covered)^(corrupt?1:0);
  return new byte[]{(byte)crc,(byte)(crc>>>8),1,(byte)useful,(byte)count,(byte)(count>>>8),(byte)time,0,0,0,0};
 }
 static CoreDecoder.Result frame(CoreDecoder decoder,LiveTail tail,byte[] p,int useful,int count,int time,boolean corrupt){
  tail.append(PreviewDecoder.decode(p),false);decoder.feed(p);
  CoreDecoder.Result r=decoder.feed(trailer(p,useful,count,time,corrupt));tail.resolve(r);return r;
 }
 public static void main(String[] args)throws Exception{
  LiveTail startup=new LiveTail();CoreDecoder startDecoder=new CoreDecoder();
  byte[] firstData={1,0,32,0,4,0,22,0};
  frame(startDecoder,startup,firstData,8,1,1,true);
  frame(startDecoder,startup,firstData,8,2,2,false);
  check(startup.snapshot()[1][2]==0,"first accepted ECG after startup rejection has no prior accepted sample to gap");
  startup.connectionBoundary();startup.append(new int[]{3},false);
  check(startup.snapshot()[1][4]==LiveTail.CONFIRMED_ECG_GAP,"reconnect after accepted ECG preserves a confirmed boundary");
  CoreDecoder foreign=new CoreDecoder();foreign.feed(firstData);foreign.feed(trailer(firstData,8,10,1,false));
  foreign.feed(firstData);CoreDecoder.Result unpaired=foreign.feed(trailer(firstData,8,12,2,false));
  check(unpaired.counterOnlyBreak,"fixture has counter-only break");LiveTail fresh=new LiveTail();
  fresh.append(PreviewDecoder.decode(firstData),false);fresh.resolve(unpaired);
  check(fresh.snapshot()[1][0]==0,"first accepted preview never asserts prior pending or confirmed continuity");

  LiveTail tail=new LiveTail();CounterEvidence proof=counterProof("a",1,101);
  CoreDecoder decoder=new CoreDecoder(proof::accountsForCurrent);
  byte[] data={1,0,32,0,4,0,22,0}; // two actual preview words, optionally one accepted
  frame(decoder,tail,data,8,65535,100,false);
  check(tail.snapshot()[1][0]==0,"first-ever sample has no prior ECG gap to confirm");
  CoreDecoder.Result shared=frame(decoder,tail,data,8,2,101,false);
  check(shared.sequenceGap&&shared.counterInterleaved&&!shared.breakBefore&&tail.snapshot()[1][2]==0,"CRC-valid interleave stays continuous");
  CoreDecoder.Result missing=frame(decoder,tail,data,8,4,102,false);
  check(missing.sequenceGap&&!missing.counterInterleaved&&missing.breakBefore&&tail.snapshot()[1][4]!=0,"unproven gap on first sample of correct frame");
  frame(decoder,tail,data,8,5,103,true);
  int[][] rejected=tail.snapshot();float[] display=new float[rejected[1].length];Arrays.fill(display,1);
  LiveTail.hideRejected(display,rejected[1]);
  check(Float.isNaN(display[6])&&Float.isNaN(display[7])&&!Float.isNaN(display[5]),"CRC rejection hides precisely provisional interval");
  CoreDecoder.Result after=frame(decoder,tail,data,4,5,103,false);
  int[][] padded=tail.snapshot();
  check(after.accepted&&after.differences.length==1&&padded[0][8]==31&&padded[1][8]==1&&padded[1][9]==LiveTail.REJECTED_PREVIEW,"trailer trim and accepted count");
  frame(decoder,tail,data,8,5,103,false);
  check(tail.snapshot()[1][10]==LiveTail.REJECTED_PREVIEW,"duplicate preview hidden");
  LiveTail late=new LiveTail();CoreDecoder independent=new CoreDecoder();
  frame(independent,late,data,8,65535,100,false);frame(independent,late,data,8,2,101,false);
  check(late.snapshot()[1][2]==LiveTail.CONTINUITY_PENDING,"counter-only discontinuity is explicitly pending, not a confirmed gap");
  check(!LiveTail.resetsDisplayFilter(LiveTail.CONTINUITY_PENDING)&&LiveTail.breaksDisplayedLine(LiveTail.CONTINUITY_PENDING),"pending boundary separates the line without resetting display filter");
  check(LiveTail.resetsDisplayFilter(2)&&LiveTail.resetsDisplayFilter(8),"saved renderer and reconnect boundaries reset baseline");
  check(!LiveTail.resetsDisplayFilter(16)&&!LiveTail.resetsDisplayFilter(32),"proven counter interleave and quality-only annotations do not reset baseline");
  int[] pendingRaw=late.snapshot()[0];int[] noBoundary=new int[pendingRaw.length],pendingFlags=new int[pendingRaw.length];pendingFlags[2]=LiveTail.CONTINUITY_PENDING;
  check(Arrays.equals(DisplayBaseline.render(pendingRaw,noBoundary,false),DisplayBaseline.render(pendingRaw,pendingFlags,false)),"pending boundary does not reset display baseline");
  check(Arrays.equals(new DisplayPipeline().process(pendingRaw,noBoundary,false),new DisplayPipeline().process(pendingRaw,pendingFlags,false)),"pending boundary does not reset causal display filter");
  check(Arrays.equals(LiveDisplayProjection.render(pendingRaw,noBoundary,false),LiveDisplayProjection.render(pendingRaw,pendingFlags,false)),"pending boundary does not reset stable display projection");
  // 5,400 samples represent 27 seconds at the nominal 200 Hz, matching late ACC evidence.
  late.append(new int[5400],false);int[][] afterDelay=late.snapshot();int[] unchanged=afterDelay[0].clone();
  check(afterDelay[1][2]==LiveTail.CONTINUITY_PENDING,"late boundary remains pending while its sample is retained");
  CounterEvidence delayedProof=counterProof("a",1,101);
  check(late.reconcile(delayedProof),"late CRC proof reconciles a retained boundary");
  int[][] reconciled=late.snapshot();check(Arrays.equals(unchanged,reconciled[0])&&reconciled[1][2]==0,"reconciliation changes only the boundary state, not raw samples");
  check(!late.reconcile(delayedProof),"duplicate late proof is idempotent");
  CounterEvidence outOfOrder=new CounterEvidence(true);outOfOrder.connection("a");feedCounterProof(outOfOrder,2,102);long once=outOfOrder.revision();feedCounterProof(outOfOrder,2,102);
  check(outOfOrder.revision()==once,"duplicate CRC-valid ACC evidence is idempotent");feedCounterProof(outOfOrder,1,101);
  check(outOfOrder.accountsForCurrent(65535,2,100,101),"out-of-order auxiliary packets retain their exact valid counter/time evidence");
  outOfOrder.resetStream("b");check(!outOfOrder.accountsForCurrent(65535,2,100,101),"auxiliary evidence is scoped to its connection");
  LiveTail stopped=new LiveTail();CoreDecoder stoppingDecoder=new CoreDecoder();
  frame(stoppingDecoder,stopped,data,8,65535,100,false);frame(stoppingDecoder,stopped,data,8,2,101,false);int[] beforeStop=stopped.snapshot()[0];
  check(stopped.finalizePending(),"finalization closes a pending check after the session drains");LiveTail.Snapshot stoppedSnapshot=stopped.snapshotTimed();
  check(stoppedSnapshot.flags[2]==LiveTail.CONTINUITY_UNRESOLVED&&stoppedSnapshot.pendingContinuityBoundaries==0&&stoppedSnapshot.unresolvedContinuityBoundaries==1&&stoppedSnapshot.confirmedGapBoundaries==0,"stop-before-proof preserves unresolved and independently confirmed states");
  check(Arrays.equals(beforeStop,stopped.snapshot()[0])&&!stopped.finalizePending(),"stop finalization preserves raw samples and is idempotent");
  stopped.append(new int[]{77},false);check(stopped.snapshot()[1][stopped.snapshot()[1].length-1]==0,"finalization does not set a boundary for later session samples");
  late.clear();independent.reset();
  frame(independent,late,data,8,65535,100,false);frame(independent,late,data,8,2,101,false);late.connectionBoundary();
  LiveTail.Snapshot closed=late.snapshotTimed();
  check(!late.reconcile(proof)&&closed.flags[2]==LiveTail.CONTINUITY_UNRESOLVED&&closed.pendingContinuityBoundaries==0&&closed.unresolvedContinuityBoundaries==1,"connection boundary closes pending evidence without inventing a confirmed gap or allowing cross-connection proof");
  check(!LiveTail.resetsDisplayFilter(closed.flags[2])&&LiveTail.breaksDisplayedLine(closed.flags[2]),"closed unresolved boundary remains visually separated without a confirmed-gap filter reset");
  LiveTail confirmed=new LiveTail();CoreDecoder confirmDecoder=new CoreDecoder();frame(confirmDecoder,confirmed,data,8,1,1,false);confirmed.gap();confirmed.append(new int[]{3,4},false);
  check(confirmed.snapshot()[1][2]==LiveTail.CONFIRMED_ECG_GAP&&LiveTail.resetsDisplayFilter(confirmed.snapshot()[1][2]),"actual transport gap remains a confirmed filter boundary");
  check(!confirmed.reconcile(proof)&&confirmed.snapshot()[1][2]==LiveTail.CONFIRMED_ECG_GAP,"counter evidence never clears an independently confirmed transport gap");
  late.clear();independent.reset();
  frame(independent,late,data,8,65535,100,false);frame(independent,late,data,8,2,101,false);late.append(new int[6200],false);
  LiveTail.Snapshot expired=late.snapshotTimed();
  check(!late.reconcile(proof)&&expired.pendingContinuityBoundaries==0,"expired boundary and its mark are evicted with the bounded sample ring");
  System.out.println("PASS live wrap/proven ACC, 27s pending reconciliation, duplicate/out-of-order ACC, stop/reconnect closure, true gaps, bounded ring, rejected previews, raw retained");
 }
}
