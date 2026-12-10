import java.util.Arrays;
import org.qardiocore.lab.LiveDisplayProjection;
public class LiveDisplayProjectionTest {
 public static void main(String[] args){
  int[] a=new int[900],flags=new int[900];for(int i=0;i<a.length;i++)a[i]=(int)(10000*Math.sin(i*.07)+i*31);flags[0]=1;flags[550]=1;
  float[] p=LiveDisplayProjection.render(a,flags,false);if(!Float.isNaN(p[899])||!Float.isNaN(p[810])||Float.isNaN(p[809])||Float.isNaN(p[549]))throw new AssertionError("maturity or closed segment");
  int[] b=Arrays.copyOf(a,940),f=Arrays.copyOf(flags,940);for(int i=900;i<940;i++)b[i]=(int)(10000*Math.sin(i*.07)+i*31);float[] q=LiveDisplayProjection.render(b,f,false);for(int i=0;i<810;i++)if(Float.floatToIntBits(p[i])!=Float.floatToIntBits(q[i]))throw new AssertionError("overlap "+i);
  float[] r=LiveDisplayProjection.render(a,flags,true);for(int i=0;i<a.length;i++)if(r[i]!=a[i])throw new AssertionError("raw "+i);
  int[] changed=a.clone();for(int i=550;i<a.length;i++)changed[i]+=100000;float[] g=LiveDisplayProjection.render(changed,flags,false);for(int i=0;i<550;i++)if(p[i]!=g[i])throw new AssertionError("crossed gap "+i);
  System.out.println("LiveDisplayProjectionTest PASS");
 }
}
