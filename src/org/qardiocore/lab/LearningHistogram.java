package org.qardiocore.lab;

import java.util.*;
import org.json.*;

/** Bounded, mergeable engineering distributions. Quantiles are approximate bin centers. */
public final class LearningHistogram {
 public static final int BINS=256;
 private final String metric;private final double min,max;private final boolean logarithmic;private final long[] bins=new long[BINS];private long count;
 public LearningHistogram(String metric){this.metric=metric;double lo=0,hi=1;boolean log=false;
  if(metric.equals("mean_hr_bpm")){lo=20;hi=276;}else if(metric.equals("rr_ms")){lo=250;hi=3050;}
  else if(metric.equals("rmssd_ms")||metric.equals("sdnn_ms")||metric.equals("rmssd_fragment_ms")||metric.equals("sdnn_fragment_ms")){lo=0;hi=1024;}
  else if(metric.equals("raw_baseline")||metric.equals("display_baseline")){lo=-65536;hi=65536;}
  else if(metric.equals("quality_score")||metric.equals("contact_fraction")){lo=0;hi=1;}
  else {lo=0;hi=131072;log=true;}min=lo;max=hi;logarithmic=log;
 }
 public boolean add(double value){if(!finite(value)||value<min||value>max)return false;double u=logarithmic?Math.log1p(value)/Math.log1p(max):(value-min)/(max-min);int at=Math.min(BINS-1,Math.max(0,(int)(u*BINS)));if(count==Long.MAX_VALUE||bins[at]==Long.MAX_VALUE)throw new IllegalStateException("Histogram count overflow");bins[at]++;count++;return true;}
 public void merge(LearningHistogram other){if(!metric.equals(other.metric))throw new IllegalArgumentException("Metric histogram mismatch");for(int i=0;i<BINS;i++){if(Long.MAX_VALUE-bins[i]<other.bins[i])throw new IllegalArgumentException("Histogram overflow");bins[i]+=other.bins[i];}if(Long.MAX_VALUE-count<other.count)throw new IllegalArgumentException("Histogram overflow");count+=other.count;}
 public JSONObject json()throws JSONException{JSONObject o=new JSONObject().put("metric",metric).put("version",1);JSONArray a=new JSONArray();for(int i=0;i<BINS;i++)if(bins[i]>0)a.put(new JSONArray().put(i).put(bins[i]));return o.put("counts",a);}
 public static LearningHistogram read(JSONObject o)throws JSONException{LearningHistogram h=new LearningHistogram(o.getString("metric"));if(o.optInt("version")!=1)throw new IllegalArgumentException("Unsupported histogram version");JSONArray a=o.getJSONArray("counts");if(a.length()>BINS)throw new IllegalArgumentException("Histogram bound");boolean[] seen=new boolean[BINS];for(int i=0;i<a.length();i++){JSONArray row=a.getJSONArray(i);int at=row.getInt(0);long n=row.getLong(1);if(row.length()!=2||at<0||at>=BINS||seen[at]||n<=0||Long.MAX_VALUE-h.count<n)throw new IllegalArgumentException("Invalid histogram bin");seen[at]=true;h.bins[at]=n;h.count+=n;}return h;}
 public long count(){return count;}
 private double center(int i){double u=(i+.5)/BINS;return logarithmic?Math.expm1(u*Math.log1p(max)):min+u*(max-min);}
 private double quantile(long[] values,double q){long n=0;for(long x:values)n+=x;if(n==0)return Double.NaN;long rank=Math.min(n-1,Math.max(0,(long)Math.floor((n-1)*q)));long seen=0;for(int i=0;i<BINS;i++){seen+=values[i];if(seen>rank)return center(i);}return center(BINS-1);}
 public JSONObject summary()throws JSONException{JSONObject out=new JSONObject().put("observations",count).put("approximate",true).put("method","fixed_histogram_256_bin_centers_robust_mad_v1");if(count==0)return out.put("status","INSUFFICIENT_DATA");double median=quantile(bins,.5);ArrayList<double[]> deviations=new ArrayList<>();for(int i=0;i<BINS;i++)if(bins[i]>0)deviations.add(new double[]{Math.abs(center(i)-median),bins[i]});Collections.sort(deviations,(a,b)->Double.compare(a[0],b[0]));long target=(count-1)/2,acc=0;double mad=0;for(double[] row:deviations){acc+=(long)row[1];if(acc>target){mad=row[0];break;}}
  double resolution=logarithmic?Math.max(1,Math.abs(median)*.1):(max-min)/BINS;double cutoff=Math.max(6*mad,Math.max(resolution*4,metric.equals("mean_hr_bpm")?8:metric.equals("rr_ms")?80:0));if(logarithmic)cutoff=Math.max(cutoff,Math.abs(median)*.75);long[] retained=bins.clone();long excluded=0;if(count>=9)for(int i=0;i<BINS;i++)if(Math.abs(center(i)-median)>cutoff){excluded+=retained[i];retained[i]=0;}
  return out.put("status","OBSERVATIONAL_NOT_CLINICAL").put("median",quantile(retained,.5)).put("p10",quantile(retained,.1)).put("p25",quantile(retained,.25)).put("p75",quantile(retained,.75)).put("p90",quantile(retained,.9)).put("mad",mad).put("robust_distance_limit",cutoff).put("statistical_outliers_excluded",excluded).put("usable_observations",count-excluded);
 }
 public static boolean finite(double v){return !Double.isNaN(v)&&!Double.isInfinite(v);}
}
