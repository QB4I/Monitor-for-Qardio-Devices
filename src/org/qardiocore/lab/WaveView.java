package org.qardiocore.lab;
import android.content.Context;import android.graphics.*;import android.view.View;import java.util.*;
public final class WaveView extends View {
 private final ArrayList<Float> values=new ArrayList<>();private final Paint paint=new Paint(3);
 public WaveView(Context c){super(c);setMinimumHeight(240);}
 public void clear(){values.clear();invalidate();}
 public void gap(){values.add(Float.NaN);invalidate();}
 public void append(int[] a,boolean gap){if(gap)values.add(Float.NaN);for(int v:a)values.add((float)v);while(values.size()>1500)values.remove(0);invalidate();}
 @Override protected void onDraw(Canvas c){super.onDraw(c);c.drawColor(Color.rgb(244,248,250));paint.setColor(Color.DKGRAY);paint.setTextSize(25);c.drawText("Accepted ECG difference (raw counts)",10,30,paint);if(values.size()<2)return;float max=1;for(float v:values)if(!Float.isNaN(v))max=Math.max(max,Math.abs(v));float center=getHeight()/2f;paint.setColor(Color.LTGRAY);c.drawLine(0,center,getWidth(),center,paint);paint.setColor(Color.rgb(0,112,125));paint.setStrokeWidth(2);float px=0,py=0;boolean prior=false;for(int i=0;i<values.size();i++){float v=values.get(i);if(Float.isNaN(v)){prior=false;continue;}float x=i*(getWidth()-1f)/(values.size()-1),y=center-v/max*(getHeight()/2f-40);if(prior)c.drawLine(px,py,x,y,paint);px=x;py=y;prior=true;}paint.setColor(Color.DKGRAY);c.drawText("Auto scale +/-"+(int)max+"; gaps are not joined",10,getHeight()-10,paint);}
}
