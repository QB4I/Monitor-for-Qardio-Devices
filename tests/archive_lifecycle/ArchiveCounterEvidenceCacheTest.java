package org.qardiocore.lab;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** One stamped archive proof scan is shared, and changing documents cancels/discards it. */
public final class ArchiveCounterEvidenceCacheTest {
 private static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
 public static void main(String[] args)throws Exception{
  ArchiveCounterEvidenceCache cache=new ArchiveCounterEvidenceCache();
  CounterEvidence expected=new CounterEvidence();
  AtomicInteger loads=new AtomicInteger(),fallbacks=new AtomicInteger();
  CountDownLatch started=new CountDownLatch(1);
  cache.selectDocument("doc-a");
  check(!cache.has("doc-a"),"selecting detail data does not scan before the detail is displayed");
  check(cache.prefetch("doc-a",()->{loads.incrementAndGet();started.countDown();Thread.sleep(40);return expected;}),"initial prefetch scheduled");
  check(started.await(2,TimeUnit.SECONDS),"prefetch started");
  check(cache.has("doc-a"),"no-gap first page leaves proof available for a later distant jump");
  String samples="{\"trigger_event_number\":1,\"sample_index_in_envelope\":0,\"difference_raw\":111,\"host_trailer_monotonic_ns\":0}\n"+
   "{\"trigger_event_number\":2,\"sample_index_in_envelope\":0,\"difference_raw\":-222,\"host_trailer_monotonic_ns\":8000000000000}\n";
  String envelopes="{\"trigger_event_number\":1,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\"}\n"+
   "{\"trigger_event_number\":2,\"accepted\":true,\"connection_id\":\"a\",\"payload_hex\":\"0000\",\"sequence_gap\":true}\n";
  ArchiveWaveform.CounterSource proof=()->cache.loadOrRead("doc-a",()->{fallbacks.incrementAndGet();throw new AssertionError("duplicate fallback scan");});
  ArchiveWaveform.Window firstPage=ArchiveWaveform.window(()->new java.io.ByteArrayInputStream(samples.getBytes("UTF-8")),()->new java.io.ByteArrayInputStream(envelopes.getBytes("UTF-8")),0,3,null,false,proof);
  check(firstPage.count==1&&loads.get()==1&&fallbacks.get()==0,"initial no-gap waveform page keeps using the detail-dwell proof");
  ArchiveWaveform.Window laterJump=ArchiveWaveform.window(()->new java.io.ByteArrayInputStream(samples.getBytes("UTF-8")),()->new java.io.ByteArrayInputStream(envelopes.getBytes("UTF-8")),8000,8,null,false,proof);
  check(laterJump.count==1&&laterJump.value[0]==-222&&Math.abs(laterJump.time[0]-8000)<0.001&&(laterJump.flags[0]&RecordingStore.UNRESOLVED)!=0&&loads.get()==1&&fallbacks.get()==0,
   "later jump to 8,000 seconds consumes one prefetched proof and leaves the unproven boundary unresolved");
  CounterEvidence first=cache.loadOrRead("doc-a",()->{fallbacks.incrementAndGet();throw new AssertionError("duplicate fallback scan");});
  check(first==expected,"prefetched proof is returned unchanged");
  CounterEvidence second=cache.loadOrRead("doc-a",()->{fallbacks.incrementAndGet();throw new AssertionError("cached proof rescanned");});
  check(second==expected&&loads.get()==1&&fallbacks.get()==0,"one in-flight scan and warm cache");

  CountDownLatch oldStarted=new CountDownLatch(1),oldInterrupted=new CountDownLatch(1);
  cache.selectDocument("doc-old");
  check(cache.prefetch("doc-old",()->{oldStarted.countDown();try{Thread.sleep(30000);}catch(InterruptedException stopped){oldInterrupted.countDown();throw stopped;}return expected;}),"old source prefetch scheduled");
  check(oldStarted.await(2,TimeUnit.SECONDS),"old source scan started");
  cache.selectDocument("doc-new");
  check(oldInterrupted.await(2,TimeUnit.SECONDS),"source change interrupts in-flight scan");
  CounterEvidence replacement=new CounterEvidence();
  check(cache.loadOrRead("doc-new",()->replacement)==replacement,"new source can load");
  check(!cache.has("doc-old")&&cache.has("doc-new"),"only current stamped evidence remains");
  cache.cancel("doc-new");
  check(!cache.has("doc-new"),"cancel clears cached evidence");

  AtomicReference<String> sourceStamp=new AtomicReference<>("mutable:size-100:mtime-1:sha-a");
  String oldStamp=sourceStamp.get();CountDownLatch mutationScan=new CountDownLatch(1),mutationInterrupted=new CountDownLatch(1);
  cache.selectDocument(oldStamp);
  check(cache.prefetch(oldStamp,()->{mutationScan.countDown();try{Thread.sleep(30000);}catch(InterruptedException stopped){mutationInterrupted.countDown();throw stopped;}return expected;}),"mutable-source proof starts");
  check(mutationScan.await(2,TimeUnit.SECONDS),"mutable-source scan is in flight");
  sourceStamp.set("mutable:size-101:mtime-2:sha-b");
  cache.selectDocument(sourceStamp.get());
  check(mutationInterrupted.await(2,TimeUnit.SECONDS),"size/mtime/integrity-stamp mutation cancels the old proof");
  CounterEvidence afterMutation=new CounterEvidence();
  check(cache.loadOrRead(sourceStamp.get(),()->afterMutation)==afterMutation,"mutated source uses only the fresh synchronous fallback");
  check(!cache.has(oldStamp)&&cache.has(sourceStamp.get()),"no cached evidence crosses a source mutation");

  AtomicReference<String> consumeStamp=new AtomicReference<>("consume:size-10:mtime-1:sha-a");
  String capturedConsumeStamp=consumeStamp.get();CounterEvidence staleProof=new CounterEvidence();
  cache.selectDocument(capturedConsumeStamp);
  check(cache.prefetch(capturedConsumeStamp,()->staleProof),"consume-time stale proof is cached");
  check(cache.loadOrRead(capturedConsumeStamp,()->{throw new AssertionError("prefetched proof should be ready");})==staleProof,"complete the detail-dwell proof before opening its page");
  check(cache.has(capturedConsumeStamp),"consume-time proof is available");
  consumeStamp.set("consume:size-11:mtime-2:sha-b");
  AtomicInteger staleFallbacks=new AtomicInteger();
  check(cache.loadOrReadIfCurrent(capturedConsumeStamp,consumeStamp::get,()->{staleFallbacks.incrementAndGet();return staleProof;})==null,
   "a cached proof whose source stamp changed before consume becomes unresolved, not stale evidence");
  check(staleFallbacks.get()==0&&!cache.has(capturedConsumeStamp),"mismatched cached proof is discarded without fallback from the changed source");

  String readStamp="during-read:size-10:mtime-1:sha-a";AtomicReference<String> duringRead=new AtomicReference<>(readStamp);
  CounterEvidence changedDuringRead=cache.loadOrReadIfCurrent(readStamp,duringRead::get,()->{duringRead.set("during-read:size-11:mtime-2:sha-b");return staleProof;});
  check(changedDuringRead==null&&!cache.has(readStamp),"a stamp change during proof load also rejects the returned evidence");

  CountDownLatch dismissScan=new CountDownLatch(1),dismissInterrupted=new CountDownLatch(1);
  cache.selectDocument("dismissed-detail");
  check(cache.prefetch("dismissed-detail",()->{dismissScan.countDown();try{Thread.sleep(30000);}catch(InterruptedException stopped){dismissInterrupted.countDown();throw stopped;}return expected;}),"detail dwell prefetch starts");
  check(dismissScan.await(2,TimeUnit.SECONDS),"detail dwell prefetch is active");
  cache.cancel("dismissed-detail");
  check(dismissInterrupted.await(2,TimeUnit.SECONDS)&&!cache.has("dismissed-detail"),"dismissing the detail cancels and discards its proof");

  AtomicInteger nonseekableLoads=new AtomicInteger();
  check(!cache.prefetch("provider-nonseekable",false,()->{nonseekableLoads.incrementAndGet();return replacement;}),"nonseekable provider does not prefetch");
  check(nonseekableLoads.get()==0,"nonseekable provider performs no background read");
  AtomicInteger failedPrefetchFallbacks=new AtomicInteger();
  cache.selectDocument("failed-prefetch");
  check(cache.prefetch("failed-prefetch",()->{throw new java.io.IOException("synthetic prefetch failure");}),"failing detail prefetch is isolated");
  CounterEvidence fallbackProof=new CounterEvidence();
  check(cache.loadOrRead("failed-prefetch",()->{failedPrefetchFallbacks.incrementAndGet();return fallbackProof;})==fallbackProof&&failedPrefetchFallbacks.get()==1,"failed prefetch preserves synchronous fallback");
  System.out.println("PASS archive counter evidence cache: detail-dwell start boundary, no-gap page then 8,000s jump reuse, source mutation and selection cancellation, dismissal, nonseekable skip, synchronous fallback");
 }
}
