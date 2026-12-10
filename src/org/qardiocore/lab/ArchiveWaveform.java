package org.qardiocore.lab;

import java.io.*;
import org.json.JSONObject;

/** Bounded selected-recording window scan. Times are nominal with host-anchored gap boundaries. */
public final class ArchiveWaveform {
 public interface InputFactory {InputStream open() throws IOException;}
 public interface Progress {boolean cancelled();void update(long samples);}
 public static final class Window {
  public final double[] time;public final int[] value,flags;public final int count;
  final double precedingBaseline;
  Window(double[] t,int[] v,int[] f,int n,double baseline){time=t;value=v;flags=f;count=n;precedingBaseline=baseline;}
 }
 static final int DISPLAY_BREAK=RecordingStore.UNRESOLVED|RecordingStore.RENDERER_BOUNDARY|RecordingStore.CONNECTION_INTERRUPTION;
 private static final int MAX_WINDOW=12002, MAX_LINE=1024*1024;
 private static final class Lines implements Closeable {
  private final Reader in;private final char[] buffer=new char[8192];private int at,length;
  Lines(InputStream stream)throws IOException{in=new InputStreamReader(stream,"UTF-8");}
  Lines(Reader reader){in=reader;}
  String next()throws IOException{
   StringBuilder b=new StringBuilder();
   while(true){
    if(at==length){length=in.read(buffer);at=0;if(length<0)return b.length()==0?null:b.toString();if(length==0)continue;}
    int end=at;while(end<length&&buffer[end]!=10)end++;
    int count=end-at;if(b.length()+count>MAX_LINE)throw new IOException("Archive line exceeds safety limit");
    b.append(buffer,at,count);at=end;
    if(at<length){at++;int n=b.length();if(n>0&&b.charAt(n-1)==13)b.setLength(n-1);return b.toString();}
   }
  }
  public void close()throws IOException{in.close();}
 }
 private static void check(Progress progress,long count)throws IOException{
  if(Thread.currentThread().isInterrupted()||(progress!=null&&progress.cancelled()))throw new InterruptedIOException("Waveform opening cancelled");
  if(progress!=null)progress.update(count);
 }
 /** Scans only samples and envelope streams. No permanent recording copy is created. */
 public static Window window(InputFactory samplesFactory,InputFactory envelopesFactory,double start,double span,Progress progress)throws Exception{return window(samplesFactory,envelopesFactory,start,span,progress,false);}
 public static Window window(InputFactory samplesFactory,InputFactory envelopesFactory,double start,double span,Progress progress,boolean encoded)throws Exception{
  return window(samplesFactory,envelopesFactory,start,span,progress,encoded,null);
 }
 interface CounterSource {CounterEvidence load() throws Exception;}
 static CounterEvidence readCounters(InputFactory factory,Progress progress)throws Exception{
  CounterEvidence evidence=new CounterEvidence();
  try(Lines events=new Lines(factory.open())){
   String row;long rows=0;
   while((row=events.next())!=null){
    if((rows++ % 2048)==0 && (Thread.currentThread().isInterrupted()||(progress!=null&&progress.cancelled())))throw new InterruptedIOException("Checking recording boundaries cancelled");
    evidence.acceptEvent(row);
   }
  }
  return evidence;
 }
 interface IndexSink { void accept(double time,int value,int flags,double precedingBaseline)throws IOException; }
 static void buildIndex(InputFactory samplesFactory,InputFactory envelopesFactory,Progress progress,boolean encoded,CounterSource counters,IndexSink sink)throws Exception {
  if(sink==null)throw new IllegalArgumentException("Index sink required");
  scan(samplesFactory,envelopesFactory,0,8,progress,encoded,counters,sink);
 }
 static CounterEvidence currentCounters(PortableArchiveReader reader,String path,Progress progress)throws Exception{
  return readCounters(()->reader.openEntry(path),progress);
 }
 static Window window(InputFactory samplesFactory,InputFactory envelopesFactory,double start,double span,Progress progress,boolean encoded,CounterSource counters)throws Exception{
  return scan(samplesFactory,envelopesFactory,start,span,progress,encoded,counters,null);
 }
 private static Window scan(InputFactory samplesFactory,InputFactory envelopesFactory,double start,double span,Progress progress,boolean encoded,CounterSource counters,IndexSink sink)throws Exception{
  validateRange(start,span);
  double[] times=new double[MAX_WINDOW];int[] values=new int[MAX_WINDOW],flags=new int[MAX_WINDOW];int used=0;
  long firstHost=0,count=0,currentTrigger=-1;double previous=-.005;
  double precedingBaseline=Double.NaN;
  CounterEvidence evidence=null;int priorNumber=-1;long priorSeconds=-1;
  JSONObject envelope=null;String previousConnection="";boolean priorRejected=false,breakEnvelope=true;int envelopeSamples=0,boundary=0;
  try(Lines samples=encoded?new Lines(RecordingSampleReader.open(samplesFactory.open())):new Lines(samplesFactory.open());Lines envelopes=new Lines(envelopesFactory.open())){
   String row;
   while((row=samples.next())!=null){
    if(count%8192==0)check(progress,count);
    long[] sample=RecordingStore.sampleFields(row);long trigger=sample[0];int sampleIndex=(int)sample[1];
    if(trigger!=currentTrigger){
     currentTrigger=trigger;priorRejected=false;
     while(true){check(progress,count);String next=envelopes.next();if(next==null)throw new IOException("Envelope provenance missing");envelope=new JSONObject(next);
      if(envelope.optLong("trigger_event_number")==trigger)break;if(!envelope.optBoolean("accepted"))priorRejected=true;}
     String connection=envelope.optString("connection_id");boolean changed=count>0&&!connection.equals(previousConnection);
     boolean gap=envelope.optBoolean("sequence_gap");boundary=count==0?RecordingStore.RENDERER_BOUNDARY:0;
     int number=envelope.optInt("envelope_number",-1);long seconds=envelope.optLong("device_seconds_raw",-1);
     if(gap && !changed && count>0 && counters!=null && evidence==null)evidence=counters.load();
     boolean accounted=gap && !changed && evidence!=null && priorSeconds>=0 && evidence.accountsFor(connection,priorNumber,number,priorSeconds,seconds);
     if(priorRejected)boundary|=RecordingStore.UNRESOLVED;
     if(gap)boundary|=accounted?RecordingStore.COUNTER_INTERLEAVE:RecordingStore.UNRESOLVED;
     priorNumber=number;priorSeconds=seconds;
     if(changed)boundary|=RecordingStore.CONNECTION_INTERRUPTION;
     breakEnvelope=(boundary&DISPLAY_BREAK)!=0;previousConnection=connection;envelopeSamples=Math.max(1,envelope.optString("payload_hex").length()/8);
    }
    long host=sample[3]-(long)(envelopeSamples-1)*5000000L;if(count==0)firstHost=host;
    double candidate=(host-firstHost)/1e9+sampleIndex*.005;
    double time=count==0?0:(sampleIndex==0&&breakEnvelope?Math.max(previous+.005,candidate):previous+.005);
    int marker=sampleIndex==0?boundary:0;previous=time;count++;
    if(sink!=null){
     sink.accept(time,(int)sample[2],marker | RecordingStore.qualityFlags(sample),precedingBaseline);
     precedingBaseline=DisplayPipeline.nextBaseline(precedingBaseline,(int)sample[2],(marker&DISPLAY_BREAK)!=0);
    }else if(time>=start&&time<=start+span){
     if(used>=MAX_WINDOW)throw new IOException("Waveform window exceeds the sample limit");
     times[used]=time;values[used]=(int)sample[2];flags[used]=marker | RecordingStore.qualityFlags(sample);used++;
    }else if(time>start+span)break;
    else precedingBaseline=DisplayPipeline.nextBaseline(precedingBaseline,(int)sample[2],(marker&DISPLAY_BREAK)!=0);
   }
   if(sink!=null){while(envelopes.next()!=null)check(progress,count);}
  }
  if(progress!=null)progress.update(count);
  return new Window(times,values,flags,used,precedingBaseline);
 }
 /** Reads the existing HistoryRecovery big-endian 16-byte index without rebuilding or importing it.
  * Times are the saved nominal ECG timeline, not independently verified wall-clock placement.
  * Provenance and gap flags are preserved exactly; raw source journals remain separate.
  */
 public static Window recoveredWindow(InputFactory timelineFactory,long entryBytes,double start,double span,Progress progress)throws IOException{
  validateRange(start,span);
  if(entryBytes<0||entryBytes%16!=0)throw new IOException("Recovered timeline has an incomplete sample record");
  double[] times=new double[MAX_WINDOW];int[] values=new int[MAX_WINDOW],flags=new int[MAX_WINDOW];int used=0;
  long count=0,rows=entryBytes/16;double previous=-1;
  double precedingBaseline=Double.NaN;
  check(progress,0);
  InputStream source=timelineFactory.open();if(source==null)throw new IOException("Recovered timeline is unavailable");
  try(DataInputStream in=new DataInputStream(new BufferedInputStream(source,65536))){
   for(;count<rows;count++){
    if(count%8192==0)check(progress,count);
    double time;int value,flag;
    try{time=in.readDouble();value=in.readInt();flag=in.readInt();}
    catch(EOFException truncated){throw new IOException("Recovered timeline ended before its declared sample count",truncated);}
    if(Double.isNaN(time)||Double.isInfinite(time)||time<0||time<=previous)
     throw new IOException("Recovered timeline sample times are invalid or unordered");
    previous=time;
    if(time>start+span)break;
    if(time>=start){
     if(used>=MAX_WINDOW)throw new IOException("Waveform window exceeds the sample limit");
     times[used]=time;values[used]=value;flags[used]=flag;used++;
    }else precedingBaseline=DisplayPipeline.nextBaseline(precedingBaseline,value,(flag&DISPLAY_BREAK)!=0);
   }
  }
  check(progress,count);
  return new Window(times,values,flags,used,precedingBaseline);
 }

