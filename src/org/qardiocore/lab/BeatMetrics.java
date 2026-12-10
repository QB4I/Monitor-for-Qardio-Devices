package org.qardiocore.lab;
import java.util.*;
/** Experimental, quality-gated slope detector on accepted raw counts at app-derived 200 Hz.
 * Not a diagnostic classifier. Thresholds are engineering gates, not medical normal ranges.
 */
public final class BeatMetrics {
 public static final class Result {public String quality="Poor",reason="Insufficient accepted ECG";public double hr=Double.NaN,meanHr=Double.NaN,minHr=Double.NaN,maxHr=Double.NaN,rrMs=Double.NaN,rmssd=Double.NaN,sdnn=Double.NaN;public int beats,windowSamples;public int[] peaks=new int[0],peakRawCounts=new int[0];public double[] intervalsMs=new double[0];}
 public static Result analyze(int[] x,boolean contact){Result r=new Result();r.windowSamples=x.length;if(!contact){r.reason="Contact unavailable or poor";return r;}if(x.length<1200)return r;
  int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;double[] energy=new double[x.length];for(int v:x){min=Math.min(min,v);max=Math.max(max,v);}if((long)max-min>20000){r.reason="Large raw artifact";return r;}
  for(int i=2;i<x.length-2;i++){double sum=0;for(int j=i-2;j<=i+2;j++)if(j>0)sum+=Math.abs((double)x[j]-x[j-1]);energy[i]=sum/5;}
  double[] sorted=energy.clone();Arrays.sort(sorted);double threshold=Math.max(12,Math.max(sorted[(int)(sorted.length*.90)]*.7,sorted[sorted.length/2]*6));ArrayList<Integer> peaks=new ArrayList<>();
  for(int i=3;i<x.length-3;i++)if(energy[i]>=threshold&&energy[i]>=energy[i-1]&&energy[i]>energy[i+1]){if(!peaks.isEmpty()&&i-peaks.get(peaks.size()-1)<50){int last=peaks.size()-1;if(energy[i]>energy[peaks.get(last)])peaks.set(last,i);}else peaks.add(i);}
  if(peaks.size()<6){r.reason="Too few distinguishable beats";return r;}double[] amplitudes=new double[peaks.size()];for(int i=0;i<amplitudes.length;i++)amplitudes[i]=energy[peaks.get(i)];Arrays.sort(amplitudes);double typical=amplitudes[amplitudes.length/2];ArrayList<Integer> retained=new ArrayList<>();for(int i:peaks)if(energy[i]>=typical*.45)retained.add(i);
  if(retained.size()<6||typical<30){r.reason="Weak or inconsistent slope evidence";return r;}double[] rr=new double[retained.size()-1];double sum=0;for(int i=0;i<rr.length;i++){rr[i]=(retained.get(i+1)-retained.get(i))*5.0;if(rr[i]<300||rr[i]>2000){r.reason="Interval outside detector validation range";return r;}sum+=rr[i];}
  MeasurementModel.Result m=MeasurementModel.intervals(rr);if(m.sdnn/m.meanRrMs>.25){r.quality="Fair";r.reason="Irregular/ambiguous intervals; metrics withheld";return r;}
  r.quality=retained.size()==peaks.size()?"Good":"Fair";r.reason="Experimental estimate; no clinical validation";r.hr=60000/rr[rr.length-1];r.meanHr=m.meanHr;r.minHr=m.minHr;r.maxHr=m.maxHr;r.rrMs=rr[rr.length-1];r.beats=retained.size();r.peaks=new int[retained.size()];r.peakRawCounts=new int[r.peaks.length];for(int i=0;i<r.peaks.length;i++){r.peaks[i]=retained.get(i);r.peakRawCounts[i]=x[r.peaks[i]];}r.intervalsMs=rr.clone();
  // Short windows do not establish HRV. Never expose 10-second RMSSD as a validated trend.
  if(sum>=60000){r.rmssd=m.rmssd;r.sdnn=m.sdnn;}return r;
 }
 private final int[] tail=new int[12800];private int count;public volatile Result latest=new Result();
 public void reset(){count=0;latest=new Result();}
 public void add(int[] values,boolean gap,boolean contact){if(gap)reset();int keep=Math.min(count,tail.length-Math.min(values.length,tail.length));if(keep>0)System.arraycopy(tail,count-keep,tail,0,keep);int n=Math.min(values.length,tail.length);System.arraycopy(values,values.length-n,tail,keep,n);count=keep+n;latest=analyze(Arrays.copyOf(tail,count),contact);if(latest.reason.equals("Large raw artifact")||!contact)count=0;}
}
