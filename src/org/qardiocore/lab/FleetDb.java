package org.qardiocore.lab;
import android.content.Context;import android.database.sqlite.*;import java.io.*;import java.util.*;
/** App-private normalized fleet facts; migrations never drop evidence tables. */
public final class FleetDb extends SQLiteOpenHelper {
 public static final int VERSION=4;
 public static final String[] TABLES={"devices","sessions","recording_stats","battery_readings","connection_events","sensor_profiles","device_sensor_profiles","sensor_streams","sensor_summaries","history_recovery_events","qa_results","device_battery_models","hardware_observations","retention_observations","evidence_sources","import_conflicts","analytics_runs","bp_measurements","pressure_streams","pressure_summaries","device_health_observations","battery_cycles","session_telemetry","derived_metrics","fleet_reports","identity_mappings"};
 private static FleetDb shared;private final Context context;
 public static synchronized FleetDb get(Context c){if(shared==null)shared=new FleetDb(c.getApplicationContext());return shared;}
 private FleetDb(Context c){super(c,"fleet.sqlite",null,VERSION);context=c;setWriteAheadLoggingEnabled(true);}
 @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
 @Override public void onCreate(SQLiteDatabase db){apply(db,0,VERSION);}
 @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){apply(db,oldVersion,newVersion);}
 @Override public void onDowngrade(SQLiteDatabase db,int oldVersion,int newVersion){throw new SQLiteException("Newer fleet database requires a newer application; original preserved");}
 private void apply(SQLiteDatabase db,int oldVersion,int newVersion){try(BufferedReader in=new BufferedReader(new InputStreamReader(context.getAssets().open("fleet-schema.sql"),"UTF-8"))){String line;StringBuilder statement=new StringBuilder();int version=0;while((line=in.readLine())!=null){if(line.startsWith("-- @version ")){version=Integer.parseInt(line.substring(12).trim());continue;}if(line.trim().startsWith("--"))continue;if(version<=oldVersion||version>newVersion)continue;statement.append(line).append('\n');if(line.trim().endsWith(";")){db.execSQL(statement.toString());statement.setLength(0);}}if(statement.toString().trim().length()!=0)throw new IOException("Incomplete schema statement");}catch(IOException e){throw new SQLiteException("Fleet schema unavailable: "+e.getMessage());}}
 public static boolean tableAllowed(String table){return Arrays.asList(TABLES).contains(table);}
}
