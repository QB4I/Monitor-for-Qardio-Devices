package org.qardiocore.lab;

import java.util.*;

/** Explicit foreground-only read of compact Steps and Exercise context. */
public final class HealthActivityContextReader {
 public static final String READ_STEPS="android.permission.health.READ_STEPS";
 public static final String READ_EXERCISE="android.permission.health.READ_EXERCISE";
 public static final long MAX_RANGE_MS=30L*24*60*60*1000;
 public static final int PAGE_SIZE=100,MAX_PAGES=10,MAX_EXERCISES=1000,MAX_STEP_BUCKETS=31;
 public interface Callback {void complete(Result result);}
 public static final class CancelHandle {private volatile boolean cancelled;public void cancel(){cancelled=true;}boolean cancelled(){return cancelled;}}
 public interface StepCallback {void complete(List<StepBucket> buckets,String error);}
 public interface ExerciseCallback {void complete(ExercisePage page,String error);}
 /** Implementations must recheck permission immediately before each platform call. */
 public interface Platform {
  boolean available();boolean declared(String permission);boolean granted(String permission);
  void aggregateSteps(long startMs,long endMs,StepCallback callback);
  void readExercises(long startMs,long endMs,long pageToken,int pageSize,ExerciseCallback callback);
 }
 public static final class StepBucket {
  public final long startMs,endMs,count;public final List<String> origins;
  public StepBucket(long start,long end,long value,Collection<String> source){startMs=start;endMs=end;count=value;origins=cleanOrigins(source);}
 }
 public static final class Exercise {
  public final String id,origin,context;public final long startMs,endMs;public final int rawType;
  public Exercise(String recordId,String source,long start,long end,int type){id=recordId==null?"":recordId;origin=clean(source);startMs=start;endMs=end;rawType=type;context=activityLabel(type);}
 }
 public static final class ExercisePage {
  public final List<Exercise> records;public final long nextPageToken;
  public ExercisePage(Collection<Exercise> values,long next){records=values==null?Collections.<Exercise>emptyList():new ArrayList<>(values);nextPageToken=next;}
 }
 public static final class Result {
  public final String status;public final long startMs,endMs;public final boolean stepsRead,exerciseRead,truncated;
  public final List<StepBucket> steps;public final List<Exercise> exercises;public final int exercisePages;
  Result(String state,long start,long end,boolean hasSteps,boolean hasExercise,boolean limited,List<StepBucket> s,List<Exercise> e,int pages){status=state;startMs=start;endMs=end;stepsRead=hasSteps;exerciseRead=hasExercise;truncated=limited;steps=Collections.unmodifiableList(new ArrayList<>(s));exercises=Collections.unmodifiableList(new ArrayList<>(e));exercisePages=pages;}
  /** Unknown remains unknown; no sleep/rest inference is made. */
  public String contextAt(long timestampMs){if(timestampMs<startMs||timestampMs>=endMs)return "Unknown";for(Exercise e:exercises)if(e.startMs<=timestampMs&&timestampMs<e.endMs)return "Active";return "Unknown";}
 }
 private static final class Run {
  final long start,end;final Platform platform;final Callback callback;final CancelHandle cancel;final ArrayList<StepBucket> steps=new ArrayList<>();final LinkedHashMap<String,Exercise> exercises=new LinkedHashMap<>();final Set<Long> tokens=new HashSet<>();boolean stepAllowed,exerciseAllowed,truncated,done,stepsFailed,stepsRevoked;int pages;
  Run(long s,long e,Platform p,Callback c,CancelHandle h){start=s;end=e;platform=p;callback=c;cancel=h;}
 }
 public CancelHandle read(long startMs,long endMs,long nowMs,Platform platform,Callback callback){
  CancelHandle handle=new CancelHandle();if(callback==null)return handle;
  if(!validRange(startMs,endMs,nowMs)){callback.complete(empty("INVALID_OR_OUT_OF_BOUNDS_RANGE",startMs,endMs));return handle;}
  if(platform==null||!platform.available()){callback.complete(empty("HEALTH_CONNECT_UNAVAILABLE_LOCAL_DATA_UNCHANGED",startMs,endMs));return handle;}
  if(!platform.declared(READ_STEPS)||!platform.declared(READ_EXERCISE)){callback.complete(empty("READ_PERMISSIONS_NOT_DECLARED",startMs,endMs));return handle;}
  boolean steps=platform.granted(READ_STEPS),exercise=platform.granted(READ_EXERCISE);
  if(!steps&&!exercise){callback.complete(empty("READ_PERMISSION_REQUIRED",startMs,endMs));return handle;}
  Run r=new Run(startMs,endMs,platform,callback,handle);r.stepAllowed=steps;r.exerciseAllowed=exercise;
  if(steps){if(!platform.granted(READ_STEPS)){r.stepsFailed=true;r.stepsRevoked=true;readExercisePage(r,-1L);return handle;}try{platform.aggregateSteps(startMs,endMs,(buckets,error)->{if(r.done||r.cancel.cancelled())return;if(error!=null){if(!platform.granted(READ_STEPS)){r.stepsFailed=true;r.stepsRevoked=true;readExercisePage(r,-1L);return;}r.stepsFailed=true;readExercisePage(r,-1L);return;}if(!platform.granted(READ_STEPS)){r.stepsFailed=true;r.stepsRevoked=true;readExercisePage(r,-1L);return;}if(buckets!=null)for(StepBucket b:buckets){if(r.steps.size()>=MAX_STEP_BUCKETS){r.truncated=true;break;}if(b!=null&&b.count>=0&&b.endMs>b.startMs&&b.startMs<endMs&&b.endMs>startMs)r.steps.add(new StepBucket(Math.max(startMs,b.startMs),Math.min(endMs,b.endMs),b.count,b.origins));}readExercisePage(r,-1L);});}catch(RuntimeException failure){r.stepsFailed=true;r.stepsRevoked=!platform.granted(READ_STEPS);readExercisePage(r,-1L);}}
  else readExercisePage(r,-1L);
  return handle;
 }
 public static boolean isCurrentGeneration(int request,int current){return request==current;}
 public static boolean shouldSaveSnapshot(int request,int current,boolean finishing,Result result){return isCurrentGeneration(request,current)&&!finishing&&result!=null&&(!result.steps.isEmpty()||!result.exercises.isEmpty());}
 public static boolean validRange(long startMs,long endMs,long nowMs){return startMs>0&&endMs>startMs&&endMs<=nowMs&&endMs-startMs<=MAX_RANGE_MS;}
 public static long startForLastDays(int days,long nowMs){if(days<1||days>30)throw new IllegalArgumentException("Choose 1–30 days");return nowMs-days*24L*60*60*1000;}
 public static String activityLabel(int rawExerciseType){if(rawExerciseType==53)return "Walking";if(rawExerciseType==33)return "Running";if(rawExerciseType==4)return "Cycling";return "Active";}
 private void readExercisePage(Run r,long token){
  if(r.done||r.cancel.cancelled())return;
  if(!r.exerciseAllowed){finish(r,r.stepsRevoked?"COMPLETE_PARTIAL_READ_PERMISSION_REVOKED":r.stepsFailed?"COMPLETE_PARTIAL_STEPS_READ_FAILED":"COMPLETE_PARTIAL_PERMISSION");return;}
  if(!r.platform.granted(READ_EXERCISE)){finish(r,r.stepsFailed?"COMPLETE_PARTIAL_STEPS_READ_FAILED_AND_EXERCISE_PERMISSION_REVOKED":r.pages==0&&r.steps.isEmpty()?"READ_PERMISSION_REVOKED":"COMPLETE_PARTIAL_PERMISSION_REVOKED");return;}
  if(r.pages>=MAX_PAGES||r.exercises.size()>=MAX_EXERCISES){r.truncated=true;finish(r,"COMPLETE_PARTIAL_LIMIT_REACHED");return;}
  if(token!=-1L&&!r.tokens.add(token)){r.truncated=true;finish(r,"COMPLETE_PARTIAL_REPEATED_PAGE_TOKEN");return;}
  try{r.platform.readExercises(r.start,r.end,token,PAGE_SIZE,(page,error)->{
   if(r.done||r.cancel.cancelled())return;
   if(error!=null){finish(r,!r.platform.granted(READ_EXERCISE)?"READ_PERMISSION_REVOKED":r.pages==0&&r.steps.isEmpty()?"EXERCISE_READ_FAILED":"COMPLETE_PARTIAL_EXERCISE_READ_FAILED");return;}
   if(!r.platform.granted(READ_EXERCISE)){finish(r,r.stepsFailed?"COMPLETE_PARTIAL_PERMISSION_REVOKED_STEPS_READ_FAILED":"COMPLETE_PARTIAL_PERMISSION_REVOKED");return;}
   if(page==null){finish(r,r.pages==0&&r.steps.isEmpty()?"EXERCISE_READ_FAILED":"COMPLETE_PARTIAL_EXERCISE_READ_FAILED");return;}
   r.pages++;
   for(Exercise e:page.records){if(e==null||e.endMs<=e.startMs||e.startMs>=r.end||e.endMs<=r.start)continue;String key=dedupKey(e);if(!r.exercises.containsKey(key)&&r.exercises.size()<MAX_EXERCISES)r.exercises.put(key,new Exercise(e.id,e.origin,Math.max(r.start,e.startMs),Math.min(r.end,e.endMs),e.rawType));else if(r.exercises.size()>=MAX_EXERCISES)r.truncated=true;}
   if(r.exercises.size()>=MAX_EXERCISES&&page.nextPageToken!=-1L){r.truncated=true;finish(r,"COMPLETE_PARTIAL_LIMIT_REACHED");return;}
   if(page.nextPageToken==-1L){finish(r,r.stepsRevoked?"COMPLETE_PARTIAL_READ_PERMISSION_REVOKED":r.stepsFailed?"COMPLETE_PARTIAL_STEPS_READ_FAILED":r.stepAllowed&&r.exerciseAllowed?"COMPLETE":"COMPLETE_PARTIAL_PERMISSION");return;}
   readExercisePage(r,page.nextPageToken);
  });}catch(RuntimeException failure){finish(r,!r.platform.granted(READ_EXERCISE)?"READ_PERMISSION_REVOKED":r.pages==0&&r.steps.isEmpty()?"EXERCISE_READ_FAILED":"COMPLETE_PARTIAL_EXERCISE_READ_FAILED");}
 }
 private static String dedupKey(Exercise e){return e.origin+"\u0000"+(e.id.isEmpty()?e.startMs+":"+e.endMs:e.id);}
 private void finish(Run r,String status){if(r.done)return;r.done=true;if(r.cancel.cancelled())return;r.callback.complete(new Result(status,r.start,r.end,r.stepAllowed&&!r.steps.isEmpty(),r.exerciseAllowed&&!r.exercises.isEmpty(),r.truncated,r.steps,new ArrayList<>(r.exercises.values()),r.pages));}
 private static Result empty(String status,long start,long end){return new Result(status,start,end,false,false,false,Collections.<StepBucket>emptyList(),Collections.<Exercise>emptyList(),0);}
 private static List<String> cleanOrigins(Collection<String> values){TreeSet<String> clean=new TreeSet<>();if(values!=null)for(String value:values){String v=clean(value);if(!v.isEmpty())clean.add(v);}return Collections.unmodifiableList(new ArrayList<>(clean));}
 private static String clean(String value){return value==null?"":value.trim();}
 public HealthActivityContextReader(){}
}
