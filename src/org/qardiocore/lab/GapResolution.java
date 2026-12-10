package org.qardiocore.lab;
import java.io.*;import java.nio.charset.StandardCharsets;import org.json.*;
/** Linear, bounded-memory conservative projection of closed gaps and a reconciled timeline. */
public final class GapResolution {
 public interface Sink {void append(JSONObject row)throws Exception;}
 private static final int MAX_LINE=1024*1024;
 private static String line(Reader in)throws IOException{StringBuilder b=new StringBuilder();int c;while((c=in.read())!=-1){if(c==10)return b.toString();if(b.length()>=MAX_LINE)throw new IOException("Oversized JSONL row");b.append((char)c);}return b.length()==0?null:b.toString();}
 private static BufferedReader reader(File f)throws IOException{return new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8));}
 private static long point(JSONObject row){long n=row.optLong("live_trigger_event_number",-1);if(n>0)return n;n=row.optLong("right_live_anchor_event",-1);return n>0?n:row.optLong("failed_live_event",-1);}
 private static boolean validTimeline(File timeline)throws Exception{long prior=0;try(BufferedReader in=reader(timeline)){String s;while((s=line(in))!=null){long n=point(new JSONObject(s));if(n<=0||n<prior)return false;prior=n;}}return true;}
 private static boolean validOrder(File ledger)throws Exception{long prior=0;try(BufferedReader in=reader(ledger)){String s;while((s=line(in))!=null){JSONObject g=new JSONObject(s);if(!"RECOVERY_PENDING".equals(g.optString("recovery_status")))continue;long left=g.optLong("observed_trigger_before",-1),right=g.optLong("observed_trigger_after",-1);if(left<=0||right<=left)continue;if(left<prior)return false;prior=right;}}return true;}
 private static JSONObject next(Reader in)throws Exception{String s=line(in);return s==null?null:new JSONObject(s);}
 /** Input ledger must close each gap once; output never claims completeness or a gap duration. */
 public static void resolve(File ledger,File timeline,Sink sink)throws Exception{
  boolean ordered=validTimeline(timeline)&&validOrder(ledger);
  try(BufferedReader in=reader(ledger);BufferedReader t=reader(timeline)){JSONObject row=ordered?next(t):null;String text;while((text=line(in))!=null){JSONObject gap=new JSONObject(text);if(!"RECOVERY_PENDING".equals(gap.optString("recovery_status")))continue;long left=gap.optLong("observed_trigger_before",-1),right=gap.optLong("observed_trigger_after",-1);boolean proven=false;long recovered=0;if(ordered&&left>0&&right>left){while(row!=null&&point(row)<=right){long at=point(row);if(at>=left&&"RECOVERED_FROM_CORE".equals(row.optString("provenance"))&&row.optLong("samples",0)>0){long trigger=row.optLong("live_trigger_event_number",-1);boolean matches=trigger>left&&trigger<right;if(!matches&&"ORDERED_PARTIAL_LIVE_WITNESS".equals(row.optString("recovery_evidence")))matches=row.optLong("left_live_anchor_event",-1)==left&&row.optLong("failed_live_event",-1)>left&&row.optLong("failed_live_event",-1)<=right;if(matches){proven=true;recovered+=row.optLong("samples");}else if("EXACT_TWO_SIDED_LIVE_HISTORY_WITNESSES".equals(row.optString("recovery_evidence"))&&row.optLong("left_live_anchor_event",-1)==left&&row.optLong("right_live_anchor_event",-1)==right){proven=true;recovered+=row.optLong("samples");}}row=next(t);}}sink.append(new JSONObject().put("gap_id",gap.getString("gap_id")).put("session_id",gap.getString("session_id")).put("recovered_sample_count",recovered).put("recovery_status",proven?"PARTIALLY_RECOVERED":"UNKNOWN").put("resolution",proven?"PARTIALLY_RECOVERED":"UNKNOWN").put("gap_duration_ms",JSONObject.NULL).put("missing_samples",JSONObject.NULL));}}
 }
 private GapResolution(){}
}
