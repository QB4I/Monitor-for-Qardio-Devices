package org.qardiocore.lab;
import java.io.*;import java.nio.charset.StandardCharsets;
/** Streaming export of a viewer index. Times are viewer coordinates, not device-clock timestamps. */
public final class RecordingCsv {
 public interface Cancel { boolean cancelled(); }
 private static String quote(String s){return "\""+(s==null?"":s.replace("\"","\"\""))+"\"";}
 public static void write(File file,long count,String id,String serial,long startedMs,boolean recovered,OutputStream destination,Cancel cancel)throws IOException{
  if(count<0||count>Long.MAX_VALUE/16||file.length()!=count*16)throw new IOException("Recording index changed or is incomplete");
  try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file),65536));Writer out=new BufferedWriter(new OutputStreamWriter(destination,StandardCharsets.UTF_8),65536)){
   out.write("recording_id,device_serial,recording_started_wall_ms,sample_index,relative_time_ms,ecg_raw_value,sample_validity,boundary_flags,source_provenance,time_basis,unit\n");
   String identity=quote(id)+","+quote(serial)+","+startedMs,provenance=recovered?"UNKNOWN_MIXED":"UNKNOWN",basis=recovered?"recovery_sample_position_projection":"host_arrival_and_nominal_offsets";
   for(long i=0;i<count;i++){if(cancel.cancelled()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("CSV export cancelled");double t=in.readDouble();int value=in.readInt(),flags=in.readInt();if(Double.isNaN(t)||Double.isInfinite(t)||t<0)throw new IOException("Invalid index time");out.write(identity+","+i+","+Double.toString(t*1000.0)+","+value+",recorded,"+flags+","+provenance+","+basis+",uncalibrated_difference_counts\n");}
   out.flush();
  }
 }
 private RecordingCsv(){}
}
