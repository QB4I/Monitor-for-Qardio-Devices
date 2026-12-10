package org.qardiocore.lab;
import java.io.*;import java.util.zip.*;
public class LongOpenCounterBench {
 public static void main(String[] args)throws Exception{long t=System.nanoTime();try(ZipFile z=new ZipFile(new File(args[0]))){ArchiveWaveform.Window w=ArchiveWaveform.window(()->z.getInputStream(z.getEntry("samples.jsonl")),()->z.getInputStream(z.getEntry("envelopes.jsonl")),8000,8,null,false,()->ArchiveWaveform.readCounters(()->z.getInputStream(z.getEntry("events.jsonl")),null));long sum=0;for(int i=0;i<w.count;i++)sum+=w.value[i];System.out.println("start=8000 visible="+w.count+" raw_sum="+sum+" elapsed_ms="+((System.nanoTime()-t)/1000000));}}
}
