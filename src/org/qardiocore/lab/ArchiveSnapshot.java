package org.qardiocore.lab;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.Enumeration;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Immutable, leased view of completed recording files, with verified catalog-first removal. */
public final class ArchiveSnapshot implements Closeable {
    private static final int MAX_FILES = PortableArchiveManifest.MAX_ENTRIES;
    private static final int BUFFER = 65536;
    private final File filesRoot, cacheRoot, sessionRoot, sessionDir, researchDir, recoveryDir, recoveryJobDir;
    private final String id;
    private final List<TrackedFile> members;
    private final List<Root> roots;
    private final List<File> capturedDirectories;
    private final List<TrackedFile> cacheFiles;
    private final TrackedFile integrityCache,compactionReceipt;
    private PortableArchiveManifest verifiedManifest;
    private String verifiedManifestFingerprint="";
    private final PortableArchiveWriter.Recording recording;
    private final long sourceBytes;
    private final long redundantZipBytes;
    private final long redundantZipModified;
    private final String redundantZipSha256;
    private boolean closed;

    private static final class Root {
        final File dir; final String prefix; final boolean session;
        Root(File d,String p,boolean s){dir=d;prefix=p;session=s;}
    }
    private static final class TrackedFile {
        final String path; final File file,root; final long size,modified,sourceModified; final boolean sessionMember; final String zipMember;
        TrackedFile(String p,File f,boolean s,File root){path=p;file=f;this.root=root;size=f.length();modified=f.lastModified();sourceModified=modified;sessionMember=s;zipMember=null;}
        TrackedFile(String p,File zip,long bytes,long memberTime,File root){path=p;file=zip;this.root=root;size=bytes;sourceModified=zip.lastModified();modified=memberTime>=0?memberTime:sourceModified;sessionMember=true;zipMember=p;}
        InputStream open()throws IOException{if(zipMember==null)return new FileInputStream(file);ZipFile z=new ZipFile(file);try{ZipEntry e=z.getEntry(zipMember);if(e==null||e.isDirectory()||e.getSize()!=size)throw new IOException("Canonical member changed");InputStream in=z.getInputStream(e);return new java.io.FilterInputStream(in){public void close()throws IOException{try{super.close();}finally{z.close();}}};}catch(IOException|RuntimeException ex){z.close();throw ex;}}
    }

    private ArchiveSnapshot(File files,File cache,File sessionRoot,File session,File research,File recoveries,File jobs,String id,
                            List<TrackedFile> members,List<Root> roots,List<File> capturedDirectories,List<TrackedFile> cacheFiles,TrackedFile integrityCache,TrackedFile compactionReceipt,
                            PortableArchiveWriter.Recording recording,long sourceBytes,File redundantZip,String zipHash){
        filesRoot=files;cacheRoot=cache;this.sessionRoot=sessionRoot;sessionDir=session;researchDir=research;recoveryDir=recoveries;recoveryJobDir=jobs;this.id=id;
        this.members=members;this.roots=roots;this.capturedDirectories=capturedDirectories;this.cacheFiles=cacheFiles;this.integrityCache=integrityCache;this.compactionReceipt=compactionReceipt;this.recording=recording;this.sourceBytes=sourceBytes;
        redundantZipBytes=redundantZip==null?0:redundantZip.length();redundantZipModified=redundantZip==null?0:redundantZip.lastModified();redundantZipSha256=zipHash;
    }

