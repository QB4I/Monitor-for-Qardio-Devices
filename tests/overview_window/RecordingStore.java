package org.qardiocore.lab;
import java.io.*;import org.json.*;
public final class RecordingStore { public static final class Index {public File file;public long count;}
 public static JSONObject json(File f)throws Exception{try(Reader r=new InputStreamReader(new FileInputStream(f),"UTF-8")){StringBuilder b=new StringBuilder();char[] c=new char[1024];int n;while((n=r.read(c))>=0)b.append(c,0,n);return new JSONObject(b.toString());}}
}
