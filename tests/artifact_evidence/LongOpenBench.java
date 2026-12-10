import java.io.*;import java.util.zip.*;import org.qardiocore.lab.ArchiveWaveform;
public class LongOpenBench {
 public static void main(String[] args)throws Exception{File file=new File(args[0]);double start=Double.parseDouble(args[1]);long t=System.nanoTime();try(ZipFile z=new ZipFile(file)){ArchiveWaveform.Window w=ArchiveWaveform.window(()->z.getInputStream(z.getEntry("samples.jsonl")),()->z.getInputStream(z.getEntry("envelopes.jsonl")),start,8,null,false);long sum=0;for(int i=0;i<w.count;i++)sum+=w.value[i];System.out.println("start="+start+" visible="+w.count+" raw_sum="+sum+" elapsed_ms="+((System.nanoTime()-t)/1000000));}}
}
