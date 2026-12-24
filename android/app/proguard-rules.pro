# R8 rules for the release build; in addition to proguard-android-optimize.txt and the consumer rules the libraries ship themselves.

# Room (database classes are created through generated code)
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
