package org.qardiocore.lab;
import java.io.*;import java.util.*;
/** Age-bounded cleanup of app-owned share copies; active preparations are never swept. */
public final class SharedBundleFiles {
 private static final Set<String> ACTIVE=new HashSet<>();
 public static synchronized void reserve(File f)throws IOException{ACTIVE.add(f.getCanonicalPath());}
 public static synchronized void release(File f){try{ACTIVE.remove(f.getCanonicalPath());}catch(IOException ignored){}}
 public static synchronized int purge(File folder,long now,long ttl)throws IOException{File root=folder.getCanonicalFile();if(folder.getParentFile()==null||!root.equals(new File(folder.getParentFile().getCanonicalFile(),folder.getName()).getAbsoluteFile()))throw new IOException("Linked share directory");File[] files=root.listFiles();if(files==null)return 0;int removed=0;for(File f:files){if(!f.getName().matches("[0-9a-fA-F-]{36}[.](zip|partial)")||!f.isFile()||!f.getCanonicalFile().equals(f.getAbsoluteFile())||ACTIVE.contains(f.getCanonicalPath()))continue;long modified=f.lastModified();if(modified>0&&now>=ttl&&modified<=now-ttl&&f.delete())removed++;}return removed;}
 private SharedBundleFiles(){}
}
