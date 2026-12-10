package org.qardiocore.lab;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
/** Reopenable provider access without a full-size local staging copy. */
final class SafDocumentAccess {
 private final Context context;
 private final Uri uri;
 private final java.io.File local;
 SafDocumentAccess(Context context, Uri uri) {
  if (context == null || uri == null)throw new IllegalArgumentException("A document URI is required");
  this.context = context.getApplicationContext();this.uri = uri;
  java.io.File own=null;
  if("file".equals(uri.getScheme()))try{
   java.io.File requested=new java.io.File(uri.getPath()).getAbsoluteFile(),canonical=requested.getCanonicalFile();
   java.io.File parent=canonical.getParentFile(),root=new java.io.File(this.context.getFilesDir(),"imported-archives").getCanonicalFile();
   if(!canonical.equals(requested)||!canonical.getName().equals("archive.zip")||parent==null||!parent.getName().matches("[0-9a-fA-F-]{36}")||!root.equals(parent.getParentFile()))throw new IOException("Invalid local archive");
   own=canonical;
  }catch(Exception invalid){throw new IllegalArgumentException("Invalid local archive",invalid);}
  else if(!"content".equals(uri.getScheme()))throw new IllegalArgumentException("A document URI is required");
  local=own;
 }
 boolean retain(int returnedFlags) {
  if(local!=null)return true;
  int flags = returnedFlags & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
  if ((returnedFlags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0 && flags != 0) {
   try { context.getContentResolver().takePersistableUriPermission(uri, flags); }
   catch (SecurityException ignored) { /* Providers may grant only transient access. */ }
  }
  for (android.content.UriPermission permission : context.getContentResolver().getPersistedUriPermissions())
   if (uri.equals(permission.getUri()) && permission.isReadPermission()) return true;
  return false;
 }
 InputStream openRead() throws IOException {
  if(local!=null)return new FileInputStream(local);
  InputStream in = context.getContentResolver().openInputStream(uri);
  if (in == null) throw new IOException("Archive location is unavailable");
  return in;
 }
 OutputStream openWrite() throws IOException {
  if(local!=null)throw new IOException("Local archive is read-only");
  OutputStream out = context.getContentResolver().openOutputStream(uri, "wt");
  if (out == null) throw new IOException("Archive destination is unavailable");
  return out;
 }
 PortableArchiveReader.SeekableSource openSeekable() throws IOException {
  if(local!=null){
   final java.io.RandomAccessFile file=new java.io.RandomAccessFile(local,"r");
   return new PortableArchiveReader.SeekableSource(){
    public long size()throws IOException{return file.length();}
    public synchronized int readAt(long pos,byte[] buffer,int off,int len)throws IOException{file.seek(pos);return file.read(buffer,off,len);}
    public void close()throws IOException{file.close();}
   };
  }
  ParcelFileDescriptor descriptor;
  try { descriptor = context.getContentResolver().openFileDescriptor(uri, "r"); }
  catch (IOException | SecurityException unsupported) { return null; }
  if (descriptor == null) return null;
  FileInputStream stream;
  try { stream = new ParcelFileDescriptor.AutoCloseInputStream(descriptor); }
  catch (RuntimeException failure) { try { descriptor.close(); } catch (IOException ignored) {} return null; }
  try {
   FileChannel channel = stream.getChannel();
   long size = descriptor.getStatSize();
   if (size < 0) { try { stream.close(); } catch (IOException ignored) {} return null; }
   channel.position();
   if (size > 0 && channel.read(ByteBuffer.allocate(1), 0) < 0)
    throw new IOException("Document cannot be read");
   final long length = size;
   return new PortableArchiveReader.SeekableSource() {
    public long size() { return length; }
    public int readAt(long position, byte[] buffer, int offset, int count) throws IOException {
     if (position < 0) throw new IOException("Invalid archive offset");
     if (count == 0) return 0;
     int n = channel.read(ByteBuffer.wrap(buffer, offset, count), position);
     if (n == 0) throw new IOException("Provider returned no data");
     return n;
    }
    public void close() throws IOException { stream.close(); }
   };
  } catch (IOException | RuntimeException unsupported) {
   try { stream.close(); } catch (IOException ignored) {}
   return null;
  }
 }
 boolean removePartial() {
  if(local!=null)return false;
  try {
   return DocumentsContract.isDocumentUri(context, uri)
    && DocumentsContract.deleteDocument(context.getContentResolver(), uri);
  } catch (Exception ignored) { return false; }
 }
 Uri uri() { return uri; }
}

