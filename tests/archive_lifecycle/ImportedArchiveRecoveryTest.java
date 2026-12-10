package org.qardiocore.lab;
import java.io.*;import java.nio.file.*;import java.util.*;
public final class ImportedArchiveRecoveryTest {
 static class Source implements PortableArchiveReader.SeekableSource{final RandomAccessFile f;Source(File p)throws Exception{f=new RandomAccessFile(p,"r");}public long size()throws IOException{return f.length();}public int readAt(long p,byte[] b,int o,int n)throws IOException{f.seek(p);return f.read(b,o,n);}public void close()throws IOException{f.close();}}
 static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
 public static void main(String[] args)throws Exception{
  File home=Files.createTempDirectory(Paths.get(args[0]),"catalog-fixture-").toFile(),files=new File(home,"files"),cache=new File(home,"cache");files.mkdir();cache.mkdir();File source=new File(home,"source.zip");
  byte[] raw="synthetic source".getBytes("UTF-8");
  PortableArchiveWriter.Member member=new PortableArchiveWriter.Member("raw.bin",raw.length,1000,()->new ByteArrayInputStream(raw));
  PortableArchiveWriter.Recording rec=new PortableArchiveWriter.Recording("fixture","SYNTHETIC","test",1,2,true,false,Collections.singletonList(member));
  try(OutputStream out=new FileOutputStream(source)){PortableArchiveWriter.write(out,Collections.singletonList(rec),null);}
  ArchiveImport.Result imported;
  try(PortableArchiveReader r=PortableArchiveReader.open(new Source(source))){r.verify(null);imported=ArchiveImport.importSelected(files,cache,r,"fixture",null);}
  List<ImportedArchiveRecovery.Candidate> found=new ArrayList<>();ImportedArchiveRecovery.Result scan=ImportedArchiveRecovery.scan(files,Collections.emptySet(),0,100,null,found::add);
  check(scan.verified==1&&scan.failed==0&&found.size()==1,"valid import recovered");check(found.get(0).manifestHash.equals(imported.manifestSha256)&&found.get(0).recording.id.equals("fixture"),"identity retained");
  found.clear();scan=ImportedArchiveRecovery.scan(files,Collections.singleton(imported.archive.getCanonicalPath()),0,100,null,found::add);
  check(scan.skipped==1&&scan.verified==0&&found.isEmpty(),"known archive skipped");
  File badDir=new File(files,"imported-archives/00000000-0000-0000-0000-000000000000");check(badDir.mkdir(),"create invalid orphan");
  found.clear();scan=ImportedArchiveRecovery.scan(files,Collections.emptySet(),0,1,null,found::add);
  check(scan.failed==1&&scan.remaining>0&&found.isEmpty(),"first invalid orphan reported");
  Set<String> skipped=new HashSet<>();skipped.add(new File(scan.firstFailedPath,"archive.zip").getAbsolutePath());
  scan=ImportedArchiveRecovery.scan(files,skipped,0,1,null,found::add);
  check(scan.verified==1&&found.size()==1,"skip invalid orphan to reach valid import");
  check(badDir.delete(),"remove empty synthetic invalid fixture");
  try(RandomAccessFile f=new RandomAccessFile(imported.archive,"rw")){f.seek(45);f.write(0x42);}
  found.clear();scan=ImportedArchiveRecovery.scan(files,Collections.emptySet(),0,100,null,found::add);check(scan.verified==0&&scan.failed==1&&found.isEmpty(),"corrupt archive not published");
  check(!scan.firstFailedPath.isEmpty(),"failed path reported");
  boolean cancelled=false;try{ImportedArchiveRecovery.scan(files,Collections.emptySet(),0,100,new ImportedArchiveRecovery.Progress(){public boolean cancelled(){return true;}public void update(int n,int t){}},c->{});}catch(InterruptedIOException expected){cancelled=true;}
  check(cancelled,"cancellation propagated");check(imported.archive.exists()&&source.exists(),"source and invalid local retained");
  System.out.println("IMPORTED_ARCHIVE_RECOVERY_PASS");
 }
}
