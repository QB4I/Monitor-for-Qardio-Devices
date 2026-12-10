package org.qardiocore.lab;
import java.io.*;
public final class MonitorAuditBudgetTest {public static void main(String[] args)throws Exception{
 File dir=new File(args[0]);if(!dir.isDirectory())throw new AssertionError("temporary root required");File log=new File(dir,"previous.jsonl");try(RandomAccessFile f=new RandomAccessFile(log,"rw")){f.setLength(MonitorAuditBudget.TOTAL_LIMIT-3);}
 long old=MonitorAuditBudget.retained(dir);if(old!=MonitorAuditBudget.TOTAL_LIMIT-3||!MonitorAuditBudget.permits(old,0,3)||MonitorAuditBudget.permits(old,0,4))throw new AssertionError("global bound");
 try(RandomAccessFile f=new RandomAccessFile(log,"rw")){f.setLength(MonitorAuditBudget.TOTAL_LIMIT+1);}if(MonitorAuditBudget.retained(dir)!=MonitorAuditBudget.TOTAL_LIMIT||!log.exists())throw new AssertionError("prior evidence");
 if(MonitorAuditBudget.permits(0,MonitorAuditBudget.PROCESS_LIMIT,1))throw new AssertionError("process limit");
 try{MonitorAuditBudget.retained(new File(dir,"missing"));throw new AssertionError("unavailable directory");}catch(IOException expected){}
 System.out.println("AUDIT_BUDGET_PASS retained cap, process cap, restart scan, existing evidence, unavailable directory");
 }}
