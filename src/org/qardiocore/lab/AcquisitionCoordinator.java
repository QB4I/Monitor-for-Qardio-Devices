package org.qardiocore.lab;
import java.util.*;
/** Per-type leases, no transport references. Stale releases cannot terminate another device. */
public final class AcquisitionCoordinator {
 public enum Kind { CORE, ARM, BASE, THERMOMETER }
 public static final class Row {public final Kind kind;public final String token,address,text;Row(Kind k,String t,String a,String s){kind=k;token=t;address=a;text=s;}}
 private final EnumMap<Kind,Row> rows=new EnumMap<>(Kind.class);private long generation;
 public static final class Claim {public final String token;public final boolean created;Claim(String t,boolean c){token=t;created=c;}}
 public synchronized String acquire(Kind kind,String address){return claim(kind,address).token;}
 public synchronized boolean contains(Kind kind){return rows.containsKey(kind);}
 public synchronized Claim claim(Kind kind,String address){String a=address==null?"":address;Row same=rows.get(kind);if(same!=null){if(!same.address.equals(a))throw new IllegalStateException("Disconnect the existing "+kind+" before selecting another device of that type");return new Claim(same.token,false);}for(Row row:rows.values())if(!a.isEmpty()&&a.equals(row.address))throw new IllegalStateException("Selected device already belongs to another connection");String token=kind+":"+(++generation);rows.put(kind,new Row(kind,token,a,"Connecting…"));return new Claim(token,true);}
 public synchronized boolean owns(Kind kind,String token){Row r=rows.get(kind);return r!=null&&r.token.equals(token);}
 public synchronized boolean update(Kind kind,String token,String text){Row r=rows.get(kind);if(r==null||!r.token.equals(token))return false;rows.put(kind,new Row(kind,token,r.address,text==null?"":text));return true;}
 public synchronized boolean release(Kind kind,String token){if(!owns(kind,token))return false;rows.remove(kind);return true;}
 public synchronized List<Row> snapshot(){return new ArrayList<>(rows.values());}
 public synchronized boolean empty(){return rows.isEmpty();}
 public synchronized String text(){StringBuilder b=new StringBuilder();for(Row row:rows.values()){if(b.length()>0)b.append("\n");b.append(row.kind==Kind.CORE?"Core":row.kind==Kind.ARM?"Arm":row.kind==Kind.BASE?"Base":"Thermometer").append(": ").append(row.text);}return b.toString();}
}
