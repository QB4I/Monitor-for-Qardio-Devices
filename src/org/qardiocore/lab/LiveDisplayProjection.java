package org.qardiocore.lab;
/** Display-only bounded projection; accepted and archived samples are unchanged. */
public final class LiveDisplayProjection {
 public static final int CONTEXT=DisplayBaseline.RADIUS+DisplayBaseline.SMOOTH_RADIUS;
 private LiveDisplayProjection(){}
 public static float[] render(int[] raw,int[] breaks,boolean rawMode){
  float[] out=DisplayBaseline.render(raw,breaks,rawMode);
  if(!rawMode){int start=raw.length;while(start>0&&(start==raw.length||breaks==null||!LiveTail.resetsDisplayFilter(breaks[start])))start--;int end=Math.max(start,raw.length-CONTEXT);for(int i=end;i<raw.length;i++)out[i]=Float.NaN;}
  return out;
 }
}
