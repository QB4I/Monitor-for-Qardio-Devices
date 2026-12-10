package org.qardiocore.lab;
import java.text.DateFormat;
import java.util.*;
import org.json.JSONObject;
/** Read-only conversion of saved device facts into discrete, unit-compatible observations. */
public final class ConsumerMeasurementTrends {
 public static UnifiedTrendModel.Series series(List<JSONObject> facts,String kind,String metric) {
  boolean valid=("TEMPERATURE".equals(kind)&&"temperature".equals(metric))
      ||("BLOOD_PRESSURE".equals(kind)&&Arrays.asList("systolic","diastolic","pulse").contains(metric))
      ||("WEIGHT".equals(kind)&&Arrays.asList("weight","fat","tbw","sm","bmc","impedance_ohm").contains(metric));
  if(!valid)throw new IllegalArgumentException("Unsupported device measurement");
  String title=title(metric),chosen=null,device=null; ArrayList<UnifiedTrendModel.Point> points=new ArrayList<>();
  if(facts!=null) for(JSONObject item:facts) {
   if(item==null||!kind.equals(item.optString("kind")))continue;
   String identity=item.optString("device_identity");if(device==null)device=identity;else if(!device.equals(identity))continue;
   JSONObject v=item.optJSONObject("values"); if(v==null)continue;
   Object raw=v.opt(metric); if(!(raw instanceof Number))continue;
   double value=((Number)raw).doubleValue(); long time=item.optLong("timestamp_ms");
   if(time<=0||Double.isNaN(value)||Double.isInfinite(value))continue;
   String unit=unit(item,v,metric); boolean convertedF=false;
   if(metric.equals("temperature")){
    if(unit.equalsIgnoreCase("F")||unit.equalsIgnoreCase("\u00b0F")){value=(value-32)*5/9;convertedF=true;unit="\u00b0C";}
    else if(unit.equalsIgnoreCase("C")||unit.equalsIgnoreCase("\u00b0C"))unit="\u00b0C";
    else continue;
   }
   if(chosen==null)chosen=unit;
   if(!chosen.equalsIgnoreCase(unit))continue;
   String basis=item.optString("timestamp_basis");
   String timeLabel=basis.equals("DEVICE_MEASUREMENT_TIME")?"Measured":basis.equals("HOST_ARRIVAL")?"Received":"Recorded";
   String details=title+": "+String.format(Locale.getDefault(),"%.1f",value)+(unit.isEmpty()?" - unit not verified":" "+unit)
       +(convertedF?" (converted from "+String.format(Locale.getDefault(),"%.1f",((Number)raw).doubleValue())+" °F)":"")+"\n"+timeLabel+" "+DateFormat.getDateTimeInstance().format(new Date(time))
       +"\nDevice-reported value"+(metric.equals("sm")||metric.equals("bmc")?" - experimental":"")
       +(item.optString("duplicate_status").startsWith("AMBIGUOUS")?"\nRepeat status uncertain":"");
   points.add(new UnifiedTrendModel.Point(time,value,item.optString("device_identity"),kind,item.optString("event_id"),item.optString("units_qualification"),unit,timeLabel,true,details));
  }
  return new UnifiedTrendModel.Series(metric,title,chosen==null?"":chosen.isEmpty()?"Unit not verified":chosen,"","Device-reported",points,UnifiedTrendModel.MAX_DISPLAY_POINTS);
 }
 private static String unit(JSONObject item,JSONObject v,String metric) {
  boolean b200=item.optString("provenance").startsWith("B200_");String unit="";
  if(metric.equals("temperature"))unit=v.optString("unit","");
  else if(metric.equals("weight"))unit=item.optString("source_weight_unit",v.optString("weight_unit",v.optString("unit","")));
  else if(metric.equals("systolic")||metric.equals("diastolic"))unit=v.optString("pressure_units",v.optString("units",""));
  else if(metric.equals("pulse"))unit=v.optString("pulse_units","");
  else if(metric.equals("impedance_ohm"))unit=v.optString("impedance_unit",b200?"\u03a9":"");
  else if(metric.equals("fat")||metric.equals("tbw")||metric.equals("sm"))unit=v.optString(metric+"_unit",b200?"%":"");
  else if(metric.equals("bmc"))unit=v.optString("bmc_unit","");
  if(unit.equalsIgnoreCase("UNKNOWN")||unit.equalsIgnoreCase("NOT_REPORTED"))return "";
  return unit.trim();
 }
 private static String title(String metric) {
  if(metric.equals("temperature"))return "Temperature over time";
  if(metric.equals("weight"))return "Weight over time";
  if(metric.equals("fat"))return "Body fat over time";
  if(metric.equals("tbw"))return "Body water over time";
  if(metric.equals("sm"))return "Skeletal muscle over time";
  if(metric.equals("bmc"))return "Bone value over time";
  if(metric.equals("impedance_ohm"))return "Impedance over time";
  if(metric.equals("systolic"))return "Systolic pressure over time";
  if(metric.equals("diastolic"))return "Diastolic pressure over time";
  if(metric.equals("pulse"))return "Pulse over time";
  throw new IllegalArgumentException("Unsupported metric");
 }
 private static long[] bounds(UnifiedTrendModel.Series s){
  long min=Long.MAX_VALUE,max=0;for(UnifiedTrendModel.Point p:s.points){min=Math.min(min,p.timestampMs);max=Math.max(max,p.timestampMs);}
  if(max==0){long now=System.currentTimeMillis();return new long[]{now-3600000,now};}
  long span=max-min,pad=span==0?60000:Math.max(1000,(long)Math.ceil(span*.08));
  return new long[]{Math.max(1,min-pad),max>Long.MAX_VALUE-pad?Long.MAX_VALUE:max+pad};
 }
 public static long start(UnifiedTrendModel.Series s){return bounds(s)[0];}
 public static long end(UnifiedTrendModel.Series s){return bounds(s)[1];}
 private ConsumerMeasurementTrends(){}
}
