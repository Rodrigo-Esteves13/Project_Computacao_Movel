-keep class pt.ismai.farol.data.remote.dto.** { *; }
-keep class pt.ismai.farol.domain.model.** { *; }
-keepattributes Signature
-keepattributes *Annotation*

# App Check: the Firebase AAR ships no consumer ProGuard rules, and the Play Integrity factory is reached
# only through the library, so keep the whole package explicitly (R8 mapping showed it as removed).
-keep class com.google.firebase.appcheck.** { *; }

# WorkManager keeps its jobs in a Room database whose generated class is created by reflection. R8
# removes the unused-looking constructor, and the release app then crashes on start-up.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
