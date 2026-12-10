import org.qardiocore.lab.LiveTail;
public class LiveTailCapacityTest {
 public static void main(String[] args){LiveTail t=new LiveTail();int[] v=new int[7000];for(int i=0;i<v.length;i++)v[i]=i;t.append(v,true);LiveTail.Snapshot s=t.snapshotTimed();if(s.values.length!=6180||s.values[0]!=820||s.values[6179]!=6999)throw new AssertionError("bounded tail");t.gap();t.append(new int[]{7000},false);s=t.snapshotTimed();if(s.flags[s.flags.length-1]!=1)throw new AssertionError("gap lost");System.out.println("LiveTailCapacityTest PASS");}
}
