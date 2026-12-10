package org.qardiocore.lab;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/** Bounded-memory streaming ZIP64 writer. The caller owns and closes the destination. */
public final class PortableArchiveWriter {
    public interface InputFactory { InputStream open() throws IOException; }
    public interface Progress {
        boolean cancelled();
        void changed(String phase, long completedBytes, long totalBytes);
    }

    public static final class Member {
        public final String path;
        public final long sourceSize;
        public final long sourceModifiedMs;
        public final InputFactory input;
        public Member(String path, long sourceSize, long sourceModifiedMs, InputFactory input) {
            this.path = path; this.sourceSize = sourceSize; this.sourceModifiedMs = sourceModifiedMs; this.input = input;
        }
        public static Member file(String path, File file) throws IOException {
            if (file == null || !file.isFile())
                throw new IOException("Archive source must be a regular non-linked file");
            final String canonical = file.getCanonicalPath();
            FileInputFactory factory = new FileInputFactory(canonical); return new Member(path, file.length(), file.lastModified(), factory);
        }
    }

    public static final class Recording {
        public final String id;
        public final String deviceType;
        public final String deviceIdentity;
        public final long startedWallMs;
        public final long endedWallMs;
        public final boolean finalized;
        public final boolean active;
        public final List<Member> members;
        public Recording(String id, String deviceType, String deviceIdentity, long startedWallMs, long endedWallMs,
                         boolean finalized, boolean active, List<Member> members) {
            this.id = id; this.deviceType = deviceType; this.deviceIdentity = deviceIdentity;
            this.startedWallMs = startedWallMs; this.endedWallMs = endedWallMs;
            this.finalized = finalized; this.active = active;
            this.members = members == null ? new ArrayList<Member>() : new ArrayList<>(members);
        }
    }

    private static final int BUFFER_SIZE = 65536;
    private static final long MAX_ENTRY_BYTES = 256L * 1024 * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 256L * 1024 * 1024 * 1024;
    private PortableArchiveWriter() {}

    public static PortableArchiveManifest write(OutputStream destination, List<Recording> recordings, Progress progress) throws IOException {
        if (destination == null || recordings == null || recordings.isEmpty() || recordings.size() > PortableArchiveManifest.MAX_ENTRIES)
            throw new IOException("Choose at least one completed recording");
        check(progress, 0, 0, "Preparing archive");
        PortableArchiveManifest manifest = new PortableArchiveManifest();
        manifest.createdWallMs = System.currentTimeMillis();
        Set<String> ids = new HashSet<>();
        Set<String> paths = new HashSet<>();
        long totalExpected = 0;
        int memberCount = 0;
        for (Recording recording : recordings) {
            if (recording == null || !recording.finalized || recording.active)
                throw new IOException("Only completed, inactive recordings can be archived");
            if (recording.id == null || !recording.id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}") || !ids.add(recording.id))
                throw new IOException("Archive recording identity is invalid or duplicated");
            if (recording.startedWallMs < 0 || recording.endedWallMs < recording.startedWallMs || recording.members.isEmpty())
                throw new IOException("Recording metadata is incomplete");
            for (Member source : recording.members) {
                if (source == null || source.input == null || source.sourceSize < 0 || source.sourceSize > MAX_ENTRY_BYTES || source.sourceModifiedMs < 0)
                    throw new IOException("Archive source metadata is invalid");
                if (++memberCount > PortableArchiveManifest.MAX_ENTRIES) throw new IOException("Too many archive files");
                if (totalExpected > MAX_TOTAL_BYTES - source.sourceSize) throw new IOException("Archive exceeds the supported expanded size");
                totalExpected += source.sourceSize;
                String path = "recordings/" + recording.id + "/" + source.path;
                PortableArchiveManifest.validatePath(path);
                if (!paths.add(path)) throw new IOException("Duplicate archive path");
            }
        }
        if (memberCount == 0) throw new IOException("Recording contains no portable source files");
        Zip64Output zip = new Zip64Output(destination);
        long completed = 0;
        for (Recording recording : recordings) {
            PortableArchiveManifest.Recording group = new PortableArchiveManifest.Recording();
            group.id = recording.id; group.deviceType = recording.deviceType == null ? "" : recording.deviceType;
            group.deviceIdentity = recording.deviceIdentity == null ? "" : recording.deviceIdentity;
            group.startedWallMs = recording.startedWallMs; group.endedWallMs = recording.endedWallMs;
            for (Member source : recording.members) {
                String path = "recordings/" + recording.id + "/" + source.path;
                PortableArchiveManifest.Member result = new PortableArchiveManifest.Member();
                result.path = path; result.modifiedWallMs = source.sourceModifiedMs;
                result.bytes = zip.add(path, source, progress, completed, totalExpected);
                completed = safeAdd(completed, result.bytes);
                result.sha256 = zip.lastSha256;
                group.members.add(result);
            }
            manifest.recordings.add(group);
        }
        byte[] manifestBytes = manifest.encode();
        if (manifestBytes.length > PortableArchiveManifest.MAX_MANIFEST_BYTES) throw new IOException("Archive manifest is too large");
        zip.addBytes("manifest.json", manifestBytes);
        zip.finish();
        if (progress != null) progress.changed("Archive finalized", completed, totalExpected);
        return manifest;
    }

