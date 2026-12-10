package org.qardiocore.lab;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** One bounded, explicitly original-live ECG window; missing intervals are never joined. */
final class ArchiveWaveView extends View {
 private final ArchiveWaveform.Window window;
 private final double start,span;
 private final DesignTokens theme;
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 private float[] shown;
 private double gain;private final boolean recovered;
 ArchiveWaveView(Context c,ArchiveWaveform.Window w,double start,double span,DesignTokens t,boolean recovered){
  super(c);this.window=w;this.start=start;this.span=span;theme=t;
  this.recovered=recovered;setRaw(false);
 }
 void setRaw(boolean raw){
  ArchiveWaveform.Window w=window;
  int[] values=java.util.Arrays.copyOf(w.value,w.count),flags=java.util.Arrays.copyOf(w.flags,w.count);
  for(int i=0;i<flags.length;i++)flags[i]&=ArchiveWaveform.DISPLAY_BREAK;
  shown=new DisplayPipeline(w.precedingBaseline).process(values,flags,raw);
  float[] magnitudes=new float[shown.length];for(int i=0;i<shown.length;i++)magnitudes[i]=Math.abs(shown[i]);
  java.util.Arrays.sort(magnitudes);gain=magnitudes.length==0?100:Math.max(50,magnitudes[Math.min(magnitudes.length-1,(int)(magnitudes.length*.90))]*1.8);
  int evidence=0;for(int f:w.flags)evidence|=(f&RecordingStore.QUALITY_MASK)>>>RecordingStore.QUALITY_SHIFT;
  setContentDescription((recovered?"Saved recovered ECG timeline":"Original live ECG")+", nominal seconds "+Math.round(start)+" to "+Math.round(start+span)+", "+w.count+" samples. Gaps are not connected; "+(raw?"Raw":"Display baseline")+" mode is not calibrated."+(evidence==0?"":(evidence&(DigitalLimitEvidence.A_EXACT|DigitalLimitEvidence.B_EXACT))!=0?" ECG reached recording limit in this window.":" ECG near recording limit in this window."));invalidate();
 }
 @Override protected void onDraw(Canvas canvas){
  super.onDraw(canvas);canvas.drawColor(theme.surface);
  float width=getWidth(),height=getHeight(),pad=24*getResources().getDisplayMetrics().density;
  paint.setColor(theme.gridMajor);paint.setStrokeWidth(1);for(int i=0;i<=8;i++){float x=pad+(width-2*pad)*i/8;canvas.drawLine(x,pad,x,height-pad,paint);}
  for(int i=0;i<=4;i++){float y=pad+(height-2*pad)*i/4;canvas.drawLine(pad,y,width-pad,y,paint);}
  if(window.count==0)return;

  Path path=new Path();boolean begun=false;
  for(int i=0;i<window.count;i++){
   float x=(float)(pad+(window.time[i]-start)/span*(width-2*pad));
   float y=(float)(height/2-shown[i]/gain*(height/2-pad));
   if(!begun||(window.flags[i]&(RecordingStore.UNRESOLVED|RecordingStore.RENDERER_BOUNDARY|RecordingStore.CONNECTION_INTERRUPTION))!=0){path.moveTo(x,y);begun=true;}else path.lineTo(x,y);
  }
  canvas.save();canvas.clipRect(pad,pad,width-pad,height-pad);
  paint.setColor(theme.trace);paint.setStrokeWidth(2*getResources().getDisplayMetrics().density);paint.setStyle(Paint.Style.STROKE);canvas.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
  int mask=RecordingStore.UNRESOLVED|RecordingStore.RENDERER_BOUNDARY|RecordingStore.CONNECTION_INTERRUPTION;
  for(int i=0;i<window.count;i++){
   boolean first=i==0||(window.flags[i]&mask)!=0;
   boolean last=i==window.count-1||(window.flags[i+1]&mask)!=0;
   if(first&&last){float x=(float)(pad+(window.time[i]-start)/span*(width-2*pad));float y=(float)(height/2-shown[i]/gain*(height/2-pad));canvas.drawCircle(x,y,2*getResources().getDisplayMetrics().density,paint);}
  }
  int evidence=0;for(int i=0;i<window.count;i++){int q=(window.flags[i]&RecordingStore.QUALITY_MASK)>>>RecordingStore.QUALITY_SHIFT;evidence|=q;if(q!=0){float x=(float)(pad+(window.time[i]-start)/span*(width-2*pad));paint.setColor((q&(DigitalLimitEvidence.A_EXACT|DigitalLimitEvidence.B_EXACT))!=0?0xffbe5f23:0xffb98c23);canvas.drawLine(x,pad,x,pad+7*getResources().getDisplayMetrics().density,paint);}}
  canvas.restore();
  paint.setColor(theme.secondary);if(evidence!=0){paint.setTextSize(12*getResources().getDisplayMetrics().scaledDensity);canvas.drawText((evidence&(DigitalLimitEvidence.A_EXACT|DigitalLimitEvidence.B_EXACT))!=0?"ECG reached recording limit":"ECG near recording limit",pad,pad*.7f,paint);}
  paint.setColor(theme.secondary);paint.setTextSize(12*getResources().getDisplayMetrics().scaledDensity);
  String left=String.format(java.util.Locale.US,"%.1fs",start),right=String.format(java.util.Locale.US,"%.1fs",start+span);
  canvas.drawText(left,pad,height-pad/4,paint);canvas.drawText(right,width-pad-paint.measureText(right),height-pad/4,paint);
 }
}

