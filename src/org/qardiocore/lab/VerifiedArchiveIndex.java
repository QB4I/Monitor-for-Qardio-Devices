package org.qardiocore.lab;
import java.io.*;
import java.security.*;
import java.util.UUID;

/** Disposable, bounded index of a fully verified app-private archive; never an original recording. */
final class VerifiedArchiveIndex {
 static final long MAX_BYTES=64L*1024*1024, RECORD_BYTES=24, HEADER_BYTES=40, FOOTER_BYTES=40;
 interface Stamp { String current() throws Exception; }
 interface Producer { void produce(ArchiveWaveform.IndexSink sink) throws Exception; }
 private static final java.util.concurrent.locks.ReentrantLock LOCK=new java.util.concurrent.locks.ReentrantLock();
 private static final long MAGIC=0x51415244494f4931L;
 private static byte[] hash(String text)throws Exception{return MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-8"));}
 private static void unchanged(String expected,Stamp stamp)throws Exception{
  if(expected==null||expected.isEmpty()||!expected.equals(stamp.current()))throw new IOException("Archive source changed");
 }
 private static File checkedDirectory(File cache)throws IOException{
  File parent=cache.getCanonicalFile(),dir=new File(parent,"archive-wave-index");
  if(dir.exists()&&(!dir.isDirectory()||!dir.getCanonicalFile().equals(dir.getAbsoluteFile())))throw new IOException("Invalid index directory");
  if(!dir.isDirectory()&&!dir.mkdir())throw new IOException("Cannot create index directory");
  return dir;
 }
 /** Caller owns CacheLease and app-private source mutation lease throughout build. */
 static void build(File cache,String identity,Stamp stamp,Producer producer)throws Exception {
  if(!LOCK.tryLock())throw new IOException("Index busy");
  try{buildLocked(cache,identity,stamp,producer);}finally{LOCK.unlock();}
 }
 private static void buildLocked(File cache,String identity,Stamp stamp,Producer producer)throws Exception {
  unchanged(identity,stamp);File dir=checkedDirectory(cache);
  File[] leftovers=dir.listFiles();if(leftovers==null)throw new IOException("Cannot inspect index directory");
  for(File prior:leftovers)if(prior.getName().matches("[0-9a-fA-F-]{36}\\.partial")&&prior.isFile()&&prior.getCanonicalFile().equals(prior.getAbsoluteFile())&&!prior.delete())throw new IOException("Cannot remove interrupted index");
  if(cache.getUsableSpace()<MAX_BYTES+128L*1024*1024)throw new IOException("Insufficient index storage reserve");
  File temp=new File(dir,UUID.randomUUID()+".partial"),target=new File(dir,"current.idx");
  // Preserve the old disposable index while building; peak is bounded to two MAX_BYTES files.
  if(target.exists()&&(!target.isFile()||!target.getCanonicalFile().equals(target.getAbsoluteFile())))throw new IOException("Invalid prior index");
  MessageDigest digest=MessageDigest.getInstance("SHA-256");long[] count={0};double[] previous={-1};
  byte[] data=new byte[24];java.nio.ByteBuffer record=java.nio.ByteBuffer.wrap(data);
  try {
   try(FileOutputStream file=new FileOutputStream(temp);DataOutputStream out=new DataOutputStream(new BufferedOutputStream(file,65536))){
    out.writeLong(MAGIC);out.write(hash(identity));
    producer.produce((time,value,flags,baseline)->{
     if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Index cancelled");
     if(HEADER_BYTES+FOOTER_BYTES+(count[0]+1)*RECORD_BYTES>MAX_BYTES)throw new IOException("Index exceeds cache quota");
     if(Double.isNaN(time)||Double.isInfinite(time)||time<0||time<=previous[0])throw new IOException("Invalid index time");
     previous[0]=time;record.clear();record.putDouble(time).putInt(value).putInt(flags).putDouble(baseline);
     digest.update(data);out.write(data);count[0]++;
    });
    if(count[0]==0)throw new IOException("No ECG samples");
    unchanged(identity,stamp);out.writeLong(count[0]);out.write(digest.digest());out.flush();file.getFD().sync();
   }
   unchanged(identity,stamp);
   if(!temp.renameTo(target))throw new IOException("Cannot publish index");
  }finally{if(temp.exists())temp.delete();}
 }
 /** Verifies complete index contents before use. Caller owns both leases. */
 static ArchiveWaveform.Window read(File cache,String identity,Stamp stamp,double start,double span,ArchiveWaveform.Progress progress)throws Exception {
  if(!LOCK.tryLock())return null;
  try{return readLocked(cache,identity,stamp,start,span,progress,true);}finally{LOCK.unlock();}
 }
 /** Only call after hashing the complete source immediately before this operation. */
 static ArchiveWaveform.Window readPrechecked(File cache,String identity,Stamp stamp,double start,double span,ArchiveWaveform.Progress progress)throws Exception {
  if(!LOCK.tryLock())return null;
  try{return readLocked(cache,identity,stamp,start,span,progress,false);}finally{LOCK.unlock();}
 }
 private static ArchiveWaveform.Window readLocked(File cache,String identity,Stamp stamp,double start,double span,ArchiveWaveform.Progress progress,boolean checkFirst)throws Exception {
  if(checkFirst)unchanged(identity,stamp);if(start<0||(Double.isNaN(start)||Double.isInfinite(start))||span<=0||span>60||(Double.isNaN(span)||Double.isInfinite(span))||Double.isInfinite(start+span))throw new IOException("Invalid range");
  File target=new File(checkedDirectory(cache),"current.idx");if(!target.isFile()||!target.getCanonicalFile().equals(target.getAbsoluteFile()))return null;
  try(RandomAccessFile in=new RandomAccessFile(target,"r")){
   long size=in.length();if(size<HEADER_BYTES+FOOTER_BYTES||size>MAX_BYTES||(size-HEADER_BYTES-FOOTER_BYTES)%RECORD_BYTES!=0)throw new IOException("Invalid index size");
   if(in.readLong()!=MAGIC)throw new IOException("Invalid index header");byte[] id=new byte[32];in.readFully(id);if(!MessageDigest.isEqual(id,hash(identity)))return null;
   long count=(size-HEADER_BYTES-FOOTER_BYTES)/RECORD_BYTES;MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65520];long left=count*RECORD_BYTES;
   while(left>0){if(Thread.currentThread().isInterrupted()||(progress!=null&&progress.cancelled()))throw new InterruptedIOException("Index cancelled");int n=(int)Math.min(left,b.length);in.readFully(b,0,n);digest.update(b,0,n);left-=n;}
   long declared=in.readLong();byte[] expected=new byte[32];in.readFully(expected);if(declared!=count||!MessageDigest.isEqual(expected,digest.digest()))throw new IOException("Index integrity mismatch");
   long lo=0,hi=count;
   while(lo<hi){long mid=(lo+hi)>>>1;in.seek(HEADER_BYTES+mid*RECORD_BYTES);if(in.readDouble()<start)lo=mid+1;else hi=mid;}
   double[] times=new double[12002];int[] values=new int[12002],flags=new int[12002];int used=0;double baseline=Double.NaN;
   if(lo<count){in.seek(HEADER_BYTES+lo*RECORD_BYTES);while(lo++<count){double t=in.readDouble();int value=in.readInt(),flag=in.readInt();double prior=in.readDouble();if(used==0)baseline=prior;if(t>start+span)break;if(used>=times.length)throw new IOException("Waveform window exceeds sample limit");times[used]=t;values[used]=value;flags[used]=flag;used++;}}
   else if(count>0){in.seek(HEADER_BYTES+(count-1)*RECORD_BYTES);in.readDouble();int value=in.readInt(),flag=in.readInt();double prior=in.readDouble();baseline=DisplayPipeline.nextBaseline(prior,value,(flag&ArchiveWaveform.DISPLAY_BREAK)!=0);}
   unchanged(identity,stamp);return new ArchiveWaveform.Window(times,values,flags,used,baseline);
  }
 }
 private VerifiedArchiveIndex(){}
}
