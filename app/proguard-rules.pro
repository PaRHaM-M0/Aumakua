# Keep rules for Aumakua.
# Room, WorkManager and Compose ship their own consumer rules.
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }

# errorprone annotations are compile-time only. Tink (via androidx.security-
# crypto) references them but they are not shipped in the AAR; missing
# annotation classes are ignored by the runtime (standard Android practice).
-dontwarn com.google.errorprone.annotations.**
