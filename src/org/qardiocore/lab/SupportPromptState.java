package org.qardiocore.lab;
import java.io.*;import org.json.*;
/** Durable cold-launch-only state. A process-wide file lock prevents multiple Activity instances double-prompting. */
public final class SupportPromptState {
 private static final Object FILE_LOCK=new Object();private final File file;private boolean optedOut;private long laterUntil;private String consumedLaunch="";
 public SupportPromptState(File files)throws Exception{if(!files.isDirectory()&&!files.mkdirs())throw new IOException("Cannot create support preference");file=new File(files,"support-state.json");synchronized(FILE_LOCK){load();}}
 private void load()throws Exception{if(!file.isFile())return;JSONObject o=RecordingStore.json(file);if(o.optInt("schema_version")!=1)throw new IOException("Unknown support preference version");optedOut=o.optBoolean("opted_out");laterUntil=Math.max(0,o.optLong("later_until_ms"));consumedLaunch=o.optString("consumed_cold_launch");if(consumedLaunch.length()>128)throw new IOException("Invalid cold-launch identity");}
 public boolean coldLaunch(String launchId,boolean enabled,int successfulRecordings,Entitlements entitlement,boolean activeRecording,boolean reconnecting,boolean stopping,boolean exporting,boolean error,long now)throws Exception{synchronized(FILE_LOCK){load();if(launchId==null||launchId.isEmpty()||launchId.length()>128||launchId.equals(consumedLaunch))return false;consumedLaunch=launchId;save();boolean verified=entitlement!=null&&(entitlement.supporter()||entitlement.internalBuild());return SupportPolicy.eligible(enabled,successfulRecordings,optedOut,verified,activeRecording||reconnecting||stopping,error,exporting,now,laterUntil);}}
 public boolean resumed(){return false;}
 public void later(long now)throws Exception{synchronized(FILE_LOCK){load();long span=30L*86400000L;laterUntil=now>Long.MAX_VALUE-span?Long.MAX_VALUE:Math.max(0,now)+span;save();}}
 public void doNotRemind()throws Exception{synchronized(FILE_LOCK){load();optedOut=true;save();}}
 public void allowRemindersAgain()throws Exception{synchronized(FILE_LOCK){load();optedOut=false;laterUntil=0;save();}}
 private void save()throws Exception{Session.writeFile(file,new JSONObject().put("schema_version",1).put("opted_out",optedOut).put("later_until_ms",laterUntil).put("consumed_cold_launch",consumedLaunch).toString());}
 public JSONObject snapshot()throws Exception{synchronized(FILE_LOCK){load();return new JSONObject().put("schema_version",1).put("opted_out",optedOut).put("later_until_ms",laterUntil).put("automatic_default_enabled",false).put("copy",AppBrand.SUPPORT_COPY);}}
}
