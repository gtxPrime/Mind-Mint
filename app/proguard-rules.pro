# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Readable crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Read and written by Gson, which finds fields by name. Renaming them would make backups unreadable.
-keepattributes Signature
-keep class com.gxdevs.mindmint.Utils.BackupManager$BackupData { *; }
-keep class com.gxdevs.mindmint.db.entities.** { *; }
-keep class com.gxdevs.mindmint.Fragments.RepeatOptionsBottomSheet$RepeatOptions { *; }
-keep class com.gxdevs.mindmint.Fragments.RepeatOptionsBottomSheet$RepeatOptions$* { *; }
