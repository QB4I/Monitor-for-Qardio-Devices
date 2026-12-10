package org.qardiocore.lab;
import java.io.*;import java.nio.file.*;import java.lang.reflect.*;import java.util.*;
public final class ArchiveImportStageRecoveryTest {
 static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 static File stage(File root,String id,boolean mark)throws Exception{File f=new File(root,"import-"+id);require(f.mkdir(),"create stage");if(mark)write(new File(f,".archive-stage-owner"),f.getName());return f;}
 static void write(File f,String s)throws Exception{try(FileOutputStream out=new FileOutputStream(f)){out.write(s.getBytes("UTF-8"));}}
 public static void main(String[] args)throws Exception{
  File files=Files.createTempDirectory(ArchiveTestSupport.requireMarkedRoot(args[0]),"import-stage-fixture-").toFile();
  File root=new File(files,"imported-archives/.staging");require(root.mkdirs(),"create staging");
  File stale=stage(root,"11111111-1111-1111-1111-111111111111",true);write(new File(stale,"archive.zip.partial"),"123456");
  File active=stage(root,"22222222-2222-2222-2222-222222222222",true);write(new File(active,"archive.zip.partial"),"active");
  File legacy=stage(root,"33333333-3333-3333-3333-333333333333",false);write(new File(legacy,"archive.zip.partial"),"legacy");
  File unknown=stage(root,"44444444-4444-4444-4444-444444444444",true);write(new File(unknown,"unexpected"),"unique");
  File linked=stage(root,"55555555-5555-5555-5555-555555555555",true);Path outside=Files.createTempFile(files.toPath(),"outside","data");Files.createSymbolicLink(new File(linked,"archive.zip").toPath(),outside);
  Field field=ArchiveImport.class.getDeclaredField("ACTIVE_STAGES");field.setAccessible(true);@SuppressWarnings("unchecked") Set<String> activeSet=(Set<String>)field.get(null);activeSet.add(active.getAbsolutePath());
  ArchiveImport.StageRecovery result=ArchiveImport.recoverAbandonedStages(files);
  require(result.removedStages==1&&result.preservedStages==4,"precise recovery accounting");require(result.removedBytes>6,"bytes accounted");
  require(!stale.exists()&&active.exists()&&legacy.exists()&&unknown.exists()&&linked.exists()&&Files.exists(outside),"only unambiguous stale stage removed");
  activeSet.remove(active.getAbsolutePath());result=ArchiveImport.recoverAbandonedStages(files);require(result.removedStages==1&&result.preservedStages==3&&!active.exists(),"released stage recovered");
  File failed=stage(root,"66666666-6666-6666-6666-666666666666",true);write(new File(failed,"archive.zip"),"complete");
  File existing=new File(files,"existing");require(existing.mkdir(),"existing target");
  boolean rejected=false;try{ArchiveImport.installStage(failed,existing);}catch(IOException expected){rejected=true;}
  require(rejected&&new File(failed,"archive.zip").isFile()&&new File(failed,".archive-stage-owner").isFile(),"rename conflict preserves staged data and marker");
  File committed=stage(root,"77777777-7777-7777-7777-777777777777",true);write(new File(committed,"archive.zip"),"complete");
  File target=new File(files,"committed");
  File stageWithLockedDestination=new File(committed.getAbsolutePath()){
   public boolean renameTo(File dest){boolean ok=super.renameTo(dest);if(ok)try{Files.setPosixFilePermissions(dest.toPath(),java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));}catch(IOException e){throw new RuntimeException(e);}return ok;}
  };
  ArchiveImport.installStage(stageWithLockedDestination,target);
  require(new File(target,"archive.zip").isFile()&&new File(target,".archive-stage-owner").isFile(),"marker cleanup failure preserves successful commit");
  Files.setPosixFilePermissions(target.toPath(),java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
  System.out.println("ARCHIVE_IMPORT_STAGE_RECOVERY_PASS");
 }
}
