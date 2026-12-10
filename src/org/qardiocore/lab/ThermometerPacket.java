package org.qardiocore.lab;
import java.util.*;
/** IEEE-11073 FLOAT Health Thermometer indication. No clock or calibration assumptions. */
public final class ThermometerPacket {
 public final byte[] original;public final int flags,mantissa,exponent;public final double value;public final String unit,deviceTime;public final Integer type;public final boolean timestampPresent;
 private ThermometerPacket(byte[] p,int f,int m,int e,double v,String u,String t,Integer ty){original=p.clone();flags=f;mantissa=m;exponent=e;value=v;unit=u;deviceTime=t;type=ty;timestampPresent=(f&2)!=0;}
 public static ThermometerPacket parse(byte[] input){if(input==null||input.length<5)throw new IllegalArgumentException("Truncated temperature FLOAT");byte[] b=input.clone();int f=b[0]&255;if((f&~7)!=0)throw new IllegalArgumentException("Reserved temperature flags");int required=5+((f&2)!=0?7:0)+((f&4)!=0?1:0);if(b.length!=required)throw new IllegalArgumentException("Temperature length/flags mismatch");int raw=(b[1]&255)|((b[2]&255)<<8)|((b[3]&255)<<16);if(raw==0x7ffffe||raw==0x7fffff||raw==0x800000||raw==0x800001||raw==0x800002)throw new IllegalArgumentException("Nonfinite/reserved IEEE-11073 value");int m=(raw&0x800000)!=0?raw|0xff000000:raw;int e=b[4];double v=m*Math.pow(10,e);if(Double.isNaN(v)||Double.isInfinite(v))throw new IllegalArgumentException("Nonfinite temperature");String t="UNAVAILABLE";if((f&2)!=0){int y=(b[5]&255)|((b[6]&255)<<8);int mo=b[7]&255,d=b[8]&255,h=b[9]&255,mi=b[10]&255,s=b[11]&255;if(mo>12||d>31||h>23||mi>59||s>59)throw new IllegalArgumentException("Malformed device timestamp");t=String.format(Locale.ROOT,"%04d-%02d-%02dT%02d:%02d:%02d",y,mo,d,h,mi,s);}Integer ty=(f&4)!=0?b[required-1]&255:null;return new ThermometerPacket(b,f,m,e,v,(f&1)==0?"C":"F",t,ty);}
 public double celsius(){return unit.equals("C")?value:(value-32)*5/9;}
 /** Calendar validity supports identity only; it does not verify the device clock. */
 public boolean hasUsableTimestamp(){
  if(!timestampPresent)return false;
  int year=(original[5]&255)|((original[6]&255)<<8),month=original[7]&255,day=original[8]&255;
  if(year==0||year>9999||month==0||day==0)return false;
  GregorianCalendar c=new GregorianCalendar(TimeZone.getTimeZone("UTC"),Locale.ROOT);
  c.clear();c.setLenient(false);c.set(year,month-1,day,original[9]&255,original[10]&255,original[11]&255);
  try{c.getTimeInMillis();return true;}catch(IllegalArgumentException invalid){return false;}
 }
 public String dedupeKey(String session,long event){return "arrival:"+session+":"+event;}
 public static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
}
