# Explicit Android manifest entry points. No field-name based serialization is used.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep,allowoptimization class **.MainActivity { public *; protected *; }
-keep,allowoptimization class **.RecordingService { *; }
-keep,allowoptimization class **.RecoveryActivity { *; }
-keep,allowoptimization class **.ReportProvider { *; }
# Freeze names and behavior of independently validated protocol classes, including nested API models.
-keep class **.CoreDecoder { *; }
-keep class **.CoreDecoder$* { *; }
-keep class **.Protocol { *; }
-keep class **.PairingPolicy { *; }
-keep class **.BondTracker { *; }
-keep class **.BleClient { *; }
-keep class **.BleClient$* { *; }
-keep class **.HistoryRecovery { *; }
-keep class **.HistoryRecovery$* { *; }
-keep class **.HistoryRecoveryPlan { *; }
-keep class **.HistoryTransfer { *; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
