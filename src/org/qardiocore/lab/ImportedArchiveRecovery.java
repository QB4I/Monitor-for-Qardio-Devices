package org.qardiocore.lab;
import java.io.*;
import java.util.Set;
import org.json.JSONObject;

/** Discovers only fully verified committed imports. Caller must run off the UI thread. */
final class ImportedArchiveRecovery {
 interface Sink {void accept(Candidate candidate)throws Exception;}
 interface Progress {boolean cancelled();void update(int checked,int total);}
 static final class Candidate {
  final File archive;final String manifestHash,sourceManifestHash;final PortableArchiveManifest.Recording recording;final long importedWallMs;
  Candidate(File f,String hash,String source,PortableArchiveManifest.Recording r,long wall){archive=f;manifestHash=hash;sourceManifestHash=source;recording=r;importedWallMs=wall;}
 }
 static final class Result {int verified,failed,skipped,remaining,nextOffset;String firstError="",firstFailedPath="";}
 static Result scan(File files,Set<String> knownCanonicalArchives,int offset,int limit,Progress progress,Sink sink)throws IOException{
  if(knownCanonicalArchives==null||sink==null||offset<0||limit<1||limit>100)throw new IOException("Invalid recovery request");
  File app=files.getCanonicalFile(),root=new File(app,"imported-archives").getAbsoluteFile();Result result=new Result();
  if(!root.exists())return result;
  if(!root.isDirectory()||!root.getCanonicalFile().equals(root))throw new IOException("Imported archive directory is invalid");
  File[] dirs=root.listFiles();if(dirs==null||dirs.length>10000)throw new IOException("Cannot safely inspect imported archives");
  java.util.Arrays.sort(dirs,(a,b)->a.getName().compareTo(b.getName()));
  for(int index=offset;index<dirs.length;index++){File dir=dirs[index];
   if(".staging".equals(dir.getName()))continue;
   if(progress!=null&&progress.cancelled())throw new InterruptedIOException("Archive link recovery cancelled");
   File candidatePath=new File(dir,"archive.zip").getAbsoluteFile();
   if(knownCanonicalArchives.contains(candidatePath.getPath())){result.skipped++;continue;}
   if(result.verified+result.failed>=limit){result.remaining=dirs.length-index;result.nextOffset=index;break;}
   if(progress!=null)progress.update(result.verified+result.failed,dirs.length);
   try{
    if(!dir.getName().matches("[0-9a-fA-F-]{36}")||!dir.isDirectory()||!dir.getCanonicalFile().equals(dir.getAbsoluteFile()))throw new IOException("Invalid imported archive directory");
    if(!Session.claimDirectoryArchive(dir))throw new IOException("Imported archive is in use");
    try{
     File archive=new File(dir,"archive.zip"),origin=new File(dir,"import-origin.json");
     if(!archive.isFile()||!archive.getCanonicalFile().equals(archive.getAbsoluteFile())||!origin.isFile()||!origin.getCanonicalFile().equals(origin.getAbsoluteFile())||origin.length()>65536)throw new IOException("Import files unavailable or linked");
     JSONObject info=read(origin);String localId=info.optString("local_record_id"),sourceId=info.optString("source_recording_id"),hash=info.optString("archive_manifest_sha256"),sourceHash=info.optString("source_manifest_sha256");
     if(info.optInt("schema_version")!=1||!dir.getName().equals(localId)||sourceId.isEmpty()||!hash.matches("[0-9a-f]{64}")||!sourceHash.matches("[0-9a-f]{64}")||archive.length()!=info.optLong("archive_bytes",-1))throw new IOException("Import provenance is invalid");
     long size=archive.length(),modified=archive.lastModified();PortableArchiveManifest.Recording recording;
     try(PortableArchiveReader reader=PortableArchiveReader.open(new Source(archive))){
      PortableArchiveReader.Verification v=reader.verify(progress==null?null:new PortableArchiveWriter.Progress(){public boolean cancelled(){return progress.cancelled();}public void changed(String phase,long done,long total){}});
      if(!v.portable()||!hash.equals(v.manifestSha256)||v.manifest.recordings.size()!=1)throw new IOException("Imported archive failed verification");
      recording=v.manifest.recordings.get(0);
      if(!sourceId.equals(recording.id)||!localId.equals(ArchiveImport.stableId(recording,sourceId)))throw new IOException("Imported recording identity differs");
     }
     if(!archive.isFile()||archive.length()!=size||archive.lastModified()!=modified)throw new IOException("Imported archive changed during verification");
     sink.accept(new Candidate(archive,hash,sourceHash,recording,Math.max(0,info.optLong("imported_wall_ms",0))));result.verified++;
    }finally{Session.releaseDirectoryArchive(dir);}
   }catch(InterruptedIOException cancelled){throw cancelled;}catch(Exception failure){result.failed++;if(result.firstError.isEmpty()){result.firstError=failure.getMessage()==null?"Could not inspect imported archive":failure.getMessage();result.firstFailedPath=dir.getAbsolutePath();}}
  }
  return result;
 }
 private static JSONObject read(File f)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=new FileInputStream(f)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()>65536-n)throw new IOException("Import provenance too large");out.write(b,0,n);}}return new JSONObject(out.toString("UTF-8"));}
 private static final class Source implements PortableArchiveReader.SeekableSource {final RandomAccessFile f;Source(File path)throws IOException{f=new RandomAccessFile(path,"r");}public long size()throws IOException{return f.length();}public synchronized int readAt(long pos,byte[] b,int off,int len)throws IOException{f.seek(pos);return f.read(b,off,len);}public void close()throws IOException{f.close();}}
 private ImportedArchiveRecovery(){}
}
