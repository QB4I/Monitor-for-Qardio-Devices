package org.qardiocore.lab;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** ZIP/ZIP64 reader that never stages a complete archive in application storage. */
public final class PortableArchiveReader implements Closeable {
    public interface InputFactory { InputStream open() throws IOException; }
    public interface SeekableSource extends Closeable {
        long size() throws IOException;
        int readAt(long position, byte[] buffer, int offset, int length) throws IOException;
    }

    public static final class Limits {
        public long maxEntryBytes = 256L * 1024 * 1024 * 1024;
        public long maxExpandedBytes = 512L * 1024 * 1024 * 1024;
        public int maxEntries = PortableArchiveManifest.MAX_ENTRIES + 1;
        public int maxManifestBytes = PortableArchiveManifest.MAX_MANIFEST_BYTES;
        public int maxCompressionRatio = 10000;
        public static Limits defaults() { return new Limits(); }
    }
    public static final class EntryInfo {
        public final String path;
        public final long bytes;
        public final long compressedBytes;
        public final long crc32;
        public final int method;
        private final long localOffset;
        private final long dataOffset;
        private EntryInfo(String p,long b,long c,long crc,int m,long local,long data) {
            path=p; bytes=b; compressedBytes=c; crc32=crc; method=m; localOffset=local; dataOffset=data;
        }
    }
    public static final class Verification {
        public final boolean valid;
        public final boolean manifestPresent;
        public final int entries;
        public final long expandedBytes;
        public final PortableArchiveManifest manifest;
        public final String error;
        public String manifestSha256 = "";
        private Verification(boolean ok, boolean present, int count, long expanded, PortableArchiveManifest m, String why) {
            valid=ok; manifestPresent=present; entries=count; expandedBytes=expanded; manifest=m; error=why==null?"":why;
        }
        public boolean portable() { return valid && manifestPresent; }
    }

    private static final int EOCD = 0x06054b50;
    private static final int ZIP64_EOCD = 0x06064b50;
    private static final int ZIP64_LOCATOR = 0x07064b50;
    private final Limits limits;
    private final SeekableSource source;
    private final InputFactory factory;
    private final List<EntryInfo> entries = new ArrayList<>();
    private final Map<String,EntryInfo> byPath = new HashMap<>();
    private final Map<String,HashSize> observedHashes = new HashMap<>();
    private final Set<String> foldedNames = new HashSet<>();
    private final Map<String,PortableArchiveManifest.Member> manifestByPath = new HashMap<>();
    private final Map<String,Integer> entryFlags = new HashMap<>();
    private PortableArchiveManifest manifest;
    private String manifestSha256="";
    private Verification lastVerification;
    private boolean closed;

    private PortableArchiveReader(SeekableSource source, Limits limits) throws IOException {
        this.source=source; this.factory=null; this.limits=copyLimits(limits);
        parseCentralDirectory(); readManifest();
    }
    private PortableArchiveReader(InputFactory factory, Limits limits) throws IOException { this.source=null; this.factory=factory; this.limits=copyLimits(limits); }

    /** Takes ownership of source; close() releases it. */
    public static PortableArchiveReader open(SeekableSource source) throws IOException { return open(source, Limits.defaults()); }
    public static PortableArchiveReader open(SeekableSource source, Limits limits) throws IOException {
        if (source==null) throw new IOException("Seekable archive source is unavailable");
        try { return new PortableArchiveReader(source,limits); }
        catch (IOException | RuntimeException invalid) { try { source.close(); } catch (IOException ignored) {} if (invalid instanceof IOException) throw (IOException)invalid; throw new IOException("Invalid ZIP archive",invalid); }
    }

    /** Scans and CRC/hash-verifies a nonseekable provider without writing archive bytes to disk. */
    public static PortableArchiveReader scan(InputFactory factory, PortableArchiveWriter.Progress progress) throws IOException {
        return scan(factory,Limits.defaults(),progress);
    }
    public static PortableArchiveReader scan(InputFactory factory, Limits limits, PortableArchiveWriter.Progress progress) throws IOException {
        if(factory==null)throw new IOException("Archive input is unavailable");
        PortableArchiveReader reader=new PortableArchiveReader(factory,limits);
        reader.lastVerification=reader.scanAndVerify(progress);
        return reader;
    }

    public synchronized List<EntryInfo> entries() { return Collections.unmodifiableList(new ArrayList<>(entries)); }
    public synchronized PortableArchiveManifest manifest() { return manifest; }
    public synchronized Verification verification() { return lastVerification; }

    public synchronized InputStream openEntry(String path) throws IOException {
        ensureOpen(); PortableArchiveManifest.validatePath(path);
        if(!byPath.containsKey(path))throw new IOException("Archive member is unavailable");
        if(source!=null){EntryInfo entry=byPath.get(path);return seekableEntry(entry);}
        return sequentialEntry(path);
    }

    /** Reads the whole expanded archive stream and checks CRC, sizes, SHA-256 and manifest membership. */
    public synchronized Verification verify(PortableArchiveWriter.Progress progress) throws IOException {
        ensureOpen();
        if(source==null){lastVerification=scanAndVerify(progress);return lastVerification;}
        Map<String,HashSize> actual=new HashMap<>();observedHashes.clear();long total=0;byte[] buffer=new byte[65536];
        for(EntryInfo entry:entries){check(progress,total,0,"Verifying archive");MessageDigestState digest=new MessageDigestState();long count=0;
            try(InputStream in=seekableEntry(entry)){int n;while((n=in.read(buffer))!=-1){check(progress,total,0,"Verifying archive");if(count>limits.maxEntryBytes-n||total>limits.maxExpandedBytes-n)throw new IOException("Archive expanded size exceeds its safety limit");count+=n;total+=n;digest.update(buffer,0,n);}}
            if(count!=entry.bytes)throw new IOException("Archive member size mismatch: "+entry.path);
            HashSize hash=new HashSize(count,digest.finish());actual.put(entry.path,hash);observedHashes.put(entry.path,hash);
        }
        validateManifest(actual,total);
        lastVerification=new Verification(true,manifest!=null,entries.size(),total,manifest,"");lastVerification.manifestSha256=manifestSha256;
        if(progress!=null)progress.changed("Archive verified",total,total);
        return lastVerification;
    }

