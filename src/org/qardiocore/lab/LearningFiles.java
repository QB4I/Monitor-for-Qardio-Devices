package org.qardiocore.lab;
import java.io.*;import java.security.*;import java.util.*;import org.json.*;
/** Private additive summaries only; never addresses raw recording paths. */
final class LearningFiles {
 static final Object LOCK=new Object();static final int MAX_JSON=5*1024*1024;
 static File root(File files)throws IOException{File r=new File(files,"learning-v1");mkdir(r);return r;}
 static void mkdir(File f)throws IOException{if(!f.isDirectory()&&!f.mkdirs())throw new IOException("Cannot create local learning directory");}
 static JSONObject read(File f)throws Exception{if(!f.isFile())return new JSONObject();if(f.length()>MAX_JSON)throw new IOException("Learning summary size bound");try(Reader in=new InputStreamReader(new FileInputStream(f),"UTF-8")){StringBuilder b=new StringBuilder();char[] c=new char[4096];int n;while((n=in.read(c))!=-1){if(b.length()+n>MAX_JSON)throw new IOException("Learning summary size bound");b.append(c,0,n);}return new JSONObject(b.toString());}}
 static void write(File f,JSONObject o)throws Exception{byte[] b=o.toString().getBytes("UTF-8");if(b.length>MAX_JSON)throw new IOException("Learning summary size bound");mkdir(f.getParentFile());File tmp=new File(f.getParentFile(),f.getName()+"."+UUID.randomUUID()+".tmp");try(FileOutputStream out=new FileOutputStream(tmp)){out.write(b);out.getFD().sync();}if(!tmp.renameTo(f)){tmp.delete();throw new IOException("Cannot atomically commit learning summary");}}
 static String sha(String s){try{byte[] d=MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));StringBuilder out=new StringBuilder();for(byte x:d)out.append(String.format(Locale.US,"%02x",x&255));return out.toString();}catch(Exception e){throw new IllegalStateException(e);}}
 static long integer(JSONObject o,String key)throws JSONException{Object v=o.get(key);if(!(v instanceof Long||v instanceof Integer||v instanceof Short||v instanceof Byte))throw new IllegalArgumentException("Expected exact integer: "+key);return ((Number)v).longValue();}
 static boolean yes(JSONObject o,String key){return Boolean.TRUE.equals(o.opt(key));}
 static String day(long wall){java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(wall));}
 static JSONObject object(JSONObject o,String key)throws JSONException{JSONObject a=o.optJSONObject(key);if(a==null){a=new JSONObject();o.put(key,a);}return a;}
 static void increment(JSONObject o,String key,long n)throws JSONException{long old=o.optLong(key);if(n<0||Long.MAX_VALUE-old<n)throw new IllegalArgumentException("Learning counter overflow");o.put(key,old+n);}
 static void deleteDerived(File file,File permitted)throws IOException{String parent=permitted.getCanonicalPath()+File.separator;if(!file.getCanonicalPath().startsWith(parent))throw new IOException("Refusing non-learning deletion");if(file.isDirectory()){File[] all=file.listFiles();if(all!=null)for(File x:all)deleteDerived(x,permitted);}if(file.exists()&&!file.delete())throw new IOException("Old learning summaries could not be removed");}
 private LearningFiles(){}
}
