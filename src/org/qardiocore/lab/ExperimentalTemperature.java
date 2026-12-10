package org.qardiocore.lab;
/** Display-only exploratory casing-to-skin proxy. Never a verified thermometer. */
public final class ExperimentalTemperature {
 public static final String VERSION="cooling-ir-5point-v1";
 public static final double SLOPE=.1192,OFFSET=21.01;
 public static final long FRESH_NS=30000000000L,STABILIZE_NS=180000000000L;
 private String identity="";private long since=-1,lastNow=-1,lastSource=-1;
 public static final class Estimate {
  public final String status,calibrationVersion=VERSION;public final Integer raw;public final Double celsius;public final long ageMs;public final double correction;
  Estimate(String s,Integer r,Double c,long age,double correction){status=s;raw=r;celsius=c;ageMs=age;this.correction=correction;}
 }
 public Estimate evaluate(String session,String serial,boolean active,boolean contact,Integer raw,long sourceNs,long contactNs,long now,int correctionTenths){
  if(correctionTenths< -50||correctionTenths>50)throw new IllegalArgumentException("Correction must be within +/-5.0 C");
  String key=session+":"+serial;boolean boundary=!key.equals(identity)||now<lastNow||sourceNs<lastSource;identity=key;lastNow=now;lastSource=sourceNs;
  long age=sourceNs>0&&now>=sourceNs?(now-sourceNs)/1000000L:Long.MAX_VALUE;double correction=correctionTenths/10.0;
  String unavailable=!active?"NOT_RECORDING":serial==null||!serial.matches("[0-9]{8}")?"IDENTITY_UNAVAILABLE":!contact?"OFF_BODY_OR_CONTACT_UNKNOWN":sourceNs<=0||now<sourceNs||now-sourceNs>FRESH_NS||contactNs<=0||now<contactNs||now-contactNs>FRESH_NS?"STALE":raw==null||raw<0||raw>255?"RAW_UNAVAILABLE":null;
  if(boundary||unavailable!=null)since=-1;
  if(unavailable!=null)return new Estimate(unavailable,raw,null,age,correction);
  if(since<0)since=now;
  if(now-since<STABILIZE_NS)return new Estimate("STABILIZING",raw,null,age,correction);
  double value=OFFSET+SLOPE*raw+correction;
  if(value<15||value>45)return new Estimate("OUTSIDE_EXPLORATORY_RANGE",raw,null,age,correction);
  return new Estimate("EXPERIMENTAL",raw,value,age,correction);
 }
}