    private Verification scanAndVerify(PortableArchiveWriter.Progress progress) throws IOException {
        entries.clear();byPath.clear();observedHashes.clear();foldedNames.clear();manifestByPath.clear();entryFlags.clear();manifest=null;manifestSha256="";
        Map<String,HashSize> actual=new HashMap<>();long total=0;int count=0;byte[] buffer=new byte[65536],manifestBytes=null;
        try(InputStream raw=factory.open();ZipInputStream zip=new ZipInputStream(raw)){
            if(raw==null)throw new IOException("Archive location is unavailable");
            ZipEntry value;
            while((value=zip.getNextEntry())!=null){
                check(progress,total,0,"Reading archive");String path=value.getName();validateEntryName(path);
                if(value.isDirectory())throw new IOException("Archive directory entries are not supported");
                if(++count>limits.maxEntries)throw new IOException("Archive has too many members");
                String key=path.toLowerCase(Locale.ROOT);if(byPath.containsKey(path)||!foldedNames.add(key))throw new IOException("Archive has duplicate member names");
                long expected=value.getSize();if(expected>limits.maxEntryBytes)throw new IOException("Archive member exceeds its safety limit");
                CRC32 crc=new CRC32();MessageDigestState digest=new MessageDigestState();ByteArrayOutputStream small=path.equals("manifest.json")?new ByteArrayOutputStream():null;long bytes=0;int n;
                while((n=zip.read(buffer))!=-1){check(progress,total,0,"Reading archive");if(bytes>limits.maxEntryBytes-n||total>limits.maxExpandedBytes-n)throw new IOException("Archive expanded size exceeds its safety limit");bytes+=n;total+=n;crc.update(buffer,0,n);digest.update(buffer,0,n);if(small!=null){if(small.size()>limits.maxManifestBytes-n)throw new IOException("Archive manifest exceeds its limit");small.write(buffer,0,n);}}
                zip.closeEntry();if(expected>=0&&expected!=bytes)throw new IOException("Archive member size mismatch: "+path);
                long compressed=value.getCompressedSize();if(compressed>=0)ratio(bytes,compressed,limits);
                EntryInfo info=new EntryInfo(path,bytes,compressed,crc.getValue(),value.getMethod(),-1,-1);entries.add(info);byPath.put(path,info);
                HashSize observed=new HashSize(bytes,digest.finish());actual.put(path,observed);observedHashes.put(path,observed);if(small!=null)manifestBytes=small.toByteArray();
            }
        }catch(InterruptedIOException e){throw e;}catch(IOException e){throw e;}catch(RuntimeException e){throw new IOException("Could not read ZIP archive",e);}
        if(count==0)throw new IOException("ZIP archive contains no members");
        verifyTailAndCentral(progress);
        if(manifestBytes!=null){manifest=PortableArchiveManifest.parseOptional(manifestBytes);manifestSha256=shaBytes(manifestBytes);indexManifest();}
        validateManifest(actual,total);
        Verification result=new Verification(true,manifest!=null,count,total,manifest,"");result.manifestSha256=manifestSha256;return result;
    }

    private void validateManifest(Map<String,HashSize> actual,long total) throws IOException {
        if(manifest==null)return;manifest.validate();Set<String> declared=new HashSet<>();long declaredTotal=0;
        for(PortableArchiveManifest.Recording recording:manifest.recordings)for(PortableArchiveManifest.Member member:recording.members){
            HashSize got=actual.get(member.path);if(got==null||got.bytes!=member.bytes||!member.sha256.equals(got.sha256))throw new IOException("Archive SHA-256 mismatch: "+member.path);
            declared.add(member.path);if(declaredTotal>Long.MAX_VALUE-member.bytes)throw new IOException("Archive manifest size overflow");declaredTotal+=member.bytes;
        }
        HashSize embeddedManifest=actual.get("manifest.json");long dataTotal=embeddedManifest==null?total:total-embeddedManifest.bytes;
        if(declaredTotal!=dataTotal)throw new IOException("Archive manifest size differs from archive content");
        for(String path:actual.keySet())if(!path.equals("manifest.json")&&!declared.contains(path))throw new IOException("Archive contains an undeclared data member");
        if(declared.size()!=actual.size()-1)throw new IOException("Archive manifest is incomplete");
    }

