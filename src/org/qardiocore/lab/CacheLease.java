package org.qardiocore.lab;
import java.io.IOException;
/** Process-wide lifetime gate for app-owned disposable viewer files. */
public final class CacheLease {
 private static int readers;private static boolean cleaning;
 public static final class Token implements AutoCloseable {
  private final boolean cleanup;private boolean closed;
  private Token(boolean c){cleanup=c;}
  public void close(){synchronized(CacheLease.class){if(closed)return;closed=true;if(cleanup)cleaning=false;else readers--;}}
 }
 public static synchronized Token acquireRead()throws IOException{if(cleaning)throw new IOException("Cache cleanup is in progress");readers++;return new Token(false);}
 public static synchronized Token acquireCleanup()throws IOException{if(cleaning||readers!=0)throw new IOException("Recording view or export is using the cache");cleaning=true;return new Token(true);}
 private CacheLease(){}
}
