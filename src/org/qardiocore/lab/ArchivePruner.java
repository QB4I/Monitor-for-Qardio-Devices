package org.qardiocore.lab;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.Enumeration;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Catalog-first, journaled removal gate for a verified portable destination. */
public final class ArchivePruner {
    public interface CatalogCommit { void commit(PortableArchiveReader.Verification destination) throws IOException; }

    public static final class Result {
        public final boolean complete;
        /** Bytes removed during this invocation. */
        public final long bytesRemoved;
        /** Total bytes known removed across this cleanup receipt. */
        public final long totalBytesRemoved;
        public final long plannedBytes;
        /** Planned bytes found missing before the journal recorded deletion. */
        public final long bytesUnaccounted;
        /** Cumulative missing-before-journal bytes retained in the receipt. */
        public final long totalBytesUnaccounted;
        public final int filesRemoved, filesRemaining, directoriesRemaining;
        public final String receiptPath, error;
        Result(boolean complete,long removed,long planned,int removedFiles,int remaining,int remainingDirs,String receipt,String error) {
            this(complete,removed,removed,planned,0,0,removedFiles,remaining,remainingDirs,receipt,error);
        }
        Result(boolean complete,long removed,long totalRemoved,long planned,long unaccounted,long totalUnaccounted,int removedFiles,int remaining,int remainingDirs,String receipt,String error) {
            this.complete=complete;bytesRemoved=removed;totalBytesRemoved=totalRemoved;plannedBytes=planned;bytesUnaccounted=unaccounted;totalBytesUnaccounted=totalUnaccounted;
            filesRemoved=removedFiles;filesRemaining=remaining;directoriesRemaining=remainingDirs;receiptPath=receipt;this.error=error==null?"":error;
        }
    }

    private static final int MAX_RECEIPT_BYTES=16*1024*1024;
    private static final int MAX_ROWS=20000;
    private static final int BUFFER=65536;
    private ArchivePruner() {}

    /** Rehashes source once, commits the catalog, then starts per-file journaled cleanup. */
    public static Result prune(ArchiveSnapshot snapshot,PortableArchiveReader.Verification destination,
                               CatalogCommit catalog,PortableArchiveWriter.Progress progress)throws IOException {
        if(snapshot==null||!snapshot.isOpen())throw new IOException("A live source snapshot is required");
        requireVerified(destination);if(catalog==null)throw new IOException("A catalog commit is required before source removal");
        snapshot.verifyManifest(destination.manifest,progress);
        catalog.commit(destination);
        return snapshot.removeVerifiedSources(destination.manifest,destination.manifestSha256,progress);
    }

    /**
     * Resumes a cleanup after process death or cancellation. The receipt supplies progress only;
     * every path is rebuilt from its source scope, recording ID, archive manifest and fixed cache names.
     */
    public static Result resumeCleanup(File filesDir,File cacheDir,File receiptFile,boolean recoveryPending,
                                       PortableArchiveReader.Verification destination,PortableArchiveWriter.Progress progress)throws IOException {
        return resumeCleanupInternal(filesDir,cacheDir,receiptFile,recoveryPending,destination,null,progress);
    }

    /** Prefer this overload so typed-record tombstones can be revalidated from the archive after a crash. */
    public static Result resumeCleanup(File filesDir,File cacheDir,File receiptFile,boolean recoveryPending,
                                       PortableArchiveReader reader,PortableArchiveWriter.Progress progress)throws IOException {
        if(reader==null)throw new IOException("A reopened verified archive is required");
        return resumeCleanupInternal(filesDir,cacheDir,receiptFile,recoveryPending,reader.verification(),reader,progress);
    }

    /** Returns only bounded, syntactically valid pending receipts for UI recovery discovery. */
    public static List<File> pendingReceipts(File filesDir)throws IOException {
        File files=filesDir.getCanonicalFile(),root=trustedRoot(files,"archive-move-receipts");
        if(!root.exists())return Collections.emptyList();
        File[] candidates=root.listFiles();if(candidates==null)throw new IOException("Could not inspect move receipts");
        if(candidates.length>MAX_ROWS)throw new IOException("Too many move receipts");
        ArrayList<File> pending=new ArrayList<>();
        for(File file:candidates) {
            if(!file.isFile()||!file.getName().endsWith(".json"))continue;
            if(file.length()>MAX_RECEIPT_BYTES||!file.getCanonicalFile().equals(file.getAbsoluteFile()))throw new IOException("Invalid move receipt file");
            JSONObject receipt=readReceipt(file);String id=receipt.optString("recording_id"),state=receipt.optString("state");validateId(id);
            if(!file.getName().equals(id+".json")||receipt.optInt("schema_version")!=2)throw new IOException("Move receipt identity is invalid");
            if(state.equals("planned")||state.equals("deleting")||state.equals("incomplete"))pending.add(file);
        }
        return Collections.unmodifiableList(pending);
    }

