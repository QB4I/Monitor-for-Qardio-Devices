package org.qardiocore.lab;

/** Thread-safe, bounded provisional preview. The accepted recording lives in its own journal. */
public final class LiveTail {
 public interface Clock {long now();}
 public static final int CONFIRMED_ECG_GAP=1;
 public static final int CONTINUITY_UNRESOLVED=1<<22;
 public static final int CONTINUITY_PENDING=1<<23;
 public static final int REJECTED_PREVIEW=1<<24;
 public static final class Snapshot {public int[] values,flags;public long arrivalNs,decodedNs,enqueuedNs;public int pendingContinuityBoundaries,unresolvedContinuityBoundaries,confirmedGapBoundaries;}
 private long arrivalNs,decodedNs,enqueuedNs;
 private final int[] values=new int[6180],flags=new int[6180];
 private static final int CAPACITY=6180;
 private static final class CounterMark {
  final long position,beforeSeconds,afterSeconds,observedAtNs;
  final int before,next;
  CounterMark(long position,CoreDecoder.Result frame,long observedAtNs){
   this.position=position;before=frame.previousCounter;next=frame.envelopeNumber;
   beforeSeconds=frame.previousSeconds;afterSeconds=frame.deviceSecondsRaw;
   this.observedAtNs=observedAtNs;
  }
 }
 private final java.util.ArrayDeque<CounterMark> marks=new java.util.ArrayDeque<>();
 private long appended;
 private int head,count,pending,lastPacket;
 private boolean gap=true,hasAccepted;

 /** A pending counter boundary is visibly separated, but is not a confirmed gap or filter reset. */
 public static boolean isPendingContinuity(int state){return (state&CONTINUITY_PENDING)!=0;}
 public static boolean isUnresolvedContinuity(int state){return (state&CONTINUITY_UNRESOLVED)!=0;}
 public static boolean isConfirmedGap(int state){return (state&CONFIRMED_ECG_GAP)!=0;}
 // Legacy saved-view break bits match RecordingStore.RENDERER_BOUNDARY (2) and
 // CONNECTION_INTERRUPTION (8); quality and proven-interleave bits do not reset.
 public static boolean resetsDisplayFilter(int state){return (state&(CONFIRMED_ECG_GAP|2|8|REJECTED_PREVIEW))!=0;}
 public static boolean breaksDisplayedLine(int state){return isPendingContinuity(state)||isUnresolvedContinuity(state)||resetsDisplayFilter(state);}

 private void discardExpiredMarks(){
  java.util.Iterator<CounterMark> it=marks.iterator();
  while(it.hasNext()){
   CounterMark mark=it.next();
   if(appended-mark.position>count)it.remove();
  }
 }

