package org.qardiocore.lab;
import java.io.*;import java.nio.file.*;
public class VerifiedArchiveIndexTest {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("index-test-").toFile();String[] stamp={"source-v1"};
  VerifiedArchiveIndex.Stamp source=()->stamp[0];
  File folder=new File(dir,"archive-wave-index");check(folder.mkdir(),"cache directory");
  File stale=new File(folder,"12345678-1234-1234-1234-123456789abc.partial"),unrelated=new File(folder,"other.partial");
  Files.write(stale.toPath(),new byte[128]);Files.write(unrelated.toPath(),new byte[128]);
  VerifiedArchiveIndex.build(dir,stamp[0],source,sink->{double baseline=Double.NaN;for(int i=0;i<10000;i++){int flag=i==0?RecordingStore.RENDERER_BOUNDARY:0;sink.accept(i*.005,i,flag,baseline);baseline=DisplayPipeline.nextBaseline(baseline,i,flag!=0);}});
  check(!stale.exists()&&unrelated.exists(),"only recognized stale partial removed");
  ArchiveWaveform.Window w=VerifiedArchiveIndex.read(dir,stamp[0],source,20,8,null);
  check(w.count==1601&&w.value[0]==4000&&w.value[w.count-1]==5600,"window samples");
  double b=Double.NaN;for(int i=0;i<4000;i++)b=DisplayPipeline.nextBaseline(b,i,i==0);check(Double.doubleToLongBits(b)==Double.doubleToLongBits(w.precedingBaseline),"baseline parity");
  check(VerifiedArchiveIndex.read(dir,"different",()->"different",0,8,null)==null,"identity mismatch fallback");
  File index=new File(new File(dir,"archive-wave-index"),"current.idx");
  try(RandomAccessFile f=new RandomAccessFile(index,"rw")){f.seek(100);f.writeByte(f.readByte()^1);}
  try{VerifiedArchiveIndex.read(dir,stamp[0],source,0,8,null);throw new AssertionError("tamper accepted");}catch(IOException expected){}
  stamp[0]="source-v2";
  try{VerifiedArchiveIndex.build(dir,stamp[0],source,sink->{sink.accept(0,1,0,Double.NaN);stamp[0]="mutated";});throw new AssertionError("mutation accepted");}catch(IOException expected){}
  check(new File(new File(dir,"archive-wave-index"),"current.idx").exists(),"prior index preserved on failed build");
  try{VerifiedArchiveIndex.build(dir,stamp[0],source,sink->{throw new InterruptedIOException("cancelled");});throw new AssertionError("cancel accepted");}catch(InterruptedIOException expected){}
  File timeline=new File(dir,"timeline.bin");try(DataOutputStream out=new DataOutputStream(new FileOutputStream(timeline))){out.writeDouble(0);out.writeInt(1);out.writeInt(0);out.writeDouble(.005);out.writeInt(2);out.writeInt(0);}
  long mtime=timeline.lastModified();int[] opens={0};
  try{ArchiveWaveform.verifiedRecoveredWindow(()->{
   if(++opens[0]==2){try(RandomAccessFile change=new RandomAccessFile(timeline,"rw")){change.seek(8);change.writeInt(99);}check(timeline.setLastModified(mtime),"restore recovery mtime");}
   return new FileInputStream(timeline);
  },32,0,1,null);throw new AssertionError("changed recovered source delivered");}catch(IOException expected){}
  File sourceFile=new File(dir,"source.bin");Files.write(sourceFile.toPath(),new byte[]{1,2,3,4});long sourceMtime=sourceFile.lastModified();
  PortableArchiveReader.SeekableSource hashSource=new PortableArchiveReader.SeekableSource(){
   final RandomAccessFile file=new RandomAccessFile(sourceFile,"r");
   public long size()throws IOException{return file.length();}
   public int readAt(long pos,byte[] data,int offset,int length)throws IOException{file.seek(pos);return file.read(data,offset,length);}
   public void close()throws IOException{file.close();}
  };
  String firstHash=ArchiveUiBridge.hashSeekable(hashSource,null);
  Files.write(sourceFile.toPath(),new byte[]{1,2,3,5});check(sourceFile.setLastModified(sourceMtime),"restore source mtime");
  String secondHash=ArchiveUiBridge.hashSeekable(hashSource,null);hashSource.close();check(!firstHash.equals(secondHash),"same-size same-mtime source hash changed");
  System.out.println("VerifiedArchiveIndexTest PASS");
 }
}
