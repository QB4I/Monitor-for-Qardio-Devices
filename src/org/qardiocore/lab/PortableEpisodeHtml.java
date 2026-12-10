package org.qardiocore.lab;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Writes a self-contained, offline HTML review of a bounded interval from the viewer index. */
public final class PortableEpisodeHtml {
 public static final double MAX_SELECTION_SECONDS=600.0;
 public static final double CONTEXT_SECONDS=5.0;
 public static final double MAX_INCLUDED_SECONDS=610.0;
 public static final long MAX_INCLUDED_RECORDS=122500L;
 public static final int OVERVIEW_BUCKETS=1200;
 private static final long RECORD_BYTES=16L;
 private static final double NOMINAL_STEP_SECONDS=0.005;
 private static final double STEP_TOLERANCE_SECONDS=0.000001;

 public interface Cancellation { boolean cancelled(); }
 public static final class Context {
  public String sessionId="",deviceLabel="",serial="",firmware="",sourceType="";
  public long recordingStartedWallMs,recordingEndedWallMs,totalIndexedSamples,firstHostMonotonicNs;
  public double nominalSampleRateHz=200.0;
  public boolean recoveredIndex;
 }
 public static final class Marker {
  public final double seconds;
  public final int flags;
  public final long event;
  public Marker(double seconds,int flags,long event){this.seconds=seconds;this.flags=flags;this.event=event;}
 }
 public static final class Result {
  public final long sampleCount,selectedSampleCount;
  public final long minimum,maximum,selectedMinimum,selectedMaximum;
  public final int gapMarkers,bucketCount;
  public final double firstSampleSeconds,lastSampleSeconds,includedStartSeconds,includedEndSeconds;
  Result(long n,long sn,long min,long max,long smin,long smax,int gaps,int bins,double first,double last,double lo,double hi){
   sampleCount=n;selectedSampleCount=sn;minimum=min;maximum=max;selectedMinimum=smin;selectedMaximum=smax;gapMarkers=gaps;bucketCount=bins;firstSampleSeconds=first;lastSampleSeconds=last;includedStartSeconds=lo;includedEndSeconds=hi;
  }
 }
 private static final class Buckets {
  final long[] min,max,count;final double[] minAt,maxAt;final int[] flags;
  Buckets(int n){min=new long[n];max=new long[n];count=new long[n];minAt=new double[n];maxAt=new double[n];flags=new int[n];}
  void add(int i,double t,int v,int f){if(count[i]==0){min[i]=max[i]=v;minAt[i]=maxAt[i]=t;}else{if(v<min[i]){min[i]=v;minAt[i]=t;}if(v>max[i]){max[i]=v;maxAt[i]=t;}}count[i]++;flags[i]|=f;}
 }
 private PortableEpisodeHtml(){}

