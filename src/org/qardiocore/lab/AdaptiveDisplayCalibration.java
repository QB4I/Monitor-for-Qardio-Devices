package org.qardiocore.lab;

import java.util.Arrays;
import java.util.Locale;
import org.json.JSONObject;

/** Bounded display-only estimates over accepted raw difference counts. Never a voltage calibration. */
public final class AdaptiveDisplayCalibration {
 public static final String ALGORITHM="robust-display-1";
 public static final int NOMINAL_SAMPLE_RATE=200,INITIAL_CLEAN_SECONDS=24;
 private static final int BLOCK=200,WINDOW=800;
 private final int[] block=new int[BLOCK];
 private final double[] recent=new double[WINDOW],ranges=new double[5];
 private int used,recentCount,recentHead,rangeCount,rangeHead,settlingBlocks;
 private long samples,sequence,cleanBlocks,boundaries;
 private double baseline=0,gain=100,rawBaseline=Double.NaN,rawRange=Double.NaN,qrs=Double.NaN,noise=Double.NaN,drift=Double.NaN,artifact=0,score=0,previousMedian=Double.NaN;
 private boolean baselineInitialized,seeded,contactKnown,contactGood,eligible;
 private String motion="UNKNOWN",quality="INSUFFICIENT_DATA",reason="INSUFFICIENT_WINDOW";
 private double pendingLargeRange;private int pendingLargeBlocks,consecutiveClean;
 private volatile Snapshot latest;
 private long lastAnalyzedSample,batchExcludedSamples,batchStartSample;private int batchWindows;private boolean batchBoundary,batchUnsafeTail;private String batchReason="";

