package org.qardiocore.lab;
import java.util.*;
/** One transaction per scale, with firmware acknowledgements distinct from GATT completion. */
public final class BaseSessionController {
 public interface Port {
  void write(byte[] data);void read(String channel);void event(String name,String detail);void close(String reason);
  default void observed(boolean impedance,boolean haptic){}
  void registered(String signature,boolean impedance,boolean haptic);void resetDone(boolean confirmed);
  String save(BaseWire.Reading reading,boolean guest,boolean offline)throws Exception;
 }
 public enum Phase { NEW, CLOCK, LIST, ENTER, CHUNKS, IDENTITY, RECLOCK, EXIT, READY, RESET_IDENTITY, RESET_ACK, LEGACY_USERS, LEGACY_WIFI, LEGACY_IDENTITY, CLOSED }
 private final Port port;private final BaseWire.Person person;private final String known,nonce;private final Boolean requestedZ,requestedH;private final boolean select,saveGuests,force;private final int resetMode;
 private Phase phase=Phase.NEW;private long deadline,nextRead,guestEnd,guestPoll;private int listAttempts,state=-1,resultAttempts,chunk;private boolean inConfig,writeDone,ackSeen,dirty,initialResult=true,readPending,closed;private boolean writtenZ,writtenH;private List<byte[]> frames;private BaseWire.Reading guest;private final Set<String> observed=new HashSet<>();
 public BaseSessionController(Port port,BaseWire.Person person,String known,Boolean z,Boolean h,boolean select,boolean saveGuests,boolean force,int resetMode,String nonce){this.port=port;this.person=person;this.known=known;requestedZ=z;requestedH=h;this.select=select;this.saveGuests=saveGuests;this.force=force;this.resetMode=resetMode;this.nonce=nonce;}
 public Phase phase(){return phase;}public boolean ready(){return phase==Phase.READY;}public int state(){return state;}public boolean safeReconnectAfterTransportLoss(){if(resetMode!=0||phase!=Phase.READY||inConfig)return false;resolveGuest();return guest==null;}
 private void phase(Phase p,long now,long timeout){phase=p;deadline=timeout==0?0:now+timeout;port.event("phase",p.name());}
 private void send(byte[] bytes){writeDone=false;ackSeen=false;port.write(bytes);}
 public void start(long now,long wall){if(phase!=Phase.NEW)throw new IllegalStateException();phase(Phase.CLOCK,now,10000);send(BaseWire.integer(12,wall/1000));}
 private void enter(long now){phase(Phase.ENTER,now,10000);send(BaseWire.configuration(true));}
 private void list(long now){phase(Phase.LIST,now,5000);port.read("USERS");}
 public void written(int code,int status,long now,long wall){if(closed)return;if(status!=0){fail("GATT write failed: "+status);return;}writeDone=true;
 switch(phase){case CLOCK:if(code==12){if(resetMode!=0||force||!person.signature().equals(known))enter(now);else{listAttempts=0;list(now);}}break;
 case ENTER:if(state==1)entered(now);else port.read("STATE");break;
 case CHUNKS:case LEGACY_USERS:case LEGACY_WIFI:if(code==4&&ackSeen)advanceChunk(now,wall);break;
 case IDENTITY:if(code==16){phase(Phase.RECLOCK,now,10000);send(BaseWire.integer(12,wall/1000));}break;
 case RECLOCK:if(code==12)exit(now);break;
 case EXIT:if(code==10)port.read("STATE");break;
 case RESET_IDENTITY:if(code==16){phase(Phase.RESET_ACK,now,10000);send(BaseWire.command(17,new byte[0]));}break;
 case RESET_ACK:if(code==17&&ackSeen)resetComplete(true);break;
 case LEGACY_IDENTITY:if(code==16)resetComplete(false);break;
 default:break;}}
 private void entered(long now){inConfig=true;if(resetMode==1){phase(Phase.RESET_IDENTITY,now,10000);send(BaseWire.identity(true,nonce));}else if(resetMode==2){phase(Phase.LEGACY_USERS,now,3000);send(BaseWire.legacyClear(2));}else{listAttempts=0;list(now);}}
 public void state(int value,long now){if(closed)return;boolean first=state==-1;boolean changed=state!=value;state=value;port.event("scale_state",BaseWire.stateName(value));if(phase==Phase.ENTER&&value==1&&writeDone)entered(now);else if(phase==Phase.EXIT&&(value==0||value==2||value==3||value==6)&&writeDone){if(dirty)port.registered(person.signature(),writtenZ,writtenH);becomeReady(now);}else if(phase==Phase.READY&&!first&&changed&&value==6){initialResult=false;resultAttempts=0;requestResult();}else if(value==12&&phase==Phase.READY){resolveGuest();port.event("scale_sleep","Scale sleeping; logical session remains open");}}
 public void users(byte[] bytes,int status,long now){if(phase!=Phase.LIST)return;try{if(status!=0)throw new IllegalArgumentException();BaseWire.Users users=new BaseWire.Users(bytes);port.observed(users.impedance,users.haptic);writtenZ=requestedZ==null?users.impedance:requestedZ;writtenH=requestedH==null?users.haptic:requestedH;boolean exists=users.ids.contains((long)person.id);boolean update=force||!person.signature().equals(known)||writtenZ!=users.impedance||writtenH!=users.haptic;
 port.event("user_config_read","success; slots="+users.ids.size());port.event("profile_decision",!exists?"ADD":update?"UPDATE":"NONE");
 if(!exists||update){if(!inConfig){enter(now);return;}frames=BaseWire.chunks(2,BaseWire.registration(person,users,writtenZ,writtenH));chunk=0;dirty=true;phase(Phase.CHUNKS,now,3000);send(frames.get(0));port.event("profile_chunk","index=0; total="+frames.size());}else if(inConfig)exit(now);else becomeReady(now);
 }catch(Exception bad){port.event("user_config_read","unusable; never treated as empty");if(++listAttempts>=3){fail("Cannot read scale profiles; no profile added");return;}deadline=0;nextRead=now+5000;}}
 private void exit(long now){phase(Phase.EXIT,now,10000);send(BaseWire.configuration(false));}
 private void becomeReady(long now){phase(Phase.READY,now,0);inConfig=false;if(select)port.write(BaseWire.integer(20,person.id));port.event("ready","Local BLE ready; Wi-Fi not required");initialResult=true;resultAttempts=0;port.read("STATE");requestResult();}
 public void engineering(byte[] bytes,long now,long wall){int[] reply=BaseWire.reply(bytes);if(reply==null){port.event("engineering_stream","non-command data");return;}int code=reply[0],value=reply[1];port.event("engineering_ack","command="+code+"; value="+value);if(code==4&&(phase==Phase.CHUNKS||phase==Phase.LEGACY_USERS||phase==Phase.LEGACY_WIFI)){if(value!=0){fail(value==-2?"Scale user slots are full; no retry":"Scale rejected configuration: "+value);return;}ackSeen=true;if(writeDone)advanceChunk(now,wall);}else if(code==17&&phase==Phase.RESET_ACK){if(value!=0){fail("Reset response not successful: "+value);return;}ackSeen=true;if(writeDone)resetComplete(true);}}
 private void advanceChunk(long now,long wall){if(phase==Phase.LEGACY_USERS){phase(Phase.LEGACY_WIFI,now,3000);send(BaseWire.legacyClear(1));return;}if(phase==Phase.LEGACY_WIFI){phase(Phase.LEGACY_IDENTITY,now,10000);send(BaseWire.identity(true,nonce));return;}chunk++;if(chunk<frames.size()){phase(Phase.CHUNKS,now,3000);send(frames.get(chunk));port.event("profile_chunk","index="+chunk+"; total="+frames.size());}else{phase(Phase.IDENTITY,now,10000);send(BaseWire.identity(false,nonce));}}
 private void requestResult(){if(!readPending){readPending=true;port.read("RESULT");}}
 public void result(byte[] bytes,int status,long now,long wall){readPending=false;if(phase!=Phase.READY)return;try{if(status!=0)throw new IllegalArgumentException();BaseWire.Reading reading=new BaseWire.Reading(bytes,wall);boolean offline=initialResult&&(reading.time==0||Math.abs(wall-reading.time)>120000);initialResult=false;String key=reading.id+":"+reading.user+":"+reading.values.toString();if(observed.contains(key))return;if(observed.size()>=256){fail("Session result bound reached; reconnect intentionally");return;}observed.add(key);
 if(reading.user!=null&&reading.user!=person.id){port.event("assignment","OTHER_USER; not saved");guest=null;initialResult=false;nextRead=0;return;}
 if(reading.user==null){if(offline){if(saveGuests)persist(reading,true,true);else port.event("assignment","OLD_GUEST_NOT_SAVED");return;}if(guest==null){guest=reading;guestEnd=now+30000;guestPoll=now+3000;port.event("assignment","GUEST: step off, then press firmly at centre to choose your profile");}return;}
 guest=null;persist(reading,false,offline);if(!offline)port.event("measurement_ready","Measurement saved; waiting for next explicit weighing");
 }catch(Exception bad){if(closed)return;port.event("result_read","unusable/status="+status);if(guest==null&&resultAttempts++==0)nextRead=now+1000;else if(initialResult)initialResult=false;}}
 private void persist(BaseWire.Reading r,boolean guestResult,boolean offline)throws Exception{port.event("assignment",guestResult?"GUEST_UNASSIGNED":"CURRENT_USER");try{port.event("history",port.save(r,guestResult,offline));}catch(Exception e){fail("Measurement persistence failed; diagnostic evidence retained");throw e;}}
 private void resolveGuest(){if(guest!=null){try{if(saveGuests)persist(guest,true,false);else port.event("assignment","GUEST_NOT_SAVED");}catch(Exception e){port.event("persistence_failure",e.getClass().getSimpleName());}guest=null;}}
 public void tick(long now,long wall){if(closed)return;if(nextRead>0&&now>=nextRead){nextRead=0;if(phase==Phase.LIST)list(now);else if(phase==Phase.READY)requestResult();}if(guest!=null){if(now>=guestEnd){resolveGuest();port.event("assignment","GUEST_WINDOW_ENDED; logical session remains ready");return;}if(now>=guestPoll){guestPoll=now+3000;requestResult();}}if(deadline>0&&now>=deadline){if(phase==Phase.LIST){users(null,-1,now);return;}fail("Timeout in "+phase+"; no automatic write retry");}}
 private void resetComplete(boolean confirmed){port.resetDone(confirmed);finish(confirmed?"Reset acknowledged; reconnect intentionally to register again":"Legacy clear sent; physical reset verification required");}
 public void disconnected(){if(closed)return;resolveGuest();closed=true;phase=Phase.CLOSED;port.event("phase","CLOSED; transaction interrupted; next connection re-reads profiles");}
 private void fail(String reason){port.event("failure",reason);finish(reason);}
 private void finish(String reason){if(closed)return;closed=true;phase=Phase.CLOSED;port.close(reason);}
}
