package org.qardiocore.lab;
import android.content.*;import java.io.*;import java.util.*;
public final class ArchiveLinksConflictTest {
 static class Pref implements SharedPreferences,SharedPreferences.Editor {Map<String,String> m=new HashMap<>();public String getString(String k,String d){return m.getOrDefault(k,d);}public Editor edit(){return this;}public Editor putString(String k,String v){m.put(k,v);return this;}public boolean commit(){return true;}}
 static class Ctx extends Context {Pref p=new Pref();public SharedPreferences getSharedPreferences(String n,int m){return p;}}
 static ArchiveLinks.Link link(String id,String uri,String record,String hash){return new ArchiveLinks.Link(id,uri,"test",1,Collections.singletonList(new ArchiveLinks.Recording(record,"type","device",1,2,-1,"",hash)));}
 static void fails(ArchiveLinks a,ArchiveLinks.Link b)throws Exception{try{a.saveIfAbsent(b);throw new AssertionError("conflict accepted");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{ArchiveLinks a=new ArchiveLinks(new Ctx());ArchiveLinks.Link original=link("id","file:/one","r","hash");if(!a.saveIfAbsent(original)||a.saveIfAbsent(original))throw new AssertionError("exact duplicate");fails(a,link("id","file:/two","r","hash"));fails(a,link("other","file:/one","r","hash"));fails(a,link("id","file:/one","other","hash"));fails(a,link("id","file:/one","r","other"));if(a.all().size()!=1)throw new AssertionError("catalog mutated");System.out.println("ARCHIVE_LINK_CONFLICT_PASS");}
}