    private static Result resumeCleanupInternal(File filesDir,File cacheDir,File receiptFile,boolean recoveryPending,
                                       PortableArchiveReader.Verification destination,PortableArchiveReader reader,PortableArchiveWriter.Progress progress)throws IOException {
        requireVerified(destination);if(recoveryPending)throw new IOException("Recovery is queued or active for this recording");
        File files=filesDir.getCanonicalFile(),cache=cacheDir.getCanonicalFile();
        if(!files.isDirectory()||!cache.isDirectory())throw new IOException("Application storage roots are unavailable");
        File receiptRoot=trustedRoot(files,"archive-move-receipts");
        if(!receiptRoot.isDirectory()||receiptFile==null||!receiptFile.isFile()||receiptFile.length()>MAX_RECEIPT_BYTES
                ||!receiptFile.getCanonicalFile().equals(receiptFile.getAbsoluteFile())
                ||!receiptFile.getCanonicalFile().getParentFile().equals(receiptRoot))throw new IOException("Move receipt is unavailable or outside its trusted directory");

        JSONObject receipt=readReceipt(receiptFile);
        if(receipt.optInt("schema_version")!=2)throw new IOException("Unsupported move receipt version");
        String id=receipt.optString("recording_id"),state=receipt.optString("state");
        validateId(id);
        if(!receiptFile.getName().equals(id+".json")||!destination.manifestSha256.equals(receipt.optString("manifest_sha256")))
            throw new IOException("Verified destination does not match the pending move receipt");
        if(!state.equals("planned")&&!state.equals("deleting")&&!state.equals("incomplete")&&!state.equals("complete"))
            throw new IOException("Move receipt has an unsupported state");

        JSONArray fileRows=receipt.optJSONArray("files"),directoryRows=receipt.optJSONArray("directories");
        if(fileRows==null||directoryRows==null||fileRows.length()>MAX_ROWS||directoryRows.length()>MAX_ROWS)
            throw new IOException("Move receipt is incomplete or exceeds its limits");
        PortableArchiveManifest.Recording group=recording(destination.manifest,id);
        if(group==null)throw new IOException("Verified destination does not contain the selected recording");
        Map<String,PortableArchiveManifest.Member> archiveMembers=new HashMap<>();
        String archivePrefix="recordings/"+id+"/";
        for(PortableArchiveManifest.Member member:group.members)archiveMembers.put(member.path,member);

        File lock=lockPath(files,id);
        if(!Session.claimDirectoryArchive(lock))throw new IOException("Recording is active or being changed");
        try {
            // Build and validate all paths and the full member inventory before deleting anything.
            ArrayList<PendingFile> pending=new ArrayList<>();
            Set<String> uniqueFiles=new HashSet<>(),seenMembers=new HashSet<>();
            long planned=receipt.optLong("planned_bytes",-1),recordedRemoved=receipt.optLong("removed_bytes",-1),recordedUnaccounted=receipt.optLong("unaccounted_bytes",0);
            if(planned<0||recordedRemoved<0||recordedRemoved>planned||recordedUnaccounted<0||recordedUnaccounted>planned-recordedRemoved)throw new IOException("Move receipt byte totals are invalid");
            long sum=0;
            for(int i=0;i<fileRows.length();i++) {
                JSONObject row=fileRows.getJSONObject(i);
                String role=row.optString("role"),scope=row.optString("scope"),relative=row.optString("path");
                long bytes=row.optLong("bytes",-1),modified=row.optLong("modified",-1);
                String expected=row.optString("expected_sha256");
                if(bytes<0||modified<0||!expected.matches("[0-9a-f]{64}"))throw new IOException("Move receipt file metadata is invalid");
                if(sum>Long.MAX_VALUE-bytes)throw new IOException("Move receipt byte total overflow");sum+=bytes;
                File target=resolveFile(files,cache,id,role,scope,relative);
                String canonical=target.getCanonicalPath();
                if(!uniqueFiles.add(canonical))throw new IOException("Move receipt repeats a source path");
                boolean done=row.optBoolean("done");
                PortableArchiveManifest.Member archived=null;
                if(role.equals("member")) {
                    String archivePath=row.optString("archive_path");
                    if(!archivePath.startsWith(archivePrefix)||!archiveMembers.containsKey(archivePath)||!seenMembers.add(archivePath))
                        throw new IOException("Move receipt member is absent from the verified manifest");
                    archived=archiveMembers.get(archivePath);
                    if(!expected.equals(archived.sha256)||bytes!=archived.bytes||modified!=archived.modifiedWallMs
                            ||!memberLocationMatches(id,archivePath.substring(archivePrefix.length()),scope,relative))
                        throw new IOException("Move receipt member metadata does not match the verified manifest");
                } else if(!role.equals("redundant_zip")&&!role.equals("integrity_cache")&&!role.equals("compaction_receipt")&&!role.equals("viewer_cache")) {
                    throw new IOException("Unknown move receipt file role");
                }
                if(done&&target.exists())throw new IOException("A source marked removed has reappeared");
                PendingFile item=new PendingFile(row,target,role,scope,relative,bytes,modified,expected,archived,done);
                if(target.exists()) {
                    if(!target.isFile()||target.length()!=bytes||target.lastModified()!=modified)
                        throw new IOException("Source changed since the move receipt: "+relative);
                    if(!done&&!hashFile(target,progress).equals(expected))
                        throw new IOException("Source hash no longer matches the move receipt: "+relative);
                    if(!done&&role.equals("redundant_zip"))verifyRedundantZip(target,group,id,progress);
                } else if(role.equals("member")&&id.startsWith("typed_")) {
                    if(reader==null)throw new IOException("Reopen the verified archive to validate the measurement dedupe receipt");
                    JSONObject event=readTypedMember(reader,archived,id);
                    try{new ConsumerMeasurementStore(files).verifyArchivedIdentity(id.substring(6),event);}
                    catch(Exception invalid){throw new IOException("Archived measurement dedupe receipt could not be validated",invalid);}
                }
                pending.add(item);
            }
            JSONArray virtual=receipt.optJSONArray("virtual_members");if(virtual!=null){boolean hasZip=false,hasCompaction=false;for(PendingFile item:pending){if(item.role.equals("redundant_zip"))hasZip=true;if(item.role.equals("compaction_receipt"))hasCompaction=true;}if(virtual.length()>0&&(!hasZip||!hasCompaction))throw new IOException("Virtual member receipt lacks canonical archive proof");for(int i=0;i<virtual.length();i++){String path=virtual.getString(i);if(!path.startsWith(archivePrefix)||!archiveMembers.containsKey(path)||!seenMembers.add(path))throw new IOException("Invalid virtual archive member receipt");}}
            if(sum!=planned||seenMembers.size()!=archiveMembers.size())
                throw new IOException("Move receipt does not cover its full planned source inventory");
            ArrayList<PendingDirectory> dirs=validateDirectories(files,cache,id,directoryRows);
            if(state.equals("complete")) {
                for(PendingFile item:pending)if(!item.done||item.path.exists())throw new IOException("Completed move receipt still has a source file");
                for(PendingDirectory dir:dirs)if(!dir.done||dir.path.exists())throw new IOException("Completed move receipt still has a source directory");
                return new Result(true,0,recordedRemoved,planned,0,recordedUnaccounted,0,0,0,receiptFile.getAbsolutePath(),"");
            }

            long currentRemoved=0,unaccounted=0,totalUnaccounted=recordedUnaccounted,totalRemoved=recordedRemoved;
            int removedCount=0;String failure="";
            for(PendingFile item:pending) {
                if(item.done)continue;
                try {
                    check(progress,totalRemoved,planned,"Resuming verified storage cleanup");
                    JSONObject row=item.row;
                    if(!item.path.exists()) {
                        // The destination is fully verified and this exact path is part of its manifest.
                        row.put("done",true);row.put("reconciled_missing",true);
                        unaccounted+=item.bytes;totalUnaccounted+=item.bytes;receipt.put("unaccounted_bytes",totalUnaccounted);persist(receiptFile,receipt);continue;
                    }
                    // Recheck metadata immediately before unlink. The complete file hash was checked
                    // in the all-files preflight while the shared mutation lease was held.
                    if(!item.path.isFile()||item.path.length()!=item.bytes||item.path.lastModified()!=item.modified)
                        throw new IOException("Source changed during cleanup: "+item.relative);
                    if(item.role.equals("member")&&item.archived==null)throw new IOException("Verified member metadata is unavailable");
                    if(id.startsWith("typed_")) {
                        if(!item.role.equals("member")||pending.size()!=1)throw new IOException("Typed source cleanup scope is invalid");
                        String eventId=id.substring(6);ConsumerMeasurementStore store=new ConsumerMeasurementStore(files);
                        store.preserveArchivedIdentity(eventId,item.expected);
                        store.removeArchivedSource(eventId,item.expected);
                    } else if(!item.path.delete())throw new IOException("Could not remove verified source: "+item.relative);
                    currentRemoved+=item.bytes;totalRemoved+=item.bytes;removedCount++;
                    item.row.put("done",true);receipt.put("removed_bytes",totalRemoved);receipt.put("state","deleting");persist(receiptFile,receipt);
                } catch(Exception ex) {
                    failure=message(ex,"Storage cleanup stopped");break;
                }
            }

            int directoriesRemaining=0;
            if(failure.isEmpty()) {
                Collections.sort(dirs,(a,b)->Integer.compare(b.path.getAbsolutePath().length(),a.path.getAbsolutePath().length()));
                for(PendingDirectory dir:dirs) {
                    if(dir.done)continue;
                    try {
                        check(progress,totalRemoved,planned,"Removing empty source directories");
                        if(!dir.path.exists()) {
                            dir.row.put("done",true);persist(receiptFile,receipt);continue;
                        }
                        if(!dir.path.isDirectory()||!dir.path.getCanonicalFile().equals(dir.path.getAbsoluteFile()))
                            throw new IOException("Source directory changed or became linked");
                        File[] children=dir.path.listFiles();if(children==null)throw new IOException("Could not inspect source directory");
                        if(children.length!=0)throw new IOException("Untracked files remain in a source directory");
                        if(!dir.path.delete())throw new IOException("Could not remove an empty source directory");
                        dir.row.put("done",true);persist(receiptFile,receipt);
                    } catch(Exception ex) {
                        directoriesRemaining++;failure=message(ex,"Directory cleanup is incomplete");break;
                    }
                }
            }
            int filesRemaining=0;
            for(PendingFile item:pending)if(!item.row.optBoolean("done"))filesRemaining++;
            directoriesRemaining=0;
            for(PendingDirectory dir:dirs)if(!dir.row.optBoolean("done"))directoriesRemaining++;
            boolean complete=failure.isEmpty()&&filesRemaining==0&&directoriesRemaining==0;
            receipt.put("state",complete?"complete":"incomplete");receipt.put("removed_bytes",totalRemoved);
            if(!complete)receipt.put("error",failure.isEmpty()?"Verified source files remain":failure);
            persist(receiptFile,receipt);
            return new Result(complete,currentRemoved,totalRemoved,planned,unaccounted,totalUnaccounted,removedCount,filesRemaining,directoriesRemaining,receiptFile.getAbsolutePath(),failure);
        } catch(JSONException e) {
            throw new IOException("Move receipt could not be updated",e);
        } finally {
            Session.releaseDirectoryArchive(lock);
        }
    }

