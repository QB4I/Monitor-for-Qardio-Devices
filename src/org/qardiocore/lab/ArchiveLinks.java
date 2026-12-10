package org.qardiocore.lab;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Small verified-manifest summaries and URI links; never stores waveform data. */
final class ArchiveLinks {
 static final class Recording {
  final String id,deviceType,deviceLabel,metricSummary,integrityHash;
  final long started,ended,samples;
  Recording(String id,String type,String label,long started,long ended,long samples,String metrics,String hash) {
   this.id=id;deviceType=type;deviceLabel=label;this.started=started;this.ended=ended;
   this.samples=samples;metricSummary=metrics;integrityHash=hash;
  }
 }
 static final class Link {
  final String id,uri,label;
  final long created;
  final List<Recording> recordings;
  Link(String id,String uri,String label,long created,List<Recording> recordings) {
   this.id=id;this.uri=uri;this.label=label;this.created=created;this.recordings=recordings;
  }
 }
 private static final Object LOCK=new Object();
 static final Object RECOVERY_LOCK=new Object();
 private final SharedPreferences prefs;
 ArchiveLinks(Context context){prefs=context.getApplicationContext().getSharedPreferences("archive_links_v1",0);}
 private static boolean bounded(String value,int max){return value!=null&&value.length()<=max;}
 private static void validate(Link link)throws IOException {
  if(link==null||!bounded(link.id,256)||link.id.isEmpty()||!bounded(link.uri,4096)||!(link.uri.startsWith("content:")||link.uri.startsWith("file:"))
    ||!bounded(link.label,512)||link.recordings==null||link.recordings.size()>100000)
   throw new IOException("Invalid archive catalog entry");
  for(Recording item:link.recordings) {
   if(item==null||!bounded(item.id,256)||item.id.isEmpty()||!bounded(item.deviceType,128)
     ||!bounded(item.deviceLabel,512)||!bounded(item.metricSummary,2048)||!bounded(item.integrityHash,128)
     ||item.started<0||item.ended<0||item.samples< -1)throw new IOException("Invalid recording summary");
  }
 }
 List<Link> all()throws IOException {synchronized(LOCK){return read();}}
 private List<Link> read()throws IOException {
  ArrayList<Link> result=new ArrayList<>();String raw=prefs.getString("links","[]");
  if(raw.length()>8*1024*1024)throw new IOException("Archive catalog is too large");
  try {
   JSONArray data=new JSONArray(raw);
   if(data.length()>10000)throw new IOException("Too many linked archives");
   for(int n=0;n<data.length();n++){
    JSONObject row=data.getJSONObject(n);JSONArray recordings=row.getJSONArray("recordings");
    if(recordings.length()>100000)throw new IOException("Too many archive recordings");
    ArrayList<Recording> items=new ArrayList<>();
    for(int i=0;i<recordings.length();i++){
     JSONObject r=recordings.getJSONObject(i);
     items.add(new Recording(r.getString("id"),r.getString("type"),r.getString("label"),
      r.getLong("started"),r.getLong("ended"),r.getLong("samples"),r.getString("metrics"),r.getString("hash")));
    }
    Link link=new Link(row.getString("id"),row.getString("uri"),row.getString("label"),row.getLong("created"),items);
    validate(link);result.add(link);
   }
  }catch(org.json.JSONException ex){throw new IOException("Archive catalog could not be read",ex);}
  return result;
 }
 /** Caller must verify archive identity and content before creating or relocating a link. */
 void save(Link link)throws IOException {synchronized(LOCK){
  validate(link);
  try {
   List<Link> links=read();JSONArray data=new JSONArray();boolean replaced=false;
   for(Link old:links){if(old.id.equals(link.id)){if(!replaced){data.put(json(link));replaced=true;}}else data.put(json(old));}
   if(!replaced){if(data.length()>=10000)throw new IOException("Too many linked archives");data.put(json(link));}
   String encoded=data.toString();
   if(encoded.length()>8*1024*1024)throw new IOException("Archive catalog is too large");
   if(!prefs.edit().putString("links",encoded).commit())throw new IOException("Could not save archive link");
  }catch(org.json.JSONException ex){throw new IOException("Could not encode archive link",ex);}
 }}
 boolean saveIfAbsent(Link link)throws IOException {synchronized(LOCK){
  validate(link);for(Link existing:read())if(existing.id.equals(link.id)||existing.uri.equals(link.uri)){
   if(!existing.id.equals(link.id)||!existing.uri.equals(link.uri)||existing.recordings.size()!=link.recordings.size())throw new IOException("Archive link identity conflicts with an existing link");
   for(int i=0;i<link.recordings.size();i++)if(!existing.recordings.get(i).id.equals(link.recordings.get(i).id)||!existing.recordings.get(i).integrityHash.equals(link.recordings.get(i).integrityHash))throw new IOException("Archive link recording identity conflicts with an existing link");
   return false;
  }
  save(link);return true;
 }}
 void remove(String id)throws IOException {synchronized(LOCK){
  try{JSONArray data=new JSONArray();for(Link link:read())if(!link.id.equals(id))data.put(json(link));
   if(!prefs.edit().putString("links",data.toString()).commit())throw new IOException("Could not update archive links");
  }catch(org.json.JSONException ex){throw new IOException("Could not encode archive links",ex);}
 }}
 private static JSONObject json(Link link)throws org.json.JSONException {
  JSONArray recordings=new JSONArray();
  for(Recording r:link.recordings)recordings.put(new JSONObject().put("id",r.id).put("type",r.deviceType)
   .put("label",r.deviceLabel).put("started",r.started).put("ended",r.ended).put("samples",r.samples)
   .put("metrics",r.metricSummary).put("hash",r.integrityHash));
  return new JSONObject().put("id",link.id).put("uri",link.uri).put("label",link.label)
   .put("created",link.created).put("recordings",recordings);
 }
}

