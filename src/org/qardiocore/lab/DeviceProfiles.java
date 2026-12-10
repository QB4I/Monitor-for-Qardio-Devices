package org.qardiocore.lab;
import android.content.*;import org.json.*;import java.util.*;
/** Serial is persistent identity; address is only a reconnect locator. */
public final class DeviceProfiles {
 private final SharedPreferences prefs;
 public DeviceProfiles(Context c){prefs=c.getSharedPreferences("core_profiles",0);}
 public JSONArray all(){try{return new JSONArray(prefs.getString("profiles","[]"));}catch(Exception e){return new JSONArray();}}
 public JSONObject bySerial(String serial){JSONArray a=all();for(int i=0;i<a.length();i++){JSONObject p=a.optJSONObject(i);if(p!=null&&p.optString("serial").equals(serial))return p;}return null;}
 public JSONObject byAddress(String address){JSONArray a=all();for(int i=0;i<a.length();i++){JSONObject p=a.optJSONObject(i);if(p!=null&&p.optString("address").equals(address))return p;}return null;}
 public void save(JSONObject value){JSONArray a=all(),out=new JSONArray();boolean replaced=false;for(int i=0;i<a.length();i++){JSONObject p=a.optJSONObject(i);if(p==null)continue;if(p.optString("serial").equals(value.optString("serial"))){for(String field:new String[]{"nickname","inventory_id","battery_state"})if(!value.has(field))Session.put(value,field,p.opt(field));out.put(value);replaced=true;}else out.put(p);}if(!replaced)out.put(value);prefs.edit().putString("profiles",out.toString()).apply();}
 public void nickname(String serial,String name){JSONObject p=bySerial(serial);if(p!=null){Session.put(p,"nickname",name.trim().substring(0,Math.min(60,name.trim().length())));save(p);}}
 public void inventory(String serial,String id,String name){JSONObject p=bySerial(serial);if(p!=null){Session.put(p,"inventory_id",id.trim().substring(0,Math.min(60,id.trim().length())));Session.put(p,"nickname",name.trim().substring(0,Math.min(60,name.trim().length())));save(p);}}
 public static String title(JSONObject p){return ConsumerCopy.deviceTitle(p.optString("nickname"),p.optString("serial"));}
}