 /** A partial recovered view is returned only after two complete, matching source reads. */
 static Window verifiedRecoveredWindow(InputFactory factory,long bytes,double start,double span,Progress progress)throws Exception{
  byte[] before=recoveryDigest(factory,bytes,progress);
  Window window=recoveredWindow(factory,bytes,start,span,progress);
  byte[] after=recoveryDigest(factory,bytes,progress);
  if(!java.security.MessageDigest.isEqual(before,after))throw new IOException("Recovered timeline changed during viewing");
  return window;
 }
 private static byte[] recoveryDigest(InputFactory factory,long bytes,Progress progress)throws Exception{
  java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");long read=0;byte[] buffer=new byte[65536];
  try(InputStream in=factory.open()){if(in==null)throw new IOException("Recovered timeline unavailable");int n;
   while((n=in.read(buffer))!=-1){check(progress,read);if(read>bytes-n)throw new IOException("Recovered timeline size changed");read+=n;digest.update(buffer,0,n);}
  }
  if(read!=bytes)throw new IOException("Recovered timeline size changed");return digest.digest();
 }
 private static void validateRange(double start,double span)throws IOException{
  if(start<0||Double.isNaN(start)||Double.isInfinite(start)||Double.isNaN(span)||Double.isInfinite(span)||span<=0||span>60||Double.isInfinite(start+span))throw new IOException("Invalid waveform range");
 }
 private ArchiveWaveform(){}
}

