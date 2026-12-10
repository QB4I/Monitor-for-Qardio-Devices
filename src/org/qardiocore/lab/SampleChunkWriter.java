package org.qardiocore.lab;
import java.io.*;import java.util.zip.*;
/** Independent bounded DEFLATE blocks; flush emits a complete crash-recoverable block. */
public final class SampleChunkWriter extends OutputStream {
 private final DataOutputStream out; private final byte[] pending=new byte[65536];private int used;private boolean closed,finished;private long blocks,rawBytes;
 public SampleChunkWriter(OutputStream output)throws IOException{out=new DataOutputStream(output);out.writeLong(0x51434f5245514348L);out.writeInt(1);}
 public void write(int b)throws IOException{if(closed||finished)throw new IOException("Closed sample writer");if(used==pending.length)block();pending[used++]=(byte)b;}
 public void write(byte[] b,int off,int len)throws IOException{if(off<0||len<0||off>b.length-len)throw new IndexOutOfBoundsException();while(len>0){if(closed||finished)throw new IOException("Closed sample writer");if(used==pending.length)block();int n=Math.min(len,pending.length-used);System.arraycopy(b,off,pending,used,n);used+=n;off+=n;len-=n;}}
 private void block()throws IOException{if(used==0)return;Deflater d=new Deflater(Deflater.DEFAULT_COMPRESSION,true);byte[] encoded=new byte[used+1024];int n;try{d.setInput(pending,0,used);d.finish();n=d.deflate(encoded);if(!d.finished())throw new IOException("Sample block compression overflow");}finally{d.end();}CRC32 crc=new CRC32();crc.update(pending,0,used);out.writeInt(0x51424c4b);out.writeInt(used);out.writeInt(n);out.writeInt((int)crc.getValue());out.write(encoded,0,n);blocks++;rawBytes+=used;used=0;}
 public void flush()throws IOException{if(closed)throw new IOException("Closed sample writer");block();out.flush();}
 public void finish()throws IOException{if(!finished){block();ByteArrayOutputStream buf=new ByteArrayOutputStream(16);DataOutputStream meta=new DataOutputStream(buf);meta.writeLong(blocks);meta.writeLong(rawBytes);meta.flush();byte[] footer=buf.toByteArray();CRC32 crc=new CRC32();crc.update(footer);out.writeInt(0x51454e44);out.write(footer);out.writeInt((int)crc.getValue());out.flush();finished=true;}}
 public void close()throws IOException{if(!closed){try{finish();}finally{closed=true;out.close();}}}
}
