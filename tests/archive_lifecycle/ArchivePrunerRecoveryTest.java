package org.qardiocore.lab;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Exercises cancellation, source mutation, traversal receipt defense, and crash reconciliation. */
public final class ArchivePrunerRecoveryTest {
 static int assertions;
 static void require(boolean ok,String why){assertions++;if(!ok)throw new AssertionError(why);}
 interface Action{void run()throws Exception;}
 static void fails(Action action)throws Exception{boolean failed=false;try{action.run();}catch(IOException expected){failed=true;}require(failed,"operation must fail closed");}
 static void write(File file,byte[] data)throws Exception{file.getParentFile().mkdirs();Files.write(file.toPath(),data);}
 static byte[] read(File file)throws Exception{return Files.readAllBytes(file.toPath());}
 static void persist(File file,JSONObject json)throws Exception{Files.write(file.toPath(),json.toString().getBytes("UTF-8"));}
 static final class Source implements PortableArchiveReader.SeekableSource{
  final RandomAccessFile file;Source(File f)throws Exception{file=new RandomAccessFile(f,"r");}
  public long size()throws IOException{return file.length();}
  public int readAt(long p,byte[] b,int o,int n)throws IOException{file.seek(p);return file.read(b,o,n);}
  public void close()throws IOException{file.close();}
 }
 static PortableArchiveReader.Verification export(ArchiveSnapshot snapshot,File zip)throws Exception{
  try(OutputStream out=new FileOutputStream(zip)){PortableArchiveWriter.write(out,Collections.singletonList(snapshot.recording()),null);}
  try(PortableArchiveReader reader=PortableArchiveReader.open(new Source(zip))){return reader.verify(null);}
 }
 public static void main(String[] args)throws Exception{
  Path base=ArchiveTestSupport.requireMarkedRoot(args[0]);
  File home=Files.createTempDirectory(base,"pruner-resume-").toFile(),files=new File(home,"files"),cache=new File(home,"cache");
  files.mkdirs();cache.mkdirs();File session=new File(files,"arm_sessions/resume-one");session.mkdirs();
  write(new File(session,"events.jsonl"),"{\"event\":\"a\"}\n".getBytes("UTF-8"));
  write(new File(session,"measurements.jsonl"),"{\"value\":42}\n".getBytes("UTF-8"));
  JSONObject metadata=new JSONObject().put("session_id","resume-one").put("family","QARDIOARM").put("serial","000101").put("started_ms",1000).put("ended_ms",2000).put("completed",true);
  write(new File(session,"metadata.json"),metadata.toString().getBytes("UTF-8"));
  byte[] originalMetadata=read(new File(session,"metadata.json"));long metadataMtime=new File(session,"metadata.json").lastModified();
  File archive=new File(home,"destination.zip");PortableArchiveReader.Verification verified;
  ArchivePruner.Result interrupted;
  try(ArchiveSnapshot snapshot=ArchiveSnapshot.captureDevice(files,cache,"arm_resume-one",null)){
   verified=export(snapshot,archive);
   fails(()->ArchivePruner.prune(snapshot,verified,null,null));
   require(new File(session,"events.jsonl").exists(),"missing catalog callback preserves source");
   final boolean[] cancel={false};
   PortableArchiveWriter.Progress progress=new PortableArchiveWriter.Progress(){
    public boolean cancelled(){return cancel[0];}
    public void changed(String phase,long done,long total){if(phase.equals("Freeing verified local storage"))cancel[0]=true;}
   };
   interrupted=ArchivePruner.prune(snapshot,verified,v->{},progress);
   require(!interrupted.complete&&interrupted.filesRemoved==1&&interrupted.filesRemaining==2,"cancellation persisted partial cleanup after one file");
   require(interrupted.bytesRemoved>0&&new File(interrupted.receiptPath).isFile(),"partial cleanup receipt records removed bytes");
  }
  File receiptFile=new File(interrupted.receiptPath);byte[] pristineReceipt=read(receiptFile);
  require(ArchivePruner.pendingReceipts(files).size()==1,"pending receipt discovery returns incomplete cleanup");
  fails(()->ArchivePruner.resumeCleanup(files,cache,receiptFile,true,verified,null));
  JSONObject tampered=new JSONObject(new String(pristineReceipt,"UTF-8"));tampered.getJSONArray("files").getJSONObject(0).put("path","../outside");
  persist(receiptFile,tampered);fails(()->ArchivePruner.resumeCleanup(files,cache,receiptFile,false,verified,null));
  write(receiptFile,pristineReceipt);

  // Model a crash after unlink but before the journal's done bit/byte total was persisted.
  JSONObject crash=new JSONObject(new String(pristineReceipt,"UTF-8"));JSONArray rows=crash.getJSONArray("files");
  JSONObject missing=null;for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(row.optBoolean("done")){missing=row;break;}}
  require(missing!=null,"one source was deleted before cancellation");long missingBytes=missing.getLong("bytes");
  missing.put("done",false);crash.put("removed_bytes",0);crash.put("state","deleting");persist(receiptFile,crash);

  // Same-length mutation with restored mtime proves resume uses content hashes, not metadata alone.
  File mutable=new File(session,"metadata.json");String changed=new String(originalMetadata,"UTF-8").replace("000101","000102");
  write(mutable,changed.getBytes("UTF-8"));mutable.setLastModified(metadataMtime);
  fails(()->ArchivePruner.resumeCleanup(files,cache,receiptFile,false,verified,null));
  require(mutable.isFile(),"mutated source remains after failed resume");
  write(mutable,originalMetadata);mutable.setLastModified(metadataMtime);

  ArchivePruner.Result resumed=ArchivePruner.resumeCleanup(files,cache,receiptFile,false,verified,null);
  require(resumed.complete&&resumed.filesRemaining==0&&resumed.directoriesRemaining==0,"verified resume completes cleanup");
  require(resumed.bytesUnaccounted==missingBytes&&resumed.totalBytesUnaccounted==missingBytes,"unlink-before-journal bytes are reported and persisted");
  require(resumed.totalBytesRemoved+resumed.totalBytesUnaccounted==resumed.plannedBytes,"removal accounting reconciles the full plan");

  // Model a second process death after all source rows were persisted but before state=complete.
  JSONObject secondCrash=new JSONObject(new String(read(receiptFile),"UTF-8")).put("state","incomplete");persist(receiptFile,secondCrash);
  ArchivePruner.Result resumedAgain=ArchivePruner.resumeCleanup(files,cache,receiptFile,false,verified,null);
  require(resumedAgain.complete&&resumedAgain.bytesUnaccounted==0&&resumedAgain.totalBytesUnaccounted==missingBytes,"repeat resume retains cumulative unknown-byte accounting");
  require(ArchivePruner.pendingReceipts(files).isEmpty(),"completed receipt is absent from pending list");
  require(!session.exists(),"resume removes only the selected empty source directory");
  System.out.println("ARCHIVE_PRUNER_RECOVERY_PASS assertions="+assertions+" synthetic_root="+home);
 }
}

