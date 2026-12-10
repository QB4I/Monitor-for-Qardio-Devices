package org.qardiocore.lab;
import android.app.*;import android.content.*;import android.net.Uri;import android.os.*;import java.io.*;import java.lang.ref.WeakReference;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.AtomicBoolean;import org.json.*;
/** Reattachable app-context recovery owner. Process restart preserves results, never repeats a device query. */
public final class RecoveryJob {
 public enum State {IDLE,CHECKING_DEVICE,RECOVERING,RECONCILING,COMPLETED,PARTIAL,FAILED,CANCELLED}
 public static final class Snapshot {
  public final State state;public final String id,targetId,message,error,historyPath,resultFolder;public final long bytes,total;public final boolean cancelRequested;
  Snapshot(State state,String id,String target,String message,String error,String history,String result,long bytes,long total,boolean cancel){this.state=state;this.id=id;targetId=target;this.message=message;this.error=error;historyPath=history;resultFolder=result;this.bytes=bytes;this.total=total;cancelRequested=cancel;}
  public boolean busy(){return state==State.CHECKING_DEVICE||state==State.RECOVERING||state==State.RECONCILING;}
 }
 public interface Observer {void changed(Snapshot snapshot);}
 private static RecoveryJob instance;public static synchronized RecoveryJob get(Context context){if(instance==null)instance=new RecoveryJob(context.getApplicationContext());return instance;}
 private final Context context;private final SharedPreferences prefs;private final AutomaticRecoveryQueue automaticQueue;private String queueRestoreError="",queueOverflowStatus="",automaticQueueSession="",automaticOutcomeMessage="";private boolean autoProcessing,automaticOrigin;private volatile boolean reconciliationTimedOut,explicitUserCancel,automaticDeadlineExceeded;private static final long OFFLINE_RECONCILE_BUDGET_MS=900000;private final Handler main=new Handler(Looper.getMainLooper());private final ExecutorService io=Executors.newSingleThreadExecutor();private final ArrayList<WeakReference<Observer>> observers=new ArrayList<>();private final HashMap<String,File> directoryMutationLeases=new HashMap<>();private final AtomicBoolean cancelled=new AtomicBoolean();private volatile Snapshot snapshot;private volatile HistoryRecovery.Result result;private RecordingService service;private boolean bound,collectionSubmitted;private String beforeSession="",collectionSession="";private long submittedAt;private RecordingStore.Entry pendingTarget;private int[] pendingRange;private JSONObject pendingProfile;
 private final ServiceConnection connection=new ServiceConnection(){public void onServiceConnected(ComponentName name,IBinder binder){service=((RecordingService.LocalBinder)binder).service();pollDevice();}public void onServiceDisconnected(ComponentName name){service=null;if(snapshot.busy()&&collectionSubmitted)fail("Recovery connection was interrupted. Original recordings are safe.","");}};
 private boolean automatic;private long automaticDeadline;
 private final Runnable poll=()->pollDevice();private final Runnable automaticQueuePoll=()->processAutomaticQueue();
 /** Read-only prune guard; unlike get(), this never starts queue processing or wakes workers. */
 public static boolean archiveBlocked(Context context,String sessionId){
  if(context==null||sessionId==null||!sessionId.matches("[0-9a-fA-F-]{36}"))return true;
  Context app=context.getApplicationContext();File sessionDir=new File(app.getFilesDir(),"sessions/"+sessionId);
  if(Session.directoryHasMutation(sessionDir))return true;
  SharedPreferences saved=app.getSharedPreferences("recovery_job_v1",0);
  try{AutomaticRecoveryQueue queue=AutomaticRecoveryQueue.restore(saved.getString("automatic_queue_v1","[]"));AutomaticRecoveryQueue.Item item=queue.find(sessionId);return item!=null&&item.state!=AutomaticRecoveryQueue.State.NEEDS_REVIEW;}
  catch(Exception malformedQueue){return true;}
 }
 public static String archiveBlockExplanation(Context context,String sessionId){
  if(context==null||sessionId==null||!sessionId.matches("[0-9a-fA-F-]{36}"))return "";
  Context app=context.getApplicationContext();File sessionDir=new File(app.getFilesDir(),"sessions/"+sessionId);
  if(Session.directoryHasMutation(sessionDir))return "A selected recording is active or being updated. Wait until it finishes, then try again. Original recordings remain on this device.";
  try{AutomaticRecoveryQueue queue=AutomaticRecoveryQueue.restore(app.getSharedPreferences("recovery_job_v1",0).getString("automatic_queue_v1","[]"));AutomaticRecoveryQueue.Item item=queue.find(sessionId);if(item!=null&&item.state!=AutomaticRecoveryQueue.State.NEEDS_REVIEW)return "Recovery is queued or in progress for a selected recording. Check recovery status and try again after it finishes. Original recordings remain on this device.";}catch(Exception ignored){}
  return "";
 }
 private RecoveryJob(Context context){this.context=context;prefs=context.getSharedPreferences("recovery_job_v1",0);AutomaticRecoveryQueue restoredQueue;try{restoredQueue=AutomaticRecoveryQueue.restore(prefs.getString("automatic_queue_v1","[]"));}catch(Exception invalidQueue){restoredQueue=new AutomaticRecoveryQueue();queueRestoreError="Automatic recovery queue could not be read; saved recordings are preserved.";}automaticQueue=restoredQueue;queueOverflowStatus=prefs.getString("automatic_queue_overflow_status","");automaticOrigin=prefs.getBoolean("automatic_origin",false);State state=parse(prefs.getString("state","IDLE"));String message=prefs.getString("message","Ready"),error=prefs.getString("error","");if(state==State.CHECKING_DEVICE||state==State.RECOVERING||state==State.RECONCILING){state=State.FAILED;message="Recovery was interrupted";error="Original recordings are safe. Review any saved recovery, or choose Retry. No device request was repeated.";}snapshot=new Snapshot(state,prefs.getString("id",""),prefs.getString("target",""),message,error,prefs.getString("history",""),prefs.getString("result",""),0,0,false);if(!snapshot.resultFolder.isEmpty())try{result=restoreResult(new File(snapshot.resultFolder));}catch(Exception ignored){}if(result==null&&snapshot.targetId.matches("[0-9a-fA-F-]{36}"))try{RecordingStore.Entry prior=RecordingStore.entry(new File(context.getFilesDir(),"sessions/"+snapshot.targetId));if(prior.recoveryArchive!=null)result=restoreResult(prior.recoveryArchive.getParentFile());}catch(Exception ignored){}persist();if(queueRestoreError.isEmpty()&&!BuildProfile.FLEET)persistAutomaticQueue();if(!BuildProfile.FLEET)main.post(this::processAutomaticQueue);}
 private static State parse(String name){try{return State.valueOf(name);}catch(Exception e){return State.IDLE;}}
 public boolean permits(String job){boolean beforeDeadline=!automatic||automaticDeadline<=0||SystemClock.elapsedRealtime()<automaticDeadline;if(automatic&&!beforeDeadline)automaticDeadlineExceeded=true;return job!=null&&job.equals(snapshot.id)&&snapshot.busy()&&!cancelled.get()&&beforeDeadline;}
 public boolean automaticDeadlineExceeded(String job){return automatic&&job!=null&&job.equals(snapshot.id)&&automaticDeadlineExceeded;}
 public boolean ownsSession(String session){return snapshot.busy()&&!collectionSession.isEmpty()&&collectionSession.equals(session);}
 public Snapshot snapshot(){return snapshot;}public HistoryRecovery.Result result(){return result;}public String pendingStatus(){if(!queueRestoreError.isEmpty())return queueRestoreError;if(!queueOverflowStatus.isEmpty())return queueOverflowStatus;return automaticQueue.status(System.currentTimeMillis());}
 public synchronized void observe(Observer observer){for(WeakReference<Observer> ref:observers)if(ref.get()==observer){post(observer,snapshot);return;}observers.add(new WeakReference<>(observer));post(observer,snapshot);}
 public synchronized void unobserve(Observer observer){for(Iterator<WeakReference<Observer>> i=observers.iterator();i.hasNext();){Observer value=i.next().get();if(value==null||value==observer)i.remove();}}
 private synchronized boolean observed(Observer observer){for(WeakReference<Observer> ref:observers)if(ref.get()==observer)return true;return false;}
 private void post(Observer observer,Snapshot value){WeakReference<Observer> weak=new WeakReference<>(observer);main.post(()->{Observer target=weak.get();if(target!=null&&observed(target))target.changed(value);});}
 private synchronized void publish(Snapshot value){snapshot=value;persist();saveReceipt(value);for(Iterator<WeakReference<Observer>> i=observers.iterator();i.hasNext();){Observer observer=i.next().get();if(observer==null)i.remove();else post(observer,value);}}
 private void saveReceipt(Snapshot value){if(!value.id.matches("[0-9a-fA-F-]{36}")||!value.targetId.matches("[0-9a-fA-F-]{36}"))return;final long wall=System.currentTimeMillis();final boolean auto=automaticOrigin;final AutomaticRecoveryQueue.Item queued=automaticQueue.find(value.targetId);io.execute(()->{File sessionDir=new File(context.getFilesDir(),"sessions/"+value.targetId);if(!Session.beginDirectoryMutation(sessionDir))return;try{File dir=new File(context.getFilesDir(),"recovery-jobs/"+value.targetId);if(!dir.isDirectory()&&!dir.mkdirs())return;JSONObject receipt=new JSONObject().put("job_id",value.id).put("target_session",value.targetId).put("updated_wall_ms",wall).put("state",value.state.name()).put("message",value.message).put("automatic",auto).put("live_priority",true).put("concurrent_recovery_supported","UNVERIFIED_DEFERRED").put("hardware_verified",false);if(queued!=null){receipt.put("automatic_queue_state",queued.state.name()).put("precommand_deferrals",queued.deferrals).put("acknowledged_history_writes",queued.requestAttempts).put("history_request_start",queued.requestStart).put("history_request_count",queued.requestCount).put("history_command_intent_wall_ms",queued.submittedAtWallMs);}File tmp=new File(dir,value.id+".tmp"),target=new File(dir,value.id+".json");try(FileOutputStream stream=new FileOutputStream(tmp)){stream.write(receipt.toString(2).getBytes("UTF-8"));stream.getFD().sync();}if(!tmp.renameTo(target))throw new IOException("Receipt replacement failed");}catch(Exception ignored){/* Receipt failure cannot fail the recording. */}finally{Session.endDirectoryMutation(sessionDir);}});}
 private void persist(){Snapshot s=snapshot;prefs.edit().putString("state",s.state.name()).putString("id",s.id).putString("target",s.targetId).putString("message",s.message).putString("error",s.error).putString("history",s.historyPath).putString("result",s.resultFolder).putBoolean("automatic_origin",automaticOrigin).apply();}
 private synchronized String begin(RecordingStore.Entry target,State state,String message){return begin(target,state,message,false);}
 private synchronized String begin(RecordingStore.Entry target,State state,String message,boolean automaticJob){if(snapshot.busy())throw new IllegalStateException("A recovery is already running");cancelled.set(false);explicitUserCancel=false;automaticDeadlineExceeded=false;automatic=automaticJob;automaticOrigin=automaticJob;automaticDeadline=0;automaticQueueSession="";automaticOutcomeMessage="";reconciliationTimedOut=false;result=null;collectionSubmitted=false;pendingTarget=target;String id=UUID.randomUUID().toString();if(!Session.beginDirectoryMutation(target.dir))throw new IllegalStateException("Recording is being archived or recovered");directoryMutationLeases.put(id,target.dir);publish(new Snapshot(state,id,target.id,message,"","","",0,0,false));return id;}
 private void releaseDirectoryMutation(String jobId){File dir;synchronized(this){dir=directoryMutationLeases.remove(jobId);}if(dir!=null)Session.endDirectoryMutation(dir);}
 public void collect(RecordingStore.Entry target){collect(target,false);}private void collect(RecordingStore.Entry target,boolean fromQueue){final String id=begin(target,State.CHECKING_DEVICE,"Checking the recording for missing data…",fromQueue);if(fromQueue){automaticQueueSession=target.id;automaticDeadline=SystemClock.elapsedRealtime()+AutomaticRecoveryPolicy.SAVE_BUDGET_MS;}submittedAt=SystemClock.elapsedRealtime();io.execute(()->{try{JSONObject profile=RecordingStore.json(new File(target.dir,"device-profile.json"));int[] range=HistoryRecovery.suggestedRange(target.dir);main.post(()->{if(!current(id)||cancelled.get())return;pendingProfile=profile;pendingRange=range;ensureBound();});}catch(Exception ex){if(current(id))fail("This recording does not contain enough information for device recovery.",ex.toString());}});}
 public synchronized void deferUntilSave(String sessionId,String serial,String reason){
  if(BuildProfile.FLEET||!queueRestoreError.isEmpty()||sessionId==null||sessionId.isEmpty()||automaticQueue.find(sessionId)!=null)return;
  if(!automaticQueue.waitForSave(sessionId,serial,System.currentTimeMillis(),reason)){queueOverflowStatus="Automatic recovery queue is full; saved recordings remain available for review.";prefs.edit().putString("automatic_queue_overflow_status",queueOverflowStatus).commit();return;}
  persistAutomaticQueue();
 }
 public void afterSave(File archive){
  if(BuildProfile.FLEET||archive==null)return;
  Runnable enqueue=()->{RecordingStore.Entry target=null;try{
   target=RecordingStore.entry(archive.getParentFile());JSONObject coverage=RecordingStore.json(new File(target.dir,"coverage.json"));
   if(!coverage.has("unresolved_gap_count")||coverage.isNull("unresolved_gap_count")||!coverage.optString("ledger_status").equals("COMPLETE")){automaticQueue.needsReview(target.id,target.serial,"Coverage ledger is incomplete; automatic recovery was not started.",System.currentTimeMillis());persistAutomaticQueue();advanceAutomaticQueueAfterTerminal();return;}
   long gaps=coverage.getLong("unresolved_gap_count");
   if(gaps<0){automaticQueue.needsReview(target.id,target.serial,"Coverage count is invalid; automatic recovery was not started.",System.currentTimeMillis());persistAutomaticQueue();advanceAutomaticQueueAfterTerminal();return;}
   if(gaps==0){automaticQueue.complete(target.id);persistAutomaticQueue();safePointAvailable();return;}
   if(!automaticQueue.markSaved(target.id,target.serial,System.currentTimeMillis(),"Unresolved ECG gaps detected after save.")){
    queueOverflowStatus="Automatic recovery queue is full; saved recordings remain available for review.";prefs.edit().putString("automatic_queue_overflow_status",queueOverflowStatus).commit();advanceAutomaticQueueAfterTerminal();return;
   }
   if(!persistAutomaticQueue()){queueRestoreError="Automatic recovery queue could not be saved; no device request was started.";advanceAutomaticQueueAfterTerminal();return;}
   safePointAvailable();
  }catch(Exception ignored){String id=target!=null?target.id:archive.getParentFile().getName();String serial=target!=null?target.serial:"";automaticQueue.needsReview(id,serial,"Saved coverage could not be verified; automatic recovery was not started.",System.currentTimeMillis());persistAutomaticQueue();advanceAutomaticQueueAfterTerminal();}};
  if(Looper.myLooper()==Looper.getMainLooper())enqueue.run();else main.post(enqueue);
 }
 public void safePointAvailable(){if(BuildProfile.FLEET)return;main.post(()->{if(!snapshot.busy())processAutomaticQueue();});}
 private void advanceAutomaticQueueAfterTerminal(){if(!BuildProfile.FLEET)main.post(this::processAutomaticQueue);}
 private boolean persistAutomaticQueue(){if(BuildProfile.FLEET)return true;if(!queueRestoreError.isEmpty())return false;SharedPreferences.Editor editor=prefs.edit().putString("automatic_queue_v1",automaticQueue.serialize());if(automaticQueue.size()<AutomaticRecoveryQueue.MAX_ENTRIES){queueOverflowStatus="";editor.remove("automatic_queue_overflow_status");}return editor.commit();}
 private void scheduleAutomaticQueue(){if(!queueRestoreError.isEmpty())return;long next=automaticQueue.nextWakeAt();if(next==Long.MAX_VALUE)return;main.removeCallbacks(automaticQueuePoll);main.postDelayed(automaticQueuePoll,Math.max(1000,Math.min(120000,next-System.currentTimeMillis())));}
 private void processAutomaticQueue(){
  if(BuildProfile.FLEET)return;
  if(!queueRestoreError.isEmpty()||autoProcessing||automatic&&!automaticQueueSession.isEmpty())return;
  AutomaticRecoveryQueue.Item waiting=automaticQueue.waitingForSave();
  if(waiting!=null){File dir=new File(context.getFilesDir(),"sessions/"+waiting.sessionId);File saved=new File(dir,"qardiocore-lab-"+waiting.sessionId+".zip");if(saved.isFile()){afterSave(saved);return;}}
  long now=System.currentTimeMillis();AutomaticRecoveryQueue.Item item=automaticQueue.due(now);
  if(item==null)item=automaticQueue.waitingForSafePoint();
  if(item==null){scheduleAutomaticQueue();return;}
  if(snapshot.busy()){
   parkQueueOnly(item.sessionId,"Another recovery job is active; this saved recording remains queued.");
   return;
  }
  autoProcessing=true;final String id=item.sessionId;
  io.execute(()->{try{
   RecordingStore.Entry target=RecordingStore.entry(new File(context.getFilesDir(),"sessions/"+id));
   JSONObject coverage=RecordingStore.json(new File(target.dir,"coverage.json"));
   boolean verified=coverage.has("unresolved_gap_count")&&!coverage.isNull("unresolved_gap_count")&&coverage.optString("ledger_status").equals("COMPLETE");
   long gaps=verified?coverage.getLong("unresolved_gap_count"):-1;
   main.post(()->{autoProcessing=false;AutomaticRecoveryQueue.Item current=automaticQueue.find(id);if(current==null){processAutomaticQueue();return;}
    if(snapshot.busy()){parkQueueOnly(id,"Another recovery job started while coverage was checked; this saved recording remains queued.");return;}
    if(!verified||gaps<0){reviewQueueOnly(id,"Saved coverage ledger is incomplete; no device request was started.");return;}
    if(gaps==0){automaticQueue.complete(id);persistAutomaticQueue();processAutomaticQueue();return;}
    if(current.serial.isEmpty()||!current.serial.equals(target.serial)){reviewQueueOnly(id,"Verified Core serial is missing or changed; automatic recovery was not started.");return;}
    try{collect(target,true);}catch(Exception ex){if(snapshot.busy())parkQueueOnly(id,"Another recovery job started before this saved recording could begin; it remains queued.");else deferAutomaticQueue(id,"Recovery could not start safely; retry is queued.");}
   });
  }catch(Exception ex){main.post(()->{autoProcessing=false;if(snapshot.busy())parkQueueOnly(id,"Another recovery job is active; saved coverage review remains queued.");else reviewQueueOnly(id,"Saved archive or coverage is not ready; recovery needs review.");});}});
 }
 private void parkQueueOnly(String id,String reason){if(automaticQueue.waitForSafePoint(id,reason))persistAutomaticQueue();}
 private void reviewQueueOnly(String id,String reason){automaticQueue.needsReview(id,reason);persistAutomaticQueue();advanceAutomaticQueueAfterTerminal();}
 private void deferAutomaticQueue(String id,long now,String reason){automaticQueue.deferBeforeSubmission(id,now,reason);persistAutomaticQueue();automatic=false;automaticDeadline=0;automaticQueueSession="";autoProcessing=false;Snapshot old=snapshot;if(old.busy())publish(new Snapshot(State.PARTIAL,old.id,old.targetId,reason,"PRECOMMAND_DEFERRED",old.historyPath,old.resultFolder,old.bytes,old.total,false));releaseDirectoryMutation(old.id);releaseBinding();scheduleAutomaticQueue();}
 private void deferAutomaticQueue(String id,String reason){deferAutomaticQueue(id,System.currentTimeMillis(),reason);}
 private void waitAutomaticForSafePoint(String id,String reason){automaticQueue.waitForSafePoint(id,reason);persistAutomaticQueue();Snapshot old=snapshot;if(old.busy())publish(new Snapshot(State.PARTIAL,old.id,old.targetId,reason,"LIVE_STREAM_PRIORITY",old.historyPath,old.resultFolder,old.bytes,old.total,false));releaseDirectoryMutation(old.id);automatic=false;automaticDeadline=0;automaticQueueSession="";autoProcessing=false;releaseBinding();}
 private void reviewAutomaticQueue(String id,String reason){automaticQueue.needsReview(id,reason);persistAutomaticQueue();Snapshot old=snapshot;if(old.busy())publish(new Snapshot(State.PARTIAL,old.id,old.targetId,reason,"NEEDS_REVIEW",old.historyPath,old.resultFolder,old.bytes,old.total,false));releaseDirectoryMutation(old.id);automatic=false;automaticDeadline=0;automaticQueueSession="";autoProcessing=false;releaseBinding();scheduleAutomaticQueue();}
 private void updateAutomaticFailure(String reason){
  if(!automatic||automaticQueueSession.isEmpty())return;
  AutomaticRecoveryQueue.Item item=automaticQueue.find(automaticQueueSession);if(item==null)return;
  if(item.state==AutomaticRecoveryQueue.State.SUBMISSION_INTENT||item.state==AutomaticRecoveryQueue.State.SUBMITTED||item.state==AutomaticRecoveryQueue.State.NEEDS_REVIEW)reviewAutomaticQueue(automaticQueueSession,reason);
  else deferAutomaticQueue(automaticQueueSession,reason);
 }
 public boolean beforeAutomaticHistoryWrite(String jobId,String targetId,int start,int count){
  if(BuildProfile.FLEET||!permits(jobId)||!automatic||targetId==null||!targetId.equals(automaticQueueSession)||pendingRange==null||pendingRange[0]!=start||pendingRange[1]!=count)return false;
  if(!automaticQueue.submissionIntent(targetId,start,count,System.currentTimeMillis()))return false;
  if(!persistAutomaticQueue()){queueRestoreError="History command receipt could not be persisted; no device request was sent.";return false;}
  saveReceipt(snapshot);return true;
 }
 public void automaticHistoryWriteRejected(String jobId,String targetId,String reason){
  if(!automatic||jobId==null||!jobId.equals(snapshot.id)||targetId==null||!targetId.equals(automaticQueueSession))return;
  if(automaticQueue.submissionRejected(targetId,System.currentTimeMillis(),reason)){if(!persistAutomaticQueue())queueRestoreError="Rejected history command could not be durably rescheduled.";saveReceipt(snapshot);}
 }
 public void automaticHistoryWriteAcknowledged(String jobId,String targetId){
  if(!automatic||jobId==null||!jobId.equals(snapshot.id)||targetId==null||!targetId.equals(automaticQueueSession))return;
  if(automaticQueue.submissionAcknowledged(targetId,System.currentTimeMillis())){if(!persistAutomaticQueue())queueRestoreError="Acknowledged history command receipt could not be durably updated.";saveReceipt(snapshot);}
 }
 public void automaticHistoryWriteUncertain(String jobId,String targetId,String reason){
  if(!automatic||jobId==null||!jobId.equals(snapshot.id)||targetId==null||!targetId.equals(automaticQueueSession))return;
  if(automaticQueue.needsReview(targetId,reason)){if(!persistAutomaticQueue())queueRestoreError="Uncertain history command receipt could not be durably reviewed.";saveReceipt(snapshot);}
 }
 private void ensureBound(){if(bound){pollDevice();return;}bound=context.bindService(new Intent(context,RecordingService.class),connection,Context.BIND_AUTO_CREATE);if(!bound)fail("Could not prepare recovery. Please try again.","");}
 private void pollDevice(){
  main.removeCallbacks(poll);Snapshot s=snapshot;if(!s.busy()||service==null)return;
  if(!collectionSubmitted){
   if(cancelled.get()){finishCancelled();return;}
   if(service.recovering){
    if(SystemClock.elapsedRealtime()-submittedAt>120000){if(automatic)waitAutomaticForSafePoint(automaticQueueSession,"Core preparation is still busy; automatic recovery remains queued.");else fail("Preparing saved recordings took too long. Try recovery again after preparation finishes.","");return;}
    main.postDelayed(poll,1000);return;
   }
   if(service.active||service.finishing){
    if(automatic){waitAutomaticForSafePoint(automaticQueueSession,"Automatic recovery is deferred while the live Core recording remains active.");return;}
    fail("Finish the current recording or connection before recovery. It has been left unchanged.","");return;
   }
   try{
    beforeSession=service.sessionId;collectionSession="";submittedAt=SystemClock.elapsedRealtime();
    if(automatic){
     AutomaticRecoveryQueue.Item queued=automaticQueue.find(automaticQueueSession);
     if(queued!=null&&queued.state==AutomaticRecoveryQueue.State.WAITING_FOR_SAFE_POINT&&!automaticQueue.safePointConfirmed(automaticQueueSession,System.currentTimeMillis())){waitAutomaticForSafePoint(automaticQueueSession,"Core safe point could not be confirmed; automatic recovery remains queued.");return;}
     if(!automaticQueue.serviceIntent(automaticQueueSession,System.currentTimeMillis())||!persistAutomaticQueue()){fail("Automatic recovery service intent could not be persisted; no history command was sent.","");return;}
    }
    collectionSubmitted=true;
    Intent intent=new Intent(context,RecordingService.class).setAction("CONNECT").putExtra("address",pendingProfile.getString("address")).putExtra("serial",pendingProfile.getString("serial")).putExtra("history_collection",true).putExtra("automatic_recovery",automatic).putExtra("recovery_job_id",s.id).putExtra("automatic_recovery_deadline",automatic?automaticDeadline:0L).putExtra("automatic_recovery_budget_ms",automatic?AutomaticRecoveryPolicy.SAVE_BUDGET_MS:0L).putExtra("history_target",pendingTarget.id).putExtra("history_start",pendingRange[0]).putExtra("history_count",pendingRange[1]);
    MonitorService.startCore(context,intent);
    publish(new Snapshot(State.RECOVERING,s.id,s.targetId,"Recovering missing ECG from your Core…","","","",0,0,false));
   }catch(Exception ex){collectionSubmitted=false;fail("Recovery could not start. Original recordings are safe.",ex.toString());return;}
  }
  if(service.active&&s.id.equals(service.recoveryJobId)&&!service.sessionId.equals(beforeSession)&&collectionSession.isEmpty())collectionSession=service.sessionId;
  if(cancelled.get()){
   if(service.active&&!collectionSession.isEmpty()&&service.ownsHistoryCollection(s.id,collectionSession)&&!service.finishing)service.end("history_cancelled");
   else if(!service.active){finishCancelled();return;}
  }
  if(!service.active&&!service.finishing&&!collectionSession.isEmpty()){
   if(cancelled.get()){finishCancelled();return;}
   if(automatic&&!service.historyCommandMayHaveBeenSent){
    boolean deadlineExceeded=automaticDeadlineExceeded(automaticQueueSession);
    boolean permanentFailure=service.historyRequestPermanentFailure&&!deadlineExceeded;
    if(permanentFailure){String reason=service.historyProgress.isEmpty()?"Core archive range or command prerequisites need review.":service.historyProgress;reviewAutomaticQueue(automaticQueueSession,reason);return;}
    updateAutomaticFailure(deadlineExceeded?"Automatic recovery reached its pre-command time budget; it remains queued for a later safe check.":"Core history command was not dispatched; automatic recovery remains queued.");
    return;
   }
   if(automatic&&!service.historyRequestWriteAccepted){AutomaticRecoveryQueue.Item uncertain=automaticQueue.find(automaticQueueSession);if(uncertain!=null&&uncertain.state!=AutomaticRecoveryQueue.State.NEEDS_REVIEW){automaticQueue.needsReview(automaticQueueSession,"Core history command dispatch status is uncertain; saved response is retained for review.");persistAutomaticQueue();saveReceipt(snapshot);}}
   automaticDeadline=0;File archive=service.archive;
   if(archive==null||!archive.getParentFile().getName().equals(collectionSession)){fail("Recovery did not produce a saved response. Original recordings are safe.","");return;}
   if(service.status!=null&&service.status.startsWith("Some ECG data could not be recovered"))automaticOutcomeMessage=service.status;
   releaseBinding();reconcile(pendingTarget,archive,s.id);return;
  }
  if(!service.active&&collectionSession.isEmpty()&&SystemClock.elapsedRealtime()-submittedAt>5000){if(cancelled.get())finishCancelled();else if(automatic)deferAutomaticQueue(automaticQueueSession,"Core recovery service did not start; automatic retry is queued.");else fail("Recovery did not start. Check that Core is charging nearby, then retry.",service.status);return;}
  main.postDelayed(poll,500);
 }
 public void importFrom(Uri uri,RecordingStore.Entry target){final String id=begin(target,State.RECOVERING,"Preserving the selected recovery file…");io.execute(()->{File temp=null;try{File folder=new File(context.getFilesDir(),"recovery-inputs");if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("Cannot preserve import");temp=new File(folder,UUID.randomUUID()+".zip.partial");try(InputStream in=context.getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(temp)){if(in==null)throw new IOException("No input");copyLimited(in,out,HistoryRecovery.MAX_IMPORT,id);}if(cancelled.get())throw new InterruptedIOException("Cancelled");InterruptedSessions.validateArchive(temp,cancelled::get,512L*1024*1024);File input=new File(folder,temp.getName().replace(".partial",""));if(!temp.renameTo(input))throw new IOException("Cannot finalize input");reconcile(target,input,id);}catch(Exception ex){if(current(id)){if(cancelled.get())finishCancelled();else fail("This recovery file could not be used. The original recording is unchanged.",ex.toString());}}});}
 private void copyLimited(InputStream in,OutputStream out,long limit,String id)throws IOException{byte[] buffer=new byte[65536];long done=0,last=0;int n;while((n=in.read(buffer))!=-1){if(cancelled.get())throw new InterruptedIOException("Cancelled");done+=n;if(done>limit)throw new IOException("Recovery import exceeds64MiB");out.write(buffer,0,n);long now=System.nanoTime();if(now-last>250000000L){Snapshot s=snapshot;if(current(id))publish(new Snapshot(State.RECOVERING,id,s.targetId,"Preserving the selected recovery file…","","","",done,0,false));last=now;}}out.flush();}
 public void retryOffline(){Snapshot s=snapshot;if(s.busy())return;try{RecordingStore.Entry target=RecordingStore.entry(new File(context.getFilesDir(),"sessions/"+s.targetId));if(s.historyPath.isEmpty()){collect(target);return;}File history=new File(s.historyPath);String id=begin(target,State.RECONCILING,"Checking saved recovery…");reconcile(target,history,id);}catch(Exception ex){fail("Choose a saved recording to retry recovery.",ex.toString());}}
 private void reconcile(RecordingStore.Entry target,File history,String id){
  if(!current(id))return;
  reconciliationTimedOut=false;
  publish(new Snapshot(State.RECONCILING,id,target.id,"Reconciling the saved recording…","",history.getPath(),"",0,0,false));
  final Runnable offlineDeadline=()->{if(current(id)&&snapshot.state==State.RECONCILING){reconciliationTimedOut=true;cancelled.set(true);}};
  main.postDelayed(offlineDeadline,OFFLINE_RECONCILE_BUDGET_MS);
  // The UI job lease can be released as soon as cancellation is reported. The worker owns a
  // separate lease until HistoryRecovery has stopped writing its output and index.
  final File workerLease=target.dir;
  if(!Session.beginDirectoryMutation(workerLease)){
   main.removeCallbacks(offlineDeadline);fail("Recording is being archived or recovered.","");return;
  }
  try{
   io.execute(()->{
    try{
     HistoryRecovery.Result value=HistoryRecovery.reconcile(target.zip,history,new File(context.getFilesDir(),"recoveries/"+target.id),new HistoryRecovery.Progress(){
      public boolean cancelled(){return RecoveryJob.this.cancelled.get()||!current(id);}
      public void changed(String phase,long done,long total){if(current(id)){Snapshot s=snapshot;publish(new Snapshot(State.RECONCILING,id,target.id,phase,"",history.getPath(),"",done,total,cancelled.get()));}}
     });
     if(!current(id))return;
     result=value;State state=value.recoveredSamples>0&&value.unresolvedRegions==0&&value.unresolved==0?State.COMPLETED:State.PARTIAL;
     String finalMessage=state==State.COMPLETED?"Recovery complete":!automaticOutcomeMessage.isEmpty()?automaticOutcomeMessage:"Some data could not be recovered";
     if(state==State.COMPLETED)automaticQueue.complete(target.id);else if(automaticQueue.find(target.id)!=null)automaticQueue.needsReview(target.id,finalMessage);
     persistAutomaticQueue();automatic=false;automaticDeadline=0;automaticQueueSession="";autoProcessing=false;
     publish(new Snapshot(state,id,target.id,finalMessage,"",history.getPath(),value.folder.getPath(),value.indexSamples,value.indexSamples,false));main.post(automaticQueuePoll);
    }catch(Exception ex){
     if(current(id)){if(reconciliationTimedOut)fail("Offline reconciliation reached its fifteen-minute limit. Original recordings and the saved history response remain available for review.",ex.toString());else if(cancelled.get())finishCancelled();else fail("Some data could not be recovered. Original recordings are unchanged.",ex.toString());}
    }finally{
     Session.endDirectoryMutation(workerLease);releaseDirectoryMutation(id);main.removeCallbacks(offlineDeadline);
    }
   });
  }catch(RuntimeException rejected){
   Session.endDirectoryMutation(workerLease);main.removeCallbacks(offlineDeadline);fail("Recovery could not start. Original recordings are safe.",rejected.toString());
  }
 }
 private boolean current(String id){return snapshot.id.equals(id);}
 public synchronized void cancel(){if(!snapshot.busy())return;explicitUserCancel=true;cancelled.set(true);Snapshot s=snapshot;publish(new Snapshot(s.state,s.id,s.targetId,"Cancelling recovery…","",s.historyPath,s.resultFolder,s.bytes,s.total,true));if(!collectionSubmitted&&service==null&&s.state==State.CHECKING_DEVICE)finishCancelled();}
 private void finishCancelled(){
  boolean wasAutomatic=automatic;Snapshot s=snapshot;
  if(wasAutomatic){if(explicitUserCancel)reviewAutomaticQueue(automaticQueueSession,"Automatic recovery was cancelled by the user; saved recording remains available for review.");else updateAutomaticFailure(automaticDeadlineExceeded?"Automatic recovery reached its time budget before completion.":"Automatic recovery stopped before reconciliation.");}
  publish(new Snapshot(State.CANCELLED,s.id,s.targetId,wasAutomatic?(explicitUserCancel?"Automatic recovery cancelled; saved recording remains available.":"Recording saved; additional recovery remains pending."):"Recovery cancelled. Original recordings are unchanged.","",s.historyPath,s.resultFolder,s.bytes,s.total,false));releaseDirectoryMutation(s.id);main.post(this::releaseBinding);if(!explicitUserCancel)main.post(this::safePointAvailable);
 }
 private void endOwnedHistoryCollection(String reason){RecordingService owner=service;Snapshot s=snapshot;if(owner!=null&&owner.active&&!owner.finishing){String ownerSession=collectionSession.isEmpty()?owner.sessionId:collectionSession;if(owner.ownsHistoryCollection(s.id,ownerSession))owner.end(reason);}}
 private void fail(String message,String detail){endOwnedHistoryCollection("history_job_failed");if(automatic)updateAutomaticFailure(message);Snapshot s=snapshot;publish(new Snapshot(State.FAILED,s.id,s.targetId,message,detail,s.historyPath,s.resultFolder,s.bytes,s.total,false));releaseDirectoryMutation(s.id);main.post(this::releaseBinding);main.post(this::safePointAvailable);}
 private void releaseBinding(){main.removeCallbacks(poll);if(bound){try{context.unbindService(connection);}catch(IllegalArgumentException ignored){}bound=false;}service=null;}
 private static HistoryRecovery.Result restoreResult(File folder)throws Exception{JSONObject m=RecordingStore.json(new File(folder,"recovery-manifest.json"));HistoryRecovery.Result out=new HistoryRecovery.Result();out.folder=folder;out.index=new File(folder,"timeline.bin");File[] archives=folder.listFiles((d,n)->n.startsWith("qardiocore-recovery-")&&n.endsWith(".zip"));if(archives==null||archives.length!=1||!out.index.isFile())throw new IOException("Saved recovery unavailable");out.archive=archives[0];out.serial=m.optString("core_serial");out.recoveredBlocks=m.optInt("recovered_blocks");out.recoveredSamples=m.optLong("recovered_samples");out.overlaps=m.optInt("live_overlap_blocks");out.unresolved=m.optInt("unresolved_history_blocks");out.rejected=m.optInt("rejected_or_unsupported");out.duplicates=m.optInt("duplicate_history_blocks");out.indexSamples=m.optLong("index_samples");out.liveSamples=m.optLong("live_samples");out.unresolvedRegions=m.optInt("unresolved_live_regions");out.duration=out.indexSamples*.005;return out;}
}
