-keepattributes SourceFile,LineNumberTable
# -renamesourcefileattribute SourceFile

-keepclassmembers,allowobfuscation class * {
  @com.google.gson.annotations.SerializedName <fields>;
}

-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule {
 <init>(...);
}
-keep public enum com.bumptech.glide.load.ImageHeaderParser$** {
  **[] $VALUES;
  public *;
}
-keep class com.bumptech.glide.load.data.ParcelFileDescriptorRewinder$InternalRewinder {
  *** rewind();
}

-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keepattributes Signature

-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken

# MCP server: components referenced by name from the manifest and the
# navigation graph, so their names must survive shrinking.
-keep class com.f0x1d.logfox.feature.mcp.server.McpService { *; }
-keep class com.f0x1d.logfox.feature.mcp.server.McpPreferencesFragment { *; }

# Tool definitions are plain data handed to JSON serialization.
-keepclassmembers class com.f0x1d.logfox.core.mcp.** { *; }
-keep class com.f0x1d.logfox.feature.mcp.server.McpServerConfig { *; }
