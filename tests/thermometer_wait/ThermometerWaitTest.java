import org.qardiocore.lab.PeripheralSessionPolicy;
import org.qardiocore.lab.PeripheralSessionPolicy.*;
public class ThermometerWaitTest {
 static class Clock implements PeripheralSessionPolicy.Clock { long now; public long elapsedRealtimeMs(){return now;} }
 static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
 static PeripheralSessionPolicy ready(Clock c,String family){PeripheralSessionPolicy p=new PeripheralSessionPolicy("test",family,c);p.begin();p.transportConnected();p.markReady();return p;}
 public static void main(String[] args){
  for(long seconds:new long[]{0,30,60,90,120,180}){
   Clock c=new Clock(); PeripheralSessionPolicy p=ready(c,"THERMOMETER");c.now=seconds*1000;
   check(!p.tick(),"early timeout "+seconds);p.activity(Activity.VALID_RESULT);
   check(p.snapshot().state==State.RESULT_RECEIVED,"result "+seconds);p.resultHandled();
   check(p.snapshot().state==State.READY,"ready after result");check(p.snapshot().remainingMs==240000,"result resets wait");
  }
  Clock c=new Clock();PeripheralSessionPolicy p=new PeripheralSessionPolicy("test","THERMOMETER",c);p.begin();
  c.now=30000;check(!p.tick(),"setup still active");p.transportConnected();p.markReady();check(p.snapshot().remainingMs==240000,"setup consumed wait");
  c.now=269999;check(!p.tick(),"before boundary");c.now=270000;check(p.tick(),"at boundary");check(p.snapshot().lastEndReason==EndReason.IDLE_TIMEOUT,"no-result expiry");
  c=new Clock();p=ready(c,"THERMOMETER");p.end(EndReason.USER_STOP);check(p.tick()&&p.snapshot().lastEndReason==EndReason.USER_STOP,"cancel");
  c=new Clock();p=ready(c,"THERMOMETER");c.now=90000;check(p.transportLost(EndReason.UNEXPECTED_DISCONNECT),"disconnect");
  p.beginReconnectAttempt();p.connectAttemptStarted();p.transportConnected();c.now=150000;p.markReady();check(p.snapshot().remainingMs==240000,"reconnect readiness");
  c=new Clock();p=ready(c,"ARM");c.now=100000;p.transportLost(EndReason.UNEXPECTED_DISCONNECT);p.beginReconnectAttempt();p.connectAttemptStarted();p.transportConnected();c.now=150000;p.markReady();check(p.snapshot().remainingMs==150000,"other family unchanged");
  System.out.println("ThermometerWaitTest PASS");
 }
}
