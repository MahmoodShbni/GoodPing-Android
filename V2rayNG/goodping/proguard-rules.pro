# Called from the native code by name.
-keep class go.** { *; }
-keep class libv2ray.** { *; }
-keep class com.v2ray.ang.service.TProxyService { *; }

# For the traces of a fault.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
