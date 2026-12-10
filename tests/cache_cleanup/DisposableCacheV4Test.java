package org.qardiocore.lab;
import java.io.*;
public final class DisposableCacheV4Test {
 public static void main(String[] args)throws Exception{File root=new File(args[0]),files=new File(root,"files"),cache=new File(root,"cache"),v=new File(cache,"viewer-v4");if(!v.mkdirs()||!files.mkdir())throw new AssertionError("fresh root");String id="11111111-1111-1111-1111-111111111111";File derived=new File(v,id+".bin"),unknown=new File(v,"owner.zip"),source=new File(files,"samples.qchunk");try(FileOutputStream o=new FileOutputStream(derived)){o.write(new byte[11]);}try(FileOutputStream o=new FileOutputStream(unknown)){o.write(1);}try(FileOutputStream o=new FileOutputStream(source)){o.write(2);}
 if(DisposableCache.estimate(files,cache)!=11)throw new AssertionError("estimate");CacheLease.Token reader=CacheLease.acquireRead();try{DisposableCache.clear(files,cache);throw new AssertionError("active reader");}catch(IOException expected){}reader.close();
 Session.held=true;DisposableCache.Result skipped=DisposableCache.clear(files,cache);if(skipped.skipped!=1||!derived.isFile())throw new AssertionError("archive lease");Session.held=false;
 DisposableCache.Result result=DisposableCache.clear(files,cache);if(result.bytesRemoved!=11||result.filesRemoved!=1||derived.exists()||!unknown.isFile()||!source.isFile()||!result.error.isEmpty())throw new AssertionError("cleanup scope");
 System.out.println("CACHE_CLEANUP_PASS active reader, archive claim, allowed file, excluded ZIP and canonical source");
 }
}
