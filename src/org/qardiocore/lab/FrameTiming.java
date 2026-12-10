package org.qardiocore.lab;
import android.os.*;import android.view.*;import android.graphics.Rect;import org.json.*;
/** Observed rendering endpoints; frame submission is not proof of visible scanout. */
public final class FrameTiming {
 public interface Reporter {void report(String stage,JSONObject fields);}
 private final Reporter reporter;private final Handler main=new Handler(Looper.getMainLooper());private long arrival,decoded,enqueued,lastDrawn,resumeNs,lastTick,maxLate;private int ticks;private long generation;private Ticket pending;private static final class Ticket{long a,d,e,resume,draw,generation;}
 public FrameTiming(Reporter reporter){this.reporter=reporter;}
 public void source(LiveTail.Snapshot s){arrival=s.arrivalNs;decoded=s.decodedNs;enqueued=s.enqueuedNs;}
 public void resumed(long ns){resumeNs=ns;lastTick=0;maxLate=0;generation++;pending=null;}
 public void paused(){generation++;pending=null;}
 /** Register before drawing, so commit belongs to the SAME traversal rather than a later frame. */
 public void observe(final View view){view.getViewTreeObserver().addOnPreDrawListener(()->{if(arrival<=0||arrival==lastDrawn||!view.isShown()||!view.getGlobalVisibleRect(new Rect()))return true;final Ticket t=new Ticket();t.a=arrival;t.d=decoded;t.e=enqueued;t.resume=resumeNs;t.generation=generation;pending=t;if(Build.VERSION.SDK_INT>=29&&view.isHardwareAccelerated())view.getViewTreeObserver().registerFrameCommitCallback(()->{final long commit=SystemClock.elapsedRealtimeNanos();main.post(()->{if(t.draw>0&&t.generation==generation)report("preview_frame_commit_timing",t.a,t.d,t.e,t.draw,commit,t.resume);});});return true;});}
 public void tick(){long now=SystemClock.elapsedRealtimeNanos();if(lastTick>0)maxLate=Math.max(maxLate,Math.max(0,now-lastTick-250000000L));lastTick=now;if(++ticks%8==0){JSONObject f=new JSONObject();Session.put(f,"max_callback_lateness_ns",maxLate);Session.put(f,"endpoint","250ms UI poll; scheduler delay, not exact thread execution blocking");reporter.report("ui_scheduler_timing",f);}}
 public void drawn(View view){if(arrival<=0||arrival==lastDrawn)return;lastDrawn=arrival;long draw=SystemClock.elapsedRealtimeNanos();Ticket t=pending;if(t!=null&&t.a==arrival&&t.generation==generation){t.draw=draw;report("preview_draw_timing",t.a,t.d,t.e,draw,0,t.resume);}else report("preview_draw_timing",arrival,decoded,enqueued,draw,0,resumeNs);pending=null;
 }
 private void report(String name,long a,long d,long e,long draw,long commit,long resume){JSONObject f=new JSONObject();Session.put(f,"notification_arrival_ns",a);Session.put(f,"preview_decode_end_ns",d);Session.put(f,"preview_enqueue_end_ns",e);Session.put(f,"draw_end_ns",draw);Session.put(f,"frame_commit_ns",commit>0?commit:null);Session.put(f,"resume_ns",resume);Session.put(f,"fresh_since_resume",a>=resume);Session.put(f,"endpoint",commit>0?"Hardware frame submitted; visible scanout not proven":"CPU View.onDraw completed");reporter.report(name,f);}
}
