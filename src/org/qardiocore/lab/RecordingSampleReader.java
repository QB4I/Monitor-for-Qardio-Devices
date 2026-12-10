package org.qardiocore.lab;
import java.io.*;import java.util.zip.*;
/** Streaming validated JSONL view over a legacy journal or independent compressed blocks. */
public final class RecordingSampleReader extends BufferedReader {
 private RecordingSampleReader(InputStream input){super(new InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));}
 @Override public String readLine()throws IOException{StringBuilder b=new StringBuilder();int ch;while((ch=read())!=-1){if(ch=='\n'){int n=b.length();if(n>0&&b.charAt(n-1)=='\r')b.setLength(n-1);return b.toString();}if(b.length()>=1048576)throw new IOException("Sample line exceeds limit");b.append((char)ch);}return b.length()==0?null:b.toString();}
 private static final String OLD="samples.jsonl",NEW="samples.qchunk";
 public static String physicalName(File dir)throws IOException{boolean a=RecordingFiles.exists(dir,OLD),b=RecordingFiles.exists(dir,NEW);if(a==b)throw new IOException("Missing or ambiguous sample journal");return b?NEW:OLD;}
 public static String physicalName(ZipFile zip)throws IOException{return physicalName(zip,"");}
 public static String physicalName(ZipFile zip,String prefix)throws IOException{boolean a=zip.getEntry(prefix+OLD)!=null,b=zip.getEntry(prefix+NEW)!=null;if(a==b)throw new IOException("Missing or ambiguous sample journal");return prefix+(b?NEW:OLD);}
 public static boolean has(File dir)throws IOException{boolean a=RecordingFiles.exists(dir,OLD),b=RecordingFiles.exists(dir,NEW);if(a&&b)throw new IOException("Ambiguous sample journal");return a||b;}
 public static boolean has(ZipFile zip)throws IOException{return has(zip,"");}
 public static boolean has(ZipFile zip,String prefix)throws IOException{boolean a=zip.getEntry(prefix+OLD)!=null,b=zip.getEntry(prefix+NEW)!=null;if(a&&b)throw new IOException("Ambiguous sample journal");return a||b;}
 public static RecordingSampleReader open(File dir)throws IOException{String n=physicalName(dir);InputStream in=RecordingFiles.open(dir,n);return n.equals(NEW)?open(in):new RecordingSampleReader(in);}
 public static RecordingSampleReader open(ZipFile zip)throws IOException{return open(zip,"");}
 public static RecordingSampleReader open(ZipFile zip,String prefix)throws IOException{String n=physicalName(zip,prefix);InputStream in=zip.getInputStream(zip.getEntry(n));return n.endsWith(NEW)?open(in):new RecordingSampleReader(in);}
 public static RecordingSampleReader open(InputStream member)throws IOException{try{return new RecordingSampleReader(new Chunks(member,false));}catch(IOException e){member.close();throw e;}}
 public static RecordingSampleReader openRecovery(InputStream member)throws IOException{try{return new RecordingSampleReader(new Chunks(member,true));}catch(IOException e){member.close();throw e;}}
 public static void verify(InputStream member,long maxBytes)throws IOException{try(InputStream in=new Chunks(member,false)){byte[] b=new byte[8192];long n=0;int x;while((x=in.read(b))!=-1){if(n>maxBytes-x)throw new IOException("Expanded sample limit");n+=x;}}}
 private static final class Chunks extends InputStream {
  private final DataInputStream in;private final boolean recovery;private byte[] raw=new byte[0];private int at;private boolean end;private long blocks,rawBytes;
  Chunks(InputStream in,boolean recovery)throws IOException{this.in=new DataInputStream(in);this.recovery=recovery;if(this.in.readLong()!=0x51434f5245514348L||this.in.readInt()!=1)throw new IOException("Invalid sample header");}
  private boolean next()throws IOException{if(end)return false;int first=in.read();if(first<0){if(recovery){end=true;return false;}throw new IOException("Missing sample footer");}int marker=(first<<24)|(in.readUnsignedByte()<<16)|(in.readUnsignedByte()<<8)|in.readUnsignedByte();if(marker==0x51454e44){byte[] footer=new byte[16];in.readFully(footer);int checksum=in.readInt();CRC32 check=new CRC32();check.update(footer);DataInputStream metadata=new DataInputStream(new ByteArrayInputStream(footer));if((int)check.getValue()!=checksum||metadata.readLong()!=blocks||metadata.readLong()!=rawBytes)throw new IOException("Sample footer mismatch");if(in.read()!=-1)throw new IOException("Trailing sample bytes");end=true;return false;}if(marker!=0x51424c4b)throw new IOException("Invalid sample block");int size=in.readInt(),packed=in.readInt(),expected=in.readInt();if(size<1||size>65536||packed<1||packed>66560)throw new IOException("Invalid sample block length");byte[] data=new byte[packed];in.readFully(data);byte[] decoded=new byte[size];Inflater z=new Inflater(true);try{z.setInput(data);int pos=0;while(pos<size){int n=z.inflate(decoded,pos,size-pos);if(n==0)break;pos+=n;}if(pos!=size||!z.finished()||z.getRemaining()!=0)throw new IOException("Invalid compressed samples");}catch(DataFormatException e){throw new IOException("Invalid compressed samples",e);}finally{z.end();}CRC32 crc=new CRC32();crc.update(decoded);if((int)crc.getValue()!=expected)throw new IOException("Sample checksum mismatch");raw=decoded;at=0;blocks++;rawBytes+=size;return true;}
  public int read()throws IOException{if(at==raw.length&&!next())return -1;return raw[at++]&255;}
  public int read(byte[] b,int off,int len)throws IOException{if(off<0||len<0||off>b.length-len)throw new IndexOutOfBoundsException();if(len==0)return 0;if(at==raw.length&&!next())return -1;int n=Math.min(len,raw.length-at);System.arraycopy(raw,at,b,off,n);at+=n;return n;}
  public void close()throws IOException{in.close();}
 }
}
