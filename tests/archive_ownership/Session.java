package org.qardiocore.lab;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
/** Isolated parser/renderer tests only. Real ownership is tested separately. */
final class Session {
 static boolean beginDirectoryMutation(File directory){return true;}
 static void endDirectoryMutation(File directory){}
 // CanonicalSession is visible through javac's source path while compiling
 // the timeline test; retain the production signature for that compile path.
 static void writeFile(File file,String value)throws IOException{
  File temporary=new File(file.getPath()+".tmp");
  try(FileOutputStream output=new FileOutputStream(temporary)){
   output.write(value.getBytes("UTF-8"));
   output.getFD().sync();
  }
  if(!temporary.renameTo(file))throw new IOException("Atomic test file replacement failed");
 }
}
