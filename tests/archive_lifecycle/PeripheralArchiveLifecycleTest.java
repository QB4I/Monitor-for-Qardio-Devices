package org.qardiocore.lab;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Synthetic real-filesystem lifecycle tests, never run against owner recordings. */
public final class PeripheralArchiveLifecycleTest {
 static int assertions;
 static void require(boolean value,String why){assertions++;if(!value)throw new AssertionError(why);}
 static void write(File file,String value)throws Exception{file.getParentFile().mkdirs();try(FileOutputStream out=new FileOutputStream(file)){out.write(value.getBytes("UTF-8"));}}
 static File session(File files,String id,boolean ended)throws Exception{
  File dir=new File(files,"arm_sessions/"+id);dir.mkdirs();
  JSONObject meta=new JSONObject().put("session_id",id).put("family","ARM2").put("serial","00123456").put("started_ms",1000).put("completed",true);
  if(ended)meta.put("ended_ms",2000);
  write(new File(dir,"metadata.json"),meta.toString());write(new File(dir,"events.jsonl"),"{\"raw\":\"0011\"}\n");write(new File(dir,"measurements.jsonl"),"{\"systolic\":123,\"diastolic\":78,\"unknown\":17}\n");return dir;
 }
 static final class Source implements PortableArchiveReader.SeekableSource{
  final RandomAccessFile file;Source(File f)throws Exception{file=new RandomAccessFile(f,"r");}
  public long size()throws IOException{return file.length();}
  public int readAt(long position,byte[] b,int off,int len)throws IOException{file.seek(position);return file.read(b,off,len);}
  public void close()throws IOException{file.close();}
 }
 static PortableArchiveReader.Verification export(ArchiveSnapshot snapshot,File zip)throws Exception{
  try(OutputStream out=new FileOutputStream(zip)){PortableArchiveWriter.write(out,Collections.singletonList(snapshot.recording()),null);}
  try(PortableArchiveReader reader=PortableArchiveReader.open(new Source(zip))){return reader.verify(null);}
 }
 interface Action{void run()throws Exception;}
 static void fails(Action action)throws Exception{boolean failed=false;try{action.run();}catch(IOException expected){failed=true;}require(failed,"operation must fail closed");}
 public static void main(String[] args)throws Exception{
  Path base=ArchiveTestSupport.requireMarkedRoot(args[0]);
  File home=Files.createTempDirectory(base,"peripheral-synthetic-").toFile(),files=new File(home,"files"),cache=new File(home,"cache");files.mkdirs();cache.mkdirs();
  session(files,"active",false);fails(()->ArchiveSnapshot.captureDevice(files,cache,"arm_active",null));
  File original=session(files,"one",true);
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureDevice(files,cache,"arm_one",null)){
   require(snapshot.recording().id.equals("arm_one"),"device selection identity");
   File zip=new File(home,"one.zip");PortableArchiveReader.Verification verified=export(snapshot,zip);
   require("00123456".equals(verified.manifest.recordings.get(0).deviceIdentity),"serial leading zeros");
   fails(()->ArchivePruner.prune(snapshot,verified,v->{throw new IOException("catalog unavailable");},null));
   require(new File(original,"events.jsonl").exists(),"catalog failure preserves original");
   final boolean[] catalog={false};ArchivePruner.Result moved=ArchivePruner.prune(snapshot,verified,v->{catalog[0]=true;},null);
   require(catalog[0]&&moved.complete&&moved.bytesRemoved>0,"verified move complete");require(!original.exists(),"all selected device files removed");
   require(zip.isFile(),"external archive retained");
  }
  File changing=session(files,"changed",true);
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureDevice(files,cache,"arm_changed",null)){
   PortableArchiveReader.Verification v=export(snapshot,new File(home,"changed.zip"));write(new File(changing,"events.jsonl"),"changed after export");
   fails(()->ArchivePruner.prune(snapshot,v,x->{throw new AssertionError("must not commit altered source");},null));
   require(new File(changing,"events.jsonl").exists(),"mutated source preserved");
  }
  ConsumerMeasurementStore store=new ConsumerMeasurementStore(files);
  JSONObject fact=new JSONObject().put("kind","TEMPERATURE").put("device_identity","TD1261:001").put("source_event_id","measurement-1").put("source_session","orphan").put("source_hash","sha-source").put("timestamp_ms",3000).put("provenance","SYNTHETIC_TEST").put("units_qualification","C").put("values",new JSONObject().put("temperature",36.5).put("unknown_raw",245));
  require(store.put(fact)==ConsumerMeasurementStore.Outcome.ADDED,"fact added");
  JSONObject saved=store.findSource("TEMPERATURE","TD1261:001","measurement-1");String id=saved.getString("event_id");
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureTyped(files,cache,"typed_"+id,null)){
   File zip=new File(home,"typed.zip");PortableArchiveReader.Verification v=export(snapshot,zip);
   require(v.manifest.recordings.get(0).members.size()==1,"one complete fact without duplicate copy");
   require(ArchivePruner.prune(snapshot,v,x->{},null).complete,"typed move complete");
   require(!new File(store.directory(),id+".json").exists(),"typed source removed");
   store.verifyArchivedIdentity(id,saved);require(true,"archived identity validates without original source");
   JSONObject altered=new JSONObject(saved.toString());altered.getJSONObject("values").put("temperature",30);
   fails(()->store.verifyArchivedIdentity(id,altered));
   require(store.put(fact)==ConsumerMeasurementStore.Outcome.DUPLICATE,"replay remains deduplicated after move");
   JSONObject conflict=new JSONObject(fact.toString());conflict.getJSONObject("values").put("temperature",39.5);
   require(store.put(conflict)==ConsumerMeasurementStore.Outcome.CONFLICT,"archived identity rejects conflict");
   try(PortableArchiveReader reader=PortableArchiveReader.open(new Source(zip));InputStream in=reader.openEntry(v.manifest.recordings.get(0).members.get(0).path)){
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)bytes.write(b,0,n);
    require(new JSONObject(bytes.toString("UTF-8")).getJSONObject("values").getInt("unknown_raw")==245,"unknown fact fields preserved");
   }
  }
  JSONObject next=new JSONObject(fact.toString()).put("source_event_id","measurement-2");require(store.put(next)==ConsumerMeasurementStore.Outcome.ADDED,"new facts remain writable");
  File arm=new File(files,"arm_sessions/replay-arm");arm.mkdirs();
  JSONObject terminal=new JSONObject().put("last_reading_original_flag",true).put("status","DECODED_STATIC_PROFILE_NOT_DEVICE_VALIDATED").put("systolic",123).put("diastolic",78).put("pulse",67).put("map",93).put("device_status_raw",0).put("raw_hex","010203").put("timestamp_ms",4000);
  JSONObject meta=new JSONObject().put("completed",true).put("ended_ms",5000).put("started_ms",3000).put("source_type","ARM_REAL").put("serial","000123").put("family","QARDIOARM").put("session_id","replay-arm").put("attempt_id","fixed-attempt").put("measurement_context","WORN").put("result","MEASUREMENT_COMPLETED").put("explicit_start_requested",true);
  writeArm(arm,meta,terminal);
  require(store.ingestArmSession(arm).get(0)==ConsumerMeasurementStore.Outcome.ADDED,"Arm qualified ingestion");
  String armId=store.findSource("BLOOD_PRESSURE","QARDIOARM:000123","fixed-attempt").getString("event_id");
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureTyped(files,cache,"typed_"+armId,null)){
   PortableArchiveReader.Verification v=export(snapshot,new File(home,"arm-fact.zip"));require(ArchivePruner.prune(snapshot,v,x->{},null).complete,"Arm fact moved");
  }
  terminal.put("timestamp_ms",6000).put("extra_reobservation","different journal metadata");meta.put("ended_ms",7000);writeArm(arm,meta,terminal);
  require(store.ingestArmSession(arm).get(0)==ConsumerMeasurementStore.Outcome.DUPLICATE,"Arm replay comparator preserved after archival despite journal metadata drift");
  terminal.put("systolic",124);writeArm(arm,meta,terminal);
  require(store.ingestArmSession(arm).get(0)==ConsumerMeasurementStore.Outcome.CONFLICT,"Arm changed clinical field still conflicts");
  meta.put("attempt_id","concurrent-attempt");terminal.put("systolic",125);writeArm(arm,meta,terminal);
  require(store.ingestArmSession(arm).get(0)==ConsumerMeasurementStore.Outcome.ADDED,"concurrent fixture added");
  String concurrentId=store.findSource("BLOOD_PRESSURE","QARDIOARM:000123","concurrent-attempt").getString("event_id");
  terminal.put("timestamp_ms",8000).put("extra_reobservation","later identical physical result");writeArm(arm,meta,terminal);
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureTyped(files,cache,"typed_"+concurrentId,null)){
   PortableArchiveReader.Verification v=export(snapshot,new File(home,"concurrent.zip"));
   java.util.concurrent.CountDownLatch go=new java.util.concurrent.CountDownLatch(1);
   java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();
   Thread replay=new Thread(()->{try{go.await();for(int i=0;i<100;i++)if(store.ingestArmSession(arm).get(0)!=ConsumerMeasurementStore.Outcome.DUPLICATE)throw new AssertionError("Concurrent replay changed dedupe semantics");}catch(Throwable failure){error.set(failure);}});
   replay.start();go.countDown();require(ArchivePruner.prune(snapshot,v,x->{},null).complete,"concurrent move complete");replay.join(10000);
   require(!replay.isAlive()&&error.get()==null,"replay and prune serialized without false conflict or missing-file error");
   require(!new File(store.directory(),concurrentId+".json").exists(),"concurrent replay did not recreate local duplicate");
  }
  System.out.println("PERIPHERAL_ARCHIVE_LIFECYCLE_PASS assertions="+assertions+" synthetic_root="+home);
 }
 static void writeArm(File dir,JSONObject meta,JSONObject terminal)throws Exception{
  byte[] body=(terminal.toString()+"\n").getBytes("UTF-8");Files.write(new File(dir,"measurements.jsonl").toPath(),body);
  byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(body);StringBuilder hash=new StringBuilder();for(byte b:digest)hash.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
  meta.put("measurements_sha256",hash.toString());write(new File(dir,"metadata.json"),meta.toString());
 }
}