    /** The lease remains held until close(), including across user confirmation. */
    public static ArchiveSnapshot captureCore(File filesDir,File cacheDir,String id,String activeId,boolean recoveryPending,PortableArchiveWriter.Progress progress)throws Exception{
        if(id==null||!id.matches("[0-9a-fA-F-]{36}"))throw new IOException("Invalid recording identity");
        if(recoveryPending)throw new IOException("Recovery is queued or active for this recording");
        File files=filesDir.getCanonicalFile(),cache=cacheDir.getCanonicalFile();
        File sessions=trustedChildRoot(files,"sessions");
        File requested=new File(sessions,id).getAbsoluteFile();File session=requested.getCanonicalFile();
        if(!session.getParentFile().equals(sessions)||!session.isDirectory()||!session.equals(requested))throw new IOException("Recording location is invalid");
        if(id.equals(activeId))throw new IOException("The active recording cannot be moved");
        File active=new File(files,"active-recording.json");if(active.isFile()&&id.equals(RecordingStore.json(active).optString("session_id")))throw new IOException("The active recording cannot be moved");
        if(!Session.claimDirectoryArchive(session))throw new IOException("Recording is active, recovering, or being changed");
        boolean keep=false;
        try{
            check(progress,0,0,"Checking recording");
            RecordingStore.Entry entry=RecordingStore.entry(session);
            if(!id.equals(entry.id)||!finalized(entry)||Session.directoryHasWriter(session))throw new IOException("Only completed, inactive recordings can be moved");
            File research=trustedChild(files,"sensor-research",id);
            File recoveries=trustedChild(files,"recoveries",id);
            File jobs=trustedChild(files,"recovery-jobs",id);
            ArrayList<Root> roots=new ArrayList<>();roots.add(new Root(session,"",true));roots.add(new Root(research,"sensor-research/"+id+"/",false));roots.add(new Root(recoveries,"recoveries/"+id+"/",false));roots.add(new Root(jobs,"recovery-jobs/"+id+"/",false));
            ArrayList<TrackedFile> tracked=new ArrayList<>();ArrayList<File> capturedDirectories=new ArrayList<>();
            File redundantZip=new File(session,"qardiocore-lab-"+id+".zip");
            File integrityFile=new File(session,"archive-integrity.json");TrackedFile integrityTracked=null;
            if(integrityFile.exists()){if(!integrityFile.isFile()||!integrityFile.getCanonicalFile().equals(integrityFile.getAbsoluteFile()))throw new IOException("Invalid archive integrity cache");integrityTracked=new TrackedFile("archive-integrity.json",integrityFile,true,session);}
            File compactionFile=new File(session,"canonical-compaction.json");TrackedFile compactionTracked=null;
            if(compactionFile.exists()){if(!compactionFile.isFile()||!compactionFile.getCanonicalFile().equals(compactionFile.getAbsoluteFile()))throw new IOException("Invalid compaction receipt");compactionTracked=new TrackedFile("canonical-compaction.json",compactionFile,true,session);}
            for(Root root:roots)collect(root,session,id,redundantZip,tracked,capturedDirectories,progress);
            if(redundantZip.isFile()){ArchiveIntegrity.verify(redundantZip,ArchiveIntegrity.Kind.RECORDING,progress==null?null:progress::cancelled,48L*1024*1024*1024);collectVirtual(redundantZip,session,tracked);}
            if(tracked.isEmpty())throw new IOException("No complete recording source files are available");
            if(tracked.size()>MAX_FILES)throw new IOException("Recording has too many files for a portable archive");
            Collections.sort(tracked,(a,b)->a.path.compareTo(b.path));
            ArrayList<PortableArchiveWriter.Member> sourceMembers=new ArrayList<>();long bytes=0;
            for(TrackedFile file:tracked){if(bytes>Long.MAX_VALUE-file.size)throw new IOException("Recording size overflow");bytes+=file.size;sourceMembers.add(file.zipMember==null?PortableArchiveWriter.Member.file(file.path,file.file):new PortableArchiveWriter.Member(file.path,file.size,file.modified,file::open));}
            File[] cacheTargets=cacheFiles(cache,id);ArrayList<TrackedFile> cacheTracked=new ArrayList<>();for(File f:cacheTargets)cacheTracked.add(new TrackedFile(f.getName(),f,false,f.getParentFile()));
            String zipHash="";if(redundantZip.isFile()){
                verifyRedundantZip(redundantZip,tracked,progress);zipHash=hashFile(redundantZip,progress,"Checking retained session archive");
            }
            PortableArchiveWriter.Recording portable=new PortableArchiveWriter.Recording(id,"QARDIOCORE",entry.serial,entry.wall,Math.max(entry.wall,entry.endedWall),true,false,sourceMembers);
            ArchiveSnapshot result=new ArchiveSnapshot(files,cache,sessions,session,research,recoveries,jobs,id,tracked,roots,capturedDirectories,cacheTracked,integrityTracked,compactionTracked,portable,bytes,redundantZip,zipHash);
            keep=true;return result;
        }finally{if(!keep)Session.releaseDirectoryArchive(session);}
    }
    public static ArchiveSnapshot captureCore(File filesDir,File cacheDir,String id,String activeId,PortableArchiveWriter.Progress progress)throws Exception{return captureCore(filesDir,cacheDir,id,activeId,false,progress);}

    /** Completed Arm/Aux/Base journals; source writers hold a matching mutation lease. */
    public static ArchiveSnapshot captureDevice(File filesDir,File cacheDir,String selection,PortableArchiveWriter.Progress progress)throws Exception{
        boolean arm=selection!=null&&selection.startsWith("arm_");
        boolean aux=selection!=null&&selection.startsWith("aux_");
        boolean base=selection!=null&&selection.startsWith("base_");
        if(selection==null||(!arm&&!aux&&!base))throw new IOException("Invalid device session selection");
        String localId=selection.substring(base?5:4);
        if(!localId.matches("[A-Za-z0-9_-]{1,80}"))throw new IOException("Invalid device session identity");
        String rootName=arm?"arm_sessions":aux?"aux_sessions":"base_sessions";
        File files=filesDir.getCanonicalFile(),parent=trustedChildRoot(files,rootName);
        File dir=trustedChild(files,rootName,localId);
        if(!dir.isDirectory()||!Session.claimDirectoryArchive(dir))throw new IOException("Device session is unavailable, active, or already being archived");
        boolean keep=false;
        try{
            JSONObject metadata=boundedMetadata(new File(dir,"metadata.json"));
            if(!localId.equals(metadata.optString("session_id")))throw new IOException("Device session identity mismatch");
            JSONObject terminal=arm?metadata:boundedMetadata(new File(dir,"outcome.json"));
            long started=metadata.optLong(arm?"started_ms":"started_wall_ms");
            long ended=terminal.optLong(arm?"ended_ms":"ended_wall_ms");
            if(started<=0||ended<started)throw new IOException("Only ended device sessions can be archived");
            String family=metadata.optString("family",arm?"QARDIOARM":base?"QARDIOBASE2":"AUXILIARY");
            String identity=metadata.isNull("serial")?"":metadata.optString("serial");
            if(base&&identity.isEmpty()){
                File candidateFile=new File(dir,"candidate.json");
                if(candidateFile.isFile())identity=boundedMetadata(candidateFile).optString("serial");
            }
            if(identity.isEmpty())identity=metadata.optString(arm?"ble_address":"address");
            ArchiveSnapshot value=captureSimple(files,cacheDir.getCanonicalFile(),parent,dir,selection,family,identity,started,ended,false,progress);
            keep=true;return value;
        }finally{if(!keep)Session.releaseDirectoryArchive(dir);}
    }

