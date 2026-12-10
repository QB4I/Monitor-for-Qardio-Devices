import java.io.File;
import java.util.zip.ZipFile;
import org.qardiocore.lab.ArchiveIntegrity;
public final class Zip64Independent {
 public static void main(String[] args)throws Exception {
  File f=new File(args[0]);long started=System.nanoTime();
  try(ZipFile z=new ZipFile(f)){long n=z.getEntry("synthetic-large-payload.bin").getSize();if(n!=4295032832L)throw new AssertionError("ZIP64 size truncated: "+n);}
  ArchiveIntegrity.verify(f,ArchiveIntegrity.Kind.RECORDING,null,6L*1024*1024*1024);
  System.out.println("ZIP64_INTEGRITY_PASS payload_bytes=4295032832 heap_limit=96MiB elapsed_seconds="+((System.nanoTime()-started)/1e9));
 }
}
