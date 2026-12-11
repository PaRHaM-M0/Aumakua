# Keep rules for Aumakua.
# Room, WorkManager and Compose ship their own consumer rules.
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