    private static final class PendingFile {
        final JSONObject row;final File path;final String role,scope,relative,expected;final long bytes,modified;
        final PortableArchiveManifest.Member archived;final boolean done;
        PendingFile(JSONObject r,File p,String role,String scope,String relative,long bytes,long modified,String expected,PortableArchiveManifest.Member archived,boolean done) {
            row=r;path=p;this.role=role;this.scope=scope;this.relative=relative;this.bytes=bytes;this.modified=modified;this.expected=expected;this.archived=archived;this.done=done;
        }
    }
    private static final class PendingDirectory {
        final JSONObject row;final File path;final boolean done;
        PendingDirectory(JSONObject r,File p,boolean d){row=r;path=p;done=d;}
    }

    private static JSONObject readTypedMember(PortableArchiveReader reader,PortableArchiveManifest.Member member,String id)throws IOException {
        if(member==null||member.bytes>262144)throw new IOException("Typed archive member exceeds the safe recovery limit");
        String path="recordings/"+id+"/typed-measurement.json";MessageDigest digest=sha256();
        try(InputStream in=reader.openEntry(path);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream((int)member.bytes)) {
            byte[] buffer=new byte[8192];int n;long count=0;
            while((n=in.read(buffer))!=-1){if(count>member.bytes-n)throw new IOException("Typed archive member exceeds its declared size");count+=n;digest.update(buffer,0,n);out.write(buffer,0,n);}
            if(count!=member.bytes||!hex(digest.digest()).equals(member.sha256))throw new IOException("Typed archive member hash mismatch");
            try{return new JSONObject(out.toString("UTF-8"));}catch(JSONException e){throw new IOException("Typed archive member is invalid",e);}
        }
    }