    /** Includes valid orphan facts as well as facts associated with device journals. */
    public static ArchiveSnapshot captureTyped(File filesDir,File cacheDir,String selection,PortableArchiveWriter.Progress progress)throws Exception{
        if(selection==null||!selection.matches("typed_[0-9a-f]{64}"))throw new IOException("Invalid measurement selection");
        String eventId=selection.substring(6);File files=filesDir.getCanonicalFile(),parent=trustedChildRoot(files,"typed_measurements_v1");
        File file=new File(parent,eventId+".json").getAbsoluteFile();
        if(!file.isFile()||!file.getCanonicalFile().equals(file)||!Session.claimDirectoryArchive(file))throw new IOException("Measurement is unavailable or being archived");
        boolean keep=false;
        try{
            JSONObject event=new ConsumerMeasurementStore(files).readVerified(eventId);long timestamp=event.getLong("timestamp_ms");
            ArchiveSnapshot value=captureSimple(files,cacheDir.getCanonicalFile(),parent,file,selection,event.getString("kind"),event.getString("device_identity"),timestamp,timestamp,true,progress);
            keep=true;return value;
        }finally{if(!keep)Session.releaseDirectoryArchive(file);}
    }

    private static ArchiveSnapshot captureSimple(File files,File cache,File parent,File selected,String id,String type,String identity,long start,long end,boolean single,PortableArchiveWriter.Progress progress)throws Exception{
        ArrayList<Root> roots=new ArrayList<>();roots.add(new Root(selected,single?"typed-measurement.json":"",false));
        ArrayList<TrackedFile> tracked=new ArrayList<>();ArrayList<File> dirs=new ArrayList<>();
        collect(roots.get(0),selected,id,null,tracked,dirs,progress);
        if(tracked.isEmpty())throw new IOException("No complete source files are available");
        Collections.sort(tracked,(a,b)->a.path.compareTo(b.path));
        ArrayList<PortableArchiveWriter.Member> members=new ArrayList<>();long bytes=0;
        for(TrackedFile file:tracked){if(bytes>Long.MAX_VALUE-file.size)throw new IOException("Source size overflow");bytes+=file.size;members.add(PortableArchiveWriter.Member.file(file.path,file.file));}
        PortableArchiveWriter.Recording portable=new PortableArchiveWriter.Recording(id,type,identity,start,end,true,false,members);
        return new ArchiveSnapshot(files,cache,parent,selected,null,null,null,id,tracked,roots,dirs,new ArrayList<>(),null,null,portable,bytes,null,"");
    }
    private static JSONObject boundedMetadata(File file)throws Exception{
        if(!file.isFile()||file.length()>1024*1024||!file.getCanonicalFile().equals(file.getAbsoluteFile()))throw new IOException("Session metadata unavailable or invalid");
        JSONObject value=RecordingStore.json(file);if(value.length()==0)throw new IOException("Session metadata could not be parsed");return value;
    }

    public PortableArchiveWriter.Recording recording(){return recording;}
    public long sourceBytes(){return sourceBytes;}
    public long retainedArchiveBytes(){return redundantZipBytes;}
    /** Logical file bytes in the verified deletion plan; excludes ZIP-backed virtual members. */
    public long reclaimableBytes()throws IOException{long total=0;ArrayList<TrackedFile> physical=new ArrayList<>();for(TrackedFile f:members)if(f.zipMember==null)physical.add(f);if(integrityCache!=null)physical.add(integrityCache);if(compactionReceipt!=null)physical.add(compactionReceipt);physical.addAll(cacheFiles);for(TrackedFile f:physical){if(total>Long.MAX_VALUE-f.size)throw new IOException("Reclaimable byte overflow");total+=f.size;}if(total>Long.MAX_VALUE-redundantZipBytes)throw new IOException("Reclaimable byte overflow");return total+redundantZipBytes;}
    public String recordingId(){return id;}
    public boolean isOpen(){return !closed;}

