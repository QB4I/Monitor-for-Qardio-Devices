package org.qardiocore.lab;
import android.app.Activity;import android.content.*;import android.content.pm.*;import android.os.*;import java.util.*;import java.util.concurrent.*;
/** Native API34 adapter is isolated so Android21 local recording remains dependency-free. No delete APIs. */
public final class HealthConnectAndroid implements HealthConnectBoundary.Platform,HealthActivityContextReader.Platform {
 private final Context context;private final Executor executor;
 public HealthConnectAndroid(Context context,Executor worker){this.context=context.getApplicationContext();executor=worker;}
 public boolean available(){return Build.VERSION.SDK_INT>=34&&Api34.manager(context)!=null;}
 public Set<String> declaredPermissions(){try{String[] names=context.getPackageManager().getPackageInfo(context.getPackageName(),PackageManager.GET_PERMISSIONS).requestedPermissions;return names==null?Collections.<String>emptySet():new HashSet<>(Arrays.asList(names));}catch(Exception unavailable){return Collections.emptySet();}}
 public Set<String> grantedPermissions(){if(Build.VERSION.SDK_INT<34)return Collections.emptySet();Set<String> result=new HashSet<>();for(String permission:declaredPermissions())if(permission.startsWith("android.permission.health.")&&context.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED)result.add(permission);return result;}
 /** Caller invokes only from an explicit UI action and handles onRequestPermissionsResult. Empty/unsupported sets never prompt. */
 public boolean requestPermissions(Activity activity,Set<String> validatedPermissions,int requestCode){if(!available()||validatedPermissions==null||validatedPermissions.isEmpty()||!declaredPermissions().containsAll(validatedPermissions))return false;for(String permission:validatedPermissions)if(!permission.equals("android.permission.health.WRITE_HEART_RATE")&&!permission.equals("android.permission.health.WRITE_HEART_RATE_VARIABILITY")&&!permission.equals("android.permission.health.WRITE_BLOOD_PRESSURE"))return false;java.util.ArrayList<String> need=new java.util.ArrayList<>();Set<String> granted=grantedPermissions();for(String value:new TreeSet<>(validatedPermissions))if(!granted.contains(value))need.add(value);String[] missing=need.toArray(new String[need.size()]);if(missing.length==0)return false;activity.runOnUiThread(()->activity.requestPermissions(missing,requestCode));return true;}
 public void insert(HealthConnectBoundary.Plan plan,HealthConnectBoundary.Callback callback){if(!available()||!grantedPermissions().contains(plan.permission)){callback.complete("PERMISSION_LOST_OR_PROVIDER_UNAVAILABLE");return;}Api34.insert(context,executor,plan,callback);}
 public boolean declared(String permission){return declaredPermissions().contains(permission);}
 public boolean granted(String permission){return grantedPermissions().contains(permission);}
 /** Called only by the foreground Activity after the user presses its Read button. */
 public boolean requestActivityReadPermissions(Activity activity,int requestCode){
  if(activity==null||!available())return false;
  String[] wanted={HealthActivityContextReader.READ_STEPS,HealthActivityContextReader.READ_EXERCISE};
  Set<String> declared=declaredPermissions();if(!declared.containsAll(Arrays.asList(wanted)))return false;
  Set<String> granted=grantedPermissions();ArrayList<String> missing=new ArrayList<>();for(String p:wanted)if(!granted.contains(p))missing.add(p);
  if(missing.isEmpty())return false;try{activity.startActivityForResult(Api34.permissionSettings(context.getPackageName()),requestCode);return true;}catch(RuntimeException unavailable){return false;}
 }
 public void aggregateSteps(long startMs,long endMs,HealthActivityContextReader.StepCallback callback){
  if(!available()){callback.complete(null,"HEALTH_CONNECT_UNAVAILABLE");return;}
  if(!granted(HealthActivityContextReader.READ_STEPS)){callback.complete(null,"READ_PERMISSION_REVOKED");return;}
  try{Api34.aggregateSteps(context,executor,startMs,endMs,callback);}catch(Exception error){callback.complete(null,"STEPS_READ_FAILED");}
 }
 public void readExercises(long startMs,long endMs,long pageToken,int pageSize,HealthActivityContextReader.ExerciseCallback callback){
  if(!available()){callback.complete(null,"HEALTH_CONNECT_UNAVAILABLE");return;}
  if(!granted(HealthActivityContextReader.READ_EXERCISE)){callback.complete(null,"READ_PERMISSION_REVOKED");return;}
  if(pageSize<1||pageSize>HealthActivityContextReader.PAGE_SIZE){callback.complete(null,"INVALID_PAGE_SIZE");return;}
  try{Api34.readExercises(context,executor,startMs,endMs,pageToken,pageSize,callback);}catch(Exception error){callback.complete(null,"EXERCISE_READ_FAILED");}
 }
 private static final class Api34 {
  static android.health.connect.HealthConnectManager manager(Context c){return c.getSystemService(android.health.connect.HealthConnectManager.class);}
  static Intent permissionSettings(String packageName){return new Intent(android.health.connect.HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS).putExtra(Intent.EXTRA_PACKAGE_NAME,packageName);}
  static void aggregateSteps(Context context,Executor executor,long startMs,long endMs,HealthActivityContextReader.StepCallback callback){
   try{
    android.health.connect.TimeInstantRangeFilter filter=new android.health.connect.TimeInstantRangeFilter.Builder().setStartTime(java.time.Instant.ofEpochMilli(startMs)).setEndTime(java.time.Instant.ofEpochMilli(endMs)).build();
    android.health.connect.AggregateRecordsRequest<Long> request=new android.health.connect.AggregateRecordsRequest.Builder<Long>(filter).addAggregationType(android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL).build();
    manager(context).aggregateGroupByDuration(request,java.time.Duration.ofDays(1),executor,new OutcomeReceiver<java.util.List<android.health.connect.AggregateRecordsGroupedByDurationResponse<Long>>,android.health.connect.HealthConnectException>(){
     public void onResult(java.util.List<android.health.connect.AggregateRecordsGroupedByDurationResponse<Long>> response){try{ArrayList<HealthActivityContextReader.StepBucket> buckets=new ArrayList<>();for(android.health.connect.AggregateRecordsGroupedByDurationResponse<Long> row:response){if(buckets.size()>=HealthActivityContextReader.MAX_STEP_BUCKETS)break;Long count=row.get(android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL);if(count==null||count<0)continue;java.time.Instant a=row.getStartTime();java.time.Instant b=row.getEndTime();java.util.TreeSet<String> origins=new java.util.TreeSet<>();java.util.Set<android.health.connect.datatypes.DataOrigin> dataOrigins=row.getDataOrigins(android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL);if(dataOrigins!=null)for(android.health.connect.datatypes.DataOrigin origin:dataOrigins)if(origin!=null)origins.add(origin.getPackageName());buckets.add(new HealthActivityContextReader.StepBucket(a.toEpochMilli(),b.toEpochMilli(),count,origins));}callback.complete(buckets,null);}catch(Exception error){callback.complete(null,"STEPS_RESPONSE_INVALID");}}
     public void onError(android.health.connect.HealthConnectException error){callback.complete(null,"STEPS_READ_FAILED_CODE_"+error.getErrorCode());}
    });
   }catch(Exception error){callback.complete(null,"STEPS_READ_FAILED");}
  }
  static void readExercises(Context context,Executor executor,long startMs,long endMs,long pageToken,int pageSize,HealthActivityContextReader.ExerciseCallback callback){
   try{android.health.connect.TimeInstantRangeFilter filter=new android.health.connect.TimeInstantRangeFilter.Builder().setStartTime(java.time.Instant.ofEpochMilli(startMs)).setEndTime(java.time.Instant.ofEpochMilli(endMs)).build();android.health.connect.ReadRecordsRequestUsingFilters.Builder<android.health.connect.datatypes.ExerciseSessionRecord> builder=new android.health.connect.ReadRecordsRequestUsingFilters.Builder<>(android.health.connect.datatypes.ExerciseSessionRecord.class).setTimeRangeFilter(filter).setPageSize(pageSize);if(pageToken==-1L)builder.setAscending(true);else builder.setPageToken(pageToken);android.health.connect.ReadRecordsRequestUsingFilters<android.health.connect.datatypes.ExerciseSessionRecord> request=builder.build();manager(context).readRecords(request,executor,new OutcomeReceiver<android.health.connect.ReadRecordsResponse<android.health.connect.datatypes.ExerciseSessionRecord>,android.health.connect.HealthConnectException>(){
    public void onResult(android.health.connect.ReadRecordsResponse<android.health.connect.datatypes.ExerciseSessionRecord> response){try{ArrayList<HealthActivityContextReader.Exercise> rows=new ArrayList<>();int n=0;for(android.health.connect.datatypes.ExerciseSessionRecord record:response.getRecords()){if(n++>=pageSize)break;android.health.connect.datatypes.Metadata metadata=record.getMetadata();android.health.connect.datatypes.DataOrigin origin=metadata.getDataOrigin();rows.add(new HealthActivityContextReader.Exercise(metadata.getId(),origin==null?"":origin.getPackageName(),record.getStartTime().toEpochMilli(),record.getEndTime().toEpochMilli(),record.getExerciseType()));}callback.complete(new HealthActivityContextReader.ExercisePage(rows,response.getNextPageToken()),null);}catch(Exception error){callback.complete(null,"EXERCISE_RESPONSE_INVALID");}}
    public void onError(android.health.connect.HealthConnectException error){callback.complete(null,"EXERCISE_READ_FAILED_CODE_"+error.getErrorCode());}
   });}catch(Exception error){callback.complete(null,"EXERCISE_READ_FAILED");}
  }
  static void insert(Context context,Executor executor,HealthConnectBoundary.Plan plan,HealthConnectBoundary.Callback callback){try{org.json.JSONObject v=plan.values();android.health.connect.datatypes.Metadata metadata=new android.health.connect.datatypes.Metadata.Builder().setClientRecordId(plan.clientRecordId).setClientRecordVersion(1).build();java.time.Instant start=java.time.Instant.ofEpochMilli(plan.startMs),end=java.time.Instant.ofEpochMilli(plan.endMs);android.health.connect.datatypes.Record record;
   if(plan.type==HealthConnectBoundary.Type.HEART_RATE){android.health.connect.datatypes.HeartRateRecord.HeartRateSample sample=new android.health.connect.datatypes.HeartRateRecord.HeartRateSample(v.getLong("bpm"),start);record=new android.health.connect.datatypes.HeartRateRecord.Builder(metadata,start,end,Collections.singletonList(sample)).setStartZoneOffset(java.time.ZoneOffset.UTC).setEndZoneOffset(java.time.ZoneOffset.UTC).build();}
   else if(plan.type==HealthConnectBoundary.Type.HRV_RMSSD)record=new android.health.connect.datatypes.HeartRateVariabilityRmssdRecord.Builder(metadata,start,v.getDouble("rmssd_ms")).setZoneOffset(java.time.ZoneOffset.UTC).build();
   else record=new android.health.connect.datatypes.BloodPressureRecord.Builder(metadata,start,android.health.connect.datatypes.BloodPressureRecord.BloodPressureMeasurementLocation.BLOOD_PRESSURE_MEASUREMENT_LOCATION_UNKNOWN,android.health.connect.datatypes.units.Pressure.fromMillimetersOfMercury(v.getDouble("systolic")),android.health.connect.datatypes.units.Pressure.fromMillimetersOfMercury(v.getDouble("diastolic")),android.health.connect.datatypes.BloodPressureRecord.BodyPosition.BODY_POSITION_UNKNOWN).setZoneOffset(java.time.ZoneOffset.UTC).build();
   manager(context).insertRecords(Collections.singletonList(record),executor,new OutcomeReceiver<android.health.connect.InsertRecordsResponse,android.health.connect.HealthConnectException>(){public void onResult(android.health.connect.InsertRecordsResponse response){callback.complete("INSERT_CONFIRMED");}public void onError(android.health.connect.HealthConnectException error){callback.complete("PLATFORM_REJECTED_CODE_"+error.getErrorCode());}});
  }catch(Exception rejected){callback.complete("PLATFORM_ERROR_NO_WRITE_CONFIRMED");}}
 }
}
