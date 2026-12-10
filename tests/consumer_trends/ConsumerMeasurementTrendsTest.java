import java.util.*;
import org.json.JSONObject;
import org.qardiocore.lab.*;
public class ConsumerMeasurementTrendsTest {
 static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
 static JSONObject fact(String kind,long t,String metric,double value,String unit,String basis)throws Exception{
  JSONObject v=new JSONObject().put(metric,value);
  if(kind.equals("TEMPERATURE"))v.put("unit",unit);else v.put(metric+"_unit",unit);
  return new JSONObject().put("kind",kind).put("timestamp_ms",t).put("timestamp_basis",basis).put("values",v);
 }
 public static void main(String[] a)throws Exception {
  List<JSONObject> input=Arrays.asList(fact("TEMPERATURE",1000000,"temperature",37,"C","HOST_ARRIVAL"),fact("TEMPERATURE",1020000,"temperature",98.6,"F","DEVICE_MEASUREMENT_TIME"),fact("TEMPERATURE",1040000,"temperature",99,"?","HOST_ARRIVAL"));
  UnifiedTrendModel.Series s=ConsumerMeasurementTrends.series(input,"TEMPERATURE","temperature");
  check(s.points.size()==2,"unknown unit omitted");
  check(Math.abs(s.points.get(1).value-37)<0.00001,"fahrenheit conversion");
  check(s.points.get(1).details.contains("converted from"),"conversion disclosed");
  check(s.points.get(0).timestampMs==1000000&&s.points.get(1).timestampMs==1020000,"actual timestamps");
  check(s.points.get(0).details.contains("Received")&&s.points.get(1).details.contains("Measured"),"time provenance");
  check(ConsumerMeasurementTrends.start(s)==998400&&ConsumerMeasurementTrends.end(s)==1021600,"proportional time bounds");
  List<JSONObject> weights=Arrays.asList(fact("WEIGHT",1000000,"fat",24,"%","HOST_ARRIVAL"),fact("WEIGHT",2000000,"fat",3,"kg","HOST_ARRIVAL"));
  check(ConsumerMeasurementTrends.series(weights,"WEIGHT","fat").points.size()==1,"incompatible units separated");
  check(ConsumerMeasurementTrends.series(Collections.<JSONObject>emptyList(),"TEMPERATURE","temperature").points.isEmpty(),"empty");
  JSONObject invalid=fact("TEMPERATURE",0,"temperature",34,"C","HOST_ARRIVAL");
  check(ConsumerMeasurementTrends.series(Arrays.asList(invalid),"TEMPERATURE","temperature").points.isEmpty(),"invalid timestamp omitted");
  JSONObject ambiguous=fact("TEMPERATURE",2000000,"temperature",36,"C","HOST_ARRIVAL").put("duplicate_status","AMBIGUOUS_NO_DEVICE_EVENT_ID_PRESERVED");
  check(ConsumerMeasurementTrends.series(Arrays.asList(ambiguous),"TEMPERATURE","temperature").points.get(0).details.contains("uncertain"),"ambiguous repeats qualified");
  JSONObject unknown=fact("WEIGHT",2000000,"bmc",2.3,"","HOST_ARRIVAL");
  check(ConsumerMeasurementTrends.series(Arrays.asList(unknown),"WEIGHT","bmc").unit.equals("Unit not verified"),"unknown unit qualified");
  try{ConsumerMeasurementTrends.series(input,"ACTIVITY","temperature");throw new AssertionError("invalid kind accepted");}catch(IllegalArgumentException expected){}
  JSONObject single=fact("TEMPERATURE",3000000,"temperature",36,"C","HOST_ARRIVAL").put("device_identity","one");
  UnifiedTrendModel.Series one=ConsumerMeasurementTrends.series(Arrays.asList(single),"TEMPERATURE","temperature");
  check(one.points.size()==1&&ConsumerMeasurementTrends.start(one)<3000000&&ConsumerMeasurementTrends.end(one)>3000000,"single point bounds");
  JSONObject other=fact("TEMPERATURE",3001000,"temperature",36,"C","HOST_ARRIVAL").put("device_identity","two");
  check(ConsumerMeasurementTrends.series(Arrays.asList(single,other),"TEMPERATURE","temperature").points.size()==1,"device identities not mixed");
  if(a.length>0){
   JSONObject fixture=new JSONObject(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(a[0])),"UTF-8"));
   String hex=fixture.getString("raw_hex"); byte[] bytes=new byte[hex.length()/2];
   for(int i=0;i<bytes.length;i++)bytes[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
   ThermometerPacket packet=ThermometerPacket.parse(bytes);
   JSONObject captured=ThermometerMeasurement.record(packet,"test-redacted","fixture",1,fixture.getLong("wall_ms"));
   UnifiedTrendModel.Series saved=ConsumerMeasurementTrends.series(Arrays.asList(captured),"TEMPERATURE","temperature");
   check(saved.points.size()==1&&saved.points.get(0).timestampMs==fixture.getLong("wall_ms"),"captured packet and reception timestamp");
   check(Math.abs(saved.points.get(0).value-packet.celsius())<0.00001,"captured packet value unchanged");
   check(saved.points.get(0).details.contains("Received"),"captured timestamp basis");
  }
  System.out.println("ConsumerMeasurementTrendsTest PASS");
 }
}