    /** Rehashes exact source members after the export and rejects any inventory or byte drift. */
    public synchronized void verifyManifest(PortableArchiveManifest manifest,PortableArchiveWriter.Progress progress)throws IOException{
        ensureOpen();if(manifest==null)throw new IOException("Portable archive manifest is missing");manifest.validate();
        PortableArchiveManifest.Recording group=null;for(PortableArchiveManifest.Recording r:manifest.recordings)if(id.equals(r.id)){group=r;break;}
        if(group==null||group.members.size()!=members.size())throw new IOException("Archive does not contain the complete recording snapshot");
        Map<String,PortableArchiveManifest.Member> declared=new HashMap<>();for(PortableArchiveManifest.Member m:group.members)declared.put(m.path,m);
        Map<String,TrackedFile> actual=new HashMap<>();for(TrackedFile f:members)actual.put("recordings/"+id+"/"+f.path,f);
        if(!declared.keySet().equals(actual.keySet()))throw new IOException("Archive member set differs from the selected snapshot");
        long done=0;for(Map.Entry<String,TrackedFile> item:actual.entrySet()){
            check(progress,done,sourceBytes,"Checking source snapshot");TrackedFile file=item.getValue();PortableArchiveManifest.Member archived=declared.get(item.getKey());
            if(!file.file.isFile()||file.file.lastModified()!=file.sourceModified||(file.zipMember==null&&file.file.length()!=file.size))throw new IOException("Recording source changed during export: "+file.path);
            String hash=hashTracked(file,progress);if(!hash.equals(archived.sha256)||archived.bytes!=file.size||archived.modifiedWallMs!=file.modified)throw new IOException("Recording source no longer matches the verified archive: "+file.path);
            done+=file.size;
        }
        verifyInventory(progress);
        File zip=new File(sessionDir,"qardiocore-lab-"+id+".zip");
        if(redundantZipBytes>0){if(!zip.isFile()||zip.length()!=redundantZipBytes||zip.lastModified()!=redundantZipModified||!hashFile(zip,progress,"Checking retained session archive").equals(redundantZipSha256))throw new IOException("The retained session ZIP changed after the snapshot");}
        verifiedManifest=manifest;verifiedManifestFingerprint=manifestFingerprint(manifest);
    }