 public AdaptiveDisplayCalibration(){latest=make();}
 public void reset(){used=recentCount=recentHead=rangeCount=rangeHead=settlingBlocks=0;samples=sequence=cleanBlocks=boundaries=0;baseline=0;gain=100;rawBaseline=rawRange=qrs=noise=drift=previousMedian=Double.NaN;artifact=score=0;baselineInitialized=seeded=contactKnown=contactGood=eligible=false;motion="UNKNOWN";quality="INSUFFICIENT_DATA";reason="INSUFFICIENT_WINDOW";pendingLargeRange=0;pendingLargeBlocks=consecutiveClean=0;lastAnalyzedSample=batchExcludedSamples=0;batchWindows=0;batchBoundary=batchUnsafeTail=false;batchReason="";latest=make();}
 /** Same-device/FW seed only. It never qualifies a new recording as already optimized. */
 public void seed(double typicalQrsAmplitude,double typicalNoise){if(samples!=0)return;if(finite(typicalQrsAmplitude)&&typicalQrsAmplitude>0&&typicalQrsAmplitude<=131070&&finite(typicalNoise)&&typicalNoise>=0&&typicalNoise<=65535){gain=desired(typicalQrsAmplitude,typicalNoise);seeded=true;latest=make();}}
 /** Feed each accepted sample once on its owning recorder worker, never from render/refresh. */
 public Snapshot accept(int[] raw,boolean breakBefore,boolean knownContact,boolean goodContact,String motionState){
  if(raw==null)throw new IllegalArgumentException("raw is null");
  batchExcludedSamples=0;batchStartSample=samples;batchWindows=0;batchBoundary=batchUnsafeTail=false;batchReason="";
  String nextMotion=motion(motionState);boolean contactChanged=contactKnown!=knownContact||contactGood!=goodContact;
  if(breakBefore||contactChanged){batchBoundary=true;boundary(breakBefore?"TRANSPORT_BOUNDARY":"CONTACT_TRANSITION");}
  contactKnown=knownContact;contactGood=goodContact;motion=nextMotion;
  boolean badContact=knownContact&&!goodContact;
  if(badContact){quality="POOR";reason="CONTACT_LOST";eligible=false;score=0;consecutiveClean=0;used=recentCount=recentHead=0;}
  for(int value:raw){
   samples++;
   if(!baselineInitialized){baseline=value;baselineInitialized=true;}
   double cap=Math.max(32,Math.max(gain*4,finite(noise)?noise*16:0));
   double residual=(double)value-baseline;
   // Bounded slew prevents an isolated count spike dragging the baseline for the next minute.
   if(!badContact)baseline+=.005*clamp(residual,-cap,cap);
   if(badContact){batchExcludedSamples++;batchReason="CONTACT_LOST";continue;}
   if(Math.abs((long)value)>=65000||cleanBlocks>0&&Math.abs(residual)>Math.max(32,Math.max(gain*12,finite(noise)?noise*32:0))){batchUnsafeTail=true;if(batchReason.isEmpty())batchReason="EXTREME_OR_OUTLIER_INPUT";}
   block[used++]=value;
   if(used==BLOCK){analyze();used=0;}
  }
  sequence++;latest=make();return latest;
 }
 public Snapshot snapshot(){return latest;}
 private void boundary(String why){boundaries++;used=recentCount=recentHead=0;settlingBlocks=2;consecutiveClean=0;eligible=false;quality="POOR";reason=why;score=0;previousMedian=Double.NaN;pendingLargeBlocks=0;}
 private void analyze(){
  batchWindows++;lastAnalyzedSample=samples;
  double[] sorted=new double[BLOCK],differences=new double[BLOCK-1];for(int i=0;i<BLOCK;i++)sorted[i]=block[i];Arrays.sort(sorted);
  double median=percentile(sorted,.5),range=percentile(sorted,.99)-percentile(sorted,.01);
  for(int i=1;i<BLOCK;i++)differences[i-1]=Math.abs((double)block[i]-block[i-1]);Arrays.sort(differences);
  double floor=Math.max(.5,percentile(differences,.5)/.954);
  int extremes=0,nearLimit=0;double threshold=Math.max(8,Math.max(range*10,floor*32));
  for(int value:block){double a=Math.abs(value-median);if(a>threshold)extremes++;if(Math.abs((long)value)>=65000)nearLimit++;}
  rawBaseline=median;rawRange=range;noise=floor;drift=finite(previousMedian)?Math.abs(median-previousMedian):0;previousMedian=median;artifact=(double)extremes/BLOCK;
  String rejected=null;
  if(nearLimit>0)rejected="EXTREME_DIFFERENCE_COUNTS";
  else if(extremes>0)rejected="ISOLATED_OUTLIER";
  else if("HIGH_MOTION".equals(motion))rejected="HIGH_MOTION";
  else if(range<Math.max(2,floor*6))rejected="NOISE_DOMINANT_OR_FLAT";
  else if(drift>Math.max(32,Math.max(range*2,floor*16)))rejected="BASELINE_TRANSIENT";
  if(rejected==null&&rangeCount>=3){double typical=medianRanges();if(range>typical*6){
   if(pendingLargeBlocks>0&&range>=pendingLargeRange*.65&&range<=pendingLargeRange*1.55)pendingLargeBlocks++;else{pendingLargeRange=range;pendingLargeBlocks=1;}
   if(pendingLargeBlocks<4)rejected="AMPLITUDE_TRANSIENT";else{rangeCount=rangeHead=0;recentCount=recentHead=0;pendingLargeBlocks=0;}
  }else pendingLargeBlocks=0;}
  if(rejected!=null){batchExcludedSamples+=Math.min(BLOCK,samples-batchStartSample);if(batchReason.isEmpty())batchReason=rejected;quality="POOR";reason=rejected;eligible=false;score=0;consecutiveClean=0;recentCount=recentHead=0;settlingBlocks=Math.max(settlingBlocks,1);return;}
  for(int value:block){recent[recentHead]=value-median;recentHead=(recentHead+1)%WINDOW;recentCount=Math.min(WINDOW,recentCount+1);}
  qrs=estimateQrs(floor);
  boolean settling=settlingBlocks>0;if(settlingBlocks>0)settlingBlocks--;
  consecutiveClean++;
  double ratio=(finite(qrs)?qrs:range)/Math.max(.5,floor);
  score=clamp((ratio-4)/16,0,1);
  if(!contactKnown)score=Math.min(score,.55);
  if(settling)score=Math.min(score,.35);
  eligible=contactKnown&&contactGood&&!settling&&recentCount>=WINDOW&&finite(qrs)&&qrs>=floor*6&&score>=.65;
  quality=eligible?"GOOD":score>=.30?"FAIR":"POOR";
  reason=settling?"SETTLING_AFTER_BOUNDARY":!contactKnown?"CONTACT_UNKNOWN":recentCount<WINDOW?"BUILDING_CLEAN_WINDOW":!finite(qrs)?"QRS_ESTIMATE_UNAVAILABLE":score<.65?"LIMITED_SIGNAL_EVIDENCE":"CLEAN_ENGINEERING_WINDOW";
  // A display may improve with unknown contact, but physiology learning remains ineligible.
  double visualAmplitude=finite(qrs)&&qrs>0?qrs:range;
  if(!settling&&score>=.30){
   ranges[rangeHead]=visualAmplitude;rangeHead=(rangeHead+1)%ranges.length;rangeCount=Math.min(ranges.length,rangeCount+1);
   double target=desired(medianRanges(),floor);
   if(rangeCount==1&&!seeded&&cleanBlocks==0)gain=target;
   else{double alpha=cleanBlocks<INITIAL_CLEAN_SECONDS?.18:.06;if(consecutiveClean>=3&&(target>gain*1.8||target<gain*.55))alpha=.25;double delta=clamp((target-gain)*alpha,-gain*.12,gain*.12);gain=clamp(gain+delta,8,200000);}
   // Block-median correction is robust; raw values and archives remain untouched.
   baseline+=.45*(median-baseline);
  }
  if(eligible)cleanBlocks++;else{batchExcludedSamples+=Math.min(BLOCK,samples-batchStartSample);if(batchReason.isEmpty())batchReason=reason;}
 }
 private double estimateQrs(double floor){
  if(recentCount<400)return Double.NaN;
  double[] x=new double[recentCount],a=new double[recentCount];for(int i=0;i<recentCount;i++){int at=(recentHead-recentCount+i+WINDOW)%WINDOW;x[i]=recent[at];a[i]=Math.abs(x[i]);}Arrays.sort(a);
  double threshold=Math.max(floor*6,percentile(a,.95)*.65);double[] peaks=new double[32];int n=0,last=-100;
  for(int i=12;i<x.length-12;i++){
   double v=Math.abs(x[i]);if(v<threshold||v<Math.abs(x[i-1])||v<=Math.abs(x[i+1])||i-last<50)continue;
   double[] local=Arrays.copyOfRange(x,i-12,i+13);Arrays.sort(local);double amplitude=percentile(local,.95)-percentile(local,.05);
   if(amplitude>=floor*6){if(n<peaks.length)peaks[n++]=amplitude;last=i;}
  }
  if(n<2)return Double.NaN;Arrays.sort(peaks,0,n);return n%2==0?(peaks[n/2-1]+peaks[n/2])/2:peaks[n/2];
 }
 private double medianRanges(){double[] a=Arrays.copyOf(ranges,rangeCount);Arrays.sort(a);return percentile(a,.5);}
 private static double desired(double amplitude,double floor){return clamp(Math.max(8,Math.max(amplitude*.85,floor*8)),8,200000);}
 private Snapshot make(){return new Snapshot(samples,sequence,boundaries,cleanBlocks,consecutiveClean,rawBaseline,rawRange,qrs,noise,drift,baseline,gain,score,artifact,quality,motion,contactKnown?(contactGood?"PRESENT":"LOST"):"UNKNOWN",reason,eligible&&batchExcludedSamples==0&&!batchBoundary&&!batchUnsafeTail,cleanBlocks>=INITIAL_CLEAN_SECONDS,settlingBlocks>0,lastAnalyzedSample,batchExcludedSamples,batchWindows,batchBoundary,batchUnsafeTail,batchReason);}
 private static String motion(String s){if(s==null)return"UNKNOWN";s=s.toUpperCase(Locale.US);return s.equals("STILL")||s.equals("LOW_MOTION")||s.equals("ACTIVE")||s.equals("HIGH_MOTION")?s:"UNKNOWN";}
 private static double percentile(double[] a,double p){if(a.length==0)return Double.NaN;double index=(a.length-1)*p;int lo=(int)index;return a[lo]+(a[Math.min(a.length-1,lo+1)]-a[lo])*(index-lo);}
 private static double clamp(double x,double lo,double hi){return Math.max(lo,Math.min(hi,x));}
 private static boolean finite(double v){return !Double.isNaN(v)&&!Double.isInfinite(v);}

