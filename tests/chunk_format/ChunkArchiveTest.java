import java.io.*;import java.util.*;import org.qardiocore.lab.*;
public class ChunkArchiveTest {
 public static void main(String[] args)throws Exception {
  String s="{\"trigger_event_number\":1,\"sample_index_in_envelope\":0,\"difference_raw\":111,\"host_trailer_monotonic_ns\":0}\n"+"{\"trigger_event_number\":2,\"sample_index_in_envelope\":0,\"difference_raw\":-222,\"host_trailer_monotonic_ns\":9000000000}\n";
  String e="{\"trigger_event_number\":1,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\"}\n"+"{\"trigger_event_number\":2,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\",\"sequence_gap\":true}\n";
  ByteArrayOutputStream o=new ByteArrayOutputStream();SampleChunkWriter w=new SampleChunkWriter(o);w.write(s.getBytes("UTF-8"));w.close();byte[] chunk=o.toByteArray();
  ArchiveWaveform.Window a=ArchiveWaveform.window(()->new ByteArrayInputStream(chunk),()->new ByteArrayInputStream(e.getBytes("UTF-8")),8,3,null,true);
  if(a.count!=1||a.value[0]!=-222||Math.abs(a.time[0]-9)>1e-6||a.flags[0]==0)throw new AssertionError("chunk waveform/gap mismatch");
  try { SampleChunkWriter bad=new SampleChunkWriter(new OutputStream(){int n;public void write(int b)throws IOException{if(++n>20)throw new IOException("simulated full disk");}});bad.write(s.getBytes("UTF-8"));bad.flush();throw new AssertionError("disk failure ignored"); }catch(IOException expected){}
  System.out.println("CHUNK_WAVEFORM_PASS exact value/time/gap; simulated write failure propagated");
 }
}