    /** Called only by ArchivePruner after the catalog commit; every deletion is journaled first. */
    synchronized ArchivePruner.Result removeVerifiedSources(PortableArchiveManifest manifest,String manifestSha256,PortableArchiveWriter.Progress progress)throws IOException{
        ensureOpen();if(manifest==null||manifest!=verifiedManifest||!manifestFingerprint(manifest).equals(verifiedManifestFingerprint)||manifestSha256==null||!manifestSha256.matches("[0-9a-f]{64}"))throw new IOException("Source snapshot has not passed final verification");
        verifyInventory(progress);File journalRoot=trustedChildRoot(filesRoot,"archive-move-receipts");if(!journalRoot.exists()&&!journalRoot.mkdirs())throw new IOException("Cannot create move receipt directory");
        File journal=new File(journalRoot,id+".json");if(journal.exists())throw new IOException("A prior move cleanup receipt requires review");
        ArrayList<TrackedFile> planned=new ArrayList<>();for(TrackedFile f:members)if(f.zipMember==null)planned.add(f);if(integrityCache!=null)planned.add(integrityCache);if(compactionReceipt!=null)planned.add(compactionReceipt);planned.addAll(cacheFiles);if(redundantZipBytes>0)planned.add(new TrackedFile("sessions/"+id+"/qardiocore-lab-"+id+".zip",new File(sessionDir,"qardiocore-lab-"+id+".zip"),true,sessionDir));
        JSONObject receipt=new JSONObject();JSONArray files=new JSONArray(),directories=new JSONArray();long expected=0;
        try{for(TrackedFile f:planned){if(expected>Long.MAX_VALUE-f.size)throw new IOException("Move plan size overflow");expected+=f.size;String role,archivePath="",expectedHash;if(members.contains(f)){role="member";archivePath="recordings/"+id+"/"+f.path;expectedHash=manifestHash(manifest,archivePath);}else if(f.file.getName().equals("qardiocore-lab-"+id+".zip")){role="redundant_zip";expectedHash=redundantZipSha256;}else if(f==compactionReceipt){role="compaction_receipt";expectedHash=hashFile(f.file,progress,"Preparing cleanup receipt");}else if(f==integrityCache){role="integrity_cache";expectedHash=hashFile(f.file,progress,"Preparing cleanup receipt");}else{role="viewer_cache";expectedHash=hashFile(f.file,progress,"Preparing cleanup receipt");}JSONObject row=new JSONObject();row.put("path",relativeTo(f.root,f.file));row.put("scope",receiptScope(f.root,role));row.put("role",role);row.put("archive_path",archivePath);row.put("expected_sha256",expectedHash);row.put("bytes",f.size);row.put("modified",f.modified);row.put("done",false);files.put(row);}ArrayList<File> orderedDirs=new ArrayList<>(capturedDirectories);Collections.sort(orderedDirs,(a,b)->b.getAbsolutePath().length()-a.getAbsolutePath().length());for(File dir:orderedDirs){Root owner=rootFor(dir);if(owner==null)throw new IOException("Unowned source directory in move plan");JSONObject row=new JSONObject();row.put("path",relativeTo(owner.dir,dir));row.put("scope",receiptScope(owner.dir,"member"));row.put("done",false);directories.put(row);}receipt.put("schema_version",2);receipt.put("recording_id",id);receipt.put("manifest_sha256",manifestSha256);receipt.put("state","planned");receipt.put("planned_bytes",expected);receipt.put("removed_bytes",0);receipt.put("unaccounted_bytes",0);receipt.put("files",files);JSONArray virtual=new JSONArray();for(TrackedFile f:members)if(f.zipMember!=null)virtual.put("recordings/"+id+"/"+f.path);receipt.put("virtual_members",virtual);receipt.put("directories",directories);persistReceipt(journal,receipt);}catch(JSONException e){throw new IOException("Could not create move receipt",e);}
        long removed=0;int removedFiles=0;String failure="";
        for(int i=0;i<planned.size();i++){
            TrackedFile f=planned.get(i);
            try{
                check(progress,removed,expected,"Freeing verified local storage");
                File canonicalRoot=f.root.getCanonicalFile(),canonical=f.file.getCanonicalFile();if(!within(canonicalRoot,canonical)||canonical.equals(canonicalRoot)||!canonical.equals(f.file.getAbsoluteFile()))throw new IOException("Refusing to remove a linked or out-of-root file: "+f.path);
                if(!f.file.exists()||!f.file.isFile()||f.file.length()!=f.size||f.file.lastModified()!=f.modified)throw new IOException("Verified source changed or disappeared: "+f.path);
                if(id.startsWith("typed_")){
                    if(planned.size()!=1||!f.file.equals(new File(filesRoot,"typed_measurements_v1/"+id.substring(6)+".json")))throw new IOException("Typed measurement removal scope is invalid");
                    PortableArchiveManifest.Member fact=null;for(PortableArchiveManifest.Recording r:manifest.recordings)if(id.equals(r.id)&&r.members.size()==1)fact=r.members.get(0);
                    if(fact==null)throw new IOException("Verified typed measurement member is missing");
                    new ConsumerMeasurementStore(filesRoot).preserveArchivedIdentity(id.substring(6),fact.sha256);
                    new ConsumerMeasurementStore(filesRoot).removeArchivedSource(id.substring(6),fact.sha256);
                }else if(!f.file.delete())throw new IOException("Could not remove verified source: "+f.path);
                removed+=f.size;removedFiles++;JSONObject row=files.getJSONObject(i);row.put("done",true);receipt.put("removed_bytes",removed);receipt.put("state","deleting");persistReceipt(journal,receipt);
            }catch(Exception ex){failure=ex.getMessage()==null?"Source cleanup failed":ex.getMessage();break;}
        }
        int directoriesRemaining=0;
        if(failure.isEmpty()){
            try{directoriesRemaining=removeCapturedDirectories(receipt,directories,journal);if(directoriesRemaining>0)failure="One or more source directories are not empty";else{receipt.put("state","complete");persistReceipt(journal,receipt);}}catch(Exception ex){failure=ex.getMessage()==null?"Empty directory cleanup failed":ex.getMessage();directoriesRemaining=Math.max(directoriesRemaining,1);}
        }
        int remaining=0;for(TrackedFile f:planned)if(f.file.exists())remaining++;
        boolean complete=failure.isEmpty()&&remaining==0&&directoriesRemaining==0;
        if(!complete){try{receipt.put("state","incomplete");receipt.put("removed_bytes",removed);receipt.put("error",failure.isEmpty()?"Source files remain after cleanup":failure);persistReceipt(journal,receipt);}catch(Exception receiptFailure){failure=(failure.isEmpty()?"Cleanup incomplete":failure)+"; move receipt update failed";}}
        return new ArchivePruner.Result(complete,removed,expected,removedFiles,remaining,directoriesRemaining,journal.getAbsolutePath(),failure);
    }

    private static void persistReceipt(File target,JSONObject receipt)throws IOException{File temp=new File(target.getPath()+".tmp");try(FileOutputStream out=new FileOutputStream(temp)){out.write(receipt.toString().getBytes("UTF-8"));out.getFD().sync();}catch(Exception e){throw new IOException("Could not write move receipt",e);}if(!temp.renameTo(target))throw new IOException("Could not atomically update move receipt");}

