package org.qardiocore.lab;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Compare the same samples at different viewport origins, including a gap and a large raw step. */
public final class SavedViewportTest {
 public static void main(String[] args)throws Exception{
  int[] raw=new int[5000], flags=new int[raw.length];
  StringBuilder samples=new StringBuilder(), envelopes=new StringBuilder();
  File file=File.createTempFile("viewport-",".index");
  try{
   try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))){
    for(int i=0;i<raw.length;i++){
     raw[i]=(int)(13000*Math.sin(i*.017))+(i%83<5?6000:0)+(i>=3650?20000:0);
     flags[i]=i==3200?RecordingStore.UNRESOLVED:0;
     out.writeDouble(i*.005);out.writeInt(raw[i]);out.writeInt(flags[i]);
     samples.append("{\"trigger_event_number\":").append(i+1).append(",\"sample_index_in_envelope\":0,\"difference_raw\":").append(raw[i]).append(",\"host_trailer_monotonic_ns\":").append(i*5000000L).append("}\n");
     envelopes.append("{\"trigger_event_number\":").append(i+1).append(",\"connection_id\":\"a\",\"payload_hex\":\"0000\",\"accepted\":true,\"sequence_gap\":").append(flags[i]!=0).append("}\n");
    }
   }
   byte[] indexBytes=Files.readAllBytes(file.toPath());
   RecordingStore.Index index=new RecordingStore.Index();index.file=file;index.count=raw.length;
   float[] expected=new DisplayPipeline().process(raw,flags,false);
   for(int first:new int[]{0,50,2800,2850,3199,3200,3201,3649,3699}){
    double start=first*.005;
    RecordingStore.Window saved=RecordingStore.displayWindow(index,start,1.5);
    check(saved.value,saved.flags,saved.time,saved.value.length,saved.precedingBaseline,expected,raw);
    ArchiveWaveform.Window archive=ArchiveWaveform.window(()->stream(samples),()->stream(envelopes),start,1.5,null);
    check(archive.value,archive.flags,archive.time,archive.count,archive.precedingBaseline,expected,raw);
    ArchiveWaveform.Window recovered=ArchiveWaveform.recoveredWindow(()->new ByteArrayInputStream(indexBytes),indexBytes.length,start,1.5,null);
    check(recovered.value,recovered.flags,recovered.time,recovered.count,recovered.precedingBaseline,expected,raw);
   }
   if(!Arrays.equals(indexBytes,Files.readAllBytes(file.toPath())))throw new AssertionError("index modified");
   System.out.println("PASS saved detail, ZIP and recovery ZIP: 9 viewport origins each, continuous reference within .001 count, exact raw values, true boundary reset, index unchanged");
  }finally{Files.deleteIfExists(file.toPath());}
 }
 private static InputStream stream(StringBuilder rows){return new ByteArrayInputStream(rows.toString().getBytes(StandardCharsets.UTF_8));}
 private static void check(int[] values,int[] flags,double[] times,int count,double seed,float[] expected,int[] raw){
  if(count<299)throw new AssertionError("missing window");
  float[] display=new DisplayPipeline(seed).process(Arrays.copyOf(values,count),flags,false);
  for(int i=0;i<count;i++){
   int pos=(int)Math.round(times[i]*200);
   if(values[i]!=raw[pos]||Math.abs(display[i]-expected[pos])>.001)throw new AssertionError("viewport sample "+pos+" display="+display[i]+" expected="+expected[pos]);
  }
 }
}
