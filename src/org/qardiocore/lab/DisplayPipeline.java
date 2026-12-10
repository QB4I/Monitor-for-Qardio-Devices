package org.qardiocore.lab;
import java.util.Arrays;
/** Display-only causal baseline and robust scale. Inputs are never modified; NaN breaks segments. */
public final class DisplayPipeline {
 private double baseline,scale=100;private boolean initialized;
 public DisplayPipeline(){}
 DisplayPipeline(double precedingBaseline){if(!Double.isNaN(precedingBaseline)){baseline=precedingBaseline;initialized=true;}}
 /** Causal estimate in raw counts. NaN means no preceding sample is available. */
 static double nextBaseline(double previous,int sample,boolean boundary){
  return boundary||Double.isNaN(previous)?sample:previous+.01*(sample-previous);
 }
 public void reset(){initialized=false;scale=100;}
 public float[] process(int[] raw,int[] gaps,boolean rawMode){float[] out=new float[raw.length];for(int i=0;i<raw.length;i++){baseline=nextBaseline(baseline,raw[i],!initialized||gaps!=null&&LiveTail.resetsDisplayFilter(gaps[i]));initialized=true;out[i]=(float)(rawMode?raw[i]:raw[i]-baseline);}return out;}
 public double gain(float[] values){float[] a=new float[values.length];int n=0;for(float v:values)if(!Float.isNaN(v))a[n++]=Math.abs(v);if(n==0)return scale;Arrays.sort(a,0,n);double desired=Math.max(50,a[Math.min(n-1,(int)(n*.90))]*1.8);scale+=.15*(desired-scale);return scale;}
 public double baseline(){return baseline;}
 public double scale(){return scale;}
}