 /** Immutable diagnostic estimate. Units are difference counts, counts/nominal-second, or dimensionless. */
 public static final class Snapshot {
  public final long sampleCount,sequence,boundaryCount,statisticsSampleEnd,batchExcludedSamples;public final int batchWindowCount;public final boolean batchHadBoundary,batchHadUnsafeTail;public final String batchExclusionReason;public final double cleanSeconds,cleanConsecutiveSeconds,rawBaseline,rawPeakToPeak,estimatedQrsAmplitude,noiseLevel,baselineDrift,displayBaseline,displayGain,qualityScore,artifactFraction;
  public final String signalQuality,motionState,contactState,reason,calibrationState;public final boolean learningEligible,displayReady;
  private Snapshot(long samples,long sequence,long boundaries,long clean,long consecutive,double rb,double rr,double q,double n,double drift,double db,double dg,double score,double artifact,String quality,String motion,String contact,String reason,boolean eligible,boolean ready,boolean settling,long analyzedEnd,long excluded,int windows,boolean boundary,boolean unsafe,String batchReason){statisticsSampleEnd=analyzedEnd;batchExcludedSamples=excluded;batchWindowCount=windows;batchHadBoundary=boundary;batchHadUnsafeTail=unsafe;batchExclusionReason=batchReason;sampleCount=samples;this.sequence=sequence;boundaryCount=boundaries;cleanSeconds=clean;cleanConsecutiveSeconds=consecutive;rawBaseline=rb;rawPeakToPeak=rr;estimatedQrsAmplitude=q;noiseLevel=n;baselineDrift=drift;displayBaseline=db;displayGain=dg;qualityScore=score;artifactFraction=artifact;signalQuality=quality;motionState=motion;contactState=contact;this.reason=reason;learningEligible=eligible;displayReady=ready;calibrationState=ready?(settling||!eligible?"RECOVERING":"DISPLAY_OPTIMIZED"):"OPTIMIZING_DISPLAY";}
  public JSONObject json(){JSONObject o=new JSONObject();put(o,"algorithm_id",ALGORITHM);put(o,"algorithm_version",1);put(o,"sample_count",sampleCount);put(o,"sequence",sequence);put(o,"boundary_count",boundaryCount);put(o,"raw_baseline",rawBaseline);put(o,"raw_peak_to_peak",rawPeakToPeak);put(o,"estimated_qrs_amplitude",estimatedQrsAmplitude);put(o,"noise_level",noiseLevel);put(o,"baseline_drift_counts_per_nominal_second",baselineDrift);put(o,"display_baseline",displayBaseline);put(o,"display_gain",displayGain);put(o,"display_gain_semantics","renderer_half_range_in_raw_counts");put(o,"display_normalized_gain",1/displayGain);put(o,"baseline_units","raw_difference_counts");put(o,"quality_scope","engineering_display_evidence_not_clinical_confidence");put(o,"statistics_sample_end",statisticsSampleEnd);put(o,"statistics_age_nominal_ms",(sampleCount-statisticsSampleEnd)*5L);put(o,"batch_excluded_samples",batchExcludedSamples);put(o,"batch_window_count",batchWindowCount);put(o,"batch_had_boundary",batchHadBoundary);put(o,"batch_had_unsafe_tail",batchHadUnsafeTail);put(o,"batch_exclusion_reason",batchExclusionReason);put(o,"display_gain_definition","half-range denominator in raw difference counts; not physical voltage gain");put(o,"signal_quality",signalQuality);put(o,"quality_score",qualityScore);put(o,"motion_state",motionState);put(o,"contact_state",contactState);put(o,"artifact_fraction",artifactFraction);put(o,"learning_eligible",learningEligible);put(o,"exclusion_reason",reason);put(o,"clean_seconds",cleanSeconds);put(o,"clean_consecutive_seconds",cleanConsecutiveSeconds);put(o,"calibration_state",calibrationState);put(o,"display_ready",displayReady);put(o,"time_basis","nominal application 200Hz; host arrival is not sample time");put(o,"raw_ecg_mutated",false);put(o,"physical_units_verified",false);return o;}
  private static void put(JSONObject o,String key,Object value){try{if(value instanceof Double&&!finite((Double)value))value=JSONObject.NULL;o.put(key,value);}catch(Exception e){throw new IllegalStateException(e);}}
 }
 /** Local display baseline is independent of learned diagnostics and gain; raw mode is exact. */
 public static float[] render(int[] raw,int[] breaks,boolean rawMode,Snapshot s){
  return DisplayBaseline.render(raw,breaks,rawMode);
 }
}
