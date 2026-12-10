import java.io.*;import java.nio.file.*;import java.util.*;import org.qardiocore.lab.*;
public class ChunkPortableTest {
 static class Source implements PortableArchiveReader.SeekableSource{RandomAccessFile f;Source(File p)throws Exception{f=new RandomAccessFile(p,"r");}public long size()throws IOException{return f.length();}public int readAt(long p,byte[] b,int o,int n)throws IOException{f.seek(p);return f.read(b,o,n);}public void close()throws IOException{f.close();}}
 static PortableArchiveWriter.Member m(String name,byte[] b){return new PortableArchiveWriter.Member(name,b.length,1000,()->new ByteArrayInputStream(b));}
 public static void main(String[] args)throws Exception{
  String id="11111111-1111-1111-1111-111111111111";
  String rows="{\"trigger_event_number\":1,\"sample_index_in_envelope\":0,\"difference_raw\":111,\"word0_raw\":0,\"word1_raw\":111,\"host_trailer_monotonic_ns\":1000000000}\n"+"{\"trigger_event_number\":2,\"sample_index_in_envelope\":0,\"difference_raw\":-222,\"word0_raw\":0,\"word1_raw\":-222,\"host_trailer_monotonic_ns\":10000000000}\n";
  String env="{\"trigger_event_number\":1,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\"}\n"+"{\"trigger_event_number\":2,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\",\"sequence_gap\":true}\n";
  ByteArrayOutputStream o=new ByteArrayOutputStream();try(SampleChunkWriter w=new SampleChunkWriter(o)){w.write(rows.getBytes("UTF-8"));}byte[] chunk=o.toByteArray();
  String meta="{\"schema_version\":1,\"app_id\":\"org.qardiocore.lab\",\"app_version\":\"0.001-alpha\",\"session_id\":\""+id+"\",\"source\":\"synthetic\"}";
  List<PortableArchiveWriter.Member> members=Arrays.asList(m("metadata.json",meta.getBytes("UTF-8")),m("events.jsonl",new byte[0]),m("envelopes.jsonl",env.getBytes("UTF-8")),m("samples.qchunk",chunk),m("summary.json","{\"samples\":2,\"complete\":true}".getBytes("UTF-8")));
  File zip=new File(args[0]);try(OutputStream out=new FileOutputStream(zip)){PortableArchiveWriter.write(out,Collections.singletonList(new PortableArchiveWriter.Recording(id,"QARDIOCORE","SYNTHETIC",1000,2000,true,false,members)),null);}
  File home=Files.createTempDirectory("portable-synthetic-").toFile(),files=new File(home,"files"),cache=new File(home,"cache");files.mkdirs();cache.mkdirs();
  try(PortableArchiveReader reader=PortableArchiveReader.open(new Source(zip))){if(!reader.verify(null).valid)throw new AssertionError("verify failed");ArchiveWaveform.Window v=ArchiveWaveform.window(()->reader.openEntry("recordings/"+id+"/samples.qchunk"),()->reader.openEntry("recordings/"+id+"/envelopes.jsonl"),8,3,null,true);if(v.count!=1||v.value[0]!=-222||v.flags[0]==0)throw new AssertionError("archive waveform");ArchiveImport.Result first=ArchiveImport.importSelected(files,cache,reader,id,null),second=ArchiveImport.importSelected(files,cache,reader,id,null);if(!first.imported||second.imported)throw new AssertionError("dedupe failed");}
  System.out.println("PORTABLE_QCHUNK_PASS verified ZIP, waveform gap, import and repeated dedupe; synthetic fixture="+zip);
 }
}
