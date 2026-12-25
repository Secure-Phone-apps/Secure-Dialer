# Copyright (C) 2026 Secure-Phone-apps
# Security, Shrinking, and Reflection Rules for Secure-Dialer

# =========================================================
# ZERO-DATA PRIVACY: STRIP ALL LOGS IN PRODUCTION
# Prevents PII (Phone numbers, names) from leaking to Android Logcat
# =========================================================
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}

# Preserve core annotations for standard Android functionality
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable,MethodParameters,ElementValuePairs,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# =========================================================
# 1. DATA MODELS & SHARED CONTRACTS (Targeted Keep)
# =========================================================
-keep class io.github.securephoneapps.securedialer.model.** { *; }
-keepclassmembers class io.github.securephoneapps.securedialer.model.** { *; }

# =========================================================
# 2. DATABASE & SQLCIPHER ENCRYPTION (Critical for Vault)
# =========================================================
-keep class io.github.securephoneapps.securedialer.data.*_Impl { *; }
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}
-keep @androidx.room.Dao interface * { *; }
-keep @androidx.room.Entity class * { *; }
-keep class io.github.securephoneapps.securedialer.data.Converters { *; }
-keepclassmembers class * {
    @androidx.room.TypeConverter *;
}
-keep class * extends androidx.room.migration.Migration {
    public <init>(...);
    public void migrate(androidx.sqlite.db.SupportSQLiteDatabase);
}
-dontwarn androidx.room.**
-dontwarn androidx.sqlite.**

# SQLCipher Hardware Crypto Bindings (sqlcipher-android 4.20.0)
-keep class net.zetetic.database.sqlcipher.SupportOpenHelperFactory {
    public <init>(...);
    public <methods>;
}
-keep class net.zetetic.database.sqlcipher.SQLiteDatabaseHook { *; }
-keep class net.zetetic.database.sqlcipher.SQLiteOpenHelper {
    public <init>(...);
    public <methods>;
}
-keep class * extends net.zetetic.database.sqlcipher.SQLiteOpenHelper {
    public <init>(...);
    public <methods>;
}
-keep class net.zetetic.database.sqlcipher.SQLiteDatabase {
    public <methods>;
    native <methods>;
}
-keep class net.zetetic.database.sqlcipher.SQLiteConnection {
    native <methods>;
}
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn net.zetetic.database.**

# =========================================================
# 3. EXTERNAL LIBRARIES (AARs ship consumer R8 rules)
# =========================================================
-dontwarn coil.**

# =========================================================
# 4. ENUMS & TYPE CONVERTERS (Prevents SQLite parsing crashes)
# =========================================================
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    public **[] $VALUES;
}
-keep class io.github.securephoneapps.securedialer.model.CallType { *; }

# =========================================================
# 5. ANDROID SYSTEM COMPONENTS (Telephony, Broadcasts & Profiles)
# =========================================================
-keep public class * extends android.app.Application {
    public <init>();
}
-keep public class * extends android.app.Service {
    public <init>();
}
-keep public class * extends android.app.Activity {
    public <init>();
}
-keep public class * extends android.content.BroadcastReceiver {
    public <init>();
}
-keep public class * extends android.content.ContentProvider {
    public <init>();
}
-keep public class * extends android.telecom.InCallService {
    public <init>();
    public <methods>;
}
-keep public class * extends android.telecom.CallScreeningService {
    public <init>();
    public <methods>;
}
-keep public class * extends android.telecom.ConnectionService {
    public <init>();
    public <methods>;
}
-keep class * extends android.telecom.Call$Callback {
    public <methods>;
}
-keep class * implements android.os.OutcomeReceiver {
    public <methods>;
}
-keep class androidx.profileinstaller.ProfileInstallReceiver {
    public <init>();
}
-dontwarn android.telecom.CallEndpoint
-dontwarn android.telecom.CallEndpointException

# =========================================================
# 6. KOTLIN COROUTINES & FLOW (Core consumer rules handle rest)
# =========================================================
-keepclassmembers class kotlinx.coroutines.android.HandlerDispatcher {
    <init>(...);
}
-keep class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keep class kotlinx.coroutines.CoroutineExceptionHandler { *; }
-dontwarn kotlinx.coroutines.**

# =========================================================
# 7. JETPACK COMPOSE, PAGING & SPLASHSCREEN (Consumer rules ship in AARs)
# =========================================================
-dontwarn androidx.compose.**
-dontwarn androidx.paging.**
-dontwarn androidx.navigation.**
-dontwarn androidx.core.splashscreen.**

# =========================================================
# 8. PARCELABLE & SERIALIZABLE (State Restoration)
# =========================================================
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# =========================================================
# 9. VIEWMODELS (Keep constructors only so R8 can shrink/inline methods)
# =========================================================
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
