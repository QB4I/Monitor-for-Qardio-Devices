package org.qardiocore.lab;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Synthetic Base2 evidence export, local dedupe, and guarded Move coverage. */
public final class BaseArchiveLifecycleTest {
 static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 static void write(File f,String v)throws Exception{f.getParentFile().mkdirs();Files.write(f.toPath(),v.getBytes("UTF-8"));}
 static final class Source implements PortableArchiveReader.SeekableSource{
  final RandomAccessFile f;Source(File file)throws Exception{f=new RandomAccessFile(file,"r");}
  public long size()throws IOException{return f.length();}
  public int readAt(long p,byte[] b,int o,int n)throws IOException{f.seek(p);return f.read(b,o,n);}
  public void close()throws IOException{f.close();}
 }
 static PortableArchiveReader.Verification export(ArchiveSnapshot snapshot,File zip)throws Exception{
  try(OutputStream out=new FileOutputStream(zip)){PortableArchiveWriter.write(out,Collections.singletonList(snapshot.recording()),null);}
  try(PortableArchiveReader reader=PortableArchiveReader.open(new Source(zip))){return reader.verify(null);}
 }
 public static void main(String[] args)throws Exception{
  Path base=ArchiveTestSupport.requireMarkedRoot(args[0]);
  File home=Files.createTempDirectory(base,"base-archive-").toFile(),files=new File(home,"files"),cache=new File(home,"cache");files.mkdirs();cache.mkdirs();
  File dir=new File(files,"base_sessions/base-one");dir.mkdirs();
  write(new File(dir,"metadata.json"),new JSONObject().put("schema_version",1).put("session_id","base-one").put("family","QARDIOBASE2").put("started_wall_ms",1000).put("address","AA:BB:CC").put("source","REAL_DEVICE_GATT_READ").toString());
  write(new File(dir,"events.jsonl"),"{\"event_type\":\"read_result\",\"value_hex\":\"010203\"}\n");
  write(new File(dir,"candidate.json"),new JSONObject().put("session_id","base-one").put("family","QARDIOBASE2").put("serial","00073421").put("raw_weight","823").put("unit_status","STATIC_KG_INFERENCE_UNVERIFIED").toString());
  write(new File(dir,"outcome.json"),new JSONObject().put("complete",true).put("outcome","FAILED").put("ended_wall_ms",2000).toString());
  File lock=new File(files,"base_sessions/base-one");require(Session.beginDirectoryMutation(lock),"producer lease");
  boolean blocked=false;try{ArchiveSnapshot.captureDevice(files,cache,"base_base-one",null);}catch(IOException expected){blocked=true;}finally{Session.endDirectoryMutation(lock);}
  require(blocked,"Base source writer lease blocks capture");
  PortableArchiveReader.Verification verified;
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureDevice(files,cache,"base_base-one",null)){
   require(snapshot.recording().id.equals("base_base-one"),"Base archive identity");
   verified=export(snapshot,new File(home,"base.zip"));
   require("QARDIOBASE2".equals(verified.manifest.recordings.get(0).deviceType),"Base family retained");
   require("00073421".equals(verified.manifest.recordings.get(0).deviceIdentity),"Base serial leading zeros retained");
  }
  try(PortableArchiveReader imported=PortableArchiveReader.open(new Source(new File(home,"base.zip")))){
   PortableArchiveReader.Verification checked=imported.verify(null);
   ArchiveImport.Result local=ArchiveImport.importSelected(files,imported,"base_base-one",null);
   require(local.status==ArchiveImport.Status.ALREADY_ON_DEVICE,"Base same-content import dedupe");
  }
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureDevice(files,cache,"base_base-one",null)){
   require(ArchivePruner.prune(snapshot,verified,v->{},null).complete,"Base Move completes after verification");
  }
  require(!dir.exists(),"Base source directory removed after verified Move");
  System.out.println("BASE_ARCHIVE_LIFECYCLE_PASS");
 }
}

