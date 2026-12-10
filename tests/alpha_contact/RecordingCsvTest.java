package org.qardiocore.lab;
import java.io.*;import java.nio.charset.StandardCharsets;
public final class RecordingCsvTest {
 public static void main(String[] args)throws Exception {
  File f=File.createTempFile("qardio-index-", ".bin");try{
   try(DataOutputStream d=new DataOutputStream(new FileOutputStream(f))){d.writeDouble(0);d.writeInt(Integer.MIN_VALUE);d.writeInt(0);d.writeDouble(12.345);d.writeInt(Integer.MAX_VALUE);d.writeInt(8);}
   ByteArrayOutputStream out=new ByteArrayOutputStream();RecordingCsv.write(f,2,"session","serial",123,false,out,()->false);String s=out.toString("UTF-8");
   if(!s.contains("session\",\"serial\",123,0,0.0,-2147483648,recorded,0,UNKNOWN,host_arrival_and_nominal_offsets")||!s.contains("session\",\"serial\",123,1,12345.0,2147483647,recorded,8,UNKNOWN,host_arrival_and_nominal_offsets"))throw new AssertionError(s);
   try{RecordingCsv.write(f,2,"id","serial",123,false,new ByteArrayOutputStream(),()->true);throw new AssertionError("cancel ignored");}catch(InterruptedIOException expected){}
   try{RecordingCsv.write(f,3,"id","serial",123,false,new ByteArrayOutputStream(),()->false);throw new AssertionError("length mismatch ignored");}catch(IOException expected){}
   ByteArrayOutputStream recovered=new ByteArrayOutputStream();RecordingCsv.write(f,2,"id","serial",123,true,recovered,()->false);if(!recovered.toString("UTF-8").contains("UNKNOWN_MIXED,recovery_sample_position_projection"))throw new AssertionError("recovery provenance");
   try{RecordingCsv.write(f,2,"id","serial",123,false,new OutputStream(){public void write(int b)throws IOException{throw new IOException("destination failure");}},()->false);throw new AssertionError("destination failure ignored");}catch(IOException expected){}
   System.out.println("RECORDING_CSV_PASS exact values, flags, timing basis, cancellation, truncated source");
  }finally{f.delete();}
 }
}
