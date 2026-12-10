package org.qardiocore.lab;
/** Factual interval arithmetic only. No beat detector or diagnostic classification is implied. */
public final class MeasurementModel {
 public static final class Result {public int intervals;public double meanRrMs,meanHr,minHr,maxHr,rmssd,sdnn;}
 public static Result intervals(double[] rrMs){Result r=new Result();if(rrMs==null||rrMs.length<2)throw new IllegalArgumentException("At least two validated intervals required");double sum=0,diff=0;r.minHr=Double.POSITIVE_INFINITY;for(int i=0;i<rrMs.length;i++){double x=rrMs[i];if(Double.isNaN(x)||Double.isInfinite(x)||x<=0)throw new IllegalArgumentException("Invalid RR");sum+=x;r.minHr=Math.min(r.minHr,60000/x);r.maxHr=Math.max(r.maxHr,60000/x);if(i>0)diff+=(x-rrMs[i-1])*(x-rrMs[i-1]);}r.intervals=rrMs.length;r.meanRrMs=sum/rrMs.length;r.meanHr=60000/r.meanRrMs;double variance=0;for(double x:rrMs)variance+=(x-r.meanRrMs)*(x-r.meanRrMs);r.sdnn=Math.sqrt(variance/(rrMs.length-1));r.rmssd=Math.sqrt(diff/(rrMs.length-1));return r;}
 private MeasurementModel(){}
}
