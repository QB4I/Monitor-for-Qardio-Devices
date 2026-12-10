package org.qardiocore.lab;
import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
public final class ManifestSafetyTest {
 interface Action {void run()throws Exception;}
 static int checks;
 static void reject(Action action)throws Exception{try{action.run();}catch(IOException expected){checks++;return;}throw new AssertionError("Unsafe manifest accepted");}
 public static void main(String[]args)throws Exception{
  byte[] legacy="{\"schema_version\":1,\"members\":[]}".getBytes("UTF-8");
  if(PortableArchiveManifest.parseOptional(legacy)!=null)throw new AssertionError("Legacy promoted to portable");checks++;
  reject(()->PortableArchiveManifest.parse(legacy));
  reject(()->PortableArchiveManifest.parseOptional("{\"format\":\"QARDIOCORE_PORTABLE_ARCHIVE\",\"format_version\":999}".getBytes("UTF-8")));
  reject(()->PortableArchiveManifest.parseOptional("{\"format\":\"QARDIOCORE_PORTABLE_ARCHIVE\",\"format_version\":1}".getBytes("UTF-8")));
  reject(()->PortableArchiveManifest.parseOptional("{\"x\":[[[[[[[[[0]]]]]]]]]}".getBytes("UTF-8")));
  reject(()->PortableArchiveManifest.parseOptional(new byte[]{'{','"','x','"',':','"',(byte)0xc3,'(','"','}'}));
  StringBuilder tooMany=new StringBuilder("{\"values\":[");for(int i=0;i<350001;i++){if(i>0)tooMany.append(',');tooMany.append('0');}tooMany.append("]}");
  reject(()->PortableArchiveManifest.parseOptional(tooMany.toString().getBytes("UTF-8")));
  Path home=ArchiveTestSupport.requireMarkedRoot(args[0]);
  File file=Files.createTempFile(home,"legacy-manifest-",".zip").toFile();
  try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(file))){zip.putNextEntry(new ZipEntry("manifest.json"));zip.write(legacy);zip.closeEntry();zip.putNextEntry(new ZipEntry("samples.jsonl"));zip.write("{\"difference_raw\":-17}\n".getBytes("UTF-8"));zip.closeEntry();}
  try(PortableArchiveReader reader=PortableArchiveReader.open(new PeripheralArchiveLifecycleTest.Source(file))){PortableArchiveReader.Verification result=reader.verify(null);if(!result.valid||result.portable())throw new AssertionError("Legacy seekable classification");checks++;}
  try(PortableArchiveReader reader=PortableArchiveReader.scan(()->new FileInputStream(file),null)){if(!reader.verification().valid||reader.verification().portable())throw new AssertionError("Legacy stream classification");checks++;}
  System.out.println("MANIFEST_SAFETY_PASS checks="+checks);
 }
}
