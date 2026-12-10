package org.qardiocore.lab;
import android.content.Context;import android.graphics.*;import android.view.View;import android.view.MotionEvent;import android.view.ScaleGestureDetector;
/** Latest bounded provisional display. No paced FIFO and no archive writes. */
public final class ProductWaveView extends View {
 public interface WindowListener{void changed(int seconds);}
 private WindowListener windowListener;private final ScaleGestureDetector scaleGesture;private float gestureSeconds;public void windowListener(WindowListener listener){windowListener=listener;}
 public interface DrawListener{void drawn();}
 public interface TraceListener{void trace(int[] raw,float[] shown,int[] gaps,double gain,String mode,int viewport,long drawNs,long sourceNs,int offsetSamples);}
 private TraceListener traceListener;private long lastTraceNs,traceSourceNs;private int[] plottedRaw=new int[0];public void traceListener(TraceListener l){traceListener=l;}
 private DrawListener drawListener;public void drawListener(DrawListener listener){drawListener=listener;}
 private final int[] values=new int[6180],flags=new int[6180];private int head,count;private boolean gapNext=true,stale=true,raw;private final Paint p=new Paint(3);private final DisplayPipeline display=new DisplayPipeline();private AdaptiveDisplayCalibration.Snapshot adaptive;private float[] plotted=new float[0];private int[] breaks=new int[0];private int visibleSamples=1600;private String displayMode="Auto";private double gain=100;private boolean normalLine;private int surface=Color.rgb(247,250,248),grid=Color.rgb(235,242,237),major=Color.rgb(216,230,222),ink=Color.rgb(15,102,72);private boolean offline,stopped,pendingVisible,unresolvedVisible,confirmedGapVisible;private String emptyLabel="Waiting for fresh ECG…",summaryText="Live ECG preview";
 public ProductWaveView(Context c){super(c);scaleGesture=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){public boolean onScaleBegin(ScaleGestureDetector d){gestureSeconds=visibleSamples/200f;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);return true;}public boolean onScale(ScaleGestureDetector d){float factor=d.getScaleFactor();if(Float.isNaN(factor)||Float.isInfinite(factor)||factor<=0)return false;gestureSeconds=Math.max(2,Math.min(30,gestureSeconds/factor));int selected=Math.round(gestureSeconds);if(selected*200!=visibleSamples){seconds(selected);if(windowListener!=null)windowListener.changed(selected);}return true;}});setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);updateAccessibilityDescription();}
 @Override public boolean onTouchEvent(MotionEvent event){if(event.getPointerCount()>1&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);scaleGesture.onTouchEvent(event);if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL){if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);if(event.getActionMasked()==MotionEvent.ACTION_UP&&!scaleGesture.isInProgress())performClick();}return true;}
 @Override public boolean performClick(){super.performClick();return true;}
 public void colors(int s,int g){surface=s;grid=g;major=g;ink=((s>>16)&255)<80?Color.rgb(99,245,182):Color.rgb(15,102,72);invalidate();}
 public void theme(DesignTokens t){surface=t.surface;grid=t.gridMinor;major=t.gridMajor;ink=t.trace;invalidate();}
 public void offline(boolean value){offline=value;updateAccessibilityDescription();}
 public void calibration(AdaptiveDisplayCalibration.Snapshot value){if(adaptive!=value){adaptive=value;if(count>0)rebuild();}}
 public void summary(String value){summaryText=value==null?"Live ECG preview":value;updateAccessibilityDescription();}
 private void updateAccessibilityDescription(){StringBuilder text=new StringBuilder(summaryText);if(pendingVisible)text.append(" Continuity is being checked at a boundary; the display remains separated there and does not infer missing ECG.");if(unresolvedVisible)text.append(" Continuity could not be verified before the connection ended; no missing ECG is inferred.");if(confirmedGapVisible)text.append(" A confirmed ECG gap remains separated; missing samples are not displayed.");text.append(stopped?" Recording ended; this preview is not live.":offline?" Offline replay, not a new device recording.":" Live preview; saved ECG is checked separately.").append(" No diagnosis or calibrated amplitude.");setContentDescription(text.toString());}
 public void emptyLabel(String value){emptyLabel=value;}
 public void normalLine(boolean value){normalLine=value;invalidate();}
 public void seconds(int seconds){int n=Math.max(400,Math.min(6000,seconds*200));if(n!=visibleSamples){visibleSamples=n;rebuild();}}
 public void displayMode(String mode){if(!mode.equals(displayMode)){displayMode=mode;raw=mode.equals("Raw");display.reset();rebuild();}}
 public void raw(boolean enabled){raw=enabled;rebuild();}
 public void clear(){head=count=0;gapNext=true;stale=true;stopped=false;adaptive=null;display.reset();plotted=new float[0];pendingVisible=unresolvedVisible=confirmedGapVisible=false;updateAccessibilityDescription();invalidate();}
 public void stale(boolean value){if(stale!=value){stale=value;invalidate();}}
 public void stopped(boolean value){if(value&&count>0)stale(false);if(stopped!=value){stopped=value;updateAccessibilityDescription();}}
 public void gap(){gapNext=true;}
 public void append(int[] a,boolean gap){gapNext|=gap;for(int v:a){values[head]=v;flags[head]=gapNext&&count>0?LiveTail.CONFIRMED_ECG_GAP:0;gapNext=false;head=(head+1)%values.length;count=Math.min(count+1,values.length);}stale=false;rebuild();}
 public void replace(int[] a,int[] gaps){replace(a,gaps,adaptive,android.os.SystemClock.elapsedRealtimeNanos());}
 public void replace(int[] a,int[] gaps,AdaptiveDisplayCalibration.Snapshot calibration,long sourceNs){adaptive=calibration;traceSourceNs=sourceNs;head=count=0;for(int i=Math.max(0,a.length-values.length);i<a.length;i++){values[head]=a[i];flags[head]=gaps[i];head=(head+1)%values.length;count++;}stale=!PreviewFreshness.fresh(android.os.SystemClock.elapsedRealtimeNanos(),sourceNs);rebuild();}
 public void refreshFreshness(long now){stale(!PreviewFreshness.fresh(now,traceSourceNs));}
 public void drain(){rebuild();}
 /** Raw inspection keeps its zero reference and an independent bounded percentile range. */
 private static double rawRange(int[] samples,int[] flags){
  double[] absolute=new double[samples.length];int eligible=0;
  for(int i=0;i<samples.length;i++)if((flags[i]&LiveTail.REJECTED_PREVIEW)==0)absolute[eligible++]=Math.abs((long)samples[i]);
  if(eligible==0)return 100;
  java.util.Arrays.sort(absolute,0,eligible);
  return Math.max(8,absolute[(int)((eligible-1)*.995)]*1.15);
 }
 private void rebuild(){
  boolean stable=adaptive!=null&&!offline&&!raw;
  int n=Math.min(count,visibleSamples+(stable?LiveDisplayProjection.CONTEXT:0));
  int[] a=new int[n],allBreaks=new int[n];
  for(int i=0;i<n;i++){int at=(head-n+i+values.length)%values.length;a[i]=values[at];allBreaks[i]=flags[at];}
  float[] all;
  if(stable){
   all=LiveDisplayProjection.render(a,allBreaks,false);
   gain=displayMode.equals("Fixed")?1000:adaptive.displayGain;
  }else if(adaptive!=null&&!offline){
   all=AdaptiveDisplayCalibration.render(a,allBreaks,raw,adaptive);
   gain=raw?rawRange(a,allBreaks):displayMode.equals("Fixed")?1000:adaptive.displayGain;
  }else{
   all=new DisplayPipeline().process(a,allBreaks,raw);
  }
  LiveTail.hideRejected(all,allBreaks);
  if(adaptive==null||offline)gain=displayMode.equals("Fixed")?1000:display.gain(all);
  int from=Math.max(0,n-visibleSamples);
  plottedRaw=java.util.Arrays.copyOfRange(a,from,n);breaks=java.util.Arrays.copyOfRange(allBreaks,from,n);
  plotted=java.util.Arrays.copyOfRange(all,from,n);pendingVisible=unresolvedVisible=confirmedGapVisible=false;for(int state:breaks){pendingVisible|=LiveTail.isPendingContinuity(state);unresolvedVisible|=LiveTail.isUnresolvedContinuity(state);confirmedGapVisible|=LiveTail.isConfirmedGap(state);}updateAccessibilityDescription();invalidate();
 }
 @Override protected void onDraw(Canvas c){
  c.drawColor(surface);p.setStrokeWidth(1);p.setColor(grid);float step=24*getResources().getDisplayMetrics().density;
  for(float x=0;x<getWidth();x+=step){p.setColor(Math.round(x/step)%5==0?major:grid);c.drawLine(x,0,x,getHeight(),p);}
  for(float y=0;y<getHeight();y+=step){p.setColor(Math.round(y/step)%5==0?major:grid);c.drawLine(0,y,getWidth(),y,p);}
  if(stale||count==0){p.setColor(ink);p.setTextSize(15*getResources().getDisplayMetrics().scaledDensity);c.drawText(emptyLabel,16*getResources().getDisplayMetrics().density,getHeight()/2f,p);return;}
  p.setColor(ink);p.setStrokeWidth(getResources().getDisplayMetrics().density*(normalLine?1.7f:1f));boolean prior=false;float px=0,py=0;
  for(int i=0;i<plotted.length;i++){
   if(Float.isNaN(plotted[i])){prior=false;continue;}
   float x=(visibleSamples-plotted.length+i)*getWidth()/(float)(visibleSamples-1),y=(float)(getHeight()/2-plotted[i]/gain*getHeight()*.4);
   if(LiveTail.breaksDisplayedLine(breaks[i]))prior=false;
   if(prior)c.drawLine(px,py,x,y,p);prior=true;px=x;py=y;
  }
  drawContinuityLabel(c);
  if(drawListener!=null)drawListener.drawn();long now=android.os.SystemClock.elapsedRealtimeNanos();
  if(!offline&&traceListener!=null&&now-lastTraceNs>=2000000000L){lastTraceNs=now;int from=Math.max(0,plotted.length-400);traceListener.trace(java.util.Arrays.copyOfRange(plottedRaw,from,plottedRaw.length),java.util.Arrays.copyOfRange(plotted,from,plotted.length),java.util.Arrays.copyOfRange(breaks,from,breaks.length),gain,raw?"Raw":displayMode,visibleSamples,now,traceSourceNs,adaptive!=null&&!offline&&!raw?LiveDisplayProjection.CONTEXT:0);}
 }
 private void drawContinuityLabel(Canvas canvas){
  String label=pendingVisible?"Checking ECG continuity":unresolvedVisible?"Continuity unverified":confirmedGapVisible?"Confirmed ECG gap":null;
  if(label==null)return;
  float density=getResources().getDisplayMetrics().density;p.setTextSize(12*getResources().getDisplayMetrics().scaledDensity);p.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));
  float pad=8*density,h=24*density,w=p.measureText(label)+pad*2,left=8*density,top=8*density;
  p.setColor(Color.rgb(250,237,210));canvas.drawRoundRect(new RectF(left,top,left+w,top+h),6*density,6*density,p);
  p.setColor(Color.rgb(102,72,20));canvas.drawText(label,left+pad,top+h*.68f,p);p.setTypeface(Typeface.DEFAULT);
 }
}
