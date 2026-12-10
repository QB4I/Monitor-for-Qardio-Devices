package org.qardiocore.lab;
import android.content.*;import org.json.*;import java.security.SecureRandom;
/** Local-only, additive scale settings. Tokens never enter exported diagnostics. */
public final class BaseProfileStore {
 private final SharedPreferences prefs,person;private final String serial;private final SecureRandom random=new SecureRandom();
 public BaseProfileStore(Context c,String serial){if(serial==null||serial.isEmpty())throw new IllegalArgumentException("Missing scale serial");this.serial=serial;prefs=c.getSharedPreferences("base_profiles_v1",0);person=c.getSharedPreferences("base_person_v1",0);}
 private String key(String k){return serial+":"+k;}
 public static boolean personReady(Context c){return c.getSharedPreferences("base_person_v1",0).getBoolean("complete",false);}
 public BaseWire.Person profile()throws Exception{if(!person.getBoolean("complete",false))throw new IllegalStateException("Set up your local scale profile first");int id=prefs.getInt(key("id"),0);String token=prefs.getString(key("token"),"");if(id==0||token.isEmpty()){id=1+random.nextInt(Integer.MAX_VALUE-1);token=nonce()+nonce();if(!prefs.edit().putInt(key("id"),id).putString(key("token"),token).commit())throw new IllegalStateException("Cannot preserve local profile identity");}return new BaseWire.Person(id,person.getString("name","user"),person.getBoolean("male",false),person.getInt("height",0),BaseWire.birthday(person.getString("birthday",""),System.currentTimeMillis()),person.getInt("units",0),token);}
 public String nonce(){byte[] b=new byte[8];random.nextBytes(b);StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return s.toString();}
 public String known(){return prefs.getString(key("signature"),"");}public boolean select(){return prefs.getBoolean(key("select"),false);}public boolean guests(){return prefs.getBoolean(key("guests"),false);}public boolean force(){return prefs.getBoolean(key("force"),false);}
 public Boolean pending(String k){int v=prefs.getInt(key("pending_"+k),-1);return v<0?null:v==1;}
 public void applied(String signature,boolean z,boolean h){if(!prefs.edit().putString(key("signature"),signature).putBoolean(key("z"),z).putBoolean(key("haptic"),h).remove(key("pending_z")).remove(key("pending_haptic")).remove(key("force")).commit())throw new IllegalStateException("Profile checkpoint failed");}
 public void reset(){SharedPreferences.Editor e=prefs.edit().remove(key("signature")).putBoolean(key("force"),true);for(String k:new String[]{"z","haptic"})if(prefs.contains(key(k)))e.putInt(key("pending_"+k),prefs.getBoolean(key(k),false)?1:0);if(!e.commit())throw new IllegalStateException("Reset checkpoint failed");}
 public void preferences(boolean select,boolean guests,Boolean z,Boolean h,boolean force){SharedPreferences.Editor e=prefs.edit().putBoolean(key("select"),select).putBoolean(key("guests"),guests);if(z!=null)e.putInt(key("pending_z"),z?1:0);if(h!=null)e.putInt(key("pending_haptic"),h?1:0);if(force)e.putBoolean(key("force"),true);if(!e.commit())throw new IllegalStateException("Cannot save scale settings");}
 public String description(){return "Scale "+serial+" · local profile "+prefs.getInt(key("id"),0)+"\nImpedance: "+(prefs.contains(key("z"))?(prefs.getBoolean(key("z"),false)?"on":"off"):"not read yet")+" · vibration: "+(prefs.contains(key("haptic"))?(prefs.getBoolean(key("haptic"),false)?"on":"off"):"not read yet");}
 public void observed(boolean z,boolean h){prefs.edit().putBoolean(key("z"),z).putBoolean(key("haptic"),h).apply();}
}
