package org.qardiocore.lab;
import java.util.*;
/** Independent validated ACC evidence. A counter jump alone is never a sample-loss count. */
public final class CounterEvidence {
 private String connection="";private final ArrayList<byte[]> pending=new ArrayList<>();private final LinkedHashSet<String> valid=new LinkedHashSet<>();
 private final boolean streaming;
 private long revision;
 long revision(){return revision;}
 public CounterEvidence(){this(false);}
 CounterEvidence(boolean streaming){this.streaming=streaming;}
 void resetStream(String id){connection=id;pending.clear();valid.clear();}
 boolean accountsForCurrent(int previous,int next,long before,long after){
  return !connection.isEmpty()&&accountsFor(connection,previous,next,before,after);
 }
 private void remember(String key){
  if(streaming){
   if(valid.add(key))revision++;
   if(valid.size()>64){Iterator<String> it=valid.iterator();it.next();it.remove();}
  }else if(valid.size()<32768){valid.add(key);}
 }
 public void connection(String id){if(!id.equals(connection)){connection=id;pending.clear();}}
 public void feed(byte[] value){
  if(value.length!=11){if(value.length<1||value.length>18||pending.size()>=255)pending.clear();else pending.add(value.clone());return;}
  int count=value[2]&255,last=value[3]&255,number=(value[4]&255)|((value[5]&255)<<8),type=value[10]&255;long seconds=(value[6]&255L)|((value[7]&255L)<<8)|((value[8]&255L)<<16)|((value[9]&255L)<<24);
  if(count>0&&count==pending.size()&&last>0&&last<=18&&type==128&&number>0){byte[] padded=new byte[count*18];boolean ok=true;for(int i=0;i<count;i++){byte[] b=pending.get(i);int size=i==count-1?last:18;if(b.length<size||i<count-1&&b.length!=18){ok=false;break;}System.arraycopy(b,0,padded,i*18,size);}if(ok&&CoreDecoder.crc16(padded)==((value[0]&255)|((value[1]&255)<<8)))remember(key(connection,number,seconds));}
  pending.clear();
 }
 /** Consume only complete raw ACC notifications. A malformed fragment invalidates the pending frame. */
 public void acceptEvent(String line){
  String uuid=Protocol.ACC.toString();
  int key=line.indexOf("\"uuid\"");
  if(key<0)return;
  int colon=line.indexOf(':',key+6);
  int quote=colon<0?-1:line.indexOf('"',colon+1);
  if(quote<0||!line.regionMatches(true,quote+1,uuid,0,uuid.length()))return;
  try{
   org.json.JSONObject event=new org.json.JSONObject(line);
   if(!"notification".equals(event.optString("event_type"))||!Protocol.ACC.toString().equalsIgnoreCase(event.optString("uuid")))return;
   String id=event.optString("connection_id");
   String hex=event.optString("value_hex");
   connection(id);
   if(id.isEmpty()||hex.isEmpty()||hex.length()>36){pending.clear();return;}
   feed(Protocol.unhex(hex));
  }catch(org.json.JSONException|IllegalArgumentException invalid){pending.clear();}
 }
 private static String key(String connection,int number,long seconds){return connection+":"+number+":"+seconds;}
 public boolean accountsFor(String id,int previous,int next,long previousSeconds,long nextSeconds){
  if(previous<1||next<1||previousSeconds>nextSeconds||nextSeconds-previousSeconds>10)return false;
  int number=previous==65535?1:previous+1,steps=0;
  while(number!=next){if(++steps>32)return false;boolean found=false;for(long time=previousSeconds;time<=nextSeconds+1;time++)if(valid.contains(key(id,number,time))){found=true;break;}if(!found)return false;number=number==65535?1:number+1;}
  return steps>0;
 }
}
