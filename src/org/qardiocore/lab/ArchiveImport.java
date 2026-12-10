package org.qardiocore.lab;

import java.io.ByteArrayOutputStream;
import android.content.Context;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

/** Verified selected-recording import as one internal archive, without loose-file replay. */
public final class ArchiveImport {
    public enum Status { IMPORTED, ALREADY_IMPORTED, ALREADY_ON_DEVICE }
    public static final class Result {
        public final Status status;
        public final boolean imported, alreadyOnDevice;
        public final String localRecordId, recordingId, sourceManifestSha256, manifestSha256;
        public final File archive;
        public final long archiveBytes;
        Result(Status status,String localId,String recordingId,String sourceHash,String manifestHash,File archive){
            this.status=status;imported=status==Status.IMPORTED;alreadyOnDevice=status==Status.ALREADY_ON_DEVICE;localRecordId=localId;this.recordingId=recordingId;sourceManifestSha256=sourceHash;manifestSha256=manifestHash;this.archive=archive;archiveBytes=archive==null?0:archive.length();
        }
    }
    private static final Object STAGE_LOCK=new Object();
    private static final Set<String> ACTIVE_STAGES=new HashSet<>();
    public static final class StageRecovery {
        public final int removedStages,preservedStages;public final long removedBytes;
        StageRecovery(int removed,int preserved,long bytes){removedStages=removed;preservedStages=preserved;removedBytes=bytes;}
    }
    private ArchiveImport() {}
    /** Remove only our explicitly marked, inactive staging files; preserve anything ambiguous. */
    public static StageRecovery recoverAbandonedStages(File filesDir)throws IOException{
        synchronized(STAGE_LOCK){
            File app=filesDir.getCanonicalFile(),root=new File(app,"imported-archives").getAbsoluteFile();
            if(!root.exists())return new StageRecovery(0,0,0);ensureDirectory(root,app);
            File staging=new File(root,".staging").getAbsoluteFile();if(!staging.exists())return new StageRecovery(0,0,0);ensureDirectory(staging,root);
            File[] entries=staging.listFiles();if(entries==null)throw new IOException("Could not inspect import staging");
            int removed=0,preserved=0;long bytes=0;
            for(File stage:entries){
                if(!stage.getName().matches("import-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")||ACTIVE_STAGES.contains(stage.getAbsolutePath())){preserved++;continue;}
                File marker=new File(stage,".archive-stage-owner");
                if(!stage.isDirectory()||!stage.getCanonicalFile().equals(stage.getAbsoluteFile())||!marker.isFile()||!marker.getCanonicalFile().equals(marker.getAbsoluteFile())||marker.length()>128){preserved++;continue;}
                String owner;try(InputStream in=new FileInputStream(marker);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[128];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);owner=out.toString("UTF-8");}
                if(!stage.getName().equals(owner)){preserved++;continue;}
                File[] children=stage.listFiles();if(children==null){preserved++;continue;}
                boolean safe=true;long size=0;
                for(File f:children){String name=f.getName();if(!f.isFile()||!f.getCanonicalFile().equals(f.getAbsoluteFile())||!(name.equals(".archive-stage-owner")||name.equals("archive.zip.partial")||name.equals("archive.zip")||name.equals("import-origin.json"))){safe=false;break;}if(size>Long.MAX_VALUE-f.length()){safe=false;break;}size+=f.length();}
                if(!safe){preserved++;continue;}
                boolean complete=true;for(File f:children)if(!f.equals(marker)&&!f.delete())complete=false;
                if(complete&&marker.delete()&&stage.delete()){removed++;bytes+=size;}else preserved++;
            }
            return new StageRecovery(removed,preserved,bytes);
        }
    }

    /** Android entry point; checks live-recording identity and queued recovery before dedupe. */
    public static Result importSelected(Context context,PortableArchiveReader reader,String recordingId,PortableArchiveWriter.Progress progress)throws IOException{
        if(context==null)throw new IOException("Application context is unavailable");return importSelected(context.getFilesDir(),context.getCacheDir(),context,reader,recordingId,progress);
    }
    /** Host/test entry point; callers must provide the app's actual files and cache roots. */
    public static Result importSelected(File filesDir,File cacheDir,PortableArchiveReader reader,String recordingId,PortableArchiveWriter.Progress progress)throws IOException{
        return importSelected(filesDir,cacheDir,null,reader,recordingId,progress);
    }
    /** Compatibility overload for core-only callers; local-session dedupe still checks source hashes. */
    public static Result importSelected(File filesDir,PortableArchiveReader reader,String recordingId,PortableArchiveWriter.Progress progress)throws IOException{
        return importSelected(filesDir,new File(filesDir,".archive-import-cache"),null,reader,recordingId,progress);
    }
    private static Result importSelected(File filesDir,File cacheDir,Context context,PortableArchiveReader reader,String recordingId,PortableArchiveWriter.Progress progress)throws IOException{
        if(filesDir==null||cacheDir==null||reader==null||recordingId==null||!recordingId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))throw new IOException("Invalid import selection");
        PortableArchiveReader.Verification sourceVerification=reader.verification();
        if(sourceVerification==null||!sourceVerification.portable()||sourceVerification.manifest==null||sourceVerification.manifestSha256==null||!sourceVerification.manifestSha256.matches("[0-9a-f]{64}"))throw new IOException("Source archive has not passed full verification");
        PortableArchiveManifest.Recording source=recording(sourceVerification.manifest,recordingId);if(source==null)throw new IOException("Selected recording is not in this archive");
        File appRoot=filesDir.getCanonicalFile();File root=new File(appRoot,"imported-archives").getAbsoluteFile();ensureDirectory(root,appRoot);
        Result onDevice=matchLocalSource(appRoot,cacheDir.getCanonicalFile(),context,sourceVerification,source,progress);if(onDevice!=null)return onDevice;
        String localId=stableId(source,recordingId);File target=new File(root,localId).getAbsoluteFile();File archive=new File(target,"archive.zip");
        if(target.exists())return verifyExisting(target,archive,localId,recordingId,sourceVerification.manifestSha256,source,progress);
        Result crossArchive=existingSameRecording(root,localId,recordingId,sourceVerification.manifestSha256,source,progress);if(crossArchive!=null)return crossArchive;
        recoverAbandonedStages(appRoot);
        File stagingRoot=new File(root,".staging").getAbsoluteFile(),stage;
        synchronized(STAGE_LOCK){ensureDirectory(stagingRoot,root);stage=new File(stagingRoot,"import-"+UUID.randomUUID().toString()).getAbsoluteFile();if(!stage.mkdir())throw new IOException("Could not create import staging directory");ACTIVE_STAGES.add(stage.getAbsolutePath());}
        File partial=new File(stage,"archive.zip.partial"),origin=new File(stage,"import-origin.json");boolean moved=false;
        try{
            File marker=new File(stage,".archive-stage-owner");try(FileOutputStream out=new FileOutputStream(marker)){out.write(stage.getName().getBytes("UTF-8"));out.getFD().sync();}
            List<PortableArchiveWriter.Member> members=new ArrayList<>();String prefix="recordings/"+recordingId+"/";long selectedBytes=0;
            for(PortableArchiveManifest.Member member:source.members){if(!member.path.startsWith(prefix))throw new IOException("Selected member is outside its recording");if(selectedBytes>Long.MAX_VALUE-member.bytes)throw new IOException("Selected recording size overflow");selectedBytes+=member.bytes;String relative=member.path.substring(prefix.length());members.add(new PortableArchiveWriter.Member(relative,member.bytes,member.modifiedWallMs,()->reader.openEntry(member.path)));}
            if(members.isEmpty())throw new IOException("Selected recording has no data files");long reserve=Math.max(16L*1024*1024,selectedBytes/100);if(selectedBytes>Long.MAX_VALUE-reserve||filesDir.getUsableSpace()<selectedBytes+reserve)throw new IOException("Not enough free space to import this recording safely");
            final long minimumFree=reserve;final java.util.concurrent.atomic.AtomicBoolean lowSpace=new java.util.concurrent.atomic.AtomicBoolean();final PortableArchiveWriter.Progress guardedProgress=new PortableArchiveWriter.Progress(){public boolean cancelled(){if(progress!=null&&progress.cancelled())return true;if(filesDir.getUsableSpace()<minimumFree){lowSpace.set(true);return true;}return false;}public void changed(String phase,long done,long total){if(progress!=null)progress.changed(phase,done,total);}};
            PortableArchiveWriter.Recording selected=new PortableArchiveWriter.Recording(source.id,source.deviceType,source.deviceIdentity,source.startedWallMs,source.endedWallMs,true,false,members);PortableArchiveManifest written;
            try(FileOutputStream output=new FileOutputStream(partial)){written=PortableArchiveWriter.write(output,java.util.Collections.singletonList(selected),guardedProgress);output.getFD().sync();}catch(IOException failure){if(lowSpace.get())throw new IOException("Import stopped because available storage fell below the reserved minimum; partial staging may need cleanup",failure);throw failure;}
            assertMembersPreserved(source,written);PortableArchiveReader.Verification verified;
            try(PortableArchiveReader local=PortableArchiveReader.open(new FileSource(partial))){verified=local.verify(progress);if(!verified.portable())throw new IOException("Imported archive did not pass verification");assertMembersPreserved(source,verified.manifest);}
            JSONObject metadata=new JSONObject();metadata.put("schema_version",1);metadata.put("local_record_id",localId);metadata.put("source_manifest_sha256",sourceVerification.manifestSha256);metadata.put("source_recording_id",recordingId);metadata.put("archive_manifest_sha256",verified.manifestSha256);metadata.put("archive_bytes",partial.length());metadata.put("imported_wall_ms",System.currentTimeMillis());
            try(FileOutputStream output=new FileOutputStream(origin)){output.write(metadata.toString().getBytes("UTF-8"));output.getFD().sync();}
            File stagedArchive=new File(stage,"archive.zip");if(!partial.renameTo(stagedArchive))throw new IOException("Could not finalize imported archive");
            installStage(stage,target);moved=true;
            return new Result(Status.IMPORTED,localId,recordingId,sourceVerification.manifestSha256,verified.manifestSha256,new File(target,"archive.zip"));
        }catch(JSONException e){throw new IOException("Could not write import provenance",e);}finally{synchronized(STAGE_LOCK){if(!moved)cleanupStage(stage,partial,origin);ACTIVE_STAGES.remove(stage.getAbsolutePath());}}
    }

    static void installStage(File stage,File target)throws IOException{
        if(target.exists()||!stage.renameTo(target))throw new IOException("Could not atomically install imported recording");
        // A crash or failed delete can leave this harmless marker in the committed directory.
        new File(target,".archive-stage-owner").delete();
    }

    private static Result matchLocalSource(File files,File cache,Context context,PortableArchiveReader.Verification verification,PortableArchiveManifest.Recording source,PortableArchiveWriter.Progress progress)throws IOException{
        String id=source.id;ArchiveSnapshot snapshot=null;boolean exists=false;File selected=null;
        if(id.startsWith("arm_")||id.startsWith("aux_")||id.startsWith("base_")){String parent=id.startsWith("arm_")?"arm_sessions":id.startsWith("aux_")?"aux_sessions":"base_sessions";selected=new File(files,parent+File.separator+id.substring(id.startsWith("base_")?5:4));exists=selected.exists();}
        else if(id.startsWith("typed_")){selected=new File(files,"typed_measurements_v1/"+id.substring(6)+".json");exists=selected.exists();}
        else if(id.matches("[0-9a-fA-F-]{36}")){selected=new File(files,"sessions/"+id);exists=selected.exists();if(exists&&context!=null&&RecoveryJob.archiveBlocked(context,id))throw new IOException("The on-device recording is active or has queued recovery; import is postponed");File active=new File(files,"active-recording.json");if(exists&&active.isFile())try{if(id.equals(RecordingStore.json(active).optString("session_id")))throw new IOException("The on-device recording is active; import is postponed");}catch(IOException known){throw known;}catch(Exception malformed){throw new IOException("The active recording identity could not be checked",malformed);}}
        if(!exists)return null;
        try{
            if(id.startsWith("arm_")||id.startsWith("aux_")||id.startsWith("base_"))snapshot=ArchiveSnapshot.captureDevice(files,cache,id,progress);
            else if(id.startsWith("typed_"))snapshot=ArchiveSnapshot.captureTyped(files,cache,id,progress);
            else snapshot=ArchiveSnapshot.captureCore(files,cache,id,"",false,progress);
            snapshot.verifyManifest(verification.manifest,progress);
            return new Result(Status.ALREADY_ON_DEVICE,"",id,verification.manifestSha256,null,null);
        }catch(Exception conflict){throw new IOException("A local recording with this identity exists but its full content cannot be proven identical; import was skipped",conflict);}finally{if(snapshot!=null)snapshot.close();}
    }
    private static Result existingSameRecording(File root,String preferredId,String recordingId,String sourceHash,PortableArchiveManifest.Recording source,PortableArchiveWriter.Progress progress)throws IOException{
        File[] children=root.listFiles();if(children==null)throw new IOException("Could not inspect imported archive catalog");if(children.length>10000)throw new IOException("Imported archive catalog exceeds its safety limit");
        for(File child:children){if(!child.isDirectory()||child.getName().equals(".staging"))continue;if(!child.getName().matches("[0-9a-fA-F-]{36}"))throw new IOException("Imported archive catalog contains an unsafe entry");File canonical=child.getCanonicalFile();if(!canonical.getParentFile().equals(root)||!canonical.equals(child.getAbsoluteFile()))throw new IOException("Imported archive catalog contains a linked entry");File origin=new File(child,"import-origin.json");if(!origin.isFile()||origin.length()>65536)throw new IOException("Imported archive provenance is unavailable");JSONObject metadata=readJson(origin);if(recordingId.equals(metadata.optString("source_recording_id"))){if(!child.getName().equals(preferredId))throw new IOException("An imported recording with this UUID has different content; import was skipped");return verifyExisting(child,new File(child,"archive.zip"),child.getName(),recordingId,sourceHash,source,progress);}}
        return null;
    }
    private static Result verifyExisting(File target,File archive,String localId,String recordingId,String sourceHash,PortableArchiveManifest.Recording source,PortableArchiveWriter.Progress progress)throws IOException{
        File canonical=target.getCanonicalFile();if(!canonical.getParentFile().equals(target.getAbsoluteFile().getParentFile())||!canonical.equals(target.getAbsoluteFile())||!target.isDirectory()||!archive.isFile()||!archive.getCanonicalFile().equals(archive.getAbsoluteFile()))throw new IOException("An invalid imported archive already uses this stable identity");
        File origin=new File(target,"import-origin.json");if(!origin.isFile()||origin.length()>65536||!origin.getCanonicalFile().equals(origin.getAbsoluteFile()))throw new IOException("Imported recording provenance is unavailable");JSONObject metadata=readJson(origin);if(metadata.optInt("schema_version")!=1||!localId.equals(metadata.optString("local_record_id"))||!recordingId.equals(metadata.optString("source_recording_id")))throw new IOException("Imported recording identity conflicts with this source");
        String manifestHash=metadata.optString("archive_manifest_sha256");if(!manifestHash.matches("[0-9a-f]{64}")||archive.length()!=metadata.optLong("archive_bytes"))throw new IOException("Imported archive receipt does not match its file");
        try(PortableArchiveReader local=PortableArchiveReader.open(new FileSource(archive))){PortableArchiveReader.Verification checked=local.verify(progress);if(!checked.portable()||!manifestHash.equals(checked.manifestSha256))throw new IOException("Imported archive failed integrity verification");assertMembersPreserved(source,checked.manifest);}
        return new Result(Status.ALREADY_IMPORTED,localId,recordingId,sourceHash,manifestHash,archive);
    }
    private static void assertMembersPreserved(PortableArchiveManifest.Recording source,PortableArchiveManifest manifest)throws IOException{
        PortableArchiveManifest.Recording copied=recording(manifest,source.id);if(copied==null||!source.deviceType.equals(copied.deviceType)||!source.deviceIdentity.equals(copied.deviceIdentity)||source.startedWallMs!=copied.startedWallMs||source.endedWallMs!=copied.endedWallMs||source.members.size()!=copied.members.size())throw new IOException("Imported recording metadata differs from its source");
        Map<String,PortableArchiveManifest.Member> members=new HashMap<>();for(PortableArchiveManifest.Member member:copied.members)members.put(member.path,member);String prefix="recordings/"+source.id+"/";
        for(PortableArchiveManifest.Member original:source.members){PortableArchiveManifest.Member actual=members.get(original.path);if(actual==null||actual.bytes!=original.bytes||actual.modifiedWallMs!=original.modifiedWallMs||!actual.sha256.equals(original.sha256))throw new IOException("Imported data differs from source member: "+original.path);}
    }
    private static PortableArchiveManifest.Recording recording(PortableArchiveManifest manifest,String id){for(PortableArchiveManifest.Recording value:manifest.recordings)if(value.id.equals(id))return value;return null;}
    static String stableId(PortableArchiveManifest.Recording recording,String recordingId)throws IOException{try{MessageDigest digest=MessageDigest.getInstance("SHA-256");digest.update(recordingId.getBytes("UTF-8"));digest.update((byte)0);digest.update(recording.deviceType.getBytes("UTF-8"));digest.update((byte)0);digest.update(recording.deviceIdentity.getBytes("UTF-8"));digest.update((byte)0);digest.update(Long.toString(recording.startedWallMs).getBytes("UTF-8"));digest.update((byte)0);digest.update(Long.toString(recording.endedWallMs).getBytes("UTF-8"));java.util.ArrayList<PortableArchiveManifest.Member> members=new java.util.ArrayList<>(recording.members);java.util.Collections.sort(members,(a,b)->a.path.compareTo(b.path));for(PortableArchiveManifest.Member member:members){digest.update((byte)0);digest.update(member.path.getBytes("UTF-8"));digest.update((byte)0);digest.update(Long.toString(member.bytes).getBytes("UTF-8"));digest.update((byte)0);digest.update(Long.toString(member.modifiedWallMs).getBytes("UTF-8"));digest.update((byte)0);digest.update(member.sha256.getBytes("UTF-8"));}byte[] bytes=digest.digest();long high=0,low=0;for(int i=0;i<8;i++)high=(high<<8)|(bytes[i]&255L);for(int i=8;i<16;i++)low=(low<<8)|(bytes[i]&255L);high=(high&0xffffffffffff0fffL)|0x8000L;low=(low&0x3fffffffffffffffL)|0x8000000000000000L;return new UUID(high,low).toString();}catch(Exception e){throw new IOException("Could not derive stable import identity",e);}}
    private static void ensureDirectory(File directory,File parent)throws IOException{if(directory.exists()){if(!directory.isDirectory()||!directory.getCanonicalFile().equals(directory.getAbsoluteFile())||!directory.getCanonicalFile().getParentFile().equals(parent.getCanonicalFile()))throw new IOException("Imported archive root is linked or outside application storage");}else if(!directory.mkdir())throw new IOException("Could not create imported archive directory");}
    private static JSONObject readJson(File file)throws IOException{try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(out.size()>65536-n)throw new IOException("Import provenance is too large");out.write(buffer,0,n);}return new JSONObject(out.toString("UTF-8"));}catch(Exception e){if(e instanceof IOException)throw(IOException)e;throw new IOException("Import provenance is invalid",e);}}
    private static void cleanupStage(File stage,File archive,File origin){if(archive.exists())archive.delete();if(origin.exists())origin.delete();File partial=new File(stage,"archive.zip.partial"),staged=new File(stage,"archive.zip");if(partial.exists())partial.delete();if(staged.exists())staged.delete();if(!archive.exists()&&!origin.exists()&&!partial.exists()&&!staged.exists()){File marker=new File(stage,".archive-stage-owner");if(marker.exists())marker.delete();if(stage.exists())stage.delete();}}
    private static final class FileSource implements PortableArchiveReader.SeekableSource{private final RandomAccessFile file;FileSource(File path)throws IOException{file=new RandomAccessFile(path,"r");}public long size()throws IOException{return file.length();}public synchronized int readAt(long position,byte[] buffer,int offset,int length)throws IOException{file.seek(position);return file.read(buffer,offset,length);}public void close()throws IOException{file.close();}}
}
