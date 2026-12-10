package org.qardiocore.lab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Small native chart for one qualified metric, with a shared time cursor across panels. */
public final class UnifiedTrendChartView extends View {
    public interface Listener { void onPoint(UnifiedTrendModel.Point point); }
    public static final class SharedCursor {
        private final List<UnifiedTrendChartView> views=new ArrayList<>();
        private long timestampMs;
        private void attach(UnifiedTrendChartView v){if(!views.contains(v)){views.add(v);v.cursorTime=timestampMs;}}
        public void set(long time){timestampMs=time;for(UnifiedTrendChartView v:views){v.cursorTime=time;v.invalidate();}}
        public long timestampMs(){return timestampMs;}
    }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private UnifiedTrendModel.Series series;
    private List<UnifiedTrendModel.Point> visible = new ArrayList<>();
    private long startMs, endMs, cursorTime;
    private int background, grid, foreground, accent;
    private float density;
    private Listener listener;
    private SharedCursor sharedCursor;

    public UnifiedTrendChartView(Context context) {
        super(context); density=getResources().getDisplayMetrics().density;
        setMinimumHeight(Math.round(190*density));setContentDescription("Measurement trend chart. Tap a point to move the shared time cursor.");setLayerType(View.LAYER_TYPE_SOFTWARE,null);
    }
    public void setSharedCursor(SharedCursor cursor){sharedCursor=cursor;if(cursor!=null)cursor.attach(this);invalidate();}
    public void setTheme(int background,int grid,int foreground,int accent){this.background=background;this.grid=grid;this.foreground=foreground;this.accent=accent;invalidate();}
    public void setData(UnifiedTrendModel.Series series,long startMs,long endMs,Listener listener){this.series=series;this.startMs=startMs;this.endMs=endMs;this.listener=listener;visible=new ArrayList<>();if(series!=null)for(UnifiedTrendModel.Point p:series.points)if(p.timestampMs>=startMs&&p.timestampMs<=endMs)visible.add(p);setContentDescription(series==null?"No measurement trend":series.title+", "+visible.size()+" displayed points. Tap to move the shared time cursor.");invalidate();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);c.drawColor(background);float left=48*density,right=getWidth()-12*density,top=18*density,bottom=getHeight()-34*density;
        paint.setStrokeWidth(density);paint.setStyle(Paint.Style.STROKE);paint.setColor(grid);for(int i=0;i<4;i++){float y=top+(bottom-top)*i/3f;c.drawLine(left,y,right,y,paint);}
        paint.setStyle(Paint.Style.FILL);paint.setTextSize(11*density);paint.setColor(foreground);
        if(visible.isEmpty()){c.drawText("No values in this date range",left,top+24*density,paint);return;}
        double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;for(UnifiedTrendModel.Point p:visible){min=Math.min(min,p.value);max=Math.max(max,p.value);}if(min==max){double padding=Math.max(1,Math.abs(min)*.05);min-=padding;max+=padding;}double padding=(max-min)*.08;min-=padding;max+=padding;
        // Measurements are discrete observations: do not draw inferred values between them.
        paint.setColor(accent);paint.setStyle(Paint.Style.FILL);
        for(UnifiedTrendModel.Point p:visible)c.drawCircle(x(p.timestampMs,left,right),y(p.value,min,max,top,bottom),4*density,paint);
        if(cursorTime>=startMs&&cursorTime<=endMs){float x=x(cursorTime,left,right);paint.setColor(foreground);paint.setStrokeWidth(1.2f*density);c.drawLine(x,top,x,bottom,paint);}
        paint.setColor(foreground);paint.setTextSize(10*density);if(series!=null&&!series.unit.isEmpty())c.drawText(series.unit,Math.max(left,right-paint.measureText(series.unit)),top-4*density,paint);c.drawText(String.format(Locale.US,"%.3g",max),2*density,top+4*density,paint);c.drawText(String.format(Locale.US,"%.3g",min),2*density,bottom,paint);
        SimpleDateFormat fmt=new SimpleDateFormat(endMs-startMs<=120000?"HH:mm:ss":endMs-startMs<=2L*86400000?"EEE d MMM HH:mm":endMs-startMs>365L*86400000?"MMM yyyy":"d MMM",Locale.getDefault());String a=fmt.format(new Date(startMs)),b=fmt.format(new Date(endMs));c.drawText(a,left,getHeight()-8*density,paint);if(paint.measureText(a)+paint.measureText(b)+12*density<=right-left)c.drawText(b,right-paint.measureText(b),getHeight()-8*density,paint);
        if(cursorTime>=startMs&&cursorTime<=endMs){SimpleDateFormat cursorFmt=new SimpleDateFormat("d MMM · HH:mm",Locale.getDefault());String label=cursorFmt.format(new Date(cursorTime));c.drawText(label,Math.max(left,Math.min(right-paint.measureText(label),x(cursorTime,left,right)+4*density)),12*density,paint);}
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private float x(long time,float left,float right){return left+(right-left)*(float)((double)(time-startMs)/Math.max(1,endMs-startMs));}
    private float y(double value,double min,double max,float top,float bottom){return bottom-(bottom-top)*(float)((value-min)/(max-min));}
    @Override public boolean onTouchEvent(MotionEvent e){if(e.getAction()!=MotionEvent.ACTION_UP||visible.isEmpty())return true;performClick();float left=48*density,right=getWidth()-12*density;float top=18*density,bottom=getHeight()-34*density;double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;for(UnifiedTrendModel.Point p:visible){min=Math.min(min,p.value);max=Math.max(max,p.value);}if(min==max){double pad=Math.max(1,Math.abs(min)*.05);min-=pad;max+=pad;}double pad=(max-min)*.08;min-=pad;max+=pad;UnifiedTrendModel.Point best=null;double distance=Double.POSITIVE_INFINITY;for(UnifiedTrendModel.Point p:visible){double dx=x(p.timestampMs,left,right)-e.getX(),dy=y(p.value,min,max,top,bottom)-e.getY(),d=dx*dx+dy*dy;if(d<distance){distance=d;best=p;}}if(best!=null){if(sharedCursor!=null)sharedCursor.set(best.timestampMs);else{cursorTime=best.timestampMs;invalidate();}if(listener!=null)listener.onPoint(best);}return true;}
}