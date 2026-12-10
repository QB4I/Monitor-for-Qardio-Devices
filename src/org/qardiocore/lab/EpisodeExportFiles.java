package org.qardiocore.lab;
import java.io.File;
import java.io.IOException;
/** Deletes only app-generated portable episode cache files, never source recordings. */
public final class EpisodeExportFiles {
 public static boolean discard(File cache,File source){
  if(cache==null||source==null)return false;
  try{File base=cache.getCanonicalFile(),file=source.getCanonicalFile(),dir=file.getParentFile();
   if(dir==null||!base.equals(dir.getParentFile())||!dir.getName().startsWith("episode-html-")||!file.getName().endsWith(".html"))return false;
   if(file.exists()&&(!file.isFile()||!file.delete()))return false;
   String[] remaining=dir.list();if(remaining!=null&&remaining.length==0)dir.delete();return true;
  }catch(IOException|SecurityException failure){return false;}
 }
 private EpisodeExportFiles(){}
}
