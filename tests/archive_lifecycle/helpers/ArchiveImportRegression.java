import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.List;
import org.qardiocore.lab.ArchiveImport;
import org.qardiocore.lab.PortableArchiveReader;
import org.qardiocore.lab.PortableArchiveWriter;

public final class ArchiveImportRegression {
    public static void main(String[] args) throws Exception {
        java.nio.file.Path testRoot=org.qardiocore.lab.ArchiveTestSupport.requireMarkedRoot(args[1]);
        File files=org.qardiocore.lab.ArchiveTestSupport.child(testRoot,"imported/files").toFile();
        if(files.exists())remove(files);if(!files.mkdirs())throw new AssertionError("could not make synthetic import root");
        try {
            try (PortableArchiveReader source = PortableArchiveReader.scan(() -> new FileInputStream(args[0]), null)) {
                ArchiveImport.Result first = ArchiveImport.importSelected(files, source, "fixture-01", null);
                if (!first.imported || !first.archive.isFile() || first.archiveBytes <= 0) throw new AssertionError("first import failed");
                ArchiveImport.Result second = ArchiveImport.importSelected(files, source, "fixture-01", null);
                if (second.status != ArchiveImport.Status.ALREADY_IMPORTED || !first.localRecordId.equals(second.localRecordId) || !first.manifestSha256.equals(second.manifestSha256)) throw new AssertionError("import was not idempotent");
                System.out.println("PASS archive-only import, verified manifest=" + first.manifestSha256);
                System.out.println("PASS stable dedupe identity=" + first.localRecordId);
                File cancelledRoot = new File(files.getParentFile(), "cancelled-import-test");if(cancelledRoot.exists())remove(cancelledRoot);if(!cancelledRoot.mkdirs())throw new AssertionError("could not create cancellation root");
                try { ArchiveImport.importSelected(cancelledRoot,source,"fixture-01",new PortableArchiveWriter.Progress(){public boolean cancelled(){return true;}public void changed(String phase,long done,long total){}});throw new AssertionError("cancelled import unexpectedly succeeded"); }
                catch(java.io.InterruptedIOException expected) { File staging=new File(cancelledRoot,"imported-archives/.staging");File[] leftovers=staging.listFiles();if(leftovers!=null&&leftovers.length!=0)throw new AssertionError("cancelled import left staging files");System.out.println("PASS cancelled import removes partial staging"); }
                finally { remove(cancelledRoot); }
            }
            File crossRoot = new File(files.getParentFile(), "cross-archive-import-test");if(crossRoot.exists())remove(crossRoot);if(!crossRoot.mkdirs())throw new AssertionError("could not create cross archive test root");
            try {
                File sourceData=new File(crossRoot,"source.bin"),conflictData=new File(crossRoot,"conflict.bin"),firstZip=new File(crossRoot,"first.zip"),secondZip=new File(crossRoot,"second.zip"),conflictZip=new File(crossRoot,"conflict.zip");
                write(sourceData,"same-byte-content");write(conflictData,"changed-byte-content");PortableArchiveWriter.Recording same=recording(sourceData);writeArchive(firstZip,same);writeArchive(secondZip,same);writeArchive(conflictZip,recording(conflictData));
                File importedRoot=new File(crossRoot,"files");if(!importedRoot.mkdirs())throw new AssertionError("could not create local import root");ArchiveImport.Result one,two;
                try(PortableArchiveReader first=PortableArchiveReader.scan(()->new FileInputStream(firstZip),null)){one=ArchiveImport.importSelected(importedRoot,first,"fixture-01",null);}
                try(PortableArchiveReader second=PortableArchiveReader.scan(()->new FileInputStream(secondZip),null)){two=ArchiveImport.importSelected(importedRoot,second,"fixture-01",null);if(two.status!=ArchiveImport.Status.ALREADY_IMPORTED||!one.localRecordId.equals(two.localRecordId))throw new AssertionError("different container did not dedupe identical recording bytes");}
                try(PortableArchiveReader conflict=PortableArchiveReader.scan(()->new FileInputStream(conflictZip),null)){try{ArchiveImport.importSelected(importedRoot,conflict,"fixture-01",null);throw new AssertionError("same recording identity with conflicting content was accepted");}catch(java.io.IOException expected){System.out.println("PASS same-ID conflicting content fails closed");}}
                System.out.println("PASS cross-archive content dedupe");
            } finally { remove(crossRoot); }
        } finally { remove(files); }
    }
    private static PortableArchiveWriter.Recording recording(File file)throws Exception {List<PortableArchiveWriter.Member> members=Collections.singletonList(PortableArchiveWriter.Member.file("samples.fixture",file));return new PortableArchiveWriter.Recording("fixture-01","CORE","00123456",1764520000000L,1764520010000L,true,false,members);}
    private static void writeArchive(File file,PortableArchiveWriter.Recording recording)throws Exception {try(FileOutputStream out=new FileOutputStream(file)){PortableArchiveWriter.write(out,Collections.singletonList(recording),null);out.getFD().sync();}}
    private static void write(File file,String value)throws Exception {try(FileOutputStream out=new FileOutputStream(file)){out.write(value.getBytes("UTF-8"));out.getFD().sync();}}
    private static void remove(File file) {File[] children=file.listFiles();if(children!=null)for(File child:children)remove(child);file.delete();}
}
