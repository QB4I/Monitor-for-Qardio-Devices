package org.qardiocore.lab;
import org.json.JSONObject;
/** Exploratory relative raw-count motion features. No physical g scale or activity claim. */
public final class MotionFeatures {
 public static final String VERSION="raw-relative-motion-1";
 private long count,stationary,high,orientation;private double mean,m2;private double[] previous;
 public void add(double x,double y,double z){
  if(Double.isNaN(x)||Double.isInfinite(x)||Double.isNaN(y)||Double.isInfinite(y)||Double.isNaN(z)||Double.isInfinite(z)||x< -32768||x>32767||y< -32768||y>32767||z< -32768||z>32767)return;
  double norm=Math.sqrt(x*x+y*y+z*z);count++;double delta=norm-mean;mean+=delta/count;m2+=delta*(norm-mean);
  if(previous!=null){double dx=x-previous[0],dy=y-previous[1],dz=z-previous[2];double scale=Math.max(Math.sqrt(previous[0]*previous[0]+previous[1]*previous[1]+previous[2]*previous[2]),1.0);double ratio=Math.sqrt(dx*dx+dy*dy+dz*dz)/scale;if(ratio<=0.02)stationary++;if(ratio>=0.30)high++;double priorNorm=Math.sqrt(previous[0]*previous[0]+previous[1]*previous[1]+previous[2]*previous[2]);double denominator=norm*priorNorm;if(denominator>0&&(x*previous[0]+y*previous[1]+z*previous[2])/denominator<0.8660254)orientation++;}
  previous=new double[]{x,y,z};
 }
 public JSONObject snapshot(){JSONObject out=new JSONObject();double still=count>1?(double)stationary/(count-1):0,hi=count>1?(double)high/(count-1):0;String state=count<30?"UNKNOWN":still>=0.90?"STILL":hi>=0.20?"HIGH_MOTION":hi>=0.05?"ACTIVE":"LOW_MOTION";put(out,"sample_count",count);put(out,"raw_magnitude_mean",count>0?mean:JSONObject.NULL);put(out,"raw_magnitude_variance",count>1?m2/(count-1):JSONObject.NULL);put(out,"stationary_fraction",count>1?still:JSONObject.NULL);put(out,"high_motion_fraction",count>1?hi:JSONObject.NULL);put(out,"orientation_changes",orientation);put(out,"motion_state",state);put(out,"algorithm_version",VERSION);put(out,"units","raw_counts");put(out,"confidence","EXPLORATORY_UNTRAINED");put(out,"activity_classification_validated",false);return out;}
 private static void put(JSONObject out,String key,Object value){try{out.put(key,value);}catch(Exception e){throw new IllegalStateException(e);}}
}
