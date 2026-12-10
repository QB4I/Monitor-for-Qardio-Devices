package org.qardiocore.lab;
import org.json.*;import java.io.*;import java.util.zip.*;
/** Streaming byte projection; originals are included verbatim by ResearchLog. No source rewrites. */
public final class ResearchByteExport {
 private static final long RESERVE=64L*1024*1024;
 public static void write(ZipOutputStream zip,File[] files,File destination)throws IOException {
  zip.putNextEntry(new ZipEntry("raw-byte-observations.jsonl"));long written=0;
  for(File f:files){if(!f.getName().matches("events-[0-9]{6}[.]jsonl"))continue;
   try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(f),"UTF-8"))){String line;
    while((line=reader.readLine())!=null){if(Thread.currentThread().isInterrupted())throw new IOException("Export cancelled");if(destination.getUsableSpace()<RESERVE)throw new IOException("Research export storage reserve reached; originals retained");if(line.length()>262144)throw new IOException("Oversized research row");
     try{JSONObject e=new JSONObject(line);String type=e.optString("event_type"),uuid=e.optString("uuid");
      if(type.equals("research_marker")||type.equals("temperature_reference")){written=emit(zip,new JSONObject().put("timestamp",e.opt("wall_ms")).put("monotonic_ns",e.opt("monotonic_ns")).put("device",e.opt("core_serial")).put("marker",e.opt("diagnostics")).put("event_type",type),written);continue;}
      if(!type.equals("notification")&&!type.equals("read_result"))continue;
      // ECG/history are known packet streams: retain complete original payloads without a second per-byte expansion.
      if(uuid.equalsIgnoreCase(ResearchLog.ECG)||uuid.equalsIgnoreCase("2ff7d084-38ae-493b-94ce-289052145416"))continue;
      byte[] bytes=ResearchLog.unhex(e.optString("value_hex"));for(int i=0;i<bytes.length;i++)written=emit(zip,new JSONObject().put("timestamp",e.opt("wall_ms")).put("monotonic_ns",e.opt("monotonic_ns")).put("device",e.opt("core_serial")).put("firmware",e.opt("firmware")).put("service_uuid",e.opt("service_uuid")).put("characteristic_uuid",uuid).put("offset",i).put("raw_hex",String.format(java.util.Locale.ROOT,"%02X",bytes[i]&255)).put("u8",bytes[i]&255).put("s8",(int)bytes[i]).put("meaning","UNKNOWN_RAW_BYTE").put("source_chunk",f.getName()).put("research_event_number",e.opt("research_event_number")),written);
     }catch(JSONException ex){throw new IOException("Invalid research JSON; originals retained",ex);}
    }
   }
  }zip.closeEntry();
  zip.putNextEntry(new ZipEntry("raw-byte-export-scope.txt"));zip.write("All original event chunks are preserved verbatim. Per-byte rows cover received non-ECG/non-history characteristic payloads, including unknown bytes. ECG and archive packets remain complete in original chunks and accepted ECG in the Core archive. Timestamps are host arrival; monotonic values compare only within one boot. UNKNOWN_RAW_BYTE does not override separately documented interpretations. Optional logger losses are counted in manifest. Anatomical reference sites are not inferred.\n".getBytes("UTF-8"));zip.closeEntry();
 }
 private static long emit(ZipOutputStream zip,JSONObject row,long used)throws IOException{byte[] b=(row.toString()+"\n").getBytes("UTF-8");if(b.length>Long.MAX_VALUE-used)throw new IOException("Byte projection size overflow; originals retained");zip.write(b);return used+b.length;}
 private ResearchByteExport(){}
}
