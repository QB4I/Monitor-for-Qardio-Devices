package org.qardiocore.lab;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.UUID;

/** Durable automatic-recovery intent. Device-command uncertainty is always fail-closed. */
public final class AutomaticRecoveryQueue {
 public static final int MAX_ENTRIES=16,MAX_DEFERRALS=8;
 private static final long[] DELAYS_MS={5000,15000,30000,60000,120000};
 public enum State { WAITING_FOR_SAVE, WAITING_FOR_SAFE_POINT, PENDING, DEFERRED, SERVICE_INTENT, SUBMISSION_INTENT, SUBMITTED, NEEDS_REVIEW }
 public static final class Item {
  public final String sessionId,serial,reason;
  public final State state;
  /** Pre-command deferral count, saturated for backoff selection; it never exhausts the job. */
  public final int deferrals;
  /** Count of GATT write acknowledgements, not safe-state checks or local service launches. */
  public final int requestAttempts;
  public final long queuedAtWallMs,nextAttemptWallMs,submittedAtWallMs;
  public final int requestStart,requestCount;
  Item(String id,String serial,String reason,State state,int deferrals,int attempts,long queued,long next,long submitted,int start,int count){
   sessionId=id;this.serial=serial;this.reason=reason;this.state=state;this.deferrals=deferrals;requestAttempts=attempts;queuedAtWallMs=queued;nextAttemptWallMs=next;submittedAtWallMs=submitted;requestStart=start;requestCount=count;
  }
 }
 private final ArrayList<Item> items=new ArrayList<>();
 public static AutomaticRecoveryQueue restore(String value)throws Exception{
  AutomaticRecoveryQueue out=new AutomaticRecoveryQueue();JSONArray rows=new JSONArray(value==null||value.isEmpty()?"[]":value);if(rows.length()>MAX_ENTRIES)throw new IllegalArgumentException("Automatic recovery queue exceeds bound");
  for(int i=0;i<rows.length();i++){
   JSONObject row=rows.getJSONObject(i);String id=row.getString("session_id");UUID.fromString(id);
   String serial=trim(row.optString("serial"),32),reason=trim(row.optString("reason"),256);State state=State.valueOf(row.optString("state","PENDING"));
   int deferrals=Math.max(0,Math.min(MAX_DEFERRALS,row.optInt("deferrals",0))),attempts=Math.max(0,row.optInt("request_attempts",0));
   long queued=Math.max(0,row.optLong("queued_at_wall_ms",0)),next=Math.max(0,row.optLong("next_attempt_wall_ms",0)),submitted=Math.max(0,row.optLong("submitted_at_wall_ms",0));
   int start=Math.max(0,Math.min(65535,row.optInt("request_start",0))),count=Math.max(0,Math.min(16,row.optInt("request_count",0)));
   if(state==State.SERVICE_INTENT){state=State.PENDING;reason="Automatic recovery service start was interrupted before any history command was dispatched.";next=0;}
   else if(state==State.SUBMISSION_INTENT||state==State.SUBMITTED){state=State.NEEDS_REVIEW;reason="A Core history command may have been submitted; review saved recovery before retrying.";next=0;}
   out.items.add(new Item(id,serial,reason,state,deferrals,attempts,queued,next,submitted,start,count));
  }
  return out;
 }
 public synchronized boolean enqueue(String sessionId,String serial,long now,String reason){
  try{UUID.fromString(sessionId);}catch(Exception invalid){return false;}
  if(find(sessionId)!=null)return true;if(items.size()>=MAX_ENTRIES)return false;
  items.add(new Item(sessionId,trim(serial,32),trim(reason,256),State.PENDING,0,0,Math.max(0,now),Math.max(0,now),0,0,0));return true;
 }
 public synchronized boolean waitForSave(String sessionId,String serial,long now,String reason){
  try{UUID.fromString(sessionId);}catch(Exception invalid){return false;}if(find(sessionId)!=null)return true;if(items.size()>=MAX_ENTRIES)return false;
  items.add(new Item(sessionId,trim(serial,32),trim(reason,256),State.WAITING_FOR_SAVE,0,0,Math.max(0,now),0,0,0,0));return true;
 }
 /** Repeated save callbacks are idempotent and may only promote a waiting-for-save row. */
 public synchronized boolean markSaved(String sessionId,String serial,long now,String reason){
  int at=index(sessionId);if(at<0)return enqueue(sessionId,serial,now,reason);
  Item old=items.get(at);if(old.state!=State.WAITING_FOR_SAVE)return true;
  items.set(at,new Item(old.sessionId,old.serial.isEmpty()?trim(serial,32):old.serial,old.reason.isEmpty()?trim(reason,256):old.reason,State.PENDING,old.deferrals,old.requestAttempts,old.queuedAtWallMs,Math.max(0,now),old.submittedAtWallMs,old.requestStart,old.requestCount));return true;
 }
 public synchronized Item waitingForSave(){for(Item item:items)if(item.state==State.WAITING_FOR_SAVE)return item;return null;}
 public synchronized Item waitingForSafePoint(){for(Item item:items)if(item.state==State.WAITING_FOR_SAFE_POINT)return item;return null;}
 /** Safe-point promotion happens only after the live service has confirmed it is idle. */
 public synchronized boolean safePointConfirmed(String sessionId,long now){
  int at=index(sessionId);if(at<0)return false;Item old=items.get(at);if(old.state!=State.WAITING_FOR_SAFE_POINT)return false;
  items.set(at,new Item(old.sessionId,old.serial,old.reason,State.PENDING,old.deferrals,old.requestAttempts,old.queuedAtWallMs,Math.max(0,now),old.submittedAtWallMs,old.requestStart,old.requestCount));return true;
 }
 public synchronized boolean waitForSafePoint(String sessionId,String reason){
  int at=index(sessionId);if(at<0)return false;Item old=items.get(at);
  if(old.state==State.SUBMISSION_INTENT||old.state==State.SUBMITTED||old.state==State.NEEDS_REVIEW)return false;
  items.set(at,new Item(old.sessionId,old.serial,trim(reason,256),State.WAITING_FOR_SAFE_POINT,old.deferrals,old.requestAttempts,old.queuedAtWallMs,0,old.submittedAtWallMs,old.requestStart,old.requestCount));return true;
 }
 public synchronized Item due(long now){Item best=null;for(Item item:items)if((item.state==State.PENDING||item.state==State.DEFERRED)&&item.nextAttemptWallMs<=now&&(best==null||item.queuedAtWallMs<best.queuedAtWallMs))best=item;return best;}
 public synchronized Item find(String sessionId){for(Item item:items)if(item.sessionId.equals(sessionId))return item;return null;}
 public synchronized long nextWakeAt(){long result=Long.MAX_VALUE;for(Item item:items)if((item.state==State.PENDING||item.state==State.DEFERRED)&&item.nextAttemptWallMs>0)result=Math.min(result,item.nextAttemptWallMs);return result;}
 /** A temporary pre-command condition parks work with capped backoff, never terminal exhaustion. */
 public synchronized boolean deferBeforeSubmission(String sessionId,long now,String reason){
  int at=index(sessionId);if(at<0)return false;Item old=items.get(at);
  if(old.state==State.SUBMISSION_INTENT||old.state==State.SUBMITTED||old.state==State.NEEDS_REVIEW)return false;
  if(old.state==State.DEFERRED&&old.nextAttemptWallMs>now)return true;
  int deferrals=Math.min(MAX_DEFERRALS,old.deferrals+1);long delay=DELAYS_MS[Math.min(deferrals-1,DELAYS_MS.length-1)];
  items.set(at,new Item(old.sessionId,old.serial,trim(reason,256),State.DEFERRED,deferrals,old.requestAttempts,old.queuedAtWallMs,Math.max(0,now)+delay,old.submittedAtWallMs,old.requestStart,old.requestCount));return true;
 }
 public synchronized boolean serviceIntent(String sessionId,long now){
  int at=index(sessionId);if(at<0)return false;Item old=items.get(at);
  if(old.state!=State.PENDING&&old.state!=State.DEFERRED)return false;
  items.set(at,new Item(old.sessionId,old.serial,"Recovery service start recorded; no Core history command has been sent.",State.SERVICE_INTENT,old.deferrals,old.requestAttempts,old.queuedAtWallMs,Math.max(0,now),old.submittedAtWallMs,old.requestStart,old.requestCount));return true;
 }
 /** Must be synchronously persisted before the BluetoothGatt history write is invoked. */
 public synchronized boolean submissionIntent(String sessionId,int start,int count,long now){
  int at=index(sessionId);if(at<0)return false;Item old=items.get(at);if(old.state!=State.SERVICE_INTENT||start<1||start>65535||count<1||count>16||start+count-1>65535)return false;
  items.set(at,new Item(old.sessionId,old.serial,"Core history command submission is in progress; replay is suppressed until acknowledged.",State.SUBMISSION_INTENT,old.deferrals,old.requestAttempts,old.queuedAtWallMs,0,Math.max(0,now),start,count));return true;
 }
 public synchronized boolean submissionAcknowledged(String sessionId,long now){
  int at=index(sessionId);if(at<0)return false;Item old=items.get(at);if(old.state!=State.SUBMISSION_INTENT)return false;
  items.set(at,new Item(old.sessionId,old.serial,"Core history command was acknowledged by GATT; recovery response is being preserved.",State.SUBMITTED,old.deferrals,old.requestAttempts+1,old.queuedAtWallMs,0,Math.max(0,now),old.requestStart,old.requestCount));return true;
 }
 /** A synchronous local GATT rejection proves that no command was queued, so bounded retry is safe. */
 public synchronized boolean submissionRejected(String sessionId,long now,String reason){
  int at=index(sessionId);if(at<0)return false;Item old=items.get(at);if(old.state!=State.SUBMISSION_INTENT)return false;
  int deferrals=Math.min(MAX_DEFERRALS,old.deferrals+1);long delay=DELAYS_MS[Math.min(deferrals-1,DELAYS_MS.length-1)];
  items.set(at,new Item(old.sessionId,old.serial,trim(reason,256),State.DEFERRED,deferrals,old.requestAttempts,old.queuedAtWallMs,Math.max(0,now)+delay,0,0,0));return true;
 }
 public synchronized boolean needsReview(String sessionId,String reason){return transition(sessionId,State.NEEDS_REVIEW,reason,0);}
 public synchronized boolean needsReview(String sessionId,String serial,String reason,long now){if(find(sessionId)!=null)return transition(sessionId,State.NEEDS_REVIEW,reason,0);try{UUID.fromString(sessionId);}catch(Exception invalid){return false;}if(items.size()>=MAX_ENTRIES)return false;items.add(new Item(sessionId,trim(serial,32),trim(reason,256),State.NEEDS_REVIEW,0,0,Math.max(0,now),0,0,0,0));return true;}
 private boolean transition(String sessionId,State state,String reason,long next){int at=index(sessionId);if(at<0)return false;Item old=items.get(at);items.set(at,new Item(old.sessionId,old.serial,trim(reason,256),state,old.deferrals,old.requestAttempts,old.queuedAtWallMs,next,old.submittedAtWallMs,old.requestStart,old.requestCount));return true;}
 public synchronized boolean complete(String sessionId){int at=index(sessionId);if(at<0)return false;items.remove(at);return true;}
 public synchronized int size(){return items.size();}
 public synchronized String status(long now){
  if(items.isEmpty())return "";Item item=items.get(0);
  if(item.state==State.NEEDS_REVIEW)return item.reason.isEmpty()?"Automatic recovery needs review.":item.reason;
  if(item.state==State.SUBMISSION_INTENT)return "Automatic Core history command submission is uncertain; no duplicate request will be sent.";
  if(item.state==State.SUBMITTED)return "Automatic history request was acknowledged; saved response is being checked.";
  if(item.state==State.SERVICE_INTENT)return "Automatic recovery service is starting; no Core history command has been sent.";
  if(item.state==State.WAITING_FOR_SAVE)return "Recovery intent is saved and waits for the session archive.";
  if(item.state==State.WAITING_FOR_SAFE_POINT)return "Automatic recovery waits for a safe idle Core.";
  String base=item.state==State.PENDING?"Automatic ECG recovery is queued after save.":"Automatic ECG recovery deferred: "+(item.reason.isEmpty()?"waiting for safe idle Core":item.reason);
  if(item.nextAttemptWallMs>now)return base+" Next safe check in "+Math.max(1,(item.nextAttemptWallMs-now+999)/1000)+" s.";
  return base;
 }
 public synchronized String serialize(){JSONArray rows=new JSONArray();for(Item item:items){JSONObject row=new JSONObject();try{
  row.put("session_id",item.sessionId);row.put("serial",item.serial);row.put("reason",item.reason);row.put("state",item.state.name());row.put("deferrals",item.deferrals);row.put("request_attempts",item.requestAttempts);row.put("queued_at_wall_ms",item.queuedAtWallMs);row.put("next_attempt_wall_ms",item.nextAttemptWallMs);row.put("submitted_at_wall_ms",item.submittedAtWallMs);row.put("request_start",item.requestStart);row.put("request_count",item.requestCount);
 }catch(Exception impossible){throw new IllegalStateException(impossible);}rows.put(row);}return rows.toString();}
 private int index(String id){for(int i=0;i<items.size();i++)if(items.get(i).sessionId.equals(id))return i;return -1;}
 private static String trim(String value,int max){if(value==null)return "";return value.substring(0,Math.min(max,value.length()));}
}