    private static ArrayList<PendingDirectory> validateDirectories(File files,File cache,String id,JSONArray rows)throws IOException,JSONException {
        ArrayList<PendingDirectory> result=new ArrayList<>();Set<String> unique=new HashSet<>();
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.getJSONObject(i);String scope=row.optString("scope"),relative=row.optString("path");
            File root=scopeRoot(files,cache,id,scope,"directory");validateRelative(relative,true);
            File target=resolveUnder(root,relative,true);
            if(!unique.add(target.getCanonicalPath()))throw new IOException("Move receipt repeats a directory");
            result.add(new PendingDirectory(row,target,row.optBoolean("done")));
        }
        return result;
    }

    private static File resolveFile(File files,File cache,String id,String role,String scope,String relative)throws IOException {
        validateRelative(relative,false);
        File root=scopeRoot(files,cache,id,scope,role);
        if(role.equals("redundant_zip")) {
            if(!scope.equals("session")||!isCoreId(id)||!relative.equals("qardiocore-lab-"+id+".zip"))throw new IOException("Invalid redundant ZIP cleanup path");
        } else if(role.equals("integrity_cache")) {
            if(!scope.equals("session")||!isCoreId(id)||!relative.equals("archive-integrity.json"))throw new IOException("Invalid integrity cache path");
        } else if(role.equals("compaction_receipt")) {
            if(!scope.equals("session")||!isCoreId(id)||!relative.equals("canonical-compaction.json"))throw new IOException("Invalid compaction receipt path");
        } else if(role.equals("viewer_cache")) {
            if(!scope.equals("viewer-v2")&&!scope.equals("viewer-v3")&&!scope.equals("viewer-v4")||!allowedViewerCache(id,relative))throw new IOException("Invalid viewer cache cleanup path");
        } else if(!role.equals("member")) {
            throw new IOException("Invalid move receipt file role");
        }
        return resolveUnder(root,relative,false);
    }

    private static File scopeRoot(File files,File cache,String id,String scope,String role)throws IOException {
        File root;
        if(isCoreId(id)) {
            String folder=null;
            if(scope.equals("session"))folder="sessions";
            else if(scope.equals("research"))folder="sensor-research";
            else if(scope.equals("recovery"))folder="recoveries";
            else if(scope.equals("recovery_job"))folder="recovery-jobs";
            else if((scope.equals("viewer-v2")||scope.equals("viewer-v3")||scope.equals("viewer-v4"))&&role.equals("viewer_cache")) {
                if(cache==null)throw new IOException("Cache root is unavailable");
                return trustedRoot(cache,scope);
            }
            if(folder==null)throw new IOException("Move receipt names an invalid Core source scope");
            root=new File(trustedRoot(files,folder),id).getAbsoluteFile();
        } else if(id.startsWith("arm_")||id.startsWith("aux_")||id.startsWith("base_")) {
            String parent=id.startsWith("arm_")?"arm_sessions":id.startsWith("aux_")?"aux_sessions":"base_sessions";
            if(scope.equals("device"))root=new File(trustedRoot(files,parent),id.substring(id.startsWith("base_")?5:4)).getAbsoluteFile();
            else if((scope.equals("viewer-v2")||scope.equals("viewer-v3")||scope.equals("viewer-v4"))&&role.equals("viewer_cache")) {
                if(cache==null)throw new IOException("Cache root is unavailable");
                return trustedRoot(cache,scope);
            } else throw new IOException("Move receipt names an invalid device source scope");
        } else if(id.startsWith("typed_")) {
            if(!scope.equals("typed"))throw new IOException("Move receipt names an invalid typed source scope");
            root=trustedRoot(files,"typed_measurements_v1");
        } else throw new IOException("Move receipt names an unknown recording identity");
        File canonical=root.getCanonicalFile();
        if(!canonical.equals(root))throw new IOException("Move source directory is linked");
        return canonical;
    }

    private static File resolveUnder(File root,String relative,boolean allowEmpty)throws IOException {
        validateRelative(relative,allowEmpty);
        File target=relative.isEmpty()?root:new File(root,relative.replace('/',File.separatorChar)).getAbsoluteFile();
        File canonical=target.getCanonicalFile();
        if(!canonical.equals(target)||!within(root,canonical))throw new IOException("Move receipt path is linked or escapes its trusted scope");
        return target;
    }

    private static boolean memberLocationMatches(String id,String memberPath,String scope,String relative) {
        if(isCoreId(id)) {
            String research="sensor-research/"+id+"/",recovery="recoveries/"+id+"/",jobs="recovery-jobs/"+id+"/";
            if(memberPath.startsWith(research))return scope.equals("research")&&relative.equals(memberPath.substring(research.length()));
            if(memberPath.startsWith(recovery))return scope.equals("recovery")&&relative.equals(memberPath.substring(recovery.length()));
            if(memberPath.startsWith(jobs))return scope.equals("recovery_job")&&relative.equals(memberPath.substring(jobs.length()));
            return scope.equals("session")&&relative.equals(memberPath);
        }
        if(id.startsWith("arm_")||id.startsWith("aux_")||id.startsWith("base_"))return scope.equals("device")&&relative.equals(memberPath);
        return id.startsWith("typed_")&&scope.equals("typed")&&relative.equals(id.substring(6)+".json")&&memberPath.equals("typed-measurement.json");
    }

    private static void verifyRedundantZip(File archive,PortableArchiveManifest.Recording group,String id,PortableArchiveWriter.Progress progress)throws IOException {
        String prefix="recordings/"+id+"/";Map<String,PortableArchiveManifest.Member> allowed=new HashMap<>();
        for(PortableArchiveManifest.Member member:group.members)if(member.path.startsWith(prefix))allowed.put(member.path.substring(prefix.length()),member);
        Set<String> seen=new HashSet<>();byte[] buffer=new byte[BUFFER];long total=0;
        try(ZipFile zip=new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries=zip.entries();
            while(entries.hasMoreElements()) {
                check(progress,total,archive.length(),"Checking retained session archive");
                ZipEntry entry=entries.nextElement();String name=entry.getName();PortableArchiveManifest.validatePath(name);
                PortableArchiveManifest.Member member=allowed.get(name);
                if(member==null||entry.isDirectory()||!seen.add(name))throw new IOException("Retained ZIP differs from verified archive members");
                MessageDigest digest=sha256();long count=0;
                try(InputStream in=zip.getInputStream(entry)) {
                    int n;while((n=in.read(buffer))!=-1){check(progress,count,member.bytes,"Checking retained session archive");if(count>member.bytes-n)throw new IOException("Retained ZIP member exceeds verified size");count+=n;digest.update(buffer,0,n);}
                }
                if(count!=member.bytes||!hex(digest.digest()).equals(member.sha256))throw new IOException("Retained ZIP member differs from verified archive");
                total+=count;
            }
        }
        if(seen.isEmpty())throw new IOException("Retained ZIP contains no verified source members");
    }

    private static boolean allowedViewerCache(String id,String name) {
        if(name.indexOf('/')>=0||name.indexOf('\\')>=0)return false;
        for(String suffix:new String[]{".bin",".json",".partial",".bin.overview-v1.bin",".bin.overview-v1.json"})if(name.equals(id+suffix))return true;
        return false;
    }
    private static void validateRelative(String value,boolean allowEmpty)throws IOException {
        if(value==null||value.isEmpty()){if(allowEmpty)return;throw new IOException("Move receipt path is empty");}
        if(value.length()>4096||value.startsWith("/")||value.indexOf('\\')>=0||value.indexOf(':')>=0)throw new IOException("Move receipt path is unsafe");
        String[] parts=value.split("/",-1);for(String part:parts)if(part.isEmpty()||part.equals(".")||part.equals(".."))throw new IOException("Move receipt path is unsafe");
    }
    private static boolean isCoreId(String id){return id!=null&&id.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");}
    private static void validateId(String id)throws IOException {
        if(isCoreId(id))return;
        if(id!=null&&id.matches("arm_[A-Za-z0-9_-]{1,80}"))return;
        if(id!=null&&id.matches("aux_[A-Za-z0-9_-]{1,80}"))return;
        if(id!=null&&id.matches("base_[A-Za-z0-9_-]{1,80}"))return;
        if(id!=null&&id.matches("typed_[0-9a-f]{64}"))return;
        throw new IOException("Invalid recording identity in move receipt");
    }
    private static File lockPath(File files,String id)throws IOException {
        if(isCoreId(id))return new File(trustedRoot(files,"sessions"),id);
        if(id.startsWith("arm_"))return new File(trustedRoot(files,"arm_sessions"),id.substring(4));
        if(id.startsWith("aux_"))return new File(trustedRoot(files,"aux_sessions"),id.substring(4));
        if(id.startsWith("base_"))return new File(trustedRoot(files,"base_sessions"),id.substring(5));
        if(id.startsWith("typed_"))return new File(trustedRoot(files,"typed_measurements_v1"),id.substring(6)+".json");
        throw new IOException("Unknown recording identity in move receipt");
    }
    private static File trustedRoot(File parent,String name)throws IOException {
        File root=new File(parent,name).getAbsoluteFile(),canonical=root.getCanonicalFile();
        if(!canonical.equals(root)||root.exists()&&!root.isDirectory())throw new IOException("Linked or invalid source root: "+name);
        return canonical;
    }
    private static boolean within(File root,File child){return child.equals(root)||child.getPath().startsWith(root.getPath()+File.separator);}
    private static PortableArchiveManifest.Recording recording(PortableArchiveManifest manifest,String id) {
        for(PortableArchiveManifest.Recording item:manifest.recordings)if(id.equals(item.id))return item;
        return null;
    }
    private static JSONObject readReceipt(File file)throws IOException {
        try(InputStream in=new FileInputStream(file);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()>MAX_RECEIPT_BYTES-n)throw new IOException("Move receipt exceeds its size limit");out.write(b,0,n);}
            return new JSONObject(out.toString("UTF-8"));
        } catch(Exception e) {if(e instanceof IOException)throw(IOException)e;throw new IOException("Move receipt is invalid",e);}
    }
    private static void persist(File file,JSONObject value)throws IOException {
        File temp=new File(file.getPath()+".tmp");
        try(FileOutputStream out=new FileOutputStream(temp)){out.write(value.toString().getBytes("UTF-8"));out.getFD().sync();}
        catch(Exception e){throw new IOException("Could not persist move receipt",e);}
        if(!temp.renameTo(file))throw new IOException("Could not atomically update move receipt");
    }
    private static String hashFile(File file,PortableArchiveWriter.Progress progress)throws IOException {
        MessageDigest digest=sha256();byte[] b=new byte[BUFFER];long count=0;
        try(InputStream in=new FileInputStream(file)){int n;while((n=in.read(b))!=-1){check(progress,count,file.length(),"Revalidating source files");count+=n;digest.update(b,0,n);}}
        return hex(digest.digest());
    }
    private static MessageDigest sha256()throws IOException {try{return MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new IOException("SHA-256 unavailable",e);}}
    private static String hex(byte[] bytes){StringBuilder out=new StringBuilder(bytes.length*2);for(byte b:bytes){int n=b&255;out.append("0123456789abcdef".charAt(n>>>4)).append("0123456789abcdef".charAt(n&15));}return out.toString();}
    private static void requireVerified(PortableArchiveReader.Verification v)throws IOException {
        if(v==null||!v.portable()||v.manifest==null||v.manifestSha256==null||!v.manifestSha256.matches("[0-9a-f]{64}"))
            throw new IOException("The destination archive has not passed full portable verification");
    }
    private static void check(PortableArchiveWriter.Progress progress,long done,long total,String phase)throws IOException {
        if(Thread.currentThread().isInterrupted()||progress!=null&&progress.cancelled())throw new java.io.InterruptedIOException("Archive cleanup cancelled");
        if(progress!=null)progress.changed(phase,done,total);
    }
    private static String message(Exception e,String fallback){return e.getMessage()==null||e.getMessage().isEmpty()?fallback:e.getMessage();}
}

