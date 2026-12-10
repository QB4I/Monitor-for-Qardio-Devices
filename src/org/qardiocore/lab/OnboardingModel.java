package org.qardiocore.lab;
/** Pure first-use presentation state, with explicit safety acknowledgement. */
public final class OnboardingModel {
 public enum Step{WELCOME,SAFETY,ACCESS,ADD,COMPLETE}public Step step=Step.WELCOME;public boolean safetyAcknowledged;
 public boolean next(){if(step==Step.SAFETY&&!safetyAcknowledged)return false;if(step!=Step.COMPLETE)step=Step.values()[step.ordinal()+1];return true;}
 public void back(){if(step.ordinal()>0)step=Step.values()[step.ordinal()-1];}
 public void restore(int value,boolean acknowledged){step=Step.values()[Math.max(0,Math.min(Step.COMPLETE.ordinal(),value))];safetyAcknowledged=acknowledged;if(step.ordinal()>Step.SAFETY.ordinal()&&!acknowledged)step=Step.SAFETY;}
}
