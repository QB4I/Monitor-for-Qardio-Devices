package org.qardiocore.lab;
import java.io.*;
/** Fail closed for optional diagnostics; never remove existing evidence. */
public final class MonitorAuditBudget {
 public static final long TOTAL_LIMIT=64L*1024*1024,PROCESS_LIMIT=16L*1024*1024;private static final int MAX_ENTRIES=4096;
 public static long retained(File directory)throws IOException{File[] entries=directory.listFiles();if(entries==null||entries.length>MAX_ENTRIES)throw new IOException("Audit directory unavailable or too many entries");long total=0;for(File f:entries){if(!f.getCanonicalFile().equals(f.getAbsoluteFile())||!f.isFile())throw new IOException("Unsupported audit entry");long n=f.length();if(n>TOTAL_LIMIT-total)return TOTAL_LIMIT;total+=n;}return total;}
 public static boolean permits(long retained,long process,long next){return retained>=0&&process>=0&&next>=0&&retained<=TOTAL_LIMIT&&process<=PROCESS_LIMIT&&next<=TOTAL_LIMIT-retained&&next<=PROCESS_LIMIT-process;}
 private MonitorAuditBudget(){}
}
