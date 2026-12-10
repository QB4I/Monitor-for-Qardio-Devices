package org.qardiocore.lab;
import java.io.*;
public final class OverviewWindowTest {public static void main(String[] args)throws Exception{
 File dir=new File(args[0]);File f=new File(dir,"index.bin");int count=256*1200;try(DataOutputStream o=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))){for(int i=0;i<count;i++){o.writeDouble(i*.005);o.writeInt(i==256*1100+255?100000:i==256*1101?-90000:0);o.writeInt(i==256*1102?1:0);}}
 RecordingStore.Index index=new RecordingStore.Index();index.file=f;index.count=count;double start=256*1100*.005;OverviewIndex.Window w=OverviewIndex.window(index,start,4,500);boolean high=false,low=false,gap=false;for(int i=0;i<w.min.length;i++){high|=w.max[i]==100000;low|=w.min[i]==-90000;gap|=(w.flags[i]&1)!=0;}if(!high||!low||!gap)throw new AssertionError("edge extrema or gap lost");
 OverviewIndex.Window empty=OverviewIndex.window(index,999999,10,500);if(empty.time.length!=0)throw new AssertionError("out of bounds data");System.out.println("OVERVIEW_WINDOW_PASS late seek, edge extrema and gap flag");}}
