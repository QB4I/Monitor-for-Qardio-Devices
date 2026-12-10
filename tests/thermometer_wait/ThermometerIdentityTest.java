import org.qardiocore.lab.*;
import org.json.JSONObject;
import java.nio.file.Files;
import java.util.*;
public class ThermometerIdentityTest {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 public static void main(String[] args)throws Exception {
  byte[] stale={2,0x6d,1,0,(byte)0xff,(byte)0xda,7,1,2,3,4,5};
  ThermometerPacket packet=ThermometerPacket.parse(stale);
  check(packet.deviceTime.startsWith("2010"),"stale device timestamp retained");
  JSONObject a=ThermometerMeasurement.record(packet,"redacted","session-a",1,1000000);
  JSONObject b=ThermometerMeasurement.record(packet,"redacted","session-a",2,1003000);
  JSONObject c=ThermometerMeasurement.record(packet,"redacted","session-b",1,1004000);
  check(!a.getString("source_event_id").equals(b.getString("source_event_id")),"same-session arrivals unique");
  check(!a.getString("source_event_id").equals(c.getString("source_event_id")),"later sessions unique");
  check(a.getJSONObject("values").getString("raw_hex").equals(ThermometerPacket.hex(stale)),"raw retained");
  check(a.getJSONObject("values").getString("freshness_status").startsWith("UNKNOWN"),"freshness unknown");
  check(a.getJSONObject("values").getString("device_timestamp_status").equals("UNVERIFIED_DEVICE_CLOCK"),"clock unverified");
  ThermometerBurstFilter filter=new ThermometerBurstFilter();
  check(!filter.coalesce(stale,1000000000L),"first accepted");
  check(filter.coalesce(stale,2999999999L),"burst coalesced");
  check(filter.coalesce(stale,3000000000L),"boundary coalesced");
  check(!filter.coalesce(stale,3000000001L),"later identical report preserved");
  filter.reset();check(!filter.coalesce(stale,3000000002L),"reconnect accepted");
  byte[] altered=stale.clone();altered[1]++;
  check(!filter.coalesce(altered,3000000003L),"different payload accepted");
  try{ThermometerPacket.parse(new byte[]{2,1});throw new AssertionError("invalid accepted");}catch(IllegalArgumentException expected){}
  ConsumerMeasurementStore store=new ConsumerMeasurementStore(Files.createTempDirectory("thermometer-identity-").toFile());
  check(store.put(a)==ConsumerMeasurementStore.Outcome.ADDED,"first");
  check(store.put(a)==ConsumerMeasurementStore.Outcome.DUPLICATE,"same observation idempotent");
  check(store.put(b)==ConsumerMeasurementStore.Outcome.ADDED,"later same session");
  check(store.put(c)==ConsumerMeasurementStore.Outcome.ADDED,"later session");
  check(store.listForSession("session-a",50).size()==2,"session history");
  List<JSONObject> exported=new ArrayList<>();store.visit(exported::add);
  check(exported.size()==3,"history export visitor");
  for(JSONObject v:exported)check(v.getJSONObject("values").getString("raw_hex").equals(ThermometerPacket.hex(stale)),"export raw");
  System.out.println("ThermometerIdentityTest PASS");
 }
}