    private InputStream sequentialEntry(String target) throws IOException {
        InputStream raw=factory.open();if(raw==null)throw new IOException("Archive location is unavailable");final ZipInputStream zip=new ZipInputStream(raw);final byte[] buffer=new byte[65536];final long[] total={0};final Set<String> opened=new HashSet<>();
        try{ZipEntry entry;while((entry=zip.getNextEntry())!=null){String path=entry.getName();validateEntryName(path);if(entry.isDirectory())throw new IOException("Archive directory entries are not supported");EntryInfo expected=byPath.get(path);if(expected==null||!opened.add(path))throw new IOException("Archive members changed after verification");if(entry.getMethod()!=expected.method||(entry.getSize()>=0&&entry.getSize()!=expected.bytes)||(entry.getCompressedSize()>=0&&entry.getCompressedSize()!=expected.compressedBytes)||(entry.getCrc()>=0&&entry.getCrc()!=expected.crc32))throw new IOException("Archive member metadata changed after verification: "+path);
            if(path.equals(target)){final ZipEntry selected=entry;final EntryInfo expectedInfo=expected;final HashSize scanned=observedHashes.get(path);if(scanned==null)throw new IOException("Archive member has no verified source hash");final long[] bytes={0};final CRC32 crc=new CRC32();final MessageDigestState digest=new MessageDigestState();return new FilterInputStream(zip){private boolean eof;private void accept(byte[] b,int off,int len)throws IOException{if(bytes[0]>limits.maxEntryBytes-len||total[0]>limits.maxExpandedBytes-len)throw new IOException("Selected archive member exceeds its limit");bytes[0]+=len;total[0]+=len;crc.update(b,off,len);digest.update(b,off,len);}private void finish()throws IOException{if(eof)return;eof=true;validateOpenedSize(selected,bytes[0]);if(bytes[0]!=expectedInfo.bytes||crc.getValue()!=expectedInfo.crc32)throw new IOException("Selected archive member CRC or size changed: "+path);HashSize actual=new HashSize(bytes[0],digest.finish());if(actual.bytes!=scanned.bytes||!actual.sha256.equals(scanned.sha256))throw new IOException("Selected archive member changed after verification: "+path);PortableArchiveManifest.Member declared=findManifestMember(path);if(declared!=null&&!declared.sha256.equals(actual.sha256))throw new IOException("Selected archive member SHA-256 mismatch: "+path);};public int read()throws IOException{int v=super.read();if(v<0){finish();return -1;}byte[] one={(byte)v};accept(one,0,1);return v;}public int read(byte[] b,int off,int len)throws IOException{int n=super.read(b,off,len);if(n<0){finish();return -1;}if(n>0)accept(b,off,n);return n;}public void close()throws IOException{super.close();}};}
            int n;while((n=zip.read(buffer))!=-1){if(total[0]>limits.maxExpandedBytes-n)throw new IOException("Archive expanded size exceeds its safety limit");total[0]+=n;}zip.closeEntry();
        }}catch(Exception e){try{zip.close();}catch(IOException ignored){}if(e instanceof IOException)throw(IOException)e;throw new IOException("Could not open selected archive member",e);}
        try{zip.close();}catch(IOException ignored){}throw new IOException("Archive member is unavailable");
    }

    private static void validateOpenedSize(ZipEntry entry,long bytes)throws IOException{long declared=entry.getSize();if(declared>=0&&declared!=bytes)throw new IOException("Selected archive member size changed");}

    private InputStream seekableEntry(EntryInfo entry) throws IOException {
        if(entry.localOffset<0||entry.dataOffset<0)throw new IOException("Random access is unavailable for this archive");
        final long[] count={0};final CRC32 crc=new CRC32();final MessageDigestState digest=new MessageDigestState();final Inflater inflater=entry.method==8?new Inflater(true):null;
        InputStream compressed=new SliceInputStream(source,entry.dataOffset,entry.compressedBytes);InputStream decoded;
        if(entry.method==0)decoded=compressed;else if(entry.method==8)decoded=new InflaterInputStream(compressed,inflater,65536);else{if(inflater!=null)inflater.end();throw new IOException("Unsupported ZIP compression method");}
        return new FilterInputStream(decoded){boolean eof,closedStream;final byte[] one=new byte[1];
            public int read()throws IOException{int v=super.read();if(v<0){finish();return -1;}one[0]=(byte)v;update(one,0,1);return v;}
            public int read(byte[] b,int off,int len)throws IOException{int n=super.read(b,off,len);if(n<0){finish();return -1;}if(n>0)update(b,off,n);return n;}
            private void update(byte[] b,int off,int len)throws IOException{if(count[0]>limits.maxEntryBytes-len)throw new IOException("Archive member exceeds its limit");count[0]+=len;crc.update(b,off,len);digest.update(b,off,len);}
            private void finish()throws IOException{if(eof)return;eof=true;if(count[0]!=entry.bytes||crc.getValue()!=entry.crc32)throw new IOException("Archive CRC or size check failed: "+entry.path);HashSize hash=new HashSize(count[0],digest.finish());HashSize prior=observedHashes.get(entry.path);if(prior!=null&&(prior.bytes!=hash.bytes||!prior.sha256.equals(hash.sha256)))throw new IOException("Archive member changed after verification: "+entry.path);PortableArchiveManifest.Member expected=findManifestMember(entry.path);if(expected!=null&&!expected.sha256.equals(hash.sha256))throw new IOException("Archive SHA-256 mismatch: "+entry.path);observedHashes.put(entry.path,hash);}
            public void close()throws IOException{if(closedStream)return;closedStream=true;try{super.close();}finally{if(inflater!=null)inflater.end();}}
        };
    }

