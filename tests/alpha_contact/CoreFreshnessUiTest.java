import org.qardiocore.lab.*;
public class CoreFreshnessUiTest {
 static final long S=1000000000L;
 static void equal(String want,String got){if(!want.equals(got))throw new AssertionError("Expected: "+want+"; got: "+got);}
 public static void main(String[] args){
  CoreFreshness f=new CoreFreshness();f.recordingStarted(S);
  equal("No recent valid ECG. Last valid ECG: time unavailable. Bluetooth notifications may continue without usable ECG.",CoreFreshnessUi.description(f.snapshot(20*S,true,true,false,0,0,0,"")));
  f.notification("ECG",20*S);f.rejectedEcg("incomplete","",2,1,20*S);
  equal("Recent ECG data failed integrity checks or is incomplete. Last valid ECG: time unavailable.",CoreFreshnessUi.description(f.snapshot(20*S,true,true,false,0,0,0,"")));
  equal("Disconnected · retry timing unavailable · attempt 1. Last valid ECG: time unavailable.",CoreFreshnessUi.description(f.snapshot(20*S,true,false,true,1,Long.MAX_VALUE,0,"")));
  f.acceptedEcg(2*S,1);
  equal("Disconnected for 2 min · next retry in 2 sec · attempt 2. Last valid ECG: 2 min ago.",CoreFreshnessUi.description(f.snapshot(122*S,true,false,true,2,123*S+1000000,60*S,"")));
  equal("Core disconnected · last valid ECG: just now.",CoreFreshnessUi.description(f.snapshot(3*S,true,false,false,0,0,0,"")));
  equal("Last valid ECG: just now.",CoreFreshnessUi.description(f.snapshot(3*S,true,true,false,0,0,0,"")));
  System.out.println("CORE_FRESHNESS_UI_PASS");
 }
}
