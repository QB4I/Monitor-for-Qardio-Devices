package org.qardiocore.lab;
import java.util.TreeMap;
/** Display-only local median subtraction. Nominal 200 Hz, not a diagnostic ECG filter. */
public final class DisplayBaseline {
 public static final String ALGORITHM="local-median-display-1";
 public static final int SMOOTH_RADIUS=30; // Short smoothing prevents baseline from following a narrow QRS on a slope.
 public static final int RADIUS=60; // 121 points: approximately 0.605 nominal seconds.
 private DisplayBaseline(){}
 public static float[] render(int[] raw,int[] breaks,boolean rawMode){
  if(raw==null||breaks!=null&&breaks.length!=raw.length)throw new IllegalArgumentException("Display array shape");
  float[] result=new float[raw.length];double[] medians=new double[raw.length];
  if(rawMode){for(int i=0;i<raw.length;i++)result[i]=raw[i];return result;}
  int start=0;
  while(start<raw.length){int end=start+1;while(end<raw.length&&(breaks==null||!LiveTail.resetsDisplayFilter(breaks[end])))end++;
   if(end==start+1){result[start]=0;start=end;continue;}
   Median window=new Median();int left=start,right=start;
   for(int i=start;i<end;i++){
    int wantedLeft=Math.max(start,i-RADIUS),wantedRight=Math.min(end,i+RADIUS+1);
    while(right<wantedRight)window.add(raw[right++]);
    while(left<wantedLeft)window.remove(raw[left++]);
    medians[i]=window.value();
   }
   int smoothLeft=start,smoothRight=start;double total=0;
   for(int i=start;i<end;i++){int wantedLeft=Math.max(start,i-SMOOTH_RADIUS),wantedRight=Math.min(end,i+SMOOTH_RADIUS+1);while(smoothRight<wantedRight)total+=medians[smoothRight++];while(smoothLeft<wantedLeft)total-=medians[smoothLeft++];result[i]=(float)((double)raw[i]-total/(smoothRight-smoothLeft));}
   start=end;
  }
  return result;
 }
 /** Two counted ordered halves keep O(log window) updates and bounded live memory. */
 private static final class Median {
  private final TreeMap<Integer,Integer> low=new TreeMap<>(),high=new TreeMap<>();
  private int lowSize,highSize;
  private static void add(TreeMap<Integer,Integer> map,int value){Integer count=map.get(value);map.put(value,count==null?1:count+1);}
  private static void remove(TreeMap<Integer,Integer> map,int value){Integer count=map.get(value);if(count==null)throw new IllegalStateException("Missing median value");if(count==1)map.remove(value);else map.put(value,count-1);}
  void add(int value){if(lowSize==0||value<=low.lastKey()){add(low,value);lowSize++;}else{add(high,value);highSize++;}balance();}
  void remove(int value){if(low.containsKey(value)){remove(low,value);lowSize--;}else{remove(high,value);highSize--;}balance();}
  private void balance(){while(lowSize>highSize+1){int value=low.lastKey();remove(low,value);lowSize--;add(high,value);highSize++;}while(lowSize<highSize){int value=high.firstKey();remove(high,value);highSize--;add(low,value);lowSize++;}}
  double value(){if(lowSize==0)throw new IllegalStateException("Empty display window");return lowSize==highSize?((double)low.lastKey()+high.firstKey())/2.0:low.lastKey();}
 }
}
