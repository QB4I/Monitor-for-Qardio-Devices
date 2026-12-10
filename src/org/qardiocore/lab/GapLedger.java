package org.qardiocore.lab;
import org.json.JSONObject;
/** Incremental evidence ledger; counters are never converted to a fabricated sample count. */
public final class GapLedger {
 public interface Sink { void append(JSONObject row) throws Exception; }
 private final String session; private final Sink sink;
 private long sequence, open, before=-1, lastWall, firstWall, accepted,trigger=-1,lastTrigger=-1,arrivalNs,lastArrivalNs;
 public void arrival(long value){arrivalNs=value;}
 public void trigger(long value){trigger=value;}
 private String cause="";
 public GapLedger(String session,Sink sink){this.session=session;this.sink=sink;}
 public void boundary(long wall,String reason)throws Exception {
  if(accepted==0)return;
  if(open==0){open=++sequence;cause=reason;emit(wall,null,-1,"DETECTED");}
 }
 public void envelope(long wall,int counter,int expected,boolean valid,boolean duplicate,boolean discontinuity,int samples,boolean expectedStop)throws Exception {
  if(duplicate||expectedStop)return;
  if(valid&&lastArrivalNs>0&&arrivalNs>lastArrivalNs&&arrivalNs-lastArrivalNs>Math.max(10000000000L,samples*5000000L+5000000000L))boundary(wall,"STREAM_SILENCE_OR_HOST_DELIVERY_DELAY");
  if(!valid&&accepted==0&&open==0){open=++sequence;cause="INITIAL_DECODER_REJECTION";emit(wall,null,-1,"DETECTED");}
  if(!valid||discontinuity)boundary(wall,valid?"COUNTER_DISCONTINUITY_UNRESOLVED":"DECODER_REJECTED");
  if(valid){if(firstWall==0)firstWall=wall;if(open!=0){emit(lastWall,wall,counter,"RECOVERY_PENDING");open=0;}accepted+=samples;before=counter;lastWall=wall;lastTrigger=trigger;lastArrivalNs=arrivalNs;}
 }
 private void emit(long start,Long end,long after,String status)throws Exception {
  JSONObject o=new JSONObject();o.put("gap_id",session+"-gap-"+open);o.put("session_id",session);
  o.put("start_time",lastWall>0?lastWall:start);o.put("end_time",end==null?JSONObject.NULL:end);
  o.put("time_basis","HOST_ARRIVAL_BRACKET_NOT_EXACT_MISSING_DURATION");
  o.put("expected_counter_range",before>=0&&after>before+1?new JSONObject().put("first",before+1).put("last",after-1):JSONObject.NULL);
  o.put("observed_trigger_before",lastTrigger<0?JSONObject.NULL:lastTrigger);o.put("observed_trigger_after",end==null||trigger<0?JSONObject.NULL:trigger);
  o.put("observed_counter_before",before<0?JSONObject.NULL:before);o.put("observed_counter_after",after<0?JSONObject.NULL:after);
  o.put("cause_if_known",cause);o.put("recovery_status",status);o.put("recovered_sample_count",0);o.put("missing_samples",JSONObject.NULL);sink.append(o);
 }
 public JSONObject coverage(long started,long ended)throws Exception {
  return new JSONObject().put("schema_version",1).put("session_id",session).put("session_span_ms",Math.max(0,ended-started))
   .put("ecg_accepted_samples",accepted).put("ecg_accepted_nominal_ms",accepted*5).put("nominal_sample_rate_hz",200)
   .put("recovered_from_device_samples",0).put("unresolved_gap_count",sequence).put("unresolved_gap_duration_ms",sequence==0?0:JSONObject.NULL)
   .put("coverage_status",sequence==0?"NO_DETECTED_DISCONTINUITY_NOT_PROOF_OF_COMPLETE_COVERAGE":"INCOMPLETE_OR_UNCERTAIN")
   .put("concurrent_recovery_supported","UNVERIFIED").put("raw_source","LIVE");
 }
 public long gapCount(){return sequence;}
}
