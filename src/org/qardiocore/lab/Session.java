package org.qardiocore.lab;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

/** Raw journal is written before decoding. A bounded queue fails closed. */
public final class Session {
 private static final Object WRITER_OWNERSHIP_LOCK=new Object();
 private static final HashSet<String> ACTIVE_WRITERS=new HashSet<>(),RECOVERY_OWNERS=new HashSet<>(),ARCHIVE_OWNERS=new HashSet<>();
 private static final HashMap<String,Integer> DIRECTORY_MUTATIONS=new HashMap<>();
 static boolean claimDirectoryRecovery(File directory){String key=directoryKey(directory);synchronized(WRITER_OWNERSHIP_LOCK){if(ACTIVE_WRITERS.contains(key)||RECOVERY_OWNERS.contains(key)||ARCHIVE_OWNERS.contains(key)||DIRECTORY_MUTATIONS.containsKey(key))return false;RECOVERY_OWNERS.add(key);return true;}}
 static void releaseDirectoryRecovery(File directory){synchronized(WRITER_OWNERSHIP_LOCK){RECOVERY_OWNERS.remove(directoryKey(directory));}}
 static boolean claimDirectoryArchive(File directory){String key=directoryKey(directory);synchronized(WRITER_OWNERSHIP_LOCK){if(ACTIVE_WRITERS.contains(key)||RECOVERY_OWNERS.contains(key)||ARCHIVE_OWNERS.contains(key)||DIRECTORY_MUTATIONS.containsKey(key))return false;ARCHIVE_OWNERS.add(key);return true;}}
 static void releaseDirectoryArchive(File directory){synchronized(WRITER_OWNERSHIP_LOCK){ARCHIVE_OWNERS.remove(directoryKey(directory));}}
 static boolean beginDirectoryMutation(File directory){String key=directoryKey(directory);synchronized(WRITER_OWNERSHIP_LOCK){if(ARCHIVE_OWNERS.contains(key)||RECOVERY_OWNERS.contains(key))return false;Integer count=DIRECTORY_MUTATIONS.get(key);DIRECTORY_MUTATIONS.put(key,count==null?1:count+1);return true;}}
 static void endDirectoryMutation(File directory){String key=directoryKey(directory);synchronized(WRITER_OWNERSHIP_LOCK){Integer count=DIRECTORY_MUTATIONS.get(key);if(count==null||count<=1)DIRECTORY_MUTATIONS.remove(key);else DIRECTORY_MUTATIONS.put(key,count-1);}}
 static boolean directoryHasWriter(File directory){synchronized(WRITER_OWNERSHIP_LOCK){return ACTIVE_WRITERS.contains(directoryKey(directory));}}
 static boolean directoryHasMutation(File directory){synchronized(WRITER_OWNERSHIP_LOCK){String key=directoryKey(directory);return DIRECTORY_MUTATIONS.containsKey(key)||RECOVERY_OWNERS.contains(key);}}
 private static String directoryKey(File directory){try{return directory.getCanonicalPath();}catch(IOException e){return directory.getAbsolutePath();}}
 private static boolean registerWriter(String key){synchronized(WRITER_OWNERSHIP_LOCK){if(RECOVERY_OWNERS.contains(key)||ARCHIVE_OWNERS.contains(key))return false;return ACTIVE_WRITERS.add(key);}}
 private final String writerOwnershipKey;
 private void releaseWriterOwnership(){synchronized(WRITER_OWNERSHIP_LOCK){ACTIVE_WRITERS.remove(writerOwnershipKey);}}
 public interface Listener {void result(CoreDecoder.Result r,String counters);default void resultTimed(CoreDecoder.Result r,String counters,long wall,long mono){result(r,counters);}void failed(String reason);void finished(File zip,String summary);default void contact(int value,long monotonicNs){} default void contact(int value,long monotonicNs,long wallMs){contact(value,monotonicNs);} default void sensors(JSONObject snapshot){} default void sensorEnvelope(JSONObject envelope){} default void sensorObservations(JSONArray observations){} default void connectionBoundary(long wall,long mono){} default void countersVerified(CounterEvidence evidence){} default void preview(int[] values,boolean gap,long arrivalNs){} default void checkpoint(long durableNs,long samples){} default void previewTimed(int[] values,boolean gap,long arrivalNs,long decodedNs){preview(values,gap,arrivalNs);} }
 private final ArrayBlockingQueue<JSONObject> queue=new ArrayBlockingQueue<>(2048);
 private final java.util.concurrent.atomic.AtomicLong queuedBytes=new java.util.concurrent.atomic.AtomicLong();
 private final java.util.concurrent.atomic.AtomicLong optionalEventsDropped=new java.util.concurrent.atomic.AtomicLong();
 public long optionalEventsDropped(){return optionalEventsDropped.get();}
 private static final long MAX_QUEUE_BYTES=8L*1024*1024;
 private long eventCost(JSONObject e){return 4096L+4L*e.toString().length();}
 private boolean offerBounded(JSONObject e){long cost=eventCost(e),old;do{old=queuedBytes.get();if(cost>MAX_QUEUE_BYTES||old>MAX_QUEUE_BYTES-cost)return false;}while(!queuedBytes.compareAndSet(old,old+cost));if(queue.offer(e))return true;queuedBytes.addAndGet(-cost);return false;}
 private JSONObject provenance;
 private final Listener listener;
 private volatile ResearchLog research;
 public void research(ResearchLog value){research=value;}
 public final String id=UUID.randomUUID().toString();
 public final File dir;
 private final String mode;
 private final SensorDecoder sensorDecoder=new SensorDecoder();private BufferedWriter sensorRows,sensorEnvelopeRows;private long sensorSnapshotAt;
 private boolean sensorOutputFailed;private volatile String sensorOutputFailure="",optionalDerivedOutputFailure="";
 public String optionalSensorOutputError(){return sensorOutputFailure+(optionalDerivedOutputFailure.isEmpty()?"":(sensorOutputFailure.isEmpty()?"":"; ")+"Derived metrics unavailable: "+optionalDerivedOutputFailure);}
 private static boolean optionalSensorFile(String name){return name.equals("sensor-observations.jsonl")||name.equals("sensor-envelopes.jsonl");}
 private void disableSensorOutput(Exception error){
  if(!sensorOutputFailed){sensorOutputFailed=true;sensorOutputFailure=error.toString();System.err.println("Optional sensor journal unavailable; ECG continues: "+sensorOutputFailure);}
  for(String name:new String[]{"sensor-observations.jsonl","sensor-envelopes.jsonl"}){
   BufferedWriter writer=journalWriters.remove(name);ledgerStreams.remove(name);FileOutputStream stream=streams.remove(name);
   try{if(writer!=null)writer.close();else if(stream!=null)stream.close();}catch(Exception ignored){}
  }
  sensorRows=null;sensorEnvelopeRows=null;
 }
 private void closeSensorOutput(){for(String name:new String[]{"sensor-observations.jsonl","sensor-envelopes.jsonl"}){BufferedWriter writer=journalWriters.get(name);if(writer!=null)try{writer.close();}catch(Exception ex){disableSensorOutput(ex);return;}}}
 private GapLedger gapLedger;private BufferedWriter gapRows;private boolean gapLedgerFailed;private final long ledgerStartedWall=System.currentTimeMillis();
 private final CounterEvidence liveCounterEvidence=new CounterEvidence(true);
 private final CoreDecoder decoder=new CoreDecoder(liveCounterEvidence::accountsForCurrent);private final CoreFreshness freshness=new CoreFreshness();private final ArrayList<byte[]> historyPackets=new ArrayList<>();private final LinkedHashSet<String> historyKeys=new LinkedHashSet<>();private long historyValid,historyEcgSamples,historyDuplicates,historyRejected;
 private volatile boolean closing=false,failed=false,ingestingSavedEvents=false;
 private long eventNumber=0,notifications=0,accepted=0,crcErrors=0,gaps=0,duplicates=0,rejected=0;private volatile long sampleCount;
 private final ArrayList<Long> fragmentEvents=new ArrayList<>();
 private final java.util.Map<String,FileOutputStream> streams=new java.util.HashMap<>();
 private SampleChunkWriter sampleChunkWriter;
 private final Map<String,JournalLedger.Tracker> ledgerStreams=new TreeMap<>();private final Map<String,BufferedWriter> journalWriters=new TreeMap<>();private long ledgerCheckpoint;
 private String failure="",connection="",lastConnection="",applicationError="";
 private volatile String persistedBoundary="{}";
 public JSONObject durableBoundary(){try{return new JSONObject(persistedBoundary);}catch(JSONException e){return new JSONObject();}}
 private volatile String sessionStatus="ACTIVE";private long durableEnvelope=-1,durableDeviceSeconds=-1;private boolean explicitStop=false;private long partialOnStop=0;
 private long recoveredEnvelopes=0,recoveredSamples=0,malformedEnvelopes=0,unresolvedGapEvents=0;
 private volatile int contactState=-1;private long contactStatusEvents=0;
 private boolean initializationAttempted=false;private long bondDiagnosticEvents=0;
 public Session(Context c,String mode,Listener l)throws IOException{
  this.mode=mode;listener=l;dir=new File(c.getFilesDir(),"sessions/"+id);if(!dir.mkdirs())throw new IOException("Cannot create session");writerOwnershipKey=directoryKey(dir);if(!registerWriter(writerOwnershipKey))throw new IOException("Session directory is being recovered");
  try{
  JSONObject meta=new JSONObject();put(meta,"schema_version",1);put(meta,"transport_quality_schema_version",1);put(meta,"nominal_sample_rate_hz",200);put(meta,"sample_storage_format","qcore-qchunk-v1");put(meta,"session_archive_lifecycle","canonical-session-v1");put(meta,"session_id",id);put(meta,"source",mode);put(meta,"synthetic",mode.startsWith("synthetic"));put(meta,"app_id","org.qardiocore.lab");put(meta,"app_version",BuildProfile.VERSION);put(meta,"android_sdk",Build.VERSION.SDK_INT);put(meta,"android_release",Build.VERSION.RELEASE);put(meta,"phone_model",Build.MANUFACTURER+" "+Build.MODEL);put(meta,"started_wall_ms",System.currentTimeMillis());put(meta,"capture_layer","application GATT callbacks; not ATT/HCI");put(meta,"orientation_byte_inversion",false);put(meta,"sample_units","raw signed component counts and widened difference counts");put(meta,"timing","Host arrival separate from original app timestamp; nominal app sample interval 5ms, not hardware validation");writeFile(new File(dir,"metadata.json"),meta.toString());
  new Thread(this::work,"qcore-journal").start();
  }catch(IOException|RuntimeException failure){releaseWriterOwnership();throw failure;}
 }
 public static void put(JSONObject o,String k,Object v){try{o.put(k,v==null?JSONObject.NULL:v);}catch(JSONException e){throw new IllegalArgumentException(e);}}
 public synchronized void setConnection(String c){connection=c;}
 private static JSONObject snapshot(JSONObject value){if(value==null)return null;try{return new JSONObject(value.toString());}catch(JSONException e){throw new IllegalArgumentException("Invalid immutable event snapshot",e);}}
 public synchronized void provenance(JSONObject original){provenance=snapshot(original);}
 public synchronized boolean diagnostic(String type,JSONObject fields){return event(type,"local",null,null,null,null,"Application diagnostic; not SMP/HCI",fields);}
 public synchronized boolean event(String type,String direction,UUID service,UUID characteristic,byte[] bytes,Integer status,String detail){return event(type,direction,service,characteristic,bytes,status,detail,null);}
 public synchronized boolean optionalDiagnostic(String type,JSONObject fields){return eventInternal(type,"local",null,null,null,null,"Optional derived display/beat evidence; raw ECG unchanged",fields,true);}
 public synchronized boolean optionalEvent(String type,String direction,UUID service,UUID characteristic,byte[] bytes,Integer status,String detail){return eventInternal(type,direction,service,characteristic,bytes,status,detail,null,true);}
 private synchronized boolean event(String type,String direction,UUID service,UUID characteristic,byte[] bytes,Integer status,String detail,JSONObject diagnostics){return eventInternal(type,direction,service,characteristic,bytes,status,detail,diagnostics,false);}
 private static boolean bestEffortTelemetry(String type,UUID characteristic){
  if(type.equals("sensor_state")||type.equals("optional_telemetry_error")||type.equals("rssi_result")||type.equals("rssi_request")||type.equals("battery_read_request")||type.equals("sensor_read_request")||type.equals("optional_info_read_request"))return true;
  if(type.equals("read_result"))return characteristic!=null&&!characteristic.equals(Protocol.AUTH_STATUS)&&!characteristic.equals(Protocol.SERIAL);
  if(type.equals("notification")||type.equals("subscribe_result")||type.equals("subscribe_request"))return characteristic!=null&&!characteristic.equals(Protocol.ECG)&&!characteristic.equals(Protocol.INPUT)&&!characteristic.equals(Protocol.OUTPUT);
  return false;
 }
 private synchronized boolean eventInternal(String type,String direction,UUID service,UUID characteristic,byte[] bytes,Integer status,String detail,JSONObject diagnostics,boolean explicitOptional){
  if(closing||failed)return false;long eventMono=SystemClock.elapsedRealtimeNanos();
  if(type.equals("notification")){String channel=characteristic!=null&&characteristic.equals(Protocol.ECG)?"ECG":characteristic!=null&&characteristic.equals(Protocol.ACC)?"ACC":characteristic!=null&&characteristic.equals(Protocol.SLOW)?"SLOW":"BLE";freshness.notification(channel,eventMono);if(characteristic!=null&&characteristic.equals(Protocol.INPUT)&&bytes!=null&&bytes.length>=2&&(bytes[0]&255)==0x0a)freshness.contactObservation(eventMono);}
  boolean optional=explicitOptional||bestEffortTelemetry(type,characteristic);
  if(optional&&(queue.remainingCapacity()<256||queuedBytes.get()>MAX_QUEUE_BYTES*3/4)){long dropped=optionalEventsDropped.incrementAndGet();if(dropped==1)System.err.println("Optional telemetry dropped under journal pressure; ECG reserved");return false;}
  JSONObject e=new JSONObject();put(e,"event_number",++eventNumber);put(e,"session_id",id);put(e,"connection_id",connection);put(e,"monotonic_ns",eventMono);put(e,"wall_ms",System.currentTimeMillis());put(e,"event_type",type);put(e,"direction",direction);put(e,"service_uuid",service==null?null:service.toString());put(e,"uuid",characteristic==null?null:characteristic.toString());put(e,"payload_length",bytes==null?0:bytes.length);put(e,"value_hex",bytes==null?"":Protocol.hex(bytes));put(e,"status",status);put(e,"detail",detail);if(diagnostics!=null)put(e,"diagnostics",snapshot(diagnostics));if(type.startsWith("subscribe"))put(e,"descriptor_uuid",Protocol.CCCD.toString());
  if(!offerBounded(e)){if(optional){eventNumber--;long dropped=optionalEventsDropped.incrementAndGet();if(dropped==1)System.err.println("Optional telemetry dropped under journal pressure; ECG reserved");return false;}fail("Recording queue overflow: event "+eventNumber+" could not be queued; session invalid");return false;}return true;
 }
 public boolean replay(JSONObject e)throws InterruptedException{try{SafeImport.validateEvent(e);}catch(IOException bad){fail("Replay rejected: "+bad.getMessage());return false;}JSONObject saved=snapshot(e);ingestingSavedEvents=true;while(!closing&&!failed){if(offerBounded(saved))return true;Thread.sleep(25);}return false;}
 public void invalidate(String why){fail(why);}
 public int contactValue(){return contactState;}
 public long acceptedSampleCount(){return sampleCount;}
 public void recordingStarted(long monotonicNs){freshness.recordingStarted(monotonicNs);}
 public CoreFreshness.Snapshot freshnessSnapshot(long nowNs,boolean requested,boolean connected,boolean reconnecting,int attempts,long nextRetryAtNs,long disconnectedAtNs,String recoveryStatus){return freshness.snapshot(nowNs,requested,connected,reconnecting,attempts,nextRetryAtNs,disconnectedAtNs,recoveryStatus);}
 public boolean incompleteData(){return crcErrors>0||malformedEnvelopes>0||unresolvedGapEvents>0;}
 public synchronized void annotation(String type,String text,double seconds){JSONObject d=new JSONObject();put(d,"annotation_id",UUID.randomUUID().toString());put(d,"annotation_type",type);put(d,"text",text==null?"":text.substring(0,Math.min(2000,text.length())));put(d,"timeline_seconds",Math.max(0,seconds));put(d,"time_basis","host-derived elapsed recording time; not exact device time");put(d,"original_timestamp_ns",SystemClock.elapsedRealtimeNanos());event("user_bookmark","local",null,null,null,null,d.optString("text"),d);}
 public synchronized void stop(){closing=true;}
 public synchronized void finish(String status){sessionStatus=status;closing=true;}
 public void sidecar(String name,JSONObject value){if(!name.equals("service-state.json")&&!name.equals("device-profile.json")&&!name.equals("derived-metrics.json")&&!name.equals("recovery-target.json"))throw new IllegalArgumentException("sidecar");JSONObject o=new JSONObject();put(o,"name",name);put(o,"value",value.toString());if(name.equals("derived-metrics.json"))eventInternal("sidecar_checkpoint","local",null,null,null,null,"Optional derived metrics checkpoint",o,true);else diagnostic("sidecar_checkpoint",o);}
 public void status(String value){sessionStatus=value;}
 private synchronized void fail(String why){if(failed)return;failed=true;closing=true;failure=why;try{listener.failed(why);}catch(RuntimeException ignored){/* Observer failure cannot strand the journal writer. */}}
 private String counters(){return "History verified "+historyValid+" | history samples (unmerged) "+historyEcgSamples+" | Raw notifications "+notifications+" | normal envelopes "+(accepted-recoveredEnvelopes)+" | recovered "+recoveredEnvelopes+" | CRC-valid "+(accepted+duplicates)+" | CRC failures "+crcErrors+" | malformed "+malformedEnvelopes+" | unresolved gaps "+unresolvedGapEvents+" | counter discontinuities "+gaps+" | STOP partial "+partialOnStop+" | normal samples "+(sampleCount-recoveredSamples)+" | recovered samples "+recoveredSamples+" | PROVEN_LOSS: UNRESOLVED | Contact: "+(contactState<0?"unknown":contactState==0?"poor/no contact":"contact present");}
 private void handle(CoreDecoder.Result d,JSONObject e,BufferedWriter envelopes,BufferedWriter samples)throws Exception{
  if(d==null||"idle".equals(d.status)||"buffered".equals(d.status))return;
  boolean expectedStop="incomplete".equals(d.status)&&explicitStop;if(expectedStop)partialOnStop++;
  if(gapLedger!=null&&!gapLedgerFailed)try{gapLedger.trigger(e.optLong("event_number",-1));gapLedger.arrival(e.optLong("monotonic_ns"));gapLedger.envelope(e.optLong("wall_ms"),d.envelopeNumber,d.expectedEnvelopeNumber,d.accepted,d.duplicate,d.sequenceGap&&!d.counterInterleaved,d.differences.length,expectedStop);}catch(Exception ledgerError){gapLedgerFailed=true;}
  int observedSourceEvents=fragmentEvents.size();
  JSONObject o=new JSONObject();
  put(o,"transport_classification",expectedStop?"EXPECTED_STOP_TRUNCATION":d.transportClassification);
  put(o,"resync_result",d.resyncResult);put(o,"resync_candidate_matches",d.resyncCandidates);put(o,"orphan_packet_count",d.orphanPackets);
  put(o,"orphan_event_numbers",new JSONArray(fragmentEvents.subList(0,Math.min(d.orphanPackets,fragmentEvents.size()))));
  put(o,"termination_classification",expectedStop?"PARTIAL_ON_STOP":"incomplete".equals(d.status)?"UNEXPECTED_INCOMPLETE":null);put(o,"sequence_loss_assessment",d.counterInterleaved?"CRC_VERIFIED_ACC_INTERLEAVE":d.sequenceGap?"UNRESOLVED_COUNTER_DISCONTINUITY":null);put(o,"trigger_event_number",e.optLong("event_number"));put(o,"source_event_numbers",new JSONArray(fragmentEvents));fragmentEvents.clear();put(o,"payload_hex",Protocol.hex(d.payload));put(o,"crc_covered_bytes_hex",Protocol.hex(d.crcCoveredBytes));put(o,"connection_id",e.optString("connection_id"));put(o,"status",d.status);put(o,"reason",d.reason);put(o,"accepted",d.accepted);put(o,"duplicate",d.duplicate);put(o,"sequence_gap",d.sequenceGap);put(o,"envelope_number",d.envelopeNumber);put(o,"packet_count",d.packetCount);put(o,"last_payload_length",d.lastPayloadLength);put(o,"envelope_type",d.envelopeType);put(o,"crc_expected",d.crcExpected);put(o,"crc_computed",d.crcComputed);put(o,"device_seconds_raw",d.deviceSecondsRaw);put(o,"original_app_timestamp_ms",d.appTimestampMs);
  envelopes.write(o.toString());envelopes.newLine();
  if(d.duplicate)duplicates++;if(d.sequenceGap)gaps++;
  if(d.accepted){freshness.acceptedEcg(e.optLong("monotonic_ns"),d.differences.length);if(mode.equals("real_device_gatt")&&!ingestingSavedEvents){JSONObject timing=new JSONObject();put(timing,"trailer_event_number",e.optLong("event_number"));put(timing,"trailer_arrival_ns",e.optLong("monotonic_ns"));put(timing,"crc_accepted_ns",SystemClock.elapsedRealtimeNanos());put(timing,"envelope_number",d.envelopeNumber);diagnostic("ecg_crc_timing",timing);}durableEnvelope=d.envelopeNumber;durableDeviceSeconds=d.deviceSecondsRaw;accepted++;if(d.resyncResult.equals("RECOVERED")){recoveredEnvelopes++;recoveredSamples+=d.differences.length;}for(int i=0;i<d.differences.length;i++){JSONObject s=new JSONObject();put(s,"trigger_event_number",e.optLong("event_number"));put(s,"envelope_number",d.envelopeNumber);put(s,"sample_index_in_envelope",i);put(s,"word0_raw",d.word0[i]);put(s,"word1_raw",d.word1[i]);put(s,"difference_raw",d.differences[i]);put(s,"unit","counts");put(s,"assembly",d.resyncResult.equals("RECOVERED")?"RESYNC_RECOVERED":"NORMAL");put(s,"nominal_offset_ms",i*5);put(s,"time_basis","app-derived nominal interval; no claim of exact device sample time");put(s,"host_trailer_monotonic_ns",e.optLong("monotonic_ns"));samples.write(s.toString());samples.newLine();sampleCount++;}}
  else {rejected++;if("crc_mismatch".equals(d.status))crcErrors++;if("malformed".equals(d.status))malformedEnvelopes++;if(!expectedStop&&!d.duplicate)unresolvedGapEvents++;if(!d.duplicate&&!expectedStop){int expected=d.packetCount>0?d.packetCount:-1;int received=d.status.equals("incomplete")?observedSourceEvents:Math.max(0,observedSourceEvents-1);freshness.rejectedEcg(d.status,d.reason,expected,received,e.optLong("monotonic_ns"));}}
  listener.resultTimed(d,counters(),e.optLong("wall_ms"),e.optLong("monotonic_ns"));
 }
 private void history(JSONObject event,BufferedWriter out)throws Exception{
  byte[] value=Protocol.unhex(event.optString("value_hex"));
  if(value.length!=11){if(value.length<1||value.length>20||historyPackets.size()>=255){historyPackets.clear();historyRejected++;JSONObject bad=new JSONObject();put(bad,"status","malformed_fragment");put(bad,"trigger_event_number",event.optLong("event_number"));out.write(bad.toString());out.newLine();out.flush();return;}historyPackets.add(value);return;}
  JSONObject row=new JSONObject();put(row,"source","RECOVERED_FROM_CORE");put(row,"trigger_event_number",event.optLong("event_number"));put(row,"trailer_hex",Protocol.hex(value));int count=value[2]&255,last=value[3]&255,number=(value[4]&255)|((value[5]&255)<<8),type=value[10]&255;long seconds=(value[6]&255L)|((value[7]&255L)<<8)|((value[8]&255L)<<16)|((value[9]&255L)<<24);int expected=(value[0]&255)|((value[1]&255)<<8);put(row,"envelope_number",number);put(row,"device_seconds_raw",seconds);put(row,"type",type);put(row,"crc_expected",expected);
  boolean valid=count>0&&count==historyPackets.size()&&last>0&&last<=20&&number>0;byte[] padded=new byte[count*20];if(valid)for(int i=0;i<count;i++){byte[] b=historyPackets.get(i);int useful=i==count-1?last:20;if(b.length<useful){valid=false;break;}System.arraycopy(b,0,padded,i*20,useful);}
  if(valid){int computed=CoreDecoder.crc16(padded);put(row,"crc_computed",computed);put(row,"crc_coverage_policy","LEGACY_20_BYTE_ZERO_PADDED_UNCHANGED");int useful=(count-1)*20+last;int usefulCrc=CoreDecoder.crc16(Arrays.copyOf(padded,useful));put(row,"candidate_useful_crc",usefulCrc);put(row,"candidate_useful_crc_matches",usefulCrc==expected);put(row,"candidate_coverage_acceptance","DIAGNOSTIC_ONLY_NOT_ACCEPTED_OR_MERGED");put(row,"optional_parser_version",SensorDecoder.PARSER_VERSION);valid=computed==expected;}
  put(row,"crc_valid",valid);put(row,"merged_into_live_samples",false);
  if(valid){byte[] payload=Arrays.copyOf(padded,(count-1)*20+last);put(row,"payload_hex",Protocol.hex(payload));String key=number+":"+seconds+":"+type+":"+Protocol.hex(java.security.MessageDigest.getInstance("SHA-256").digest(payload));put(row,"dedupe_key",key);boolean duplicate=!historyKeys.add(key);if(historyKeys.size()>4096)historyKeys.remove(historyKeys.iterator().next());put(row,"duplicate_in_recent_history",duplicate);historyValid++;if(duplicate)historyDuplicates++;
   if(type==0&&payload.length%4==0&&!duplicate){JSONArray values=new JSONArray();for(int i=0;i<payload.length;i+=4){int a=(short)((payload[i]&255)|((payload[i+1]&255)<<8)),b=(short)((payload[i+2]&255)|((payload[i+3]&255)<<8));JSONObject s=new JSONObject();put(s,"word0_raw",a);put(s,"word1_raw",b);put(s,"difference_raw",b-a);values.put(s);}put(row,"samples",values);put(row,"units","counts");historyEcgSamples+=values.length();put(row,"status","CRC_VALID_ECG_REQUIRES_TIMELINE_RECONCILIATION");}else put(row,"status",duplicate?"DUPLICATE_HISTORY":"CRC_VALID_RAW_TYPE");
  }else{historyRejected++;put(row,"status","REJECTED_CRC_OR_FRAMING");}historyPackets.clear();out.write(row.toString());out.newLine();out.flush();listener.result(null,counters());
 }
 private void sensorBatch(SensorDecoder.Batch b)throws IOException{for(int i=0;i<b.observations.length();i++){sensorRows.write(b.observations.optJSONObject(i).toString());sensorRows.newLine();}try{listener.sensorObservations(b.observations);}catch(RuntimeException ignored){/* Optional projection cannot affect the raw journal. */}for(int i=0;i<b.envelopes.length();i++){sensorEnvelopeRows.write(b.envelopes.optJSONObject(i).toString());sensorEnvelopeRows.newLine();try{listener.sensorEnvelope(b.envelopes.optJSONObject(i));}catch(RuntimeException ignored){/* Optional learning cannot affect the raw/sensor journal. */}}}
 private void work(){
  JSONObject last=new JSONObject();long checkpointAt=SystemClock.elapsedRealtimeNanos();
  try(BufferedWriter raw=writer("events.jsonl");BufferedWriter envelopes=writer("envelopes.jsonl");BufferedWriter samples=writer("samples.qchunk");BufferedWriter historyOut=writer("history-envelopes.jsonl")){
   try{gapRows=new BufferedWriter(new FileWriter(new File(dir,"gap-ledger.jsonl")));gapLedger=new GapLedger(id,row->{gapRows.write(row.toString());gapRows.newLine();gapRows.flush();});}catch(Exception ledgerError){gapLedgerFailed=true;}
   try{sensorRows=writer("sensor-observations.jsonl");sensorEnvelopeRows=writer("sensor-envelopes.jsonl");ledgerStreams.remove("sensor-observations.jsonl");ledgerStreams.remove("sensor-envelopes.jsonl");}catch(Exception optionalFailure){disableSensorOutput(optionalFailure);}
    while(!closing||!queue.isEmpty()){
    if(SystemClock.elapsedRealtimeNanos()-checkpointAt>=5000000000L){checkpoint(raw,envelopes,samples,last);checkpointAt=SystemClock.elapsedRealtimeNanos();}
    JSONObject e=queue.poll(100,TimeUnit.MILLISECONDS);if(e==null)continue;queuedBytes.addAndGet(-eventCost(e));last=e;
    raw.write(e.toString());raw.newLine();raw.flush();
     ResearchLog optional=research;if(optional!=null)try{optional.offer(e);}catch(RuntimeException ignored){/* Optional research cannot terminate ECG. */} // durable-to-OS boundary before parser; not fsync per event
    if(!sensorOutputFailed)try{sensorBatch(sensorDecoder.feed(e));}catch(Exception optionalFailure){disableSensorOutput(optionalFailure);}
    if(SystemClock.elapsedRealtimeNanos()-sensorSnapshotAt>=1000000000L){try{listener.sensors(sensorDecoder.snapshot());}catch(RuntimeException ignored){/* Optional UI/derived observers cannot affect ECG. */}sensorSnapshotAt=SystemClock.elapsedRealtimeNanos();}
     String c=e.optString("connection_id"),type=e.optString("event_type");if(type.equals("sidecar_checkpoint")){JSONObject fields=e.getJSONObject("diagnostics");String sidecarName=fields.getString("name");if(sidecarName.equals("derived-metrics.json")){if(optionalDerivedOutputFailure.isEmpty())try{writeFile(SafeImport.sidecar(dir,sidecarName),fields.getString("value"));}catch(Exception optionalFailure){optionalDerivedOutputFailure=optionalFailure.toString();System.err.println("Optional derived metrics unavailable; ECG continues: "+optionalDerivedOutputFailure);}}else writeFile(SafeImport.sidecar(dir,sidecarName),fields.getString("value"));}
    if(!c.equals(lastConnection)){explicitStop=false;contactState=-1;}
    if((sessionStatus.equals("COMPLETED_MANUAL")||sessionStatus.equals("COMPLETED_QA")||mode.equals("offline_replay"))&&type.equals("application_disconnect")&&e.optJSONObject("diagnostics")!=null&&e.optJSONObject("diagnostics").optString("reason").equals("Application stop"))explicitStop=true;
    if(e.has("diagnostics"))bondDiagnosticEvents++;if(type.equals("initialization_start"))initializationAttempted=true;if(type.equals("error"))applicationError=e.optString("detail");
    if(!c.equals(lastConnection)||type.equals("disconnected")||type.equals("reconnect_boundary")){if(gapLedger!=null&&!gapLedgerFailed)try{gapLedger.boundary(e.optLong("wall_ms"),"CONNECTION_BOUNDARY");}catch(Exception ledgerError){gapLedgerFailed=true;}try{listener.connectionBoundary(e.optLong("wall_ms"),e.optLong("monotonic_ns"));}catch(RuntimeException ignored){/* Derived observers cannot alter the journal. */}handle(decoder.finish(),e,envelopes,samples);if(!historyPackets.isEmpty()){historyRejected++;historyPackets.clear();}decoder.reset();liveCounterEvidence.resetStream(c);listener.preview(new int[0],true,e.optLong("monotonic_ns"));lastConnection=c;}
    if(type.equals("notification")){notifications++;
     if(!c.isEmpty()&&Protocol.ACC.toString().equalsIgnoreCase(e.optString("uuid"))){
      String hex=e.optString("value_hex");long revision=liveCounterEvidence.revision();
      try{liveCounterEvidence.feed(hex.length()<=36?Protocol.unhex(hex):new byte[0]);}
      catch(IllegalArgumentException malformed){liveCounterEvidence.feed(new byte[0]);}
      if(revision!=liveCounterEvidence.revision())try{listener.countersVerified(liveCounterEvidence);}catch(RuntimeException observerFailure){/* Display observer is optional. */}
     }
     if(e.optString("uuid").equalsIgnoreCase(Protocol.OUTPUT.toString())){try{history(e,historyOut);}catch(Exception ex){historyPackets.clear();historyRejected++;JSONObject h=new JSONObject();put(h,"status","history_parser_error");put(h,"reason",ex.toString());put(h,"trigger_event_number",e.optLong("event_number"));historyOut.write(h.toString());historyOut.newLine();historyOut.flush();}}
     if(e.optString("uuid").equalsIgnoreCase(Protocol.INPUT.toString())){byte[] v=Protocol.unhex(e.optString("value_hex"));if(v.length>=2&&(v[0]&255)==10){int observedContact=(v[1]&255)==0?0:255;if(observedContact!=contactState)listener.contact(observedContact,e.optLong("monotonic_ns"),e.optLong("wall_ms"));contactState=observedContact;contactStatusEvents++;}}
if(notifications%200==0)listener.result(null,counters());if(e.optString("uuid").equalsIgnoreCase(Protocol.ECG.toString())){try{fragmentEvents.add(e.optLong("event_number"));byte[] value=Protocol.unhex(e.getString("value_hex"));int[] provisional=PreviewDecoder.decode(value);if(provisional.length>0)listener.previewTimed(provisional,false,e.optLong("monotonic_ns"),SystemClock.elapsedRealtimeNanos());CoreDecoder.Result decoded=decoder.feed(value);handle(decoded,e,envelopes,samples);if(decoded.accepted){checkpoint(raw,envelopes,samples,e);checkpointAt=SystemClock.elapsedRealtimeNanos();}else if(!decoded.status.equals("buffered")&&!decoded.status.equals("idle"))listener.preview(new int[0],true,e.optLong("monotonic_ns"));}catch(RuntimeException ex){decoder.reset();decoder.disallowStartupResync();fragmentEvents.clear();rejected++;unresolvedGapEvents++;JSONObject error=new JSONObject();put(error,"status","parser_exception");put(error,"trigger_event_number",e.optLong("event_number"));put(error,"reason",ex.toString());envelopes.write(error.toString());envelopes.newLine();listener.result(null,counters());}}}
   }
   if(!sensorOutputFailed)try{sensorBatch(sensorDecoder.finish());writeFile(new File(dir,"sensor-summary.json"),sensorDecoder.snapshot().toString(2));}catch(Exception optionalFailure){disableSensorOutput(optionalFailure);}
   try{listener.sensors(sensorDecoder.snapshot());}catch(RuntimeException ignored){/* Optional UI/derived observers cannot affect ECG. */}
   handle(decoder.finish(),last,envelopes,samples);samples.flush();sampleChunkWriter.finish();checkpoint(raw,envelopes,samples,last);closeSensorOutput();
  }catch(Exception e){fail("Journal/storage failure: "+e);closeSensorOutput();}
  try{if(gapRows!=null)try{gapRows.close();}catch(Exception ignored){}
   if(gapLedger!=null)try{JSONObject coverage=gapLedger.coverage(ledgerStartedWall,System.currentTimeMillis());put(coverage,"raw_source",mode.equals("device_history_gatt")?"CORE_ARCHIVE_RESPONSE_UNMERGED":mode.equals("real_device_gatt")?"LIVE":"REPLAY_OR_SYNTHETIC");put(coverage,"ledger_status",gapLedgerFailed?"INCOMPLETE":"COMPLETE");writeFile(new File(dir,"coverage.json"),coverage.toString(2));}catch(Exception ignored){gapLedgerFailed=true;}
   JSONObject summary=new JSONObject();put(summary,"gap_ledger_status",gapLedgerFailed?"INCOMPLETE":"COMPLETE");put(summary,"gap_ledger_count",gapLedger==null?0:gapLedger.gapCount());put(summary,"ended_wall_ms",System.currentTimeMillis());put(summary,"history_crc_valid",historyValid);put(summary,"history_decoded_samples_unmerged",historyEcgSamples);put(summary,"history_duplicates",historyDuplicates);put(summary,"history_rejected",historyRejected);put(summary,"history_incomplete_packets",historyPackets.size());put(summary,"history_merged_samples",0);put(summary,"session_id",id);put(summary,"source",mode);put(summary,"session_status",failed?"PARTIAL":sessionStatus.equals("ACTIVE")?"INTERRUPTED":sessionStatus);put(summary,"complete",!failed&&(sessionStatus.equals("COMPLETED_MANUAL")||sessionStatus.equals("COMPLETED_QA")||sessionStatus.equals("COMPLETED_HISTORY")||(!mode.equals("real_device_gatt")&&!mode.equals("device_history_gatt"))));put(summary,"journal_complete",!failed);put(summary,"optional_sensor_output_status",sensorOutputFailed?"FAILED_NONFATAL":"COMPLETE");put(summary,"optional_sensor_output_error",sensorOutputFailure);put(summary,"optional_sensor_ledger_scope","NOT_COVERED_BY_ECG_JOURNAL_LEDGER");put(summary,"optional_derived_metrics_error",optionalDerivedOutputFailure);put(summary,"optional_telemetry_events_dropped",optionalEventsDropped.get());put(summary,"initialization_attempted",initializationAttempted);put(summary,"application_error",applicationError);put(summary,"acquisition_outcome",sampleCount>0?"ECG_RECEIVED":!applicationError.isEmpty()?"FAILED_BEFORE_ECG":"NO_ECG_OBSERVED");put(summary,"diagnostic_events",bondDiagnosticEvents);put(summary,"smp_visibility","NOT_AVAILABLE_AT_APPLICATION_LAYER");put(summary,"original_metadata",provenance);put(summary,"failure",failure);put(summary,"notifications",notifications);put(summary,"accepted_envelopes",accepted);put(summary,"crc_failures",crcErrors);put(summary,"sequence_discontinuities",gaps);put(summary,"sequence_loss_assessment","UNRESOLVED: envelope counter changes are not a lost-sample count");put(summary,"partial_on_stop",partialOnStop);put(summary,"rejected_excluding_expected_stop",rejected-partialOnStop);put(summary,"duplicates",duplicates);put(summary,"rejected",rejected);put(summary,"samples",sampleCount);
   put(summary,"normally_completed_envelopes",accepted-recoveredEnvelopes);put(summary,"resynchronized_envelopes",recoveredEnvelopes);put(summary,"crc_valid_envelopes",accepted+duplicates);
   put(summary,"malformed_envelopes",malformedEnvelopes);put(summary,"unresolved_transport_gaps",unresolvedGapEvents);put(summary,"expected_stop_truncations",partialOnStop);
   put(summary,"normally_accepted_samples",sampleCount-recoveredSamples);put(summary,"resync_recovered_samples",recoveredSamples);put(summary,"supported_total_samples",sampleCount);
   put(summary,"proven_lost_samples",null);put(summary,"proven_loss","UNRESOLVED");put(summary,"unresolved_samples",null);
   put(summary,"nominal_sample_rate_hz",200);put(summary,"sample_storage_format","qcore-qchunk-v1");put(summary,"contact_state",contactState);put(summary,"contact_status_events",contactStatusEvents);writeFile(new File(dir,"summary.json"),summary.toString(2));
   if(provenance!=null){writeFile(new File(dir,"replay-provenance.json"),provenance.toString());JSONObject meta=new JSONObject(readText(new File(dir,"metadata.json")));put(meta,"original_metadata",provenance);put(meta,"synthetic",provenance.optBoolean("synthetic")||mode.startsWith("synthetic"));writeFile(new File(dir,"metadata.json"),meta.toString());}
   File zip=new File(dir,"qardiocore-lab-"+id+".zip"),temporaryZip=new File(zip.getPath()+".tmp");
   try{writeArchive(temporaryZip,false);}catch(OptionalArchiveReadFailure optionalFailure){
    disableSensorOutput(optionalFailure);put(summary,"optional_sensor_output_status","FAILED_NONFATAL");put(summary,"optional_sensor_output_error",sensorOutputFailure);put(summary,"optional_sensor_archive_status","UNREADABLE_SIDECARS_EXCLUDED_ORIGINALS_RETAINED");writeFile(new File(dir,"summary.json"),summary.toString(2));writeArchive(temporaryZip,true);
   }
   try(FileOutputStream sync=new FileOutputStream(temporaryZip,true)){sync.getFD().sync();}if(!temporaryZip.renameTo(zip))throw new IOException("Cannot finalize ZIP atomically");
   if(!InterruptedSessions.archiveHealthy(zip))throw new IOException("Finalized recording did not pass its integrity check");
   String compactStatus="";try{CanonicalSession.compactOwned(dir);}catch(Exception compactFailure){compactStatus=" | Storage cleanup pending; recording preserved";}
   if(research!=null)research.close();
   try{listener.finished(zip,counters()+compactStatus+" | Acquisition: "+(sampleCount>0?"ECG received":applicationError.isEmpty()?"no ECG":"failed: "+applicationError)+(failed?" | INCOMPLETE: "+failure:""));}finally{releaseWriterOwnership();}
  }catch(Exception ex){if(research!=null)research.close();try{listener.failed("Cannot finalize archive: "+ex);}finally{releaseWriterOwnership();}}
 }
 private static final class OptionalArchiveReadFailure extends IOException {OptionalArchiveReadFailure(String name,Exception cause){super("Cannot read optional sensor sidecar "+name+": "+cause,cause);}}
 private static boolean optionalArchiveFile(String name){return optionalSensorFile(name)||name.equals("sensor-summary.json");}
 private void writeArchive(File target,boolean omitOptional)throws IOException{
  try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(target))){z.setLevel(Deflater.BEST_SPEED);for(String name:new String[]{"metadata.json","events.jsonl","envelopes.jsonl","samples.qchunk","history-envelopes.jsonl","gap-ledger.jsonl","coverage.json","summary.json","replay-provenance.json","device-profile.json","service-state.json","checkpoint.json","derived-metrics.json","recovery-target.json","sensor-observations.jsonl","sensor-envelopes.jsonl","sensor-summary.json","journal-ledger.jsonl"}){
   File f=new File(dir,name);if(!f.exists()||(omitOptional&&optionalArchiveFile(name)))continue;boolean optional=optionalArchiveFile(name);InputStream in;
   try{in=new FileInputStream(f);}catch(IOException|RuntimeException ex){if(optional)throw new OptionalArchiveReadFailure(name,ex);throw ex;}
   IOException pending=null;
   try{z.putNextEntry(new ZipEntry(name));byte[] buffer=new byte[32768];while(true){int n;try{n=in.read(buffer);}catch(IOException|RuntimeException ex){if(optional)throw new OptionalArchiveReadFailure(name,ex);throw ex;}if(n<0)break;z.write(buffer,0,n);}z.closeEntry();}
   catch(IOException ex){pending=ex;throw ex;}
   finally{try{in.close();}catch(IOException ex){if(pending!=null)pending.addSuppressed(ex);else if(optional)throw new OptionalArchiveReadFailure(name,ex);else throw ex;}}
  }}
 }
 private static String readText(File f)throws IOException{try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){copy(in,out);return out.toString("UTF-8");}}
 private BufferedWriter writer(String n)throws IOException{FileOutputStream out=new FileOutputStream(new File(dir,n));streams.put(n,out);JournalLedger.Tracker tracked=new JournalLedger.Tracker(out);ledgerStreams.put(n,tracked);OutputStream payload=tracked;if(n.equals("samples.qchunk")){sampleChunkWriter=new SampleChunkWriter(tracked);payload=sampleChunkWriter;}BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(payload,"UTF-8"));journalWriters.put(n,writer);return writer;}
 private void checkpoint(BufferedWriter raw,BufferedWriter envelopes,BufferedWriter samples,JSONObject last)throws IOException{for(String name:new ArrayList<>(journalWriters.keySet())){BufferedWriter writer=journalWriters.get(name);if(writer==null)continue;try{writer.flush();}catch(IOException|RuntimeException ex){if(optionalSensorFile(name))disableSensorOutput(ex);else throw ex;}}for(String name:new ArrayList<>(streams.keySet())){FileOutputStream stream=streams.get(name);if(stream==null)continue;try{stream.getFD().sync();}catch(IOException|RuntimeException ex){if(optionalSensorFile(name))disableSensorOutput(ex);else throw ex;}}JournalLedger.commit(dir,ledgerStreams,++ledgerCheckpoint,last.optLong("event_number"));JSONObject o=new JSONObject();put(o,"journal_integrity_algorithm",JournalLedger.VERSION);put(o,"ledger_checkpoint_index",ledgerCheckpoint);put(o,"synced_monotonic_ns",SystemClock.elapsedRealtimeNanos());put(o,"session_status",sessionStatus);put(o,"last_durable_envelope",durableEnvelope);put(o,"last_durable_device_seconds",durableDeviceSeconds);put(o,"last_durable_event",last.optLong("event_number"));put(o,"samples",sampleCount);put(o,"wall_ms",System.currentTimeMillis());put(o,"connection_id",lastConnection);writeFile(new File(dir,"checkpoint.json"),o.toString());persistedBoundary=o.toString();listener.checkpoint(SystemClock.elapsedRealtimeNanos(),sampleCount);}
 public static void writeFile(File f,String s)throws IOException{File temp=new File(f.getPath()+".tmp");try(FileOutputStream out=new FileOutputStream(temp)){out.write(s.getBytes("UTF-8"));out.getFD().sync();}if(!temp.renameTo(f))throw new IOException("Atomic file replacement failed: "+f.getName());}
 public static void copy(InputStream in,OutputStream out)throws IOException{byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
}
