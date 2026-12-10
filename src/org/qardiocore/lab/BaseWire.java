package org.qardiocore.lab;
import java.util.*;import java.nio.charset.*;import java.text.*;import org.json.*;
/** Independent B200 wire codec. Protocol reference and limitations: BASE2_PROTOCOL.md. */
public final class BaseWire {
 public static final String USERS="9891780f-831e-4741-a2e8-c4a7956cc31e";
 public static byte[] command(int code,byte[] arguments){byte[] out=new byte[3+arguments.length];out[2]=(byte)code;System.arraycopy(arguments,0,out,3,arguments.length);return out;}
 public static byte[] integer(int code,long value){if(value<0||value>0xffffffffL)throw new IllegalArgumentException("Integer outside unsigned wire range");byte[] b=new byte[4];for(int i=0;i<4;i++)b[i]=(byte)(value>>>(8*i));return command(code,b);}
 public static byte[] configuration(boolean enabled){return command(10,new byte[]{(byte)(enabled?1:0)});}
 public static byte[] identity(boolean reset,String nonce){if(!nonce.matches("[a-zA-Z0-9]{16}"))throw new IllegalArgumentException("Invalid nonce");byte[] b=new byte[17];b[0]=(byte)(reset?1:0);System.arraycopy(nonce.getBytes(StandardCharsets.US_ASCII),0,b,1,16);return command(16,b);}
 public static List<byte[]> chunks(int target,byte[] data){if(target!=2||data.length==0||data.length>4096)throw new IllegalArgumentException("Invalid user-config transfer");ArrayList<byte[]> result=new ArrayList<>();for(int start=0;start<data.length;start+=15){int count=Math.min(15,data.length-start);byte[] args=new byte[count+2];args[0]=(byte)(32|(start>>>8));args[1]=(byte)start;System.arraycopy(data,start,args,2,count);result.add(command(4,args));}return result;}
 public static byte[] legacyClear(int target){if(target!=1&&target!=2)throw new IllegalArgumentException();return command(4,new byte[]{(byte)(target<<4),0});}
 public static int[] reply(byte[] data){return data!=null&&data.length>=4&&data[0]==0&&data[1]==0?new int[]{data[2]&255,data[3]}:null;}
 public static String scaleName(String text){String n=Normalizer.normalize(text==null?"":text,Normalizer.Form.NFD).toLowerCase(Locale.ROOT);StringBuilder b=new StringBuilder();for(int i=0;i<n.length()&&b.length()<6;i++){char c=n.charAt(i);if(c>='a'&&c<='z'||c>='0'&&c<='9')b.append(c);}return b.length()==0?"user":b.toString();}
 public static int birthday(String iso,long now)throws Exception{if(iso==null||iso.trim().isEmpty())return 0;SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);format.setLenient(false);format.setTimeZone(TimeZone.getTimeZone("UTC"));if(!iso.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new IllegalArgumentException("Use YYYY-MM-DD");long ms=format.parse(iso).getTime();if(ms>now||ms<format.parse("1900-01-01").getTime())throw new IllegalArgumentException("Birthday outside supported range");long days=(ms-format.parse("1899-12-31").getTime())/86400000L;return (int)(days+(days>=60?1:0));}
 public static JSONObject object(byte[] bytes)throws Exception{if(bytes==null||bytes.length==0||bytes.length>65536)throw new IllegalArgumentException("Invalid JSON length");String s=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();int end=s.length();while(end>0&&(s.charAt(end-1)==0||Character.isWhitespace(s.charAt(end-1))))end--;s=s.substring(0,end).trim();if(!s.startsWith("{")||!s.endsWith("}"))throw new IllegalArgumentException("Expected JSON object");return new JSONObject(s);}
 public static final class Person {
  public final int id,height,units,born;public final boolean male;public final String name,token;
  public Person(int id,String name,boolean male,int height,int born,int units,String token){if(id<=0||height<50||height>250||born<0||units<0||units>2||token==null||!token.matches("[a-f0-9]{32}"))throw new IllegalArgumentException("Invalid scale profile");this.id=id;this.name=scaleName(name);this.male=male;this.height=height;this.born=born;this.units=units;this.token=token;}
  public String signature(){return id+":"+name+":"+male+":"+height+":"+born+":"+units;}
  String encoded(){return "{\"id\":"+JSONObject.quote(""+id)+",\"name\":"+JSONObject.quote(name)+",\"male\":\""+(male?1:0)+"\",\"height\":\""+height+"\",\"born\":\""+born+"\",\"units\":\""+units+"\",\"goal\":\"0\",\"rate\":\"0\",\"token\":"+JSONObject.quote(token)+",\"ui\":\"4\"}";}
 }
 public static final class Users {
  public final List<Long> ids=new ArrayList<>();public final boolean impedance,haptic;
  public Users(byte[] bytes)throws Exception{JSONObject o=object(bytes);JSONArray a=o.getJSONArray("users");if(a.length()>100)throw new IllegalArgumentException("Excessive slots");for(int i=0;i<a.length();i++){JSONObject u=a.getJSONObject(i);String id=u.optString("id","");if(id.isEmpty()&&u.length()==0){ids.add(null);continue;}if(!id.matches("[0-9]+")&&id.matches("[0-9]+[^0-9]"))id=id.substring(0,id.length()-1);if(!id.matches("[0-9]+"))throw new IllegalArgumentException("Invalid slot identity");long value=Long.parseLong(id);if(value<=0)throw new IllegalArgumentException("Invalid slot ID");if(ids.contains(value))throw new IllegalArgumentException("Ambiguous duplicate slots");ids.add(value);}impedance=flag(o,"z");haptic=flag(o,"haptic");}
  private boolean flag(JSONObject o,String k)throws Exception{String value=o.optString(k,"1");if(!value.equals("0")&&!value.equals("1"))throw new IllegalArgumentException("Invalid scale flag");return value.equals("1");}
 }
 public static byte[] registration(Person person,Users users,boolean z,boolean haptic){int slot=users.ids.indexOf((long)person.id);StringBuilder s=new StringBuilder("{\"z\":\"").append(z?1:0).append("\",\"haptic\":\"").append(haptic?1:0).append("\",");if(slot<0)s.append("\"add\":").append(person.encoded());else{ s.append("\"users\":[");for(int i=0;i<users.ids.size();i++){if(i>0)s.append(',');s.append(i==slot?person.encoded():"{}");}s.append(']');}return s.append('}').toString().getBytes(StandardCharsets.UTF_8);}
 public static long time(String id,long now){if(id==null||!id.matches("[0-9]{11,80}"))return 0;try{long ms=Long.parseLong(id.substring(id.length()-10))*1000;return ms>=1420070400000L&&ms<=now+86400000L?ms:0;}catch(NumberFormatException e){return 0;}}
 // Preserve unknown measurement keys without allowing accidental credential exposure in exports.
 private static JSONObject safeMeasurement(JSONObject source)throws Exception {
  JSONObject out=new JSONObject();java.util.Iterator<String> keys=source.keys();
  while(keys.hasNext()){String key=keys.next(),lower=key.toLowerCase(java.util.Locale.ROOT);Object value=source.get(key);
   if(lower.contains("token")||lower.contains("password")||lower.contains("passphrase")||lower.contains("ssid")||lower.contains("credential")||lower.contains("secret"))value="[REDACTED]";
   else if(value instanceof JSONObject)value=safeMeasurement((JSONObject)value);
   else if(value instanceof org.json.JSONArray)value=safeArray((org.json.JSONArray)value);
   out.put(key,value);
  }return out;
 }
 private static org.json.JSONArray safeArray(org.json.JSONArray source)throws Exception{org.json.JSONArray out=new org.json.JSONArray();for(int i=0;i<source.length();i++){Object value=source.get(i);if(value instanceof JSONObject)value=safeMeasurement((JSONObject)value);else if(value instanceof org.json.JSONArray)value=safeArray((org.json.JSONArray)value);out.put(value);}return out;}
 public static final class Reading {
  public final String id;public final Long user;public final long time;public final JSONObject values,reported;
  public Reading(byte[] data,long now)throws Exception{JSONObject o=object(data);id=o.optString("id","");if(id.length()>80)throw new IllegalArgumentException("Invalid result identity");Double weight=number(o,"weight");if(weight==null||weight<=0||weight>500)throw new IllegalArgumentException("Invalid weight");String u=o.isNull("userid")?"":o.optString("userid","").trim();if(!u.isEmpty()&&!u.matches("[0-9]{1,19}"))throw new IllegalArgumentException("Invalid assignment");user=u.isEmpty()?null:Long.valueOf(u);time=BaseWire.time(id,now);JSONObject sanitized=safeMeasurement(o);reported=new JSONObject();for(String k:new String[]{"weight","bmi","z","fat","tbw","sm","bmc","mt","algorithm"})if(o.has(k))reported.put(k,sanitized.get(k));values=new JSONObject().put("weight",weight).put("unit","kg");Double z=number(o,"z");boolean valid=z!=null&&z>=150&&z<=1500;values.put("impedance_valid",valid);if(valid){values.put("impedance_ohm",z);for(String k:new String[]{"fat","tbw","sm"}){Double v=number(o,k);if(v!=null&&v>0&&v<100)values.put(k,v);}Double bone=number(o,"bmc");if(bone!=null&&bone>0&&bone<weight)values.put("bmc",bone);}values.put("raw_measurement",sanitized).put("reported_fields",reported).put("composition_qualification","DEVICE_REPORTED; sm skeletal interpretation and bmc kg are upstream inferences, not independently calibrated");}
 }
 private static Double number(JSONObject o,String k){if(o.isNull(k))return null;try{double v=Double.parseDouble(o.get(k).toString());return !Double.isNaN(v)&&!Double.isInfinite(v)?v:null;}catch(Exception e){return null;}}
 public static String stateName(int n){switch(n){case 0:return "Idle";case 1:return "Configuring";case 2:return "Ready to weigh";case 3:return "Measuring";case 6:return "Result ready";case 12:return "Going to sleep";default:return "Unknown scale state "+n;}}
 private BaseWire(){}
}
