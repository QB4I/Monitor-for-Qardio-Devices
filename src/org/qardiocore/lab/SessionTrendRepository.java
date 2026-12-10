package org.qardiocore.lab;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Android-free, disk-backed trend cache. Source data is never rewritten. */
public final class SessionTrendRepository {
    public static final int VERSION=1, MAX_DISPLAY_POINTS=800;
    private static final int MAGIC=0x51545231, INDEX_MAGIC=0x51544932;
    private final File file;
    private final String signature;
    private final Index index;
    private SessionTrendRepository(File file,String signature)throws IOException{this.file=file;this.signature=signature;this.index=loadIndex(file,signature);}

    public static boolean matches(File file,String signature){
        if(file==null||!file.isFile()||signature==null)return false;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(file))))){return in.readInt()==MAGIC&&in.readUTF().equals(signature);}
        catch(Exception ignored){return false;}
    }
    public static Builder create(File file,String signature)throws IOException{return new Builder(file,signature);}
    public static SessionTrendRepository open(File file,String signature)throws IOException{if(!matches(file,signature))throw new IOException("Trend cache does not match source inventory");return new SessionTrendRepository(file,signature);}

    public static final class Observation {
        public final long timestampMs; public final double value; public final String channel,title,unit,device,session,segment,sourceId,qualification,timeBasis,sourceDetails; public final boolean gapBefore;
        public Observation(long time,double value,String channel,String title,String unit,String device,String session,String segment,String sourceId,String qualification,String timeBasis,String details,boolean gap){
            if(time<=0||Double.isNaN(value)||Double.isInfinite(value))throw new IllegalArgumentException("Invalid trend observation");
            this.timestampMs=time;this.value=value;this.channel=safe(channel);this.title=safe(title);this.unit=safe(unit);this.device=safe(device);this.session=safe(session);this.segment=safe(segment);this.sourceId=safe(sourceId);this.qualification=safe(qualification);this.timeBasis=safe(timeBasis);this.sourceDetails=bound(details,8192);this.gapBefore=gap;
        }
    }
    public static final class Series {
        public final String key,title,unit,device; public final List<UnifiedTrendModel.Point> points; public final long sourcePointCount; public final boolean decimated;
        private Series(String key,String title,String unit,String device,List<UnifiedTrendModel.Point> points,long count){this.key=key;this.title=title;this.unit=unit;this.device=device;this.points=Collections.unmodifiableList(points);this.sourcePointCount=count;this.decimated=count>points.size();} public UnifiedTrendModel.Series asModel(){return new UnifiedTrendModel.Series(key,title,unit,device,"Per-reading source qualification",points,MAX_DISPLAY_POINTS);}
    }

    public long[] bounds(String selectedDevice,String selectedSession){return index.bounds(selectedDevice,selectedSession);}
    public List<String> devices(){return Collections.unmodifiableList(new ArrayList<>(index.devices));}
    public List<String> sessions(){return Collections.unmodifiableList(new ArrayList<>(index.sessions));}
    public List<Series> query(long startMs,long endMs,String selectedDevice,String selectedSession,int target)throws IOException{
        if(startMs<=0||endMs<=startMs)throw new IllegalArgumentException("Invalid trend range");
        int limit=Math.max(2,Math.min(MAX_DISPLAY_POINTS,target));long width=Math.max(1,(endMs-startMs)/limit);
        HashMap<String,Integer> segmentCounts=index.segmentCounts(startMs,endMs,selectedDevice,selectedSession);
        HashMap<String,Group> groups=new HashMap<>();
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(file))))){
            if(in.readInt()!=MAGIC||!signature.equals(in.readUTF()))throw new IOException("Trend cache changed while open");
            int scanned=0;while(true){if((scanned++&1023)==0&&Thread.currentThread().isInterrupted())throw new InterruptedIOException("Trend query cancelled");Observation o;try{o=read(in);}catch(EOFException end){break;}
                if(o.timestampMs<startMs||o.timestampMs>endMs)continue;
                if(selectedDevice!=null&&!selectedDevice.isEmpty()&&!selectedDevice.equals(o.device))continue;
                if(selectedSession!=null&&!selectedSession.isEmpty()&&!selectedSession.equals(o.session))continue;
                String seriesKey=o.channel+"\u001f"+o.device+"\u001f"+o.unit;
                String groupKey=seriesKey+"\u001f"+(o.segment.isEmpty()?o.session:o.segment);
                Group group=groups.get(groupKey);if(group==null){group=new Group(seriesKey,o);groups.put(groupKey,group);}
                int segmentCount=Math.max(1,segmentCounts.containsKey(seriesKey)?segmentCounts.get(seriesKey):1);long segmentWidth=Math.max(1,(endMs-startMs)/Math.max(2,limit/segmentCount));int bucket=(int)Math.min(Integer.MAX_VALUE,Math.max(0,(o.timestampMs-startMs)/segmentWidth));
                Bucket b=group.buckets.get(bucket);if(b==null){b=new Bucket();group.buckets.put(bucket,b);}b.add(o);
                group.sourceCount++;
            }
        }
        HashMap<String,SeriesBuild> result=new HashMap<>();
        for(Group group:groups.values()){
            SeriesBuild s=result.get(group.seriesKey);if(s==null){s=new SeriesBuild(group);result.put(group.seriesKey,s);}
            boolean first=true;
            for(Bucket b:group.buckets.values()){
                ArrayList<Observation> selected=new ArrayList<>(4);selected.add(b.first);if(b.min!=b.first&&b.min!=b.last)selected.add(b.min);if(b.max!=b.min&&b.max!=b.first&&b.max!=b.last)selected.add(b.max);if(b.last!=b.first)selected.add(b.last);
                Collections.sort(selected,(x,y)->Long.compare(x.timestampMs,y.timestampMs));
                for(Observation o:selected){boolean gap=first||b.gapBefore||o.gapBefore;s.points.add(point(o,gap));first=false;s.hasPreviousGroup=true;}
            }
            s.sourceCount+=group.sourceCount;
        }
        ArrayList<Series> out=new ArrayList<>();
        for(SeriesBuild s:result.values()){
            Collections.sort(s.points,(a,b)->Long.compare(a.timestampMs,b.timestampMs));
            List<UnifiedTrendModel.Point> display=UnifiedTrendModel.decimate(s.points,limit);
            out.add(new Series(s.key,s.title,s.unit,s.device,new ArrayList<>(display),s.sourceCount));
        }
        Collections.sort(out,(a,b)->{int c=a.title.compareToIgnoreCase(b.title);return c!=0?c:a.device.compareTo(b.device);});
        return Collections.unmodifiableList(out);
    }
    private static UnifiedTrendModel.Point point(Observation o,boolean gap){return new UnifiedTrendModel.Point(o.timestampMs,o.value,o.device,o.channel,o.sourceId,o.qualification,o.unit,o.timeBasis+"|"+o.session,gap,o.sourceDetails);}

    public static final class Builder implements Closeable {
        private final File target,partial; private final String signature; private final Index index=new Index(); private final FileOutputStream bytes; private final GZIPOutputStream gzip; private final DataOutputStream out; private boolean closed;
        private Builder(File target,String signature)throws IOException{
            if(target==null||signature==null||signature.length()>60000)throw new IllegalArgumentException("Invalid cache destination/signature");this.target=target;this.signature=signature;File parent=target.getParentFile();if(parent!=null&&!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Cannot create trend cache directory");partial=new File(parent,target.getName()+"."+UUID.randomUUID()+".partial");bytes=new FileOutputStream(partial);gzip=new GZIPOutputStream(bytes);out=new DataOutputStream(new BufferedOutputStream(gzip));out.writeInt(MAGIC);out.writeUTF(signature);
        }
        public synchronized void add(Observation o)throws IOException{if(closed)throw new IOException("Cache builder closed");write(out,o);index.add(o);}
        public synchronized void finish()throws IOException{if(closed)return;try{out.flush();gzip.finish();bytes.getFD().sync();out.close();if(target.exists()&&!target.delete())throw new IOException("Cannot replace old trend cache");if(!partial.renameTo(target))throw new IOException("Cannot publish trend cache");closed=true;writeIndex(target,signature,index);}finally{if(!closed)partial.delete();}}
        @Override public synchronized void close()throws IOException{if(!closed){try{out.close();}finally{partial.delete();closed=true;}}}
    }
    private static final class Range {
        String device,session;long min=Long.MAX_VALUE,max=0;
        Range(){} Range(String d,String s){device=d;session=s;}
        void add(long t){min=Math.min(min,t);max=Math.max(max,t);}
    }
    private static final class Index {
        final TreeSet<String> devices=new TreeSet<>(),sessions=new TreeSet<>();
        final HashMap<String,Range> ranges=new HashMap<>();
        final HashMap<String,HashMap<String,Range>> segments=new HashMap<>();
        void add(Observation o){
            if(!o.device.isEmpty())devices.add(o.device);if(!o.session.isEmpty())sessions.add(o.session);
            String pair=o.device+"\u001f"+o.session;Range all=ranges.get(pair);if(all==null){all=new Range(o.device,o.session);ranges.put(pair,all);}all.add(o.timestampMs);
            String series=o.channel+"\u001f"+o.device+"\u001f"+o.unit,segment=o.segment.isEmpty()?o.session:o.segment;
            HashMap<String,Range> bySegment=segments.get(series);if(bySegment==null){bySegment=new HashMap<>();segments.put(series,bySegment);}
            Range r=bySegment.get(segment);if(r==null){r=new Range(o.device,o.session);bySegment.put(segment,r);}r.add(o.timestampMs);
        }
        long[] bounds(String d,String s){long min=Long.MAX_VALUE,max=0;for(Range r:ranges.values()){if(d!=null&&!d.isEmpty()&&!d.equals(r.device))continue;if(s!=null&&!s.isEmpty()&&!s.equals(r.session))continue;min=Math.min(min,r.min);max=Math.max(max,r.max);}return min==Long.MAX_VALUE?new long[]{0,0}:new long[]{min,max};}
        HashMap<String,Integer> segmentCounts(long start,long end,String d,String s){HashMap<String,Integer> out=new HashMap<>();for(Map.Entry<String,HashMap<String,Range>> series:segments.entrySet()){int count=0;for(Range r:series.getValue().values()){if(r.max<start||r.min>end)continue;if(d!=null&&!d.isEmpty()&&!d.equals(r.device))continue;if(s!=null&&!s.isEmpty()&&!s.equals(r.session))continue;count++;}if(count>0)out.put(series.getKey(),count);}return out;}
    }
    private static File indexFile(File cache){return new File(cache.getParentFile(),cache.getName()+".idx");}
    private static Index loadIndex(File cache,String signature)throws IOException{
        File f=indexFile(cache);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
            if(in.readInt()!=INDEX_MAGIC||!signature.equals(in.readUTF()))throw new IOException("Stale index");
            Index x=new Index();int n=in.readInt();if(n<0||n>100000)throw new IOException("Invalid index devices");for(int i=0;i<n;i++)x.devices.add(in.readUTF());
            n=in.readInt();if(n<0||n>100000)throw new IOException("Invalid index sessions");for(int i=0;i<n;i++)x.sessions.add(in.readUTF());
            n=in.readInt();if(n<0||n>1000000)throw new IOException("Invalid index ranges");for(int i=0;i<n;i++){String d=in.readUTF(),s=in.readUTF();Range r=new Range(d,s);r.min=in.readLong();r.max=in.readLong();x.ranges.put(d+"\u001f"+s,r);}
            n=in.readInt();if(n<0||n>1000000)throw new IOException("Invalid index segments");for(int i=0;i<n;i++){String key=in.readUTF(),seg=in.readUTF(),d=in.readUTF(),s=in.readUTF();Range r=new Range(d,s);r.min=in.readLong();r.max=in.readLong();HashMap<String,Range> map=x.segments.get(key);if(map==null){map=new HashMap<>();x.segments.put(key,map);}map.put(seg,r);}return x;
        }catch(Exception stale){Index x=scanIndex(cache,signature);writeIndex(cache,signature,x);return x;}
    }
    private static Index scanIndex(File cache,String signature)throws IOException{
        Index x=new Index();try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(cache))))){if(in.readInt()!=MAGIC||!signature.equals(in.readUTF()))throw new IOException("Trend cache changed while indexing");while(true){Observation o;try{o=read(in);}catch(EOFException end){break;}x.add(o);}}return x;
    }
    private static void writeIndex(File cache,String signature,Index x)throws IOException{
        File target=indexFile(cache),partial=new File(target.getParentFile(),target.getName()+".partial");
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(partial)))){
            out.writeInt(INDEX_MAGIC);out.writeUTF(signature);out.writeInt(x.devices.size());for(String d:x.devices)out.writeUTF(d);out.writeInt(x.sessions.size());for(String s:x.sessions)out.writeUTF(s);
            out.writeInt(x.ranges.size());for(Range r:x.ranges.values()){out.writeUTF(r.device);out.writeUTF(r.session);out.writeLong(r.min);out.writeLong(r.max);}
            int count=0;for(HashMap<String,Range> m:x.segments.values())count+=m.size();out.writeInt(count);for(Map.Entry<String,HashMap<String,Range>> e:x.segments.entrySet())for(Map.Entry<String,Range> z:e.getValue().entrySet()){Range r=z.getValue();out.writeUTF(e.getKey());out.writeUTF(z.getKey());out.writeUTF(r.device);out.writeUTF(r.session);out.writeLong(r.min);out.writeLong(r.max);}
        }
        if(target.exists()&&!target.delete()){partial.delete();throw new IOException("Cannot replace trend index");}if(!partial.renameTo(target)){partial.delete();throw new IOException("Cannot publish trend index");}
    }
    private static final class Group{final String seriesKey;final String title,unit,device;final TreeMap<Integer,Bucket>buckets=new TreeMap<>();long sourceCount;Group(String key,Observation o){seriesKey=key;title=o.title;unit=o.unit;device=o.device;}}
    private static final class SeriesBuild{final String key,title,unit,device;final ArrayList<UnifiedTrendModel.Point>points=new ArrayList<>();long sourceCount;boolean hasPreviousGroup;SeriesBuild(Group g){key=g.seriesKey;title=g.title;unit=g.unit;device=g.device;}}
    private static final class Bucket{Observation first,last,min,max;boolean gapBefore;void add(Observation o){if(first==null||o.timestampMs<first.timestampMs)first=o;if(last==null||o.timestampMs>last.timestampMs)last=o;if(min==null||o.value<min.value)min=o;if(max==null||o.value>max.value)max=o;gapBefore|=o.gapBefore;}}
    private static void write(DataOutputStream out,Observation o)throws IOException{out.writeLong(o.timestampMs);out.writeDouble(o.value);for(String s:new String[]{o.channel,o.title,o.unit,o.device,o.session,o.segment,o.sourceId,o.qualification,o.timeBasis,o.sourceDetails})out.writeUTF(s);out.writeBoolean(o.gapBefore);}
    private static Observation read(DataInputStream in)throws IOException{long t=in.readLong();double v=in.readDouble();String[] s=new String[10];for(int i=0;i<s.length;i++)s[i]=in.readUTF();boolean gap=in.readBoolean();return new Observation(t,v,s[0],s[1],s[2],s[3],s[4],s[5],s[6],s[7],s[8],s[9],gap);}
    private static String safe(String s){return s==null?"":s;}private static String bound(String s,int max){if(s==null)return "";return s.length()<=max?s:s.substring(0,max);}
}