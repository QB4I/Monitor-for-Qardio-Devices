package org.qardiocore.lab;
import java.io.*;
/** Constant-space copy. Only the caller can report completion after both streams close. */
public final class StreamExport {
 public interface Progress {void copied(long bytes,long total);}
 public interface Cancellation {boolean cancelled();}
 public static long copy(InputStream in,OutputStream out,long total,Progress progress)throws IOException{return copy(in,out,total,progress,()->false);}
 public static long copy(InputStream in,OutputStream out,long total,Progress progress,Cancellation cancel)throws IOException {
  byte[] buffer=new byte[32768];long done=0,last=0;int n;
  while(true){if(cancel.cancelled()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Export cancelled");n=in.read(buffer);if(n<0)break;if(n==0)continue;if(cancel.cancelled())throw new InterruptedIOException("Export cancelled");out.write(buffer,0,n);done+=n;long now=System.nanoTime();if(now-last>=250000000L){if(progress!=null)progress.copied(done,total);last=now;}}
  if(cancel.cancelled())throw new InterruptedIOException("Export cancelled");out.flush();if(progress!=null)progress.copied(done,total);return done;
 }
 private StreamExport(){}
}
