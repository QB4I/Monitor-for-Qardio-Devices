package org.qardiocore.lab;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Only CRC-valid ACC on the same connection can explain a skipped ECG counter. */
public final class ArchiveCounterContinuityTest {
 private static ByteArrayInputStream stream(CharSequence s){
  return new ByteArrayInputStream(s.toString().getBytes(StandardCharsets.UTF_8));
 }
 private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
 private static String event(String connection,byte[] data)throws Exception{
  return new JSONObject().put("connection_id",connection).put("uuid",Protocol.ACC.toString())
   .put("event_type","notification").put("value_hex",Protocol.hex(data)).toString()+"\n";
 }
 static CounterEvidence counters(String connection,boolean corrupt)throws Exception{
  byte[] part=new byte[18];
  int crc=CoreDecoder.crc16(part)^(corrupt?1:0);
  byte[] trailer={(byte)crc,(byte)(crc>>>8),1,18,1,0,101,0,0,0,(byte)128};
  String rows=(event(connection,part)+event(connection,trailer)).replace(Protocol.ACC.toString(),Protocol.ACC.toString().toUpperCase(java.util.Locale.ROOT));
  return ArchiveWaveform.readCounters(()->stream(rows),null);
 }
 private static int secondFlags(CounterEvidence evidence,boolean rejected,String secondConn)throws Exception{
  StringBuilder e=new StringBuilder(),s=new StringBuilder();
  for(int i=0;i<2;i++){
   if(i==1&&rejected)e.append(new JSONObject().put("trigger_event_number",2).put("accepted",false)).append('\n');
   e.append(new JSONObject().put("trigger_event_number",1+2*i).put("accepted",true)
    .put("envelope_number",i==0?65535:2).put("device_seconds_raw",100+i)
    .put("sequence_gap",i>0).put("connection_id",i==0?"a":secondConn).put("payload_hex","00000000")).append('\n');
   s.append(new JSONObject().put("trigger_event_number",1+2*i).put("sample_index_in_envelope",0)
    .put("difference_raw",0).put("host_trailer_monotonic_ns",1000000000L+i*100000000L)).append('\n');
  }
  ArchiveWaveform.Window w=ArchiveWaveform.window(()->stream(s),()->stream(e),0,1,null,false,()->evidence);
  check(w.count==2,"both samples");
  if(w.flags[1]==RecordingStore.COUNTER_INTERLEAVE)check(w.time[1]==.005,"proven continuity retains sample time");
  else check(w.time[1]==.1,"unresolved boundary uses host timing");
  return w.flags[1];
 }

 private static byte[] storedZip(String rows)throws Exception{
  byte[] data=rows.getBytes(StandardCharsets.UTF_8);java.util.zip.CRC32 crc=new java.util.zip.CRC32();crc.update(data);
  java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
  try(java.util.zip.ZipOutputStream z=new java.util.zip.ZipOutputStream(bytes)){
   java.util.zip.ZipEntry entry=new java.util.zip.ZipEntry("events.jsonl");entry.setMethod(java.util.zip.ZipEntry.STORED);entry.setSize(data.length);entry.setCompressedSize(data.length);entry.setCrc(crc.getValue());entry.setTime(0);
   z.putNextEntry(entry);z.write(data);z.closeEntry();
  }
  return bytes.toByteArray();
 }
 private static PortableArchiveReader openZip(java.nio.file.Path file)throws Exception{
  java.io.RandomAccessFile f=new java.io.RandomAccessFile(file.toFile(),"r");
  return PortableArchiveReader.open(new PortableArchiveReader.SeekableSource(){
   public long size()throws java.io.IOException{return f.length();}
   public int readAt(long pos,byte[] b,int off,int len)throws java.io.IOException{f.seek(pos);return f.read(b,off,len);}
   public void close()throws java.io.IOException{f.close();}
  });
 }
 public static void main(String[] args)throws Exception{
  CounterEvidence valid=counters("a",false);
  check(secondFlags(valid,false,"a")==RecordingStore.COUNTER_INTERLEAVE,"verified shared counter with wrap");
  check((secondFlags(valid,true,"a")&RecordingStore.UNRESOLVED)!=0,"intervening rejected ECG retained");
  check((secondFlags(valid,false,"b")&(RecordingStore.UNRESOLVED|RecordingStore.CONNECTION_INTERRUPTION))==(RecordingStore.UNRESOLVED|RecordingStore.CONNECTION_INTERRUPTION),"reconnect retained");
  check(secondFlags(counters("b",false),false,"a")==RecordingStore.UNRESOLVED,"unrelated connection");
  check(secondFlags(counters("a",true),false,"a")==RecordingStore.UNRESOLVED,"bad CRC");
  byte[] part=new byte[18];int crc=CoreDecoder.crc16(part);
  byte[] good={(byte)crc,(byte)(crc>>>8),1,18,1,0,101,0,0,0,(byte)128};byte[] bad=good.clone();bad[0]^=1;
  String goodRows=event("a",part)+event("a",good),badRows=event("a",part)+event("a",bad);
  check(goodRows.length()==badRows.length(),"fixture size");
  java.nio.file.Path file=java.nio.file.Files.createTempFile("counter-mutation-", ".jsonl");
  java.nio.file.Files.write(file,goodRows.getBytes(StandardCharsets.UTF_8));long modified=file.toFile().lastModified();
  CounterEvidence first=ArchiveWaveform.readCounters(()->java.nio.file.Files.newInputStream(file),null);
  check(secondFlags(first,false,"a")==RecordingStore.COUNTER_INTERLEAVE,"initial proof");
  java.nio.file.Files.write(file,badRows.getBytes(StandardCharsets.UTF_8));check(file.toFile().setLastModified(modified),"mtime restored");
  CounterEvidence changed=ArchiveWaveform.readCounters(()->java.nio.file.Files.newInputStream(file),null);
  check(secondFlags(changed,false,"a")==RecordingStore.UNRESOLVED,"same-size same-mtime mutation must not reuse proof");
  java.nio.file.Files.delete(file);
  java.nio.file.Path zip=java.nio.file.Files.createTempFile("counter-mutation-", ".zip");
  byte[] firstZip=storedZip(goodRows),secondZip=storedZip(badRows);
  check(firstZip.length==secondZip.length,"equal-sized ZIP fixtures");
  java.nio.file.Files.write(zip,firstZip);long zipTime=zip.toFile().lastModified();
  try(PortableArchiveReader reader=openZip(zip)){check(secondFlags(ArchiveWaveform.currentCounters(reader,"events.jsonl",null),false,"a")==RecordingStore.COUNTER_INTERLEAVE,"first viewer request");}
  java.nio.file.Files.write(zip,secondZip);check(zip.toFile().setLastModified(zipTime),"restore ZIP mtime");
  try(PortableArchiveReader reader=openZip(zip)){check(secondFlags(ArchiveWaveform.currentCounters(reader,"events.jsonl",null),false,"a")==RecordingStore.UNRESOLVED,"second viewer request uses current ZIP bytes");}
  java.nio.file.Files.delete(zip);
  check(!valid.accountsFor("a",65535,3,100,101),"one proof cannot fill two counters");
  check(!valid.accountsFor("a",65535,2,500,501),"different device seconds");
  System.out.println("PASS archive shared counters, CRC, wrap, missing proof, reject, reconnect, timestamp");
 }
}
