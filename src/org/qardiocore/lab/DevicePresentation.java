package org.qardiocore.lab;
import java.util.LinkedHashMap;import java.util.Map;
/** Presentation metadata keyed by verified characteristic, never by arrival count. */
public final class DevicePresentation {
 private final Map<String,String> fields=new LinkedHashMap<>();
 public void clear(){fields.clear();}
 public void accept(String text){for(String[] item:new String[][]{{Protocol.SERIAL.toString(),"Serial"},{Protocol.FW.toString(),"Firmware"},{Protocol.MODEL.toString(),"Model"}}){String prefix=item[0]+" = ";if(text.startsWith(prefix))fields.put(item[1],text.substring(prefix.length()).trim());}}
 public String serial(){return fields.containsKey("Serial")?fields.get("Serial"):"";}
 public String display(){StringBuilder out=new StringBuilder();for(Map.Entry<String,String> e:fields.entrySet()){if(out.length()>0)out.append("\n\n");out.append(e.getKey()).append("\n").append(e.getValue());}return out.toString();}
 public static boolean savedMatch(String savedAddress,String candidate,int rssi){return savedAddress!=null&&!savedAddress.isEmpty()&&savedAddress.equals(candidate);}
 public static boolean serialMatch(String saved,String actual){return saved!=null&&!saved.isEmpty()&&saved.equals(actual);}
}
