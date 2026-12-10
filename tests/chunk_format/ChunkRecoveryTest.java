import java.io.*;import java.nio.file.*;import java.util.zip.*;import org.qardiocore.lab.*;
public class ChunkRecoveryTest {
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("chunk-recovery-").toFile(),d=new File(root,"sessions/11111111-1111-1111-1111-111111111111");d.mkdirs();
  Files.write(new File(d,"metadata.json").toPath(),"{\"app_id\":\"org.qardiocore.lab\",\"source\":\"synthetic\"}".getBytes("UTF-8"));
  Files.write(new File(d,"events.jsonl").toPath(),new byte[0]);Files.write(new File(d,"envelopes.jsonl").toPath(),new byte[0]);
  String row="{\"difference_raw\":3,\"word0_raw\":2,\"word1_raw\":5,\"trigger_event_number\":1,\"sample_index_in_envelope\":0,\"envelope_number\":1}\n";
  File original=new File(d,"samples.qchunk.interrupted-original");try(SampleChunkWriter w=new SampleChunkWriter(new FileOutputStream(original))){w.write(row.getBytes("UTF-8"));}
  Files.write(new File(d,"samples.jsonl").toPath(),"partial previous recovery".getBytes("UTF-8"));
  if(InterruptedSessions.recover(root)!=1)throw new AssertionError("recovery count");if(!new String(Files.readAllBytes(new File(d,"samples.jsonl").toPath()),"UTF-8").equals(row))throw new AssertionError("resumed samples differ");if(!original.isFile())throw new AssertionError("original lost");
  if(InterruptedSessions.recover(root)!=0)throw new AssertionError("recovery not idempotent");System.out.println("CHUNK_RECOVERY_PASS resumed after rename, exact row, original preserved, repeat no-op");
 }
}
