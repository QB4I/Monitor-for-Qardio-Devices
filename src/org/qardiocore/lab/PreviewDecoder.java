package org.qardiocore.lab;
/** Provisional display only: original Direct bq0.g signed second-word minus first-word.
 * A trailer can later invalidate/trim these bytes; never use this result for archive or measurements. */
public final class PreviewDecoder {
 public static int[] decode(byte[] b){if(b==null||b.length==0||b.length>20||b.length%4!=0)return new int[0];int[] v=new int[b.length/4];for(int i=0;i<v.length;i++){int p=i*4;int first=(short)((b[p]&255)|((b[p+1]&255)<<8));int second=(short)((b[p+2]&255)|((b[p+3]&255)<<8));v[i]=second-first;}return v;}
 private PreviewDecoder(){}
}
