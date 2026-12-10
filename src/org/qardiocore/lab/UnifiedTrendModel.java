package org.qardiocore.lab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bounded display-only time-series preparation. Source measurements stay untouched. */
public final class UnifiedTrendModel {
    public static final int MAX_OBSERVATIONS = 10000;
    public static final int MAX_DISPLAY_POINTS = 800;
    public static final class Point {
        public final long timestampMs; public final double value; public final String device,sourceKind,sourceId,qualification,unit,label,details; public final boolean gapBefore;
        public Point(long time,double value,String device,String sourceKind,String sourceId,String qualification,String unit,String label,boolean gapBefore){this(time,value,device,sourceKind,sourceId,qualification,unit,label,gapBefore,"");}
        public Point(long time,double value,String device,String sourceKind,String sourceId,String qualification,String unit,String label,boolean gapBefore,String details){this.timestampMs=time;this.value=value;this.device=safe(device);this.sourceKind=safe(sourceKind);this.sourceId=safe(sourceId);this.qualification=safe(qualification);this.unit=safe(unit);this.label=safe(label);this.details=safe(details);this.gapBefore=gapBefore;}
        Point withGap(boolean gap){return new Point(timestampMs,value,device,sourceKind,sourceId,qualification,unit,label,gap,details);}
    }
    public static final class Series {
        public final String key,title,unit,device,qualification; public final List<Point> points;
        public Series(String key,String title,String unit,String device,String qualification,List<Point> source,int target){this.key=safe(key);this.title=safe(title);this.unit=safe(unit);this.device=safe(device);this.qualification=safe(qualification);this.points=decimate(source,target);}
    }
    /** Keeps explicit breaks, extrema and chronology; it never invents samples or fills a gap. */
    public static List<Point> decimate(List<Point> input,int requestedTarget){
        if(input==null||input.isEmpty())return Collections.emptyList();
        int target=Math.max(2,Math.min(MAX_DISPLAY_POINTS,requestedTarget));ArrayList<Point> sorted=new ArrayList<>();
        for(Point p:input)if(p!=null&&!Double.isNaN(p.value)&&!Double.isInfinite(p.value)&&p.timestampMs>0)sorted.add(p);
        Collections.sort(sorted,(a,b)->Long.compare(a.timestampMs,b.timestampMs));
        if(sorted.size()<=target)return Collections.unmodifiableList(new ArrayList<>(sorted));
        ArrayList<ArrayList<Point>> segments=new ArrayList<>();ArrayList<Point> segment=null;
        for(Point p:sorted){if(segment==null||p.gapBefore){segment=new ArrayList<>();segments.add(segment);}segment.add(p);}
        if(segments.size()>=target){ArrayList<Point> out=new ArrayList<>(target);for(int i=0;i<target;i++){int segmentIndex=target==1?segments.size()-1:(int)Math.round((double)i*(segments.size()-1)/(target-1));ArrayList<Point> s=segments.get(segmentIndex);Point p=i==target-1?s.get(s.size()-1):s.get(0);out.add(p.withGap(i>0||p.gapBefore));}return Collections.unmodifiableList(out);}
        int remaining=target-segments.size(),total=sorted.size();int[] budgets=new int[segments.size()];
        for(int i=0;i<segments.size();i++)budgets[i]=1+(int)((long)remaining*segments.get(i).size()/total);
        int assigned=0;for(int n:budgets)assigned+=n;for(int i=segments.size()-1;assigned<target&&i>=0;i--){budgets[i]++;assigned++;}
        ArrayList<Point> out=new ArrayList<>(target);
        for(int i=0;i<segments.size();i++)decimateSegment(segments.get(i),budgets[i],i>0,out);
        ensureEndpoint(out,sorted.get(0));ensureEndpoint(out,sorted.get(sorted.size()-1));
        Collections.sort(out,(a,b)->Long.compare(a.timestampMs,b.timestampMs));
        return Collections.unmodifiableList(out);
    }
    private static void ensureEndpoint(List<Point> out,Point endpoint){for(Point p:out)if(p.timestampMs==endpoint.timestampMs)return;out.add(endpoint);}
    private static void decimateSegment(List<Point> source,int budget,boolean gap,List<Point> out){
        if(source.isEmpty())return;if(source.size()<=budget){for(int i=0;i<source.size();i++)out.add(source.get(i).withGap(i==0&&gap||source.get(i).gapBefore));return;}
        if(budget<=1){out.add(source.get(source.size()-1).withGap(gap));return;}
        int buckets=Math.max(1,budget/2);for(int b=0;b<buckets;b++){int from=b*source.size()/buckets,to=(b+1)*source.size()/buckets;if(to<=from)continue;int lo=from,hi=from;boolean breakSeen=false;for(int i=from;i<to;i++){Point p=source.get(i);breakSeen|=p.gapBefore;if(p.value<source.get(lo).value)lo=i;if(p.value>source.get(hi).value)hi=i;}int first=Math.min(lo,hi),second=Math.max(lo,hi);Point a=source.get(first);out.add(a.withGap((out.isEmpty()&&gap)||breakSeen||a.gapBefore));if(second!=first){Point c=source.get(second);out.add(c.withGap(breakSeen||c.gapBefore));}}
    }
    private static String safe(String s){return s==null?"":s;}
    private UnifiedTrendModel(){}
}