 public synchronized void clear(){head=count=pending=lastPacket=0;appended=0;marks.clear();gap=true;hasAccepted=false;arrivalNs=decodedNs=enqueuedNs=0;}
 public synchronized void gap(){gap=true;}
 public synchronized void append(int[] samples,boolean boundary){
  gap|=boundary;
  if(samples.length==0)return;
  lastPacket=samples.length;
  pending=Math.min(values.length,pending+samples.length);
  for(int v:samples){
   values[head]=v;flags[head]=gap&&hasAccepted?CONFIRMED_ECG_GAP:0;gap=false;
   appended++;head=(head+1)%values.length;count=Math.min(count+1,values.length);
  }
  discardExpiredMarks();
 }
 private int pendingSlot(int i){return (head-pending+i+values.length)%values.length;}
 private void hide(int from,int to){for(int i=from;i<to;i++)flags[pendingSlot(i)]=REJECTED_PREVIEW;}
 /** Called by the ordered session writer, before later ATT values can enter the ring. */
 public synchronized void resolve(CoreDecoder.Result result){
  if(result==null||result.status.equals("buffered")||result.status.equals("idle"))return;
  if(!result.accepted){
   hide(0,pending);gap=true;
  }else{
   int accepted=result.differences.length;
   int trailing=lastPacket-result.lastPayloadLength/4;
   int first=pending-accepted-trailing;
   if(pending!=accepted || result.breakBefore){
    boolean matched=trailing>=0 && first>=0 && accepted>0;
    for(int i=0;matched && i<accepted;i++)matched=values[pendingSlot(first+i)]==result.differences[i];
    if(matched){
     hide(0,first);hide(first+accepted,pending);
     int slot=pendingSlot(first);
     if(hasAccepted && result.counterOnlyBreak && first==0 && flags[slot]==0){
      flags[slot]=CONTINUITY_PENDING;
      // One bounded mark per retained sample boundary. A delayed proof may
      // reconcile any pending boundary that is still present in this ring.
      if(marks.size()==CAPACITY)marks.removeFirst();
      marks.addLast(new CounterMark(appended-pending+first,result,arrivalNs));
     }else if(hasAccepted && (result.breakBefore || first>0))flags[slot]|=CONFIRMED_ECG_GAP;
     if(trailing>0)gap=true;
    }else{hide(0,pending);gap=true;}
   }
  }
  if(result.accepted)hasAccepted=true;
  pending=lastPacket=0;
 }
 /** Close retained counter checks when evidence can no longer arrive; do not invent a sample gap. */
 private boolean closePendingChecks(){
  boolean changed=false;
  for(CounterMark mark:marks){
   long age=appended-mark.position;
   if(age>0&&age<=count){int slot=(int)((head-age+values.length)%values.length);if(isPendingContinuity(flags[slot])){flags[slot]&=~CONTINUITY_PENDING;flags[slot]|=CONTINUITY_UNRESOLVED;changed=true;}}
  }
  marks.clear();return changed;
 }
 /** Called only after the ordered session writer has drained and finalized its recording. */
 synchronized boolean finalizePending(){return closePendingChecks();}
 /** A reconnect closes checks and sets a true boundary for the first sample on the next connection. */
 synchronized void connectionBoundary(){closePendingChecks();gap=true;}
 /** Late CRC proof applies only to its precise sample ordinal in the current connection. */
 synchronized boolean reconcile(CounterEvidence evidence){
  boolean changed=false;
  java.util.Iterator<CounterMark> it=marks.iterator();
  while(it.hasNext()){
   CounterMark m=it.next();long age=appended-m.position;
    if(age>count || age<=0){it.remove();continue;}
   if(evidence.accountsForCurrent(m.before,m.next,m.beforeSeconds,m.afterSeconds)){
    int slot=(int)((head-age+values.length)%values.length);
    if(isPendingContinuity(flags[slot])){flags[slot]&=~CONTINUITY_PENDING;changed=true;}
    it.remove();
   }
  }
  return changed;
 }
 /** Rejected samples keep their time slots in every display mode, including Raw. */
 public static void hideRejected(float[] display,int[] flags){
  for(int i=0;i<display.length;i++)if((flags[i]&REJECTED_PREVIEW)!=0)display[i]=Float.NaN;
 }
 public synchronized void appendTimed(int[] a,boolean boundary,long arrival,long decoded,Clock clock){append(a,boundary);arrivalNs=arrival;decodedNs=decoded;enqueuedNs=clock.now();}
 public synchronized Snapshot snapshotTimed(){int[][] data=snapshot();Snapshot s=new Snapshot();s.values=data[0];s.flags=data[1];s.arrivalNs=arrivalNs;s.decodedNs=decodedNs;s.enqueuedNs=enqueuedNs;for(int state:s.flags){if(isPendingContinuity(state))s.pendingContinuityBoundaries++;if(isUnresolvedContinuity(state))s.unresolvedContinuityBoundaries++;if(isConfirmedGap(state))s.confirmedGapBoundaries++;}return s;}
 public synchronized int[][] snapshot(){
  int[][] out=new int[2][count];
  for(int i=0;i<count;i++){int at=(head-count+i+values.length)%values.length;out[0][i]=values[at];out[1][i]=flags[at];}
  return out;
 }
}