    private void verifyInventory(PortableArchiveWriter.Progress progress)throws IOException{
        ArrayList<TrackedFile> now=new ArrayList<>();ArrayList<File> nowDirectories=new ArrayList<>();File zip=new File(sessionDir,"qardiocore-lab-"+id+".zip");
        for(Root root:roots)collect(root,sessionDir,id,zip,now,nowDirectories,progress);
        if(zip.isFile())collectVirtual(zip,sessionDir,now);
        Collections.sort(now,(a,b)->a.path.compareTo(b.path));if(now.size()!=members.size())throw new IOException("New or removed recording files appeared after export");
        for(int i=0;i<members.size();i++){TrackedFile a=members.get(i),b=now.get(i);if(!a.path.equals(b.path)||a.size!=b.size||a.modified!=b.modified||a.sourceModified!=b.sourceModified||!a.file.equals(b.file)||!java.util.Objects.equals(a.zipMember,b.zipMember))throw new IOException("Recording file inventory changed after export");}
        Collections.sort(nowDirectories,(a,b)->a.getAbsolutePath().compareTo(b.getAbsolutePath()));ArrayList<File> expectedDirectories=new ArrayList<>(capturedDirectories);Collections.sort(expectedDirectories,(a,b)->a.getAbsolutePath().compareTo(b.getAbsolutePath()));if(nowDirectories.size()!=expectedDirectories.size())throw new IOException("Recording directory inventory changed after export");for(int i=0;i<nowDirectories.size();i++)if(!nowDirectories.get(i).equals(expectedDirectories.get(i)))throw new IOException("Recording directory inventory changed after export");
        for(TrackedFile expected:cacheFiles){if(expected.file.exists()&&(expected.file.length()!=expected.size||expected.file.lastModified()!=expected.modified))throw new IOException("Viewer cache changed after export");}
        if(integrityCache!=null&&(!integrityCache.file.isFile()||integrityCache.file.length()!=integrityCache.size||integrityCache.file.lastModified()!=integrityCache.modified))throw new IOException("Archive integrity cache changed after export");
        if(compactionReceipt!=null&&(!compactionReceipt.file.isFile()||compactionReceipt.file.length()!=compactionReceipt.size||compactionReceipt.file.lastModified()!=compactionReceipt.modified))throw new IOException("Compaction receipt changed after export");
        if(!redundantZipSha256.isEmpty()&&(!zip.isFile()||zip.length()!=redundantZipBytes||zip.lastModified()!=redundantZipModified))throw new IOException("Retained session ZIP changed after the snapshot");
    }