 public static Result write(File destination,File timeline,long totalRecords,double fullDuration,
   double selectedStart,double selectedEnd,Context context,List<Marker> markers,Cancellation cancellation)throws IOException {
  if(destination==null||timeline==null||context==null)throw new IOException("Episode export input is unavailable");
  if(!finite(fullDuration)||fullDuration<0||!finite(selectedStart)||!finite(selectedEnd)||selectedStart<0||selectedEnd<=selectedStart||selectedEnd>fullDuration+1e-9)throw new IOException("Choose an interval inside the indexed recording");
  if(selectedEnd-selectedStart>MAX_SELECTION_SECONDS+1e-9)throw new IOException("Selected interval exceeds ten minutes");
  double lo=Math.max(0,selectedStart-CONTEXT_SECONDS),hi=Math.min(fullDuration,selectedEnd+CONTEXT_SECONDS);
  if(hi-lo>MAX_INCLUDED_SECONDS+1e-9)throw new IOException("Included interval exceeds its bound");
  if(totalRecords<0||totalRecords>Long.MAX_VALUE/RECORD_BYTES||timeline.length()!=totalRecords*RECORD_BYTES)throw new IOException("Viewer index length is invalid");
  final long selectedLo,selectedHi,first,last;
  try(RandomAccessFile index=new RandomAccessFile(timeline,"r")){
   selectedLo=lowerBound(index,totalRecords,selectedStart,false);selectedHi=lowerBound(index,totalRecords,selectedEnd,true);
   first=lowerBound(index,totalRecords,lo,false);last=lowerBound(index,totalRecords,hi,true);
   validateAdjacent(index,totalRecords,selectedLo);validateAdjacent(index,totalRecords,selectedHi);validateAdjacent(index,totalRecords,first);validateAdjacent(index,totalRecords,last);
  }
  long selectedCount=selectedHi-selectedLo,count=last-first;
  if(selectedCount<=0||count<=0)throw new IOException("Selected interval contains no indexed ECG samples");
  if(count>MAX_INCLUDED_RECORDS)throw new IOException("Included ECG sample count exceeds its bound");
  int bins=(int)Math.max(1,Math.min((long)OVERVIEW_BUCKETS,count));
  Buckets bucket=new Buckets(bins);File parent=destination.getParentFile();
  if(parent==null||(!parent.isDirectory()&&!parent.mkdirs()))throw new IOException("Could not create episode export folder");
  if(destination.exists())throw new IOException("Episode export destination already exists");
  File partial=File.createTempFile("episode-",".partial",parent);boolean committed=false;
  try{
   Result result;
   try(FileOutputStream raw=new FileOutputStream(partial);BufferedWriter out=new BufferedWriter(new OutputStreamWriter(raw,StandardCharsets.UTF_8),65536);
       RandomAccessFile index=new RandomAccessFile(timeline,"r")){
    check(cancellation);double firstTime=readTime(index,first),lastTime=readTime(index,last-1);if(firstTime<lo-1e-9||lastTime>hi+1e-9)throw new IOException("Viewer index boundary search returned an out-of-range row");
    long min=Long.MAX_VALUE,max=Long.MIN_VALUE,smin=Long.MAX_VALUE,smax=Long.MIN_VALUE;int gapCount=0;
    htmlStart(out);
    out.write("<script id=\"episode-data\" type=\"application/json\">");
    out.write("{\"schemaVersion\":1,\"context\":");writeContext(out,context);
    out.write(",\"selection\":{\"selectedStartSeconds\":");number(out,selectedStart);
    out.write(",\"selectedEndSeconds\":");number(out,selectedEnd);
    out.write(",\"selectedDurationSeconds\":");number(out,selectedEnd-selectedStart);
    out.write(",\"includedStartSeconds\":");number(out,lo);
    out.write(",\"includedEndSeconds\":");number(out,hi);
    out.write(",\"contextSecondsEachSide\":");number(out,CONTEXT_SECONDS);
    out.write(",\"endpointRule\":");jsonString(out,"Samples at both selected index-time endpoints are included when present; context is clipped to the indexed recording bounds.");
    out.write(",\"selectedSampleCount\":");out.write(Long.toString(selectedCount));
    out.write(",\"includedSampleCount\":");out.write(Long.toString(count));
    out.write(",\"firstIncludedSampleSeconds\":");number(out,firstTime);
    out.write(",\"lastIncludedSampleSeconds\":");number(out,lastTime);
    out.write(",\"timeBasis\":");jsonString(out,"RecordingStore.Index-relative seconds. See timeMapping for the source index basis; selection bounds are separate from context wall-clock fields.");
    out.write("},\"unit\":");jsonString(out,"raw signed difference counts");
    out.write(",\"nominalSampleRateHz\":");number(out,context.nominalSampleRateHz);
    writeTimeMapping(out,context);
    out.write(",\"flagLegend\":{\"1\":\"unresolved_transport\",\"2\":\"renderer_boundary\",\"4\":\"recovered_boundary\",\"8\":\"connection_interruption\",\"16\":\"counter_interleave\"}");
    out.write(",\"gaps\":[");
    boolean firstGap=true;double previousTime=Double.NaN;
    for(long row=first;row<last;row++){
     checkEvery(cancellation,row-first);index.seek(row*RECORD_BYTES);double t=index.readDouble();int value=index.readInt(),flags=index.readInt();
     if(!finite(t)||t<lo-1e-9||t>hi+1e-9||row>first&&t<=previousTime)throw new IOException("Viewer index times are not strictly increasing or within the included bounds");
     int b=bucket(t,lo,hi,bins);bucket.add(b,t,value,flags);min=Math.min(min,value);max=Math.max(max,value);
     if(t>=selectedStart&&t<=selectedEnd){smin=Math.min(smin,value);smax=Math.max(smax,value);}
     double delta=row==first?Double.NaN:t-previousTime;
     boolean elapsedGap=row>first&&delta>NOMINAL_STEP_SECONDS+STEP_TOLERANCE_SECONDS;
     boolean marker=flags!=0;
     if(marker||elapsedGap){
      if(!firstGap)out.write(",");
      firstGap=false;gapCount++;
      out.write("{\"atSeconds\":");number(out,t);
      out.write(",\"fromSeconds\":");if(row==first)out.write("null");else number(out,previousTime);
      out.write(",\"deltaSeconds\":");if(row==first)out.write("null");else number(out,delta);
      out.write(",\"flags\":");out.write(Integer.toString(flags));
      out.write(",\"eventNumber\":");long event=eventAt(markers,t);if(event<0)out.write("null");else out.write(Long.toString(event));
      out.write(",\"elapsedGap\":");out.write(Boolean.toString(elapsedGap));
      out.write(",\"kind\":");jsonString(out,kind(flags,elapsedGap,row==first));out.write("}");
     }
     previousTime=t;
    }
    out.write("],\"overview\":[");
    for(int i=0;i<bins;i++){
     if(i>0)out.write(",");
     out.write("{\"startSeconds\":");number(out,lo+(hi-lo)*i/bins);
     out.write(",\"endSeconds\":");number(out,lo+(hi-lo)*(i+1)/bins);
     if(bucket.count[i]==0)out.write(",\"min\":null,\"max\":null,\"minAtSeconds\":null,\"maxAtSeconds\":null");
     else{out.write(",\"min\":");out.write(Long.toString(bucket.min[i]));out.write(",\"max\":");out.write(Long.toString(bucket.max[i]));out.write(",\"minAtSeconds\":");number(out,bucket.minAt[i]);out.write(",\"maxAtSeconds\":");number(out,bucket.maxAt[i]);}
     out.write(",\"flags\":");out.write(Integer.toString(bucket.flags[i]));out.write("}");
    }
    out.write("],\"rawSamples\":[");
    for(long row=first;row<last;row++){
     checkEvery(cancellation,row-first);index.seek(row*RECORD_BYTES);double t=index.readDouble();int value=index.readInt(),flags=index.readInt();
     if(row>first)out.write(",");out.write("[");number(out,t);out.write(",");out.write(Integer.toString(value));out.write(",");out.write(Integer.toString(flags));out.write("]");
    }
    out.write("]}</script>");htmlEnd(out);out.flush();raw.getFD().sync();
    result=new Result(count,selectedCount,min,max,smin,smax,gapCount,bins,firstTime,lastTime,lo,hi);
   }
   if(cancellation!=null&&cancellation.cancelled())throw new IOException("Episode export cancelled");
   if(destination.exists()||!partial.renameTo(destination))throw new IOException("Could not finalize episode HTML without overwriting a file");
   committed=true;return result;
  }finally{if(!committed)partial.delete();}
 }

