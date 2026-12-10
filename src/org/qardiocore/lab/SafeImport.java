package org.qardiocore.lab;
import org.json.*;import java.io.*;import java.util.*;import java.util.zip.*;import java.security.*;
/** Untrusted archive boundary. Sources are retained unchanged; nothing is extracted by entry name. */
public final class SafeImport {
 public static final long MAX_ARCHIVE=2L*1024*1024*1024,MAX_EXPANDED=8L*1024*1024*1024;public static final int MAX_LINE=65536;
 private static final Set<String> SIDECARS=new HashSet<>(Arrays.asList("service-state.json","device-profile.json","derived-metrics.json","recovery-target.json"));
 public static final class Prepared {public final File source;public final JSONObject metadata;public final String sha256;Prepared(File f,JSONObject m,String h){source=f;metadata=m;sha256=h;}}
 public static boolean allowedSidecar(String name){return SIDECARS.contains(name);}
 public static File sidecar(File directory,String name)throws IOException{if(!allowedSidecar(name))throw new IOException("Unsupported recording metadata");File f=new File(directory,name).getCanonicalFile();if(!directory.getCanonicalFile().equals(f.getParentFile()))throw new IOException("Invalid recording metadata location");return f;}
 public static void validateEvent(JSONObject e)throws IOException {
  if(e.toString().length()>MAX_LINE)throw new IOException("A recording event is too large");String type=e.optString("event_type"),hex=e.optString("value_hex");if(type.isEmpty()||type.length()>100||!hex.matches("[0-9a-fA-F]*")||(hex.length()&1)!=0||hex.length()>8192)throw new IOException("Invalid recording event");
  if(e.has("payload_length")&&e.optInt("payload_length",-1)!=hex.length()/2)throw new IOException("Recording payload length does not match");
  String direction=e.optString("direction");if(!direction.isEmpty()&&!direction.equals("in")&&!direction.equals("out")&&!direction.equals("local")&&!direction.equals("incoming")&&!direction.equals("outgoing"))throw new IOException("Invalid recording direction");
  if(type.equals("sidecar_checkpoint")){JSONObject d=e.optJSONObject("diagnostics");if(d==null||!allowedSidecar(d.optString("name"))||d.optString("value").length()>16384)throw new IOException("Unsupported recording metadata");try{JsonBoundary.object(d.getString("value"),16384);}catch(Exception ex){throw new IOException("Invalid recording metadata",ex);}}
 }
 public interface EventConsumer {void accept(JSONObject event)throws Exception;}
 public static void lines(InputStream in,EventConsumer consumer)throws Exception {BufferedReader reader=new BufferedReader(new InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)),32768);StringBuilder line=new StringBuilder();long bytes=0;int ch;while((ch=reader.read())!=-1){if(++bytes>MAX_EXPANDED)throw new IOException("Recording exceeds the supported size");if(ch=='\n'){if(line.length()>0){JSONObject event=JsonBoundary.object(line.toString(),MAX_LINE);validateEvent(event);consumer.accept(event);}line.setLength(0);}else{if(line.length()>=MAX_LINE)throw new IOException("A recording event is too large");line.append((char)ch);}}if(line.length()!=0)throw new IOException("Recording event is truncated");}
 public static Prepared prepare(InputStream input,File files)throws Exception {
  File imports=new File(files,"imports");if(!imports.isDirectory()&&!imports.mkdirs())throw new IOException("Could not prepare import storage");File dir=new File(imports,UUID.randomUUID().toString());if(!dir.mkdir())throw new IOException("Could not prepare import");File partial=new File(dir,"source.partial"),source=new File(dir,"source.zip");boolean complete=false;
  try{MessageDigest sha=MessageDigest.getInstance("SHA-256");long count=0;byte[] b=new byte[65536];try(InputStream in=input;FileOutputStream out=new FileOutputStream(partial)){int n;while((n=in.read(b))!=-1){count+=n;if(count>MAX_ARCHIVE||files.getUsableSpace()<Math.max(268435456L,count*5))throw new IOException("Not enough free space for this recording");sha.update(b,0,n);out.write(b,0,n);}out.getFD().sync();}if(!partial.renameTo(source))throw new IOException("Could not preserve import source");
   JSONObject meta=validateArchive(source);String hash=Protocol.hex(sha.digest());JSONObject provenance=new JSONObject();Session.put(provenance,"source_sha256",hash);Session.put(provenance,"source_bytes",source.length());Session.put(provenance,"imported_wall_ms",System.currentTimeMillis());Session.put(provenance,"original_metadata",meta);Session.writeFile(new File(dir,"provenance.json"),provenance.toString(2));complete=true;return new Prepared(source,meta,hash);
  }finally{if(!complete){partial.delete();source.delete();dir.delete();}}
 }
 public static JSONObject validateArchive(File source)throws Exception {
  if(source.length()<22||source.length()>MAX_ARCHIVE)throw new IOException("Not a supported recording archive");JSONObject meta=null;boolean events=false;Set<String> names=new HashSet<>();long expanded=0;
  try(ZipFile zip=new ZipFile(source)){Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){ZipEntry e=entries.nextElement();String name=e.getName();if(names.size()>=64||!names.add(name)||e.isDirectory()||!name.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}")||name.contains(".."))throw new IOException("Unsafe recording archive structure");if(e.getSize()<0||e.getSize()>MAX_EXPANDED||expanded>MAX_EXPANDED-e.getSize())throw new IOException("Recording archive exceeds the supported size");expanded+=e.getSize();CRC32 crc=new CRC32();long size=0;
    try(InputStream in=zip.getInputStream(e)){byte[] b=new byte[65536];int n;ByteArrayOutputStream small=(name.equals("metadata.json")?new ByteArrayOutputStream():null);while((n=in.read(b))!=-1){size+=n;if(size>e.getSize()||size>MAX_EXPANDED)throw new IOException("Recording size does not match");crc.update(b,0,n);if(small!=null){if(size>1048576)throw new IOException("Recording metadata is too large");small.write(b,0,n);}}if(small!=null)meta=JsonBoundary.object(small.toString("UTF-8"),1048576);}
    if(size!=e.getSize()||crc.getValue()!=e.getCrc())throw new IOException("Recording archive is damaged");if(name.equals("events.jsonl"))events=true;
   }
   if(names.contains("samples.jsonl")&&names.contains("samples.qchunk"))throw new IOException("Ambiguous ECG sample members");
   if(names.contains("samples.qchunk"))try(InputStream samples=zip.getInputStream(zip.getEntry("samples.qchunk"))){RecordingSampleReader.verify(samples,MAX_EXPANDED);}
   if(expanded>source.getParentFile().getUsableSpace()/3)throw new IOException("Not enough free space to safely import this recording");
   if(meta==null||!events||meta.optInt("schema_version")!=1||!meta.optString("session_id").matches("[0-9a-fA-F-]{36}")||meta.optString("source").isEmpty())throw new IOException("This file is not a supported QardioCore recording");
   try(InputStream in=zip.getInputStream(zip.getEntry("events.jsonl"))){lines(in,e->{});}
  }AnnotationStore.validateImported(source);return meta;
 }
 private SafeImport(){}
}
