package org.qardiocore.lab;
import org.json.JSONObject;
/** Last-good device value is independent of transport availability. Wall times survive process death. */
public final class BatteryState {
 public Integer percent;public long lastGood,lastAttempt,nextPoll;public int failures,status;public String result="Not read",source="";private int band;
 public void attempted(long now){lastAttempt=now;result="Pending";nextPoll=now+60000;}
 public void received(Integer value,int code,String detail,long now){status=code;result=detail;if(value!=null&&value>=0&&value<=100){percent=value;lastGood=now;failures=0;source="Standard Battery Level";updateBand(value);}else failures++;nextPoll=now+(failures>0?Math.min(3600000L,60000L*(1L<<Math.min(failures,5))):interval());}
 private void updateBand(int v){int proposed=v<5?3:v<=10?2:v<=20?1:0;int[] exit={101,23,13,8};if(proposed>=band||v>=exit[band])band=proposed;}
 public long interval(){return band==3?120000:band==2?300000:band==1?900000:3600000;}
 public boolean eligible(long now){return percent!=null&&lastGood>0&&now>=lastGood&&now-lastGood<=300000;}
 public boolean due(long now){return now>=nextPoll;}
 public void refreshIfOld(long now){if(failures==0&&(lastGood==0||now-lastGood>=Math.min(interval(),300000)))nextPoll=Math.min(nextPoll,now);}
 public JSONObject json(){JSONObject o=new JSONObject();Session.put(o,"percent",percent);Session.put(o,"last_good_wall_ms",lastGood);Session.put(o,"last_attempt_wall_ms",lastAttempt);Session.put(o,"next_poll_wall_ms",nextPoll);Session.put(o,"consecutive_failures",failures);Session.put(o,"gatt_status",status);Session.put(o,"result",result);Session.put(o,"source",source);Session.put(o,"poll_band",band);return o;}
 public void restore(JSONObject o){if(o==null)return;percent=o.isNull("percent")?null:o.optInt("percent",-1);if(percent!=null&&(percent<0||percent>100))percent=null;lastGood=o.optLong("last_good_wall_ms");lastAttempt=o.optLong("last_attempt_wall_ms");nextPoll=o.optLong("next_poll_wall_ms");failures=o.optInt("consecutive_failures");status=o.optInt("gatt_status");result=o.optString("result","Not read");source=o.optString("source");band=Math.max(0,Math.min(3,o.optInt("poll_band")));}
}
