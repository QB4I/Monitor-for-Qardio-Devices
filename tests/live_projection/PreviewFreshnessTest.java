import org.qardiocore.lab.PreviewFreshness;
public class PreviewFreshnessTest {
 public static void main(String[] args){long now=10000000000L;if(PreviewFreshness.fresh(now,0)||PreviewFreshness.fresh(now,now+1)||PreviewFreshness.fresh(now,now-2000000001L)||!PreviewFreshness.fresh(now,now-2000000000L)||!PreviewFreshness.fresh(now,now))throw new AssertionError("freshness boundary");if(PreviewFreshness.fresh(now,now-3000000000L)||!PreviewFreshness.fresh(now+1,now))throw new AssertionError("old then new");System.out.println("PreviewFreshnessTest PASS");}
}