    private static void check(Progress progress, long done, long total, String phase) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || progress != null && progress.cancelled())
            throw new InterruptedIOException("Archive export cancelled");
        if (progress != null) progress.changed(phase, done, total);
    }
    private static long safeAdd(long a, long b) throws IOException {
        if (b < 0 || a > Long.MAX_VALUE - b) throw new IOException("Archive size overflow");
        return a + b;
    }
    private static String hex(byte[] bytes) {
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) { int n = b & 255; value.append("0123456789abcdef".charAt(n >>> 4)); value.append("0123456789abcdef".charAt(n & 15)); }
        return value.toString();
    }
    private static MessageDigest sha256() throws IOException {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IOException("SHA-256 unavailable", e); }
    }

    private static final class CentralEntry {
        final byte[] name; final long crc, compressed, expanded, offset;
        CentralEntry(byte[] n, long c, long z, long u, long o) { name=n; crc=c; compressed=z; expanded=u; offset=o; }
    }
    private static final class Zip64Output {
        final CountingOutput output;
        final List<CentralEntry> entries = new ArrayList<>();
        String lastSha256;
        Zip64Output(OutputStream out) { output = new CountingOutput(out); }

        long add(String name, Member source, Progress progress, long completedBefore, long total) throws IOException {
            byte[] nameBytes = name.getBytes(java.nio.charset.Charset.forName("UTF-8"));
            if (nameBytes.length > 65535) throw new IOException("Archive path is too long");
            long offset = output.count;
            boolean zip64Local = source.sourceSize >= 0xff000000L;
            localHeader(nameBytes, zip64Local);
            CRC32 crc = new CRC32(); MessageDigest sha = sha256();
            Deflater deflater = new Deflater(Deflater.BEST_SPEED, true);
            byte[] input = new byte[BUFFER_SIZE], compressed = new byte[BUFFER_SIZE];
            long expanded = 0, compressedBytes = 0;
            try (InputStream in = source.input.open()) {
                if (in == null) throw new IOException("Archive source could not be opened");
                int n;
                while ((n = in.read(input)) != -1) {
                    if (n == 0) { int one = in.read(); if (one < 0) break; input[0] = (byte) one; n = 1; }
                    check(progress, safeAdd(completedBefore, expanded), total, "Writing archive");
                    if (expanded > MAX_ENTRY_BYTES - n) throw new IOException("Archive source exceeds the per-file limit");
                    expanded += n; crc.update(input, 0, n); sha.update(input, 0, n);
                    deflater.setInput(input, 0, n);
                    while (!deflater.needsInput()) {
                        int produced = deflater.deflate(compressed);
                        if (produced <= 0 && !deflater.needsInput()) throw new IOException("Archive compressor stopped making progress");
                        output.write(compressed, 0, produced); compressedBytes = safeAdd(compressedBytes, produced);
                    }
                }
                if (expanded != source.sourceSize) throw new IOException("Recording source changed size during export");
                deflater.finish();
                while (!deflater.finished()) {
                    int produced = deflater.deflate(compressed);
                    if (produced <= 0) throw new IOException("Archive compressor did not finish");
                    output.write(compressed, 0, produced);
                    compressedBytes = safeAdd(compressedBytes, produced);
                }
            } catch (IOException e) { throw e; }
            finally { deflater.end(); }
            if (source.input instanceof FileInputFactory) {
                FileInputFactory file = (FileInputFactory) source.input;
                if (file.file.length() != source.sourceSize || file.file.lastModified() != source.sourceModifiedMs)
                    throw new IOException("Recording source changed during export");
            }
            long checksum = crc.getValue(); descriptor(checksum, compressedBytes, expanded, zip64Local);
            entries.add(new CentralEntry(nameBytes, checksum, compressedBytes, expanded, offset));
            lastSha256 = hex(sha.digest());
            return expanded;
        }

        void addBytes(String name, byte[] bytes) throws IOException {
            Member member = new Member(name, bytes.length, System.currentTimeMillis(), () -> new java.io.ByteArrayInputStream(bytes));
            add(name, member, null, 0, bytes.length);
        }

        private void localHeader(byte[] name, boolean zip64) throws IOException {
            output.u32(0x04034b50L); output.u16(zip64?45:20); output.u16(0x0808); output.u16(8); output.u16(0); output.u16(0x0021);
            output.u32(0); output.u32(zip64?0xffffffffL:0); output.u32(zip64?0xffffffffL:0); output.u16(name.length); output.u16(zip64?20:0);
            output.write(name); if(zip64){output.u16(0x0001); output.u16(16); output.u64(0); output.u64(0);}
        }
        private void descriptor(long crc, long compressed, long expanded, boolean zip64) throws IOException {
            if(!zip64 && (compressed>=0xffffffffL || expanded>=0xffffffffL)) throw new IOException("ZIP64 entry size reserve was exceeded");
            output.u32(0x08074b50L); output.u32(crc); if(zip64){output.u64(compressed); output.u64(expanded);}else{output.u32(compressed); output.u32(expanded);}
        }
        private void central(CentralEntry entry) throws IOException {
            output.u32(0x02014b50L); output.u16(0x032d); output.u16(45); output.u16(0x0808); output.u16(8); output.u16(0); output.u16(0x0021);
            output.u32(entry.crc); output.u32(0xffffffffL); output.u32(0xffffffffL); output.u16(entry.name.length); output.u16(28);
            output.u16(0); output.u16(0); output.u16(0); output.u32(0); output.u32(0xffffffffL);
            output.write(entry.name); output.u16(0x0001); output.u16(24); output.u64(entry.expanded); output.u64(entry.compressed); output.u64(entry.offset);
        }
        void finish() throws IOException {
            if (entries.isEmpty() || entries.size() > PortableArchiveManifest.MAX_ENTRIES + 1) throw new IOException("Invalid ZIP64 entry count");
            long directoryOffset = output.count;
            for (CentralEntry entry : entries) central(entry);
            long directorySize = output.count - directoryOffset;
            long end64 = output.count;
            output.u32(0x06064b50L); output.u64(44); output.u16(45); output.u16(45); output.u32(0); output.u32(0);
            output.u64(entries.size()); output.u64(entries.size()); output.u64(directorySize); output.u64(directoryOffset);
            output.u32(0x07064b50L); output.u32(0); output.u64(end64); output.u32(1);
            output.u32(0x06054b50L); output.u16(0); output.u16(0); output.u16(0xffff); output.u16(0xffff);
            output.u32(0xffffffffL); output.u32(0xffffffffL); output.u16(0);
            output.flush();
        }
    }

    private static final class CountingOutput {
        final OutputStream out; long count;
        CountingOutput(OutputStream out) { this.out = out; }
        void write(byte[] bytes) throws IOException { out.write(bytes); count = safeAdd(count, bytes.length); }
        void write(byte[] bytes, int off, int len) throws IOException { out.write(bytes, off, len); count = safeAdd(count, len); }
        void u16(long n) throws IOException { out.write((int)n & 255); out.write((int)(n >>> 8) & 255); count = safeAdd(count, 2); }
        void u32(long n) throws IOException { u16(n); u16(n >>> 16); }
        void u64(long n) throws IOException { u32(n); u32(n >>> 32); }
        void flush() throws IOException { out.flush(); }
    }

    private static final class FileInputFactory implements InputFactory {
        final File file;
        FileInputFactory(String canonicalPath) { file = new File(canonicalPath); }
        public InputStream open() throws IOException { return new FileInputStream(file); }
    }
}