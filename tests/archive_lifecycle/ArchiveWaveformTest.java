import org.qardiocore.lab.ArchiveWaveform;
import java.io.*;
public final class ArchiveWaveformTest {
 static ArchiveWaveform.InputFactory input(String s){return ()->new ByteArrayInputStream(s.getBytes("UTF-8"));}
 public static void main(String[] args)throws Exception {
  String samples="{\"trigger_event_number\":1,\"sample_index_in_envelope\":0,\"difference_raw\":111,\"host_trailer_monotonic_ns\":0}\n"+
   "{\"trigger_event_number\":2,\"sample_index_in_envelope\":0,\"difference_raw\":-222,\"host_trailer_monotonic_ns\":9000000000}\n";
  String envelopes="{\"trigger_event_number\":1,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\"}\n"+
   "{\"trigger_event_number\":2,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\",\"sequence_gap\":true}\n";
  ArchiveWaveform.Window result=ArchiveWaveform.window(input(samples),input(envelopes),8,3,null);
  if(result.count!=1||result.value[0]!=-222||Math.abs(result.time[0]-9.0)>0.00001||result.flags[0]==0)throw new AssertionError("late sample/gap");
  boolean cancelled=false;try{ArchiveWaveform.window(input(samples),input(envelopes),0,10,new ArchiveWaveform.Progress(){public boolean cancelled(){return true;}public void update(long n){}});}catch(InterruptedIOException expected){cancelled=true;}
  if(!cancelled)throw new AssertionError("cancellation");
  boolean badRange=false;try{ArchiveWaveform.window(input(samples),input(envelopes),0,Double.NaN,null);}catch(IOException expected){badRange=true;}
  if(!badRange)throw new AssertionError("NaN range");
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  try(DataOutputStream out=new DataOutputStream(bytes)){
   out.writeDouble(0);out.writeInt(-65535);out.writeInt(2);
   out.writeDouble(.005);out.writeInt(65535);out.writeInt(4);
   out.writeDouble(.010);out.writeInt(-17);out.writeInt(5);
  }
  byte[] original=bytes.toByteArray(),unchanged=original.clone();
  ArchiveWaveform.Window recovered=ArchiveWaveform.recoveredWindow(()->new ByteArrayInputStream(original),original.length,.005,.005,null);
  if(recovered.count!=2||recovered.value[0]!=65535||recovered.value[1]!=-17||recovered.flags[0]!=4||recovered.flags[1]!=5||recovered.time[1]!=.010)throw new AssertionError("recovered timing/value/provenance/gap");
  if(!java.util.Arrays.equals(original,unchanged))throw new AssertionError("raw index mutated");
  expectFailure(()->ArchiveWaveform.recoveredWindow(()->new ByteArrayInputStream(original),original.length-1,0,1,null));
  expectFailure(()->ArchiveWaveform.recoveredWindow(()->new ByteArrayInputStream(java.util.Arrays.copyOf(original,original.length-1)),original.length,0,1,null));
  expectFailure(()->ArchiveWaveform.recoveredWindow(()->new ByteArrayInputStream(original),original.length,0,1,new ArchiveWaveform.Progress(){public boolean cancelled(){return true;}public void update(long n){}}));
  for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1,0}){
   ByteArrayOutputStream bad=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(bad)){out.write(original,0,16);out.writeDouble(invalid);out.writeInt(1);out.writeInt(0);}
   expectFailure(()->ArchiveWaveform.recoveredWindow(()->new ByteArrayInputStream(bad.toByteArray()),32,0,1,null));
  }
  ArchiveWaveform.Window empty=ArchiveWaveform.recoveredWindow(()->new ByteArrayInputStream(original),original.length,10,1,null);
  if(empty.count!=0)throw new AssertionError("missing interval manufactured samples");
  System.out.println("ARCHIVE_WAVEFORM_PASS: late sample retains value, wall gap and break; cancellation stops scan");
  System.out.println("RECOVERED_ARCHIVE_WINDOW_PASS: exact values/times/flags, bounded selection, empty interval, malformed/truncated/cancel rejection; source unchanged");
 }
 interface Checked {void run()throws Exception;}
 static void expectFailure(Checked action)throws Exception{try{action.run();}catch(IOException expected){return;}throw new AssertionError("Invalid recovered timeline accepted");}
}

