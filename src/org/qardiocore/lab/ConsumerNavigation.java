package org.qardiocore.lab;
import java.util.*;
/** Nested history exists within the current tab; bottom-tab selection always opens its root. */
public final class ConsumerNavigation {
 public static final String[] TABS={"Home","History","Devices","Settings"};private final Map<String,ArrayList<String>> stacks=new LinkedHashMap<>();private String tab="Home";
 public ConsumerNavigation(){for(String t:TABS){ArrayList<String> s=new ArrayList<>();s.add(t);stacks.put(t,s);}}
 public String tab(){return tab;}public String page(){ArrayList<String> s=stacks.get(tab);return s.get(s.size()-1);}public boolean nested(){return stacks.get(tab).size()>1;}
 public void select(String t){if(stacks.containsKey(t)){if(!tab.equals(t)){ArrayList<String> previous=stacks.get(tab);previous.clear();previous.add(tab);}ArrayList<String> selected=stacks.get(t);selected.clear();selected.add(t);tab=t;}}
 public void push(String page){if(!page.matches("[A-Za-z ]{1,40}"))throw new IllegalArgumentException("Unknown route format");ArrayList<String>s=stacks.get(tab);if(!page.equals(s.get(s.size()-1)))s.add(page);}
 public boolean back(){ArrayList<String>s=stacks.get(tab);if(s.size()>1){s.remove(s.size()-1);return true;}if(!tab.equals("Home")){select("Home");return true;}return false;}
 public String save(){StringBuilder b=new StringBuilder(tab);for(String t:TABS){b.append('|').append(t);for(String s:stacks.get(t))b.append(',').append(s);}return b.toString();}
 public void restore(String encoded){try{String[] all=encoded.split("\\|");if(all.length!=5)return;for(int i=1;i<all.length;i++){String[] parts=all[i].split(",");if(!stacks.containsKey(parts[0])||parts.length<2||!parts[0].equals(parts[1]))return;for(int k=1;k<parts.length;k++)if(!parts[k].matches("[A-Za-z ]{1,40}"))return;}for(int i=1;i<all.length;i++){String[] parts=all[i].split(",");ArrayList<String>s=stacks.get(parts[0]);s.clear();for(int k=1;k<parts.length;k++)s.add(parts[k]);}if(stacks.containsKey(all[0]))tab=all[0];}catch(RuntimeException ignored){}}
}
