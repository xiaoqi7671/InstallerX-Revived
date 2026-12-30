# Built-in Xposed module (libxposed API 102)
-adaptresourcefilecontents META-INF/xposed/java_init.list

-keep class com.rosan.installer.xposed.core.XposedModuleHost { *; }
-keep class com.rosan.installer.xposed.core.XposedFeature { *; }
-keep class com.rosan.installer.xposed.core.XposedFeatureContext { *; }
-keep class com.rosan.installer.xposed.core.XposedHookSpec { *; }
-keep class com.rosan.installer.xposed.core.XposedFeatureRegistry { *; }
-keep class com.rosan.installer.xposed.feature.** { *; }
-keep class com.rosan.installer.xposed.util.** { *; }
-keep class com.rosan.installer.xposed.prefs.** { *; }

-keep,allowoptimization class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}

-dontwarn io.github.libxposed.annotation.**
-dontwarn java.lang.reflect.AnnotatedType