 /** Binary search trusts the production index global monotonic construction; probes, adjacent search bounds and every selected row are checked. */
 private static long lowerBound(RandomAccessFile f,long n,double t,boolean inclusive)throws IOException{
  if(!finite(t))throw new IOException("Non-finite viewer-index search bound");long lo=0,hi=n;while(lo<hi){long m=(lo+hi)>>>1;f.seek(m*RECORD_BYTES);double at=f.readDouble();if(!finite(at))throw new IOException("Non-finite viewer-index probe");if(inclusive?at<=t:at<t)lo=m+1;else hi=m;}return lo;
 }
 private static void validateAdjacent(RandomAccessFile f,long n,long position)throws IOException{
  if(n==0)return;if(position<0||position>n)throw new IOException("Viewer index search position is invalid");
  if(position==0){if(!finite(readTime(f,0)))throw new IOException("Non-finite viewer index endpoint");return;}
  if(position==n){if(!finite(readTime(f,n-1)))throw new IOException("Non-finite viewer index endpoint");return;}
  double before=readTime(f,position-1),after=readTime(f,position);if(!finite(before)||!finite(after)||before>=after)throw new IOException("Viewer index is not monotonic at a selected boundary");
 }
 private static double readTime(RandomAccessFile f,long row)throws IOException{f.seek(row*RECORD_BYTES);return f.readDouble();}
 private static int bucket(double t,double lo,double hi,int n){if(n<=1||hi<=lo)return 0;int i=(int)((t-lo)/(hi-lo)*n);return Math.max(0,Math.min(n-1,i));}
 private static long eventAt(List<Marker> markers,double t){if(markers==null)return -1;int lo=0,hi=markers.size();while(lo<hi){int mid=(lo+hi)>>>1;if(markers.get(mid).seconds<t-1e-8)lo=mid+1;else hi=mid;}if(lo<markers.size()&&Math.abs(markers.get(lo).seconds-t)<=1e-8)return markers.get(lo).event;return -1;}
 private static String kind(int flags,boolean elapsedGap,boolean first){
  if((flags&RecordingStore.UNRESOLVED)!=0)return "unresolved_transport_boundary";
  if((flags&RecordingStore.CONNECTION_INTERRUPTION)!=0)return "connection_interruption";
  if((flags&RecordingStore.COUNTER_INTERLEAVE)!=0)return "counter_interleave_boundary";
  if((flags&RecordingStore.RECOVERED)!=0)return "recovered_boundary";
  if(first&&(flags&RecordingStore.RENDERER_BOUNDARY)!=0)return "included_range_start";
  if(elapsedGap)return "time_discontinuity_unclassified";
  return "renderer_boundary";
 }
 private static void writeContext(BufferedWriter out,Context c)throws IOException{
  out.write("{\"sessionId\":");jsonString(out,c.sessionId);out.write(",\"deviceLabel\":");jsonString(out,c.deviceLabel);
  out.write(",\"serial\":");jsonString(out,c.serial);out.write(",\"firmware\":");jsonString(out,c.firmware);
  out.write(",\"sourceType\":");jsonString(out,c.sourceType);out.write(",\"recordingStartedWallMs\":");out.write(Long.toString(c.recordingStartedWallMs));
  out.write(",\"recordingEndedWallMs\":");out.write(Long.toString(c.recordingEndedWallMs));out.write(",\"totalIndexedSamples\":");out.write(Long.toString(c.totalIndexedSamples));out.write(",\"indexKind\":");jsonString(out,c.recoveredIndex?"RECOVERED_SAMPLE_POSITION":"HOST_ARRIVAL_ANCHORED");out.write("}");
 }
 private static void writeTimeMapping(BufferedWriter out,Context c)throws IOException{
  out.write(",\"timeMapping\":{\"basis\":");
  jsonString(out,c.recoveredIndex? "Recovered viewer-index sample-position projection with nominal 5 ms spacing; not elapsed wall time and not an exact device clock." : "Original viewer index: host-monotonic arrival anchor at the first indexed ECG sample and segment boundaries, with nominal 5 ms sample spacing; not an exact device clock.");
  out.write(",\"hostArrivalAnchorMonotonicNs\":");if(c.recoveredIndex)out.write("null");else out.write(Long.toString(c.firstHostMonotonicNs));
  out.write(",\"hostArrivalProvenance\":");jsonString(out,"Per-sample host-arrival timestamps remain in the original sample journal and event journal; this episode exports index coordinates separately.");
  out.write(",\"wallClockProjection\":");jsonString(out,"No exact wall-clock time is inferred from index seconds. Recording start and end wall times are context only.");out.write("}");
 }
 private static void jsonString(BufferedWriter out,String s)throws IOException{
  if(s==null)s="";out.write('"');
  for(int i=0;i<s.length();i++){char c=s.charAt(i);switch(c){case '"':out.write("\\\"");break;case '\\':out.write("\\\\");break;case '<':out.write("\\u003c");break;case '>':out.write("\\u003e");break;case '&':out.write("\\u0026");break;case '\b':out.write("\\b");break;case '\f':out.write("\\f");break;case '\n':out.write("\\n");break;case '\r':out.write("\\r");break;case '\t':out.write("\\t");break;default:if(c<0x20||c==0x2028||c==0x2029){out.write(String.format(java.util.Locale.US,"\\u%04x",(int)c));}else out.write(c);}}
  out.write('"');
 }
 private static void number(BufferedWriter out,double d)throws IOException{if(!finite(d))throw new IOException("Non-finite episode time");out.write(Double.toString(d));}
 private static boolean finite(double d){return !Double.isNaN(d)&&!Double.isInfinite(d);}
 private static void check(Cancellation c)throws IOException{if(Thread.currentThread().isInterrupted()||c!=null&&c.cancelled())throw new IOException("Episode export cancelled");}
 private static void checkEvery(Cancellation c,long row)throws IOException{if((row&8191)==0)check(c);}
 private static void htmlStart(BufferedWriter o)throws IOException{
  o.write("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'none'; base-uri 'none'; form-action 'none'\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Portable ECG episode</title><style>");
  o.write("body{font:16px system-ui,sans-serif;margin:1rem auto;padding:0 1rem;max-width:1100px;color:#17202a;background:#fff}h1{font-size:1.35rem}p{line-height:1.45}.meta{background:#f1f4f7;padding:.8rem;border-radius:.6rem}.row{display:flex;gap:1rem;flex-wrap:wrap;align-items:center;margin:.7rem 0}label{display:flex;gap:.5rem;align-items:center}input{max-width:16rem}canvas{width:100%;height:180px;border:1px solid #bbc5ce;border-radius:.4rem;touch-action:none}.detail{height:340px}.caption{font-size:.9rem;color:#405060}.warn{font-weight:600}button{padding:.45rem .8rem}");
  o.write("</style></head><body><h1>Portable ECG episode viewer</h1><div id=\"meta\" class=\"meta\"></div><p class=\"caption\">Raw signed difference counts. Time is relative to the recording index; it is not an exact device clock. Context samples before and after the selected interval are shown in gray.</p><div class=\"row\"><button id=\"zoomOut\">Zoom out</button><button id=\"zoomIn\">Zoom in</button><button id=\"reset\">Reset view</button><label>Horizontal zoom <input id=\"hz\" type=\"range\" min=\"0\" max=\"1000\" value=\"1000\"></label><label>Horizontal position <input id=\"pan\" type=\"range\" min=\"0\" max=\"1000\" value=\"0\"></label><label>Vertical gain <input id=\"vg\" type=\"range\" min=\"1\" max=\"16\" value=\"1\"></label></div><h2>Min/max overview</h2><canvas id=\"overview\"></canvas><h2>Full-resolution selected interval and context</h2><canvas id=\"wave\" class=\"detail\"></canvas><div id=\"cursor\" class=\"caption\">Move over the waveform for an index-time raw-count readout.</div><div id=\"status\" class=\"caption\"></div>");
 }
 private static void htmlEnd(BufferedWriter o)throws IOException{
  o.write("<script>const model=JSON.parse(document.getElementById('episode-data').textContent);const sel=model.selection,rows=model.rawSamples,bins=model.overview,gaps=model.gaps;const meta=document.getElementById('meta');meta.textContent='Session '+model.context.sessionId+' | '+model.context.deviceLabel+' | '+model.context.firmware+' | selected '+sel.selectedStartSeconds.toFixed(3)+'-'+sel.selectedEndSeconds.toFixed(3)+' s | included '+sel.includedStartSeconds.toFixed(3)+'-'+sel.includedEndSeconds.toFixed(3)+' s | '+sel.selectedSampleCount+' selected raw samples';document.getElementById('status').textContent=model.gaps.length+' explicit gap/boundary markers; '+model.unit+'. Selection and context are separate fields in the embedded data. No missing samples are interpolated.';const ov=document.getElementById('overview'),wv=document.getElementById('wave'),hz=document.getElementById('hz'),pan=document.getElementById('pan'),vg=document.getElementById('vg'),cursor=document.getElementById('cursor');let viewSpan=sel.includedEndSeconds-sel.includedStartSeconds,viewStart=sel.includedStartSeconds,dragX=null;function fit(c){const r=c.getBoundingClientRect(),d=window.devicePixelRatio||1;c.width=Math.max(1,Math.round(r.width*d));c.height=Math.max(1,Math.round(r.height*d));const x=c.getContext('2d');x.setTransform(d,0,0,d,0,0);return {x,w:r.width,h:r.height};}function shade(x,w,h,lo=sel.includedStartSeconds,hi=sel.includedEndSeconds){if(hi<=lo)return;const a=Math.max(sel.selectedStartSeconds,lo),b=Math.min(sel.selectedEndSeconds,hi);x.fillStyle='#e7edf2';if(b<=a){x.fillRect(0,0,w,h);return;}if(a>lo)x.fillRect(0,0,w*(a-lo)/(hi-lo),h);if(b<hi)x.fillRect(w*(b-lo)/(hi-lo),0,w*(hi-b)/(hi-lo),h);}function drawOverview(){const q=fit(ov),x=q.x,w=q.w,h=q.h;x.clearRect(0,0,w,h);shade(x,w,h);let scale=1;for(const b of bins)if(b.min!==null)scale=Math.max(scale,Math.abs(b.min),Math.abs(b.max));x.strokeStyle='#176b87';x.lineWidth=1;for(const b of bins){if(b.min===null)continue;const px=w*(b.startSeconds-sel.includedStartSeconds)/(sel.includedEndSeconds-sel.includedStartSeconds),y0=h/2-b.min/scale*h*.42,y1=h/2-b.max/scale*h*.42;x.beginPath();x.moveTo(px,y0);x.lineTo(px,y1);x.stroke();}for(const g of gaps){const px=w*(g.atSeconds-sel.includedStartSeconds)/(sel.includedEndSeconds-sel.includedStartSeconds);x.strokeStyle=g.elapsedGap?'#c0392b':'#8754a1';x.setLineDash(g.elapsedGap?[5,3]:[2,4]);x.beginPath();x.moveTo(px,0);x.lineTo(px,h);x.stroke();}x.setLineDash([]);}function drawWave(){const q=fit(wv),x=q.x,w=q.w,h=q.h;x.clearRect(0,0,w,h);const end=viewStart+viewSpan;shade(x,w,h,viewStart,end);let max=1;for(const r of rows)if(r[0]>=viewStart&&r[0]<=end)max=Math.max(max,Math.abs(r[1]));max=max/Math.max(1,Number(vg.value));x.strokeStyle='#176b87';x.lineWidth=1.2;x.beginPath();let open=false,prev=null;for(const r of rows){const t=r[0];if(t<viewStart||t>end)continue;const delta=prev===null?0:t-prev[0],breakLine=prev===null||r[2]!==0||delta>0.005001;if(breakLine){if(open)x.stroke();x.beginPath();open=false;}const px=w*(t-viewStart)/viewSpan,py=h/2-r[1]/max*(h*.42);if(!open){x.moveTo(px,py);open=true;}else x.lineTo(px,py);prev=r;}if(open)x.stroke();for(const g of gaps){if(g.atSeconds<viewStart||g.atSeconds>end)continue;const px=w*(g.atSeconds-viewStart)/viewSpan;x.strokeStyle=g.elapsedGap?'#c0392b':'#8754a1';x.setLineDash(g.elapsedGap?[5,3]:[2,4]);x.beginPath();x.moveTo(px,0);x.lineTo(px,h);x.stroke();}x.setLineDash([]);x.fillStyle='#283747';x.font='12px system-ui';x.fillText(viewStart.toFixed(3)+' s',6,h-6);x.fillText(end.toFixed(3)+' s',Math.max(6,w-78),h-6);}function setView(){const all=sel.includedEndSeconds-sel.includedStartSeconds,min=.1;const fraction=Number(hz.value)/1000;viewSpan=min*Math.pow(all/min,fraction);if(fraction>=.999)viewSpan=all;const movable=Math.max(0,all-viewSpan);viewStart=sel.includedStartSeconds+movable*Number(pan.value)/1000;drawWave();}hz.addEventListener('input',setView);pan.addEventListener('input',setView);vg.addEventListener('input',drawWave);document.getElementById('zoomIn').onclick=()=>{hz.value=Math.max(0,Number(hz.value)-100);setView();};document.getElementById('zoomOut').onclick=()=>{hz.value=Math.min(1000,Number(hz.value)+100);setView();};document.getElementById('reset').onclick=()=>{hz.value=1000;pan.value=0;vg.value=1;setView();};wv.addEventListener('pointerdown',e=>{dragX=e.clientX;wv.setPointerCapture(e.pointerId);});wv.addEventListener('pointermove',e=>{if(dragX!==null){const dx=e.clientX-dragX;dragX=e.clientX;const movable=Math.max(0,sel.includedEndSeconds-sel.includedStartSeconds-viewSpan);viewStart=Math.max(sel.includedStartSeconds,Math.min(sel.includedEndSeconds-viewSpan,viewStart-dx/Math.max(1,wv.clientWidth)*viewSpan));pan.value=movable?Math.round(1000*(viewStart-sel.includedStartSeconds)/movable):0;drawWave();return;}const rect=wv.getBoundingClientRect(),target=viewStart+(e.clientX-rect.left)/Math.max(1,rect.width)*viewSpan;let lo=0,hi=rows.length;while(lo<hi){const m=(lo+hi)>>>1;if(rows[m][0]<target)lo=m+1;else hi=m;}const row=lo>=rows.length?rows[rows.length-1]:lo>0&&Math.abs(rows[lo-1][0]-target)<Math.abs(rows[lo][0]-target)?rows[lo-1]:rows[lo];let gap=null;for(const g of gaps)if(g.elapsedGap&&g.fromSeconds!==null&&target>g.fromSeconds&&target<g.atSeconds){gap=g;break;}cursor.textContent=gap?'No sample at index time '+target.toFixed(3)+' s; nearest recorded sample at '+row[0].toFixed(3)+' s is '+row[1]+' counts. Gap flags '+gap.flags:'Nearest recorded sample to index time '+target.toFixed(3)+' s is '+row[0].toFixed(3)+' s: '+row[1]+' counts; boundary flags '+row[2];});wv.addEventListener('pointerup',()=>{dragX=null;});wv.addEventListener('pointercancel',()=>{dragX=null;});wv.addEventListener('lostpointercapture',()=>{dragX=null;});wv.addEventListener('wheel',e=>{e.preventDefault();hz.value=Math.max(0,Math.min(1000,Number(hz.value)+(e.deltaY>0?40:-40)));setView();},{passive:false});window.addEventListener('resize',()=>{drawOverview();drawWave();});drawOverview();setView();</script></body></html>");
 }
}