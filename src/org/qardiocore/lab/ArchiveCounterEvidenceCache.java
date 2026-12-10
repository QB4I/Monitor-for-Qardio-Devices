package org.qardiocore.lab;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One-entry, in-flight memo for verified archive counter evidence. */
final class ArchiveCounterEvidenceCache {
 interface Loader { CounterEvidence load() throws Exception; }
 interface StampReader { String read(); }

 private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
  new LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"archive-counter-prefetch");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;});
 private String activeStamp="",cachedStamp="",pendingStamp="";
 private CounterEvidence cached;
 private FutureTask<CounterEvidence> pending;
 private long generation;

 synchronized boolean has(String stamp){
  return stamp!=null&&!stamp.isEmpty()&&((cached!=null&&stamp.equals(cachedStamp))||(pending!=null&&stamp.equals(pendingStamp)&&!pending.isCancelled()));
 }

 synchronized void selectDocument(String stamp){
  String next=stamp==null?"":stamp;
  if(next.equals(activeStamp))return;
  discardLocked();generation++;activeStamp=next;
 }

 /** Starts at most one background scan for the current archive. The loader must verify its source. */
 synchronized boolean prefetch(String stamp,Loader loader){
  if(stamp==null||stamp.isEmpty()||loader==null)return false;
  if((cached!=null&&stamp.equals(cachedStamp))||(pending!=null&&stamp.equals(pendingStamp)&&!pending.isCancelled()))return false;
  discardLocked();generation++;activeStamp=stamp;
  FutureTask<CounterEvidence> task=new FutureTask<>(()->loader.load());pending=task;pendingStamp=stamp;
  executor.execute(task);
  return true;
 }

 synchronized boolean prefetch(String stamp,boolean seekable,Loader loader){
  return seekable&&prefetch(stamp,loader);
 }

 /** Uses a matching prefetch if present; otherwise performs the original synchronous path. */
 CounterEvidence loadOrRead(String stamp,Loader fallback)throws Exception{
  if(stamp==null||stamp.isEmpty())return fallback.load();
  FutureTask<CounterEvidence> waitFor=null;long token;
  synchronized(this){
   if(cached!=null&&stamp.equals(cachedStamp))return cached;
   if(pending!=null&&stamp.equals(pendingStamp)&&!pending.isCancelled())waitFor=pending;
   if(waitFor==null){discardLocked();token=++generation;activeStamp=stamp;}
   else token=generation;
  }
  CounterEvidence value;
  if(waitFor==null)value=fallback.load();
  else try{value=await(waitFor);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw interrupted;}catch(Exception prefetchFailed){
   synchronized(this){if(pending==waitFor){pending=null;pendingStamp="";}}
   // Preserve the original synchronous path when an opportunistic prefetch cannot complete.
   value=fallback.load();
  }
  if(value==null&&waitFor!=null)value=fallback.load();
  synchronized(this){if(token==generation&&stamp.equals(activeStamp)){if(value!=null){cached=value;cachedStamp=stamp;}if(pending==waitFor){pending=null;pendingStamp="";}}}
  return value;
 }

 /** Never expose proof obtained across a source mutation, including a cache hit. */
 CounterEvidence loadOrReadIfCurrent(String stamp,StampReader current,Loader fallback)throws Exception{
  if(stamp==null||stamp.isEmpty()||current==null||!stamp.equals(current.read())){cancel(stamp);return null;}
  CounterEvidence evidence=loadOrRead(stamp,fallback);
  if(!stamp.equals(current.read())){cancel(stamp);return null;}
  return evidence;
 }

 synchronized void cancel(String stamp){
  if(stamp==null||!stamp.equals(activeStamp))return;
  discardLocked();generation++;activeStamp="";
 }

 private void discardLocked(){
  if(pending!=null){pending.cancel(true);executor.remove(pending);pending=null;pendingStamp="";}
  cached=null;cachedStamp="";
 }

 private static CounterEvidence await(FutureTask<CounterEvidence> task)throws Exception{
  try{return task.get();}
  catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw interrupted;}
  catch(ExecutionException failed){Throwable cause=failed.getCause();if(cause instanceof Exception)throw(Exception)cause;if(cause instanceof Error)throw(Error)cause;throw new IllegalStateException("Counter evidence scan failed",cause);}
 }
}