    private String receiptScope(File root,String role)throws IOException{
        File canonical=root.getCanonicalFile();
        if(role.equals("viewer_cache")){
            for(String version:new String[]{"viewer-v2","viewer-v3","viewer-v4"})if(canonical.equals(new File(cacheRoot,version).getCanonicalFile()))return version;
        }
        if(id.matches("[0-9a-fA-F-]{36}")){
            if(canonical.equals(sessionDir))return "session";
            if(researchDir!=null&&canonical.equals(researchDir))return "research";
            if(recoveryDir!=null&&canonical.equals(recoveryDir))return "recovery";
            if(recoveryJobDir!=null&&canonical.equals(recoveryJobDir))return "recovery_job";
        }else if(id.startsWith("arm_")||id.startsWith("aux_")||id.startsWith("base_")){
            if(canonical.equals(sessionDir))return "device";
        }else if(id.startsWith("typed_")){
            if(canonical.equals(new File(filesRoot,"typed_measurements_v1").getCanonicalFile()))return "typed";
        }
        throw new IOException("Unrecognized source scope in move plan");
    }
    private static String relativeTo(File root,File child)throws IOException{
        File r=root.getCanonicalFile(),c=child.getCanonicalFile();if(!within(r,c))throw new IOException("Source path is outside its recorded scope");if(r.equals(c))return "";
        return c.getPath().substring(r.getPath().length()+1).replace(File.separatorChar,'/');
    }
    private Root rootFor(File path)throws IOException{File canonical=path.getCanonicalFile();for(Root root:roots)if(within(root.dir,canonical))return root;return null;}
    private static String manifestHash(PortableArchiveManifest manifest,String path)throws IOException{for(PortableArchiveManifest.Recording recording:manifest.recordings)for(PortableArchiveManifest.Member member:recording.members)if(member.path.equals(path))return member.sha256;throw new IOException("Verified manifest member is missing: "+path);}
    private int removeCapturedDirectories(JSONObject receipt,JSONArray directoryRows,File journal)throws IOException{
        ArrayList<File> ordered=new ArrayList<>(capturedDirectories);
        Collections.sort(ordered,(a,b)->Integer.compare(b.getAbsolutePath().length(),a.getAbsolutePath().length()));
        int remaining=0;
        for(File dir:ordered){
            try{
                Root owner=rootFor(dir);if(owner==null)throw new IOException("Unowned source directory");
                String scope=receiptScope(owner.dir,"member"),relative=relativeTo(owner.dir,dir);
                JSONObject row=findDirectoryRow(directoryRows,scope,relative);if(row==null)throw new IOException("Directory is missing from the move receipt");
                if(!dir.exists()){row.put("done",true);persistReceipt(journal,receipt);continue;}
                File canonical=dir.getCanonicalFile();if(!canonical.equals(dir.getAbsoluteFile())||!within(owner.dir.getCanonicalFile(),canonical))throw new IOException("Refusing to remove an untracked source directory");
                File[] children=dir.listFiles();if(children==null)throw new IOException("Could not inspect source directory during cleanup");
                if(children.length==0){if(!dir.delete())throw new IOException("Could not remove empty source directory");row.put("done",true);persistReceipt(journal,receipt);}else remaining++;
            }catch(Exception ex){remaining++;}
        }
        return remaining;
    }
    private static JSONObject findDirectoryRow(JSONArray rows,String scope,String path)throws JSONException{
        for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(scope.equals(row.optString("scope"))&&path.equals(row.optString("path")))return row;}
        return null;
    }
    private static File trustedChildRoot(File files,String name)throws IOException{File root=new File(files,name).getAbsoluteFile();if(root.exists()&&(!root.isDirectory()||!root.getCanonicalFile().equals(root)))throw new IOException("Linked or invalid recording root: "+name);return root.getCanonicalFile();}
    private static File trustedChild(File files,String rootName,String id)throws IOException{File root=trustedChildRoot(files,rootName);File child=new File(root,id).getAbsoluteFile();File canonical=child.getCanonicalFile();if(!canonical.getParentFile().equals(root)||!canonical.equals(child))throw new IOException("Recording sidecar location is invalid");return canonical;}
    private static String manifestFingerprint(PortableArchiveManifest manifest)throws IOException{byte[] encoded=manifest.encode();try{return hex(MessageDigest.getInstance("SHA-256").digest(encoded));}catch(Exception e){throw new IOException("SHA-256 unavailable",e);}}
    private static void collect(Root root,File session,String id,File redundantZip,List<TrackedFile> out,List<File> directories,PortableArchiveWriter.Progress progress)throws IOException{
        if(root.dir.isFile()){
            check(progress,out.size(),MAX_FILES,"Inspecting measurement");
            if(root.prefix.isEmpty()||!root.dir.getCanonicalFile().equals(root.dir.getAbsoluteFile()))throw new IOException("Invalid measurement file");
            PortableArchiveManifest.validatePath("recordings/"+id+"/"+root.prefix);
            out.add(new TrackedFile(root.prefix,root.dir,false,root.dir.getParentFile()));return;
        }
        if(!root.dir.exists())return;if(!root.dir.isDirectory()||!root.dir.getCanonicalFile().equals(root.dir.getAbsoluteFile()))throw new IOException("Linked or unavailable recording sidecar directory");
        collectDirectory(root.dir,root.dir,root,session,id,redundantZip,out,directories,0,progress);
    }
    private static void collectDirectory(File dir,File rootDir,Root root,File session,String id,File redundantZip,List<TrackedFile> out,List<File> directories,int depth,PortableArchiveWriter.Progress progress)throws IOException{
        check(progress,out.size(),MAX_FILES,"Inspecting recording files");if(depth>12)throw new IOException("Recording storage is too deeply nested");directories.add(dir.getCanonicalFile());File[] children=dir.listFiles();if(children==null)throw new IOException("Could not inspect recording storage");
        for(File child:children){check(progress,out.size(),MAX_FILES,"Inspecting recording files");File canonical=child.getCanonicalFile();if(!canonical.equals(child.getAbsoluteFile()))throw new IOException("Linked recording files cannot be archived");if(child.equals(redundantZip))continue;if(child.isDirectory()){collectDirectory(child,rootDir,root,session,id,redundantZip,out,directories,depth+1,progress);continue;}if(!child.isFile())throw new IOException("Unsupported recording storage object");String name=child.getName();if(name.endsWith(".tmp")||name.endsWith(".partial"))throw new IOException("Recording has an unfinished temporary file");if(root.session&&(name.equals("archive-integrity.json")||name.equals("canonical-compaction.json")))continue;
            String relative=relative(rootDir,child);String path=root.prefix+relative;PortableArchiveManifest.validatePath("recordings/"+id+"/"+path);out.add(new TrackedFile(path,child,root.session,root.dir));if(out.size()>MAX_FILES)throw new IOException("Recording has too many files");}
    }
    private static String relative(File root,File child)throws IOException{String base=root.getCanonicalPath()+File.separator;String path=child.getCanonicalPath();if(!path.startsWith(base))throw new IOException("Recording file escapes its root");return path.substring(base.length()).replace(File.separatorChar,'/');}
    private static boolean finalized(RecordingStore.Entry entry){String status=entry.summary.optString("session_status");return entry.summary.optBoolean("complete")||status.equals("RECOVERED")||status.equals("PARTIAL")||status.startsWith("COMPLETED_");}
    private static boolean within(File root,File child){return child.equals(root)||child.getPath().startsWith(root.getPath()+File.separator);}
    private static File[] cacheFiles(File cache,String id)throws IOException{ArrayList<File> result=new ArrayList<>();for(String version:new String[]{"viewer-v2","viewer-v3","viewer-v4"}){File dir=new File(cache,version);for(String suffix:new String[]{".bin",".json",".partial",".bin.overview-v1.bin",".bin.overview-v1.json"}){File f=new File(dir,id+suffix);if(f.exists()){if(!f.isFile()||!f.getCanonicalFile().equals(f.getAbsoluteFile()))throw new IOException("Invalid viewer cache path");result.add(f);}}}return result.toArray(new File[0]);}
    private static void collectVirtual(File archive,File session,List<TrackedFile> tracked)throws IOException{
        Set<String> paths=new HashSet<>();for(TrackedFile f:tracked)if(f.sessionMember)paths.add(f.path);Set<String> seen=new HashSet<>();
        try(ZipFile zip=new ZipFile(archive)){Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){ZipEntry e=entries.nextElement();String name=e.getName();PortableArchiveManifest.validatePath(name);if(e.isDirectory()||!seen.add(name)||e.getSize()<0)throw new IOException("Invalid canonical archive member");if(!paths.contains(name)){tracked.add(new TrackedFile(name,archive,e.getSize(),e.getTime(),session));if(tracked.size()>MAX_FILES)throw new IOException("Too many recording files");}}}
        boolean oldSamples=paths.contains("samples.jsonl")||seen.contains("samples.jsonl"),newSamples=paths.contains("samples.qchunk")||seen.contains("samples.qchunk");if(oldSamples&&newSamples)throw new IOException("Ambiguous recording sample representations");
    }
    private static String hashTracked(TrackedFile file,PortableArchiveWriter.Progress progress)throws IOException{MessageDigest d=digest();long count=0;try(InputStream in=file.open()){byte[] b=new byte[BUFFER];int n;while((n=in.read(b))!=-1){check(progress,count,file.size,"Checking source snapshot");if(count>file.size-n)throw new IOException("Recording member exceeds declared size");count+=n;d.update(b,0,n);}}if(count!=file.size)throw new IOException("Recording member truncated");return hex(d.digest());}
    private static void verifyRedundantZip(File archive,List<TrackedFile> tracked,PortableArchiveWriter.Progress progress)throws IOException{
        Map<String,TrackedFile> sources=new HashMap<>();for(TrackedFile f:tracked)if(f.sessionMember)sources.put(f.path,f);
        Set<String> seen=new HashSet<>();long total=0;try(ZipFile zip=new ZipFile(archive)){Enumeration<? extends ZipEntry> entries=zip.entries();byte[] buffer=new byte[BUFFER];int count=0;while(entries.hasMoreElements()){check(progress,total,archive.length(),"Checking retained session ZIP");ZipEntry entry=entries.nextElement();String name=entry.getName();PortableArchiveManifest.validatePath(name);if(entry.isDirectory()||!seen.add(name)||++count>MAX_FILES)throw new IOException("Retained session ZIP has unsafe or duplicate members");TrackedFile source=sources.get(name);if(source==null)throw new IOException("Retained session ZIP contains data missing from the portable snapshot: "+name);if(source.zipMember!=null)continue;MessageDigest sourceDigest=digest(),zipDigest=digest();long sourceBytes=hashFileInto(source.file,sourceDigest,progress,"Checking session source");long zipBytes=0;try(InputStream in=zip.getInputStream(entry)){int n;while((n=in.read(buffer))!=-1){check(progress,zipBytes,entry.getSize(),"Checking retained session ZIP");zipBytes+=n;zipDigest.update(buffer,0,n);}}if(sourceBytes!=zipBytes||!hex(sourceDigest.digest()).equals(hex(zipDigest.digest())))throw new IOException("Retained session ZIP member differs from its source: "+name);total+=zipBytes;}}
    }
    private void ensureOpen()throws IOException{if(closed)throw new IOException("Archive snapshot is closed");}
    public synchronized void close(){if(closed)return;closed=true;Session.releaseDirectoryArchive(sessionDir);}
    private static void safeDelete(File file,File root)throws IOException{File canonicalRoot=root.getCanonicalFile(),canonical=file.getCanonicalFile();if(!within(canonicalRoot,canonical)||canonical.equals(canonicalRoot)||!canonical.equals(file.getAbsoluteFile()))throw new IOException("Refusing to remove a linked or out-of-root file");if(file.exists()&&!file.delete())throw new IOException("Could not remove verified recording file: "+file.getName());}
    private static void deleteEmpty(File dir,File root)throws IOException{if(!dir.exists())return;File canonicalRoot=root.getCanonicalFile(),canonical=dir.getCanonicalFile();if(!within(canonicalRoot,canonical)||canonical.equals(canonicalRoot))return;if(!dir.isDirectory())return;File[] children=dir.listFiles();if(children==null)throw new IOException("Could not inspect directory during cleanup");if(children.length==0&&!dir.delete())throw new IOException("Could not remove empty recording directory");}
    private static void check(PortableArchiveWriter.Progress progress,long done,long total,String phase)throws InterruptedIOException{if(Thread.currentThread().isInterrupted()||progress!=null&&progress.cancelled())throw new InterruptedIOException("Archive operation cancelled");if(progress!=null)progress.changed(phase,done,total);}
    private static String hashFile(File file,PortableArchiveWriter.Progress progress,String phase)throws IOException{MessageDigest d=digest();hashFileInto(file,d,progress,phase);return hex(d.digest());}
    private static long hashFileInto(File file,MessageDigest digest,PortableArchiveWriter.Progress progress,String phase)throws IOException{long count=0;byte[] b=new byte[BUFFER];try(InputStream in=new FileInputStream(file)){int n;while((n=in.read(b))!=-1){check(progress,count,file.length(),phase);if(count>Long.MAX_VALUE-n)throw new IOException("File size overflow");count+=n;digest.update(b,0,n);}}return count;}
    private static MessageDigest digest()throws IOException{try{return MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new IOException("SHA-256 unavailable",e);}}
    private static String hex(byte[] bytes){StringBuilder s=new StringBuilder(bytes.length*2);for(byte b:bytes){int n=b&255;s.append("0123456789abcdef".charAt(n>>>4)).append("0123456789abcdef".charAt(n&15));}return s.toString();}
}