    private PortableArchiveManifest.Member findManifestMember(String path){return manifestByPath.get(path);}
    private void indexManifest()throws IOException{manifestByPath.clear();if(manifest==null)return;manifest.validate();for(PortableArchiveManifest.Recording r:manifest.recordings)for(PortableArchiveManifest.Member m:r.members)manifestByPath.put(m.path,m);}
    private void readManifest()throws IOException{EntryInfo entry=byPath.get("manifest.json");if(entry==null)return;if(entry.bytes<1||entry.bytes>limits.maxManifestBytes)throw new IOException("Archive manifest exceeds its limit");try(InputStream in=seekableEntry(entry);ByteArrayOutputStream out=new ByteArrayOutputStream((int)entry.bytes)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()>limits.maxManifestBytes-n)throw new IOException("Archive manifest exceeds its limit");out.write(b,0,n);}byte[] bytes=out.toByteArray();manifest=PortableArchiveManifest.parseOptional(bytes);manifestSha256=shaBytes(bytes);indexManifest();}}

    private void parseCentralDirectory()throws IOException{
        long size=source.size();if(size<22)throw new IOException("ZIP archive is too small");int tailLength=(int)Math.min(size,65557L);byte[] tail=readAt(size-tailLength,tailLength);int eocd=-1;
        for(int i=tailLength-22;i>=0;i--){if(u32(tail,i)==EOCD&&i+22+u16(tail,i+20)==tailLength){eocd=i;break;}}
        if(eocd<0)throw new IOException("ZIP end record is missing");long eocdOffset=size-tailLength+eocd;long disk=u16(tail,eocd+4),cdDisk=u16(tail,eocd+6);long diskEntries=u16(tail,eocd+8),entryCount=u16(tail,eocd+10),cdBytes=u32(tail,eocd+12),cdOffset=u32(tail,eocd+16);
        if(disk!=0||cdDisk!=0)throw new IOException("Multi-disk ZIP archives are not supported");
        if(entryCount==0xffffL||cdBytes==0xffffffffL||cdOffset==0xffffffffL){if(eocdOffset<20)throw new IOException("ZIP64 locator is missing");byte[] locator=readAt(eocdOffset-20,20);if(u32(locator,0)!=ZIP64_LOCATOR||u32(locator,4)!=0||u32(locator,16)!=1)throw new IOException("Invalid ZIP64 locator");long zip64Offset=u64(locator,8);byte[] zhead=readAt(zip64Offset,56);if(u32(zhead,0)!=ZIP64_EOCD||u64(zhead,4)<44||u32(zhead,16)!=0||u32(zhead,20)!=0)throw new IOException("Invalid ZIP64 end record");diskEntries=u64(zhead,24);entryCount=u64(zhead,32);cdBytes=u64(zhead,40);cdOffset=u64(zhead,48);}
        if(diskEntries!=entryCount||entryCount<1||entryCount>limits.maxEntries)throw new IOException("ZIP entry count exceeds the safety limit");
        if(cdOffset<0||cdBytes<0||cdOffset>size||cdBytes>size-cdOffset||cdOffset+cdBytes>eocdOffset)throw new IOException("Invalid ZIP central directory bounds");
        long cursor=cdOffset;Set<String> names=new HashSet<>();Set<String> folded=new HashSet<>();List<long[]> spans=new ArrayList<>();
        for(long i=0;i<entryCount;i++){
            byte[] fixed=readAt(cursor,46);if(u32(fixed,0)!=0x02014b50L)throw new IOException("Invalid ZIP central directory member");
            int made=u16(fixed,4),needed=u16(fixed,6),flags=u16(fixed,8),method=u16(fixed,10);long crc=u32(fixed,16),compressed=u32(fixed,20),expanded=u32(fixed,24);int nameLength=u16(fixed,28),extraLength=u16(fixed,30),commentLength=u16(fixed,32),diskStart=u16(fixed,34);long external=u32(fixed,38),localOffset=u32(fixed,42);
            if(nameLength<1||nameLength>1024||extraLength>16384||commentLength>16384||diskStart!=0)throw new IOException("ZIP member metadata exceeds its limit");
            if((flags&1)!=0||(flags&0x40)!=0||(flags&0x2000)!=0||((flags&~0x080e)!=0))throw new IOException("Encrypted or unsupported ZIP flags are rejected");
            if(method!=0&&method!=8)throw new IOException("Unsupported ZIP compression method");
            byte[] variable=readAt(cursor+46,(long)nameLength+extraLength+commentLength);String path=decodeName(variable,0,nameLength,(flags&0x0800)!=0);validateEntryName(path);
            if(!names.add(path)||!folded.add(path.toLowerCase(Locale.ROOT)))throw new IOException("Duplicate archive member name");
            if((made>>>8)==3){int mode=(int)(external>>>16);int kind=mode&0170000;if(kind==0120000||kind==0040000)throw new IOException("Links and directories are rejected in ZIP archives");}
            long zip64Size=-1,zip64Compressed=-1,zip64Offset=-1;int x=0,extraAt=nameLength;boolean found64=false;
            while(x<extraLength){if(extraLength-x<4)throw new IOException("Malformed ZIP extra field");int id=u16(variable,extraAt+x),len=u16(variable,extraAt+x+2);x+=4;if(len>extraLength-x)throw new IOException("Malformed ZIP extra field");if(id==1){if(found64)throw new IOException("Duplicate ZIP64 extra field");found64=true;int p=extraAt+x,end=p+len;if(expanded==0xffffffffL){if(end-p<8)throw new IOException("ZIP64 expanded size is missing");zip64Size=u64(variable,p);p+=8;}if(compressed==0xffffffffL){if(end-p<8)throw new IOException("ZIP64 compressed size is missing");zip64Compressed=u64(variable,p);p+=8;}if(localOffset==0xffffffffL){if(end-p<8)throw new IOException("ZIP64 local offset is missing");zip64Offset=u64(variable,p);}}
x+=len;}
            if(expanded==0xffffffffL)expanded=zip64Size;if(compressed==0xffffffffL)compressed=zip64Compressed;if(localOffset==0xffffffffL)localOffset=zip64Offset;
            if(expanded<0||compressed<0||localOffset<0||expanded>limits.maxEntryBytes||expanded>limits.maxExpandedBytes)throw new IOException("ZIP member size exceeds the safety limit");ratio(expanded,compressed,limits);
            Local local=local(localOffset,path,flags,method,compressed,expanded,crc,cdOffset);spans.add(new long[]{localOffset,local.end});
            EntryInfo info=new EntryInfo(path,expanded,compressed,crc,method,localOffset,local.dataOffset);entries.add(info);byPath.put(path,info);
            cursor+=46L+nameLength+extraLength+commentLength;if(cursor>cdOffset+cdBytes)throw new IOException("ZIP central directory is truncated");
        }
        if(cursor!=cdOffset+cdBytes)throw new IOException("ZIP central directory length mismatch");
        Collections.sort(spans,(a,b)->Long.compare(a[0],b[0]));long previousEnd=-1;for(long[] span:spans){if(span[0]<previousEnd)throw new IOException("Overlapping ZIP members are rejected");previousEnd=span[1];}
    }

    private static final class Local {long dataOffset,end;}
    private Local local(long offset,String path,int centralFlags,int method,long compressed,long expanded,long crc,long centralOffset)throws IOException{
        byte[] fixed=readAt(offset,30);
        if(u32(fixed,0)!=0x04034b50L)throw new IOException("Invalid ZIP local header");
        int version=u16(fixed,4),flags=u16(fixed,6),localMethod=u16(fixed,8),nameLength=u16(fixed,26),extraLength=u16(fixed,28);
        long localCrc=u32(fixed,14),localCompressed=u32(fixed,18),localExpanded=u32(fixed,22);
        if(flags!=centralFlags||localMethod!=method||nameLength<1||nameLength>1024||extraLength>16384)throw new IOException("ZIP local/central metadata mismatch");
        byte[] nameExtra=readAt(offset+30,(long)nameLength+extraLength);
        String localName=decodeName(nameExtra,0,nameLength,(flags&0x0800)!=0);
        if(!path.equals(localName))throw new IOException("ZIP local filename mismatch");
        long local64Expanded=-1,local64Compressed=-1;int x=0;boolean found64=false;
        while(x<extraLength){if(extraLength-x<4)throw new IOException("Malformed ZIP local extra field");int id=u16(nameExtra,nameLength+x),len=u16(nameExtra,nameLength+x+2);x+=4;if(len>extraLength-x)throw new IOException("Malformed ZIP local extra field");if(id==1){if(found64)throw new IOException("Duplicate local ZIP64 extra field");found64=true;int p=nameLength+x,end=p+len;if(localExpanded==0xffffffffL){if(end-p<8)throw new IOException("Local ZIP64 size missing");local64Expanded=u64(nameExtra,p);p+=8;}if(localCompressed==0xffffffffL){if(end-p<8)throw new IOException("Local ZIP64 compressed size missing");local64Compressed=u64(nameExtra,p);}}x+=len;}
        boolean descriptor=(flags&8)!=0;
        boolean zip64Descriptor=localExpanded==0xffffffffL||localCompressed==0xffffffffL;
        if(!descriptor){if(localExpanded==0xffffffffL)localExpanded=local64Expanded;if(localCompressed==0xffffffffL)localCompressed=local64Compressed;if(localCrc!=crc||localCompressed!=compressed||localExpanded!=expanded)throw new IOException("ZIP local sizes or CRC differ from central directory");}
        else if(!zip64Descriptor&&found64&&version>=45)zip64Descriptor=true;
        Local local=new Local();local.dataOffset=offset+30L+nameLength+extraLength;
        if(local.dataOffset<0||compressed>centralOffset-local.dataOffset)throw new IOException("ZIP member data is truncated");
        long dataEnd=local.dataOffset+compressed;local.end=dataEnd;
        if(descriptor){
            if(dataEnd>=centralOffset)throw new IOException("ZIP data descriptor is missing");byte[] first=readAt(dataEnd,4);int p=u32(first,0)==0x08074b50L?4:0;int body=zip64Descriptor?20:12;
            if(dataEnd+p+body>centralOffset)throw new IOException("ZIP data descriptor is truncated");byte[] value=readAt(dataEnd+p,body);long dcrc=u32(value,0);long dcompressed=zip64Descriptor?u64(value,4):u32(value,4);long dexpanded=zip64Descriptor?u64(value,12):u32(value,8);
            if(dcrc!=crc||dcompressed!=compressed||dexpanded!=expanded)throw new IOException("ZIP data descriptor mismatch");local.end=dataEnd+p+body;
        }
        return local;
    }

    private static final int MAX_CENTRAL_DIRECTORY_BYTES=16*1024*1024;
    private void verifyTailAndCentral(PortableArchiveWriter.Progress progress)throws IOException{
        final int capacity=MAX_CENTRAL_DIRECTORY_BYTES+65557;byte[] ring=new byte[capacity],buffer=new byte[65536];int next=0,filled=0;long rawSize=0;
        try(InputStream in=factory.open()){
            if(in==null)throw new IOException("Archive location is unavailable");int n;
            while((n=in.read(buffer))!=-1){if(n==0)continue;check(progress,rawSize,0,"Checking ZIP directory");if(rawSize>Long.MAX_VALUE-n)throw new IOException("Archive length overflow");rawSize+=n;
                if(n>=capacity){System.arraycopy(buffer,n-capacity,ring,0,capacity);next=0;filled=capacity;}
                else{int first=Math.min(n,capacity-next);System.arraycopy(buffer,0,ring,next,first);if(n>first)System.arraycopy(buffer,first,ring,0,n-first);next=(next+n)%capacity;filled=Math.min(capacity,filled+n);}
            }
        }
        if(rawSize<22||filled<22)throw new IOException("ZIP end record is missing");byte[] tail=new byte[filled];int start=filled==capacity?next:0;int first=Math.min(filled,capacity-start);System.arraycopy(ring,start,tail,0,first);if(first<filled)System.arraycopy(ring,0,tail,first,filled-first);long tailStart=rawSize-filled;
        int eocd=-1;for(int i=filled-22;i>=0;i--)if(u32(tail,i)==EOCD&&i+22+u16(tail,i+20)==filled){eocd=i;break;}if(eocd<0)throw new IOException("ZIP end record is missing");
        long eocdAbs=tailStart+eocd;long disk=u16(tail,eocd+4),cdDisk=u16(tail,eocd+6),diskEntries=u16(tail,eocd+8),entryCount=u16(tail,eocd+10),cdBytes=u32(tail,eocd+12),cdOffset=u32(tail,eocd+16),cdEnd=eocdAbs;
        if(disk!=0||cdDisk!=0)throw new IOException("Multi-disk ZIP archives are not supported");
        if(entryCount==0xffffL||cdBytes==0xffffffffL||cdOffset==0xffffffffL){long locatorAbs=eocdAbs-20;int li=(int)(locatorAbs-tailStart);if(li<0||li+20>filled||u32(tail,li)!=ZIP64_LOCATOR||u32(tail,li+4)!=0||u32(tail,li+16)!=1)throw new IOException("Invalid ZIP64 locator");long end64=u64(tail,li+8);int zi=(int)(end64-tailStart);if(zi<0||zi+56>filled||u32(tail,zi)!=ZIP64_EOCD||u64(tail,zi+4)<44||u32(tail,zi+16)!=0||u32(tail,zi+20)!=0)throw new IOException("Invalid ZIP64 end record");long endSize=u64(tail,zi+4);if(end64+12+endSize!=locatorAbs)throw new IOException("ZIP64 end record length mismatch");diskEntries=u64(tail,zi+24);entryCount=u64(tail,zi+32);cdBytes=u64(tail,zi+40);cdOffset=u64(tail,zi+48);cdEnd=end64;}
        if(entryCount!=entries.size()||diskEntries!=entryCount)throw new IOException("ZIP central directory member count mismatch");
        if(cdOffset<0||cdBytes<0||cdBytes>MAX_CENTRAL_DIRECTORY_BYTES||cdOffset>rawSize||cdBytes>rawSize-cdOffset||cdOffset+cdBytes!=cdEnd)throw new IOException("ZIP central directory bounds are invalid");
        if(cdOffset<tailStart||cdOffset+cdBytes>rawSize)throw new IOException("ZIP central directory exceeds the bounded provider scan window");
        long cursor=cdOffset,cdLimit=cdOffset+cdBytes;Set<String> centralNames=new HashSet<>(),folded=new HashSet<>();Set<Long> localOffsets=new HashSet<>();List<EntryInfo> centralInfos=new ArrayList<>();
        for(int index=0;index<entries.size();index++){
            int at=(int)(cursor-tailStart);if(at<0||at+46>filled||u32(tail,at)!=0x02014b50L)throw new IOException("ZIP central directory is truncated");
            int made=u16(tail,at+4),flags=u16(tail,at+8),method=u16(tail,at+10),nameLen=u16(tail,at+28),extraLen=u16(tail,at+30),commentLen=u16(tail,at+32),diskStart=u16(tail,at+34);long crc=u32(tail,at+16),compressed=u32(tail,at+20),expanded=u32(tail,at+24),localOffset=u32(tail,at+42);
            if(nameLen<1||nameLen>1024||extraLen>16384||commentLen>16384||diskStart!=0||(flags&1)!=0||(flags&0x40)!=0||(flags&0x2000)!=0||((flags&~0x080e)!=0))throw new IOException("Unsupported ZIP central metadata");
            long variableLength=(long)nameLen+extraLen+commentLen;if(cursor+46+variableLength>cdLimit)throw new IOException("ZIP central member is truncated");int variableAt=at+46;String path=decodeName(tail,variableAt,nameLen,(flags&0x0800)!=0);validateEntryName(path);
            if(!centralNames.add(path)||!folded.add(path.toLowerCase(Locale.ROOT)))throw new IOException("Duplicate ZIP central entry");
            boolean found64=false;int x=0;while(x<extraLen){if(extraLen-x<4)throw new IOException("Malformed ZIP central extra field");int fieldId=u16(tail,variableAt+nameLen+x),len=u16(tail,variableAt+nameLen+x+2);x+=4;if(len>extraLen-x)throw new IOException("Malformed ZIP central extra field");if(fieldId==1){if(found64)throw new IOException("Duplicate ZIP64 central extra field");found64=true;int p=variableAt+nameLen+x,end=p+len;if(expanded==0xffffffffL){if(end-p<8)throw new IOException("ZIP64 expanded size missing");expanded=u64(tail,p);p+=8;}if(compressed==0xffffffffL){if(end-p<8)throw new IOException("ZIP64 compressed size missing");compressed=u64(tail,p);p+=8;}if(localOffset==0xffffffffL){if(end-p<8)throw new IOException("ZIP64 local offset missing");localOffset=u64(tail,p);}}
                x+=len;}
            if(expanded<0||compressed<0||localOffset<0||localOffset>=cdOffset||!localOffsets.add(localOffset))throw new IOException("Invalid or duplicate ZIP central member offset");EntryInfo expected=byPath.get(path);if(expected==null||expected.bytes!=expanded||expected.crc32!=crc||expected.method!=method||(expected.compressedBytes>=0&&expected.compressedBytes!=compressed))throw new IOException("ZIP local and central directory disagree: "+path);
            if((made>>>8)==3){int mode=(int)(u32(tail,at+38)>>>16);int kind=mode&0170000;if(kind==0120000||kind==0040000)throw new IOException("ZIP links and directories are rejected");}
            EntryInfo updated=new EntryInfo(path,expanded,compressed,crc,method,localOffset,-1);centralInfos.add(updated);byPath.put(path,updated);entryFlags.put(path,flags);cursor+=46+variableLength;
        }
        if(cursor!=cdLimit||centralNames.size()!=entries.size())throw new IOException("ZIP central directory length mismatch");
        entries.clear();entries.addAll(centralInfos);
        verifyStreamLocalHeaders(cdOffset,progress);
    }
    private void verifyStreamLocalHeaders(long centralOffset,PortableArchiveWriter.Progress progress)throws IOException{
        List<EntryInfo> ordered=new ArrayList<>(entries);Collections.sort(ordered,(a,b)->Long.compare(a.localOffset,b.localOffset));
        long position=0;byte[] buffer=new byte[65536];
        try(java.io.PushbackInputStream in=new java.io.PushbackInputStream(factory.open(),24)){
            if(in==null)throw new IOException("Archive location is unavailable");
            for(EntryInfo entry:ordered){
                check(progress,position,0,"Checking ZIP local offsets");
                if(entry.localOffset<position)throw new IOException("ZIP local entries overlap");
                position=skipExactly(in,position,entry.localOffset-position,buffer);
                byte[] fixed=readExact(in,30);if(u32(fixed,0)!=0x04034b50L)throw new IOException("ZIP central offset does not point to a local header");
                int version=u16(fixed,4),flags=u16(fixed,6),method=u16(fixed,8),nameLength=u16(fixed,26),extraLength=u16(fixed,28);
                long crc=u32(fixed,14),compressed=u32(fixed,18),expanded=u32(fixed,22);
                if(flags!=entryFlags(entry.path)||method!=entry.method||nameLength<1||nameLength>1024||extraLength>16384)throw new IOException("ZIP local and central metadata disagree: "+entry.path);
                byte[] variable=readExact(in,nameLength+extraLength);String localName=decodeName(variable,0,nameLength,(flags&0x0800)!=0);
                if(!entry.path.equals(localName))throw new IOException("ZIP local filename differs from central directory: "+entry.path);
                long local64Expanded=-1,local64Compressed=-1;int x=0;boolean found64=false;
                while(x<extraLength){if(extraLength-x<4)throw new IOException("Malformed ZIP local extra field");int id=u16(variable,nameLength+x),len=u16(variable,nameLength+x+2);x+=4;if(len>extraLength-x)throw new IOException("Malformed ZIP local extra field");if(id==1){if(found64)throw new IOException("Duplicate local ZIP64 extra field");found64=true;int q=nameLength+x,end=q+len;if(expanded==0xffffffffL){if(end-q<8)throw new IOException("Local ZIP64 expanded size missing");local64Expanded=u64(variable,q);q+=8;}if(compressed==0xffffffffL){if(end-q<8)throw new IOException("Local ZIP64 compressed size missing");local64Compressed=u64(variable,q);}}x+=len;}
                if(expanded==0xffffffffL)expanded=local64Expanded;if(compressed==0xffffffffL)compressed=local64Compressed;
                boolean descriptor=(flags&8)!=0;boolean zip64Descriptor=(u32(fixed,22)==0xffffffffL||u32(fixed,18)==0xffffffffL)||(found64&&version>=45);
                if(!descriptor){if(crc!=entry.crc32||compressed!=entry.compressedBytes||expanded!=entry.bytes)throw new IOException("ZIP local sizes or CRC differ from central directory: "+entry.path);}
                else if((crc!=0&&crc!=entry.crc32)||(compressed!=0&&compressed!=0xffffffffL&&compressed!=entry.compressedBytes)||(expanded!=0&&expanded!=0xffffffffL&&expanded!=entry.bytes))throw new IOException("ZIP local descriptor placeholders are invalid: "+entry.path);
                long dataOffset=position+30L+nameLength+extraLength;if(dataOffset<position||entry.compressedBytes<0||entry.compressedBytes>centralOffset-dataOffset)throw new IOException("ZIP member data exceeds its central-directory boundary");
                position=skipExactly(in,dataOffset,entry.compressedBytes,buffer);
                if(descriptor){
                    byte[] lookahead=readExact(in,24);int start=0;long first=u32(lookahead,0);boolean signed=first==0x08074b50L&&entry.crc32!=0x08074b50L;if(signed)start=4;
                    long dcrc=u32(lookahead,start);long dc,du;int used;
                    if(zip64Descriptor){dc=u64(lookahead,start+4);du=u64(lookahead,start+12);used=start+20;}
                    else{dc=u32(lookahead,start+4);du=u32(lookahead,start+8);used=start+12;}
                    if(dcrc!=entry.crc32||dc!=entry.compressedBytes||du!=entry.bytes)throw new IOException("ZIP data descriptor differs from central directory: "+entry.path);
                    int unread=lookahead.length-used;if(unread>0){if(!(in instanceof java.io.PushbackInputStream))throw new IOException("Internal ZIP stream cannot restore descriptor lookahead");((java.io.PushbackInputStream)in).unread(lookahead,used,unread);}
                    position+=used;
                }
                if(position>centralOffset)throw new IOException("ZIP member overlaps the central directory");
            }
        }
    }
    private int entryFlags(String path)throws IOException{
        EntryInfo entry=byPath.get(path);if(entry==null)throw new IOException("ZIP member disappeared");
        // Flags are retained in the parsed name metadata map.
        Integer flags=entryFlags.get(path);if(flags==null)throw new IOException("ZIP entry flags are unavailable");return flags;
    }
    private static byte[] readExact(InputStream in,int length)throws IOException{byte[] bytes=new byte[length];int done=0;while(done<length){int n=in.read(bytes,done,length-done);if(n<0)throw new IOException("ZIP archive ended unexpectedly");if(n==0)continue;done+=n;}return bytes;}
    private static long skipExactly(InputStream in,long position,long amount,byte[] buffer)throws IOException{long left=amount;while(left>0){int n=in.read(buffer,0,(int)Math.min(buffer.length,left));if(n<0)throw new IOException("ZIP archive ended before a central local offset");if(n==0)continue;left-=n;position+=n;}return position;}
    private byte[] readAt(long position,long length)throws IOException{
        if(length<0||length>Integer.MAX_VALUE||position<0||position>source.size()||length>source.size()-position)throw new IOException("ZIP read is outside document bounds");byte[] result=new byte[(int)length];int offset=0;while(offset<result.length){int n=source.readAt(position+offset,result,offset,result.length-offset);if(n<0)throw new IOException("ZIP document ended unexpectedly");if(n==0)throw new IOException("ZIP provider returned no data");offset+=n;}return result;
    }
    private static long u32(byte[] b,int p)throws IOException{return ((long)b[p]&255)|(((long)b[p+1]&255)<<8)|(((long)b[p+2]&255)<<16)|(((long)b[p+3]&255)<<24);}
    private static int u16(byte[] b,int p){return (b[p]&255)|((b[p+1]&255)<<8);}
    private static long u64(byte[] b,int p)throws IOException{long low=u32(b,p),high=u32(b,p+4);if((high&0x80000000L)!=0)throw new IOException("ZIP64 values exceed signed long support");return low|(high<<32);}
    private static String decodeName(byte[] bytes,int offset,int length,boolean utf8)throws IOException{
        Charset charset=utf8?StandardCharsets.UTF_8:Charset.forName("IBM437");try{return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes,offset,length)).toString();}catch(Exception e){throw new IOException("Invalid ZIP filename encoding",e);}
    }
    private static void validateEntryName(String path)throws IOException{
        if(path==null||path.endsWith("/"))throw new IOException("ZIP directory entries are not supported");
        PortableArchiveManifest.validatePath(path);
        if(!Normalizer.isNormalized(path,Normalizer.Form.NFC))throw new IOException("ZIP filename is not normalized");
    }
    private static void ratio(long expanded,long compressed,Limits limits)throws IOException{
        if(expanded<0||compressed<0)throw new IOException("ZIP sizes are unavailable");if(expanded>limits.maxEntryBytes)throw new IOException("ZIP member exceeds its safety limit");if(expanded>1024*1024L&&(compressed==0||expanded/compressed>limits.maxCompressionRatio))throw new IOException("ZIP compression ratio exceeds its safety limit");
    }
    private static Limits copyLimits(Limits source)throws IOException{
        Limits value=source==null?Limits.defaults():source;
        if(value.maxEntryBytes<1||value.maxExpandedBytes<1||value.maxEntries<1||value.maxEntries>PortableArchiveManifest.MAX_ENTRIES+1||value.maxManifestBytes<1||value.maxManifestBytes>PortableArchiveManifest.MAX_MANIFEST_BYTES||value.maxCompressionRatio<1)throw new IOException("Archive safety limits are invalid");
        Limits copy=new Limits();copy.maxEntryBytes=value.maxEntryBytes;copy.maxExpandedBytes=value.maxExpandedBytes;copy.maxEntries=value.maxEntries;copy.maxManifestBytes=value.maxManifestBytes;copy.maxCompressionRatio=value.maxCompressionRatio;return copy;
    }
    private static String shaBytes(byte[] bytes){MessageDigestState digest=new MessageDigestState();digest.update(bytes,0,bytes.length);return digest.finish();}
    private void ensureOpen()throws IOException{if(closed)throw new IOException("Archive reader is closed");}
    private static void check(PortableArchiveWriter.Progress progress,long done,long total,String phase)throws InterruptedIOException{if(Thread.currentThread().isInterrupted()||progress!=null&&progress.cancelled())throw new InterruptedIOException("Archive operation cancelled");if(progress!=null)progress.changed(phase,done,total);}
    public synchronized void close()throws IOException{if(closed)return;closed=true;if(source!=null)source.close();}

    private static final class SliceInputStream extends InputStream{
        final SeekableSource source;long position,remaining;SliceInputStream(SeekableSource s,long p,long n){source=s;position=p;remaining=n;}
        public int read()throws IOException{byte[] b=new byte[1];int n=read(b,0,1);return n<0?-1:b[0]&255;}
        public int read(byte[] b,int off,int len)throws IOException{if(len==0)return 0;if(remaining==0)return -1;int want=(int)Math.min(len,remaining);int n=source.readAt(position,b,off,want);if(n<0)throw new IOException("ZIP member data is truncated");if(n==0)throw new IOException("ZIP provider returned no data");position+=n;remaining-=n;return n;}
    }
    private static final class HashSize {final long bytes;final String sha256;HashSize(long n,String h){bytes=n;sha256=h;}}
    private static final class MessageDigestState {final java.security.MessageDigest digest;MessageDigestState(){try{digest=java.security.MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new IllegalStateException(e);}}void update(byte[]b,int o,int n){digest.update(b,o,n);}String finish(){byte[]bytes=digest.digest();StringBuilder out=new StringBuilder(64);for(byte b:bytes){int n=b&255;out.append("0123456789abcdef".charAt(n>>>4)).append("0123456789abcdef".charAt(n&15));}return out.toString();}}
}