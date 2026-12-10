package org.qardiocore.lab;
import java.io.File;
import java.nio.file.Files;
import org.json.JSONObject;

/** Confirms archive ownership remains blocked until the independent research writer exits. */
public final class ResearchLogLeaseTest {
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory(ArchiveTestSupport.requireMarkedRoot(args[0]),"research-lease-").toFile();
  File files=new File(root,"files");files.mkdirs();File session=new File(files,"sessions/research-one");session.mkdirs();
  ResearchLog log=new ResearchLog(files,"research-one");
  long deadline=System.currentTimeMillis()+5000;
  while(log.status().startsWith("Starting")&&System.currentTimeMillis()<deadline)Thread.sleep(5);
  if(Session.claimDirectoryArchive(session))throw new AssertionError("archive claim ignored active research lease");
  String payload=new String(new char[10000]).replace('\0','x');
  for(int i=0;i<60;i++)log.offer(new JSONObject().put("event_type","lease_test").put("monotonic_ns",i+1).put("wall_ms",i+1).put("diagnostics",new JSONObject().put("bounded",payload)));
  log.close();
  boolean acquiredEarly=false;
  while(!log.done()&&System.currentTimeMillis()<deadline+10000){
   if(Session.claimDirectoryArchive(session)){acquiredEarly=true;Session.releaseDirectoryArchive(session);break;}
   Thread.sleep(1);
  }
  if(acquiredEarly)throw new AssertionError("archive claim succeeded while research worker still running");
  if(!log.await(10000))throw new AssertionError("research worker failed to finish");
  if(!Session.claimDirectoryArchive(session))throw new AssertionError("research writer lease was not released after worker exit");
  Session.releaseDirectoryArchive(session);
  System.out.println("RESEARCH_LOG_LEASE_PASS active+draining worker retained archive exclusion");
 }
}

