# Modifications Copyright (C) 2026 Ettacent

-dontwarn javax.script.**
-dontwarn org.mvel2.jsr223.**
-keep class org.mvel2.** { *; }
-dontwarn org.mvel2.**
-keep class app.nimarkogram.messenger.** { *; }
-keep class com.google.firebase.crashlytics.CustomKeysAndValues { public *; }
-keep class com.google.firebase.crashlytics.CustomKeysAndValues$Builder { public *; }
-keep class okhttp3.internal.url._UrlKt { *; }
-keep class de.robv.android.xposed.** { *; }
-keepclassmembers class de.robv.android.xposed.** { *; }
-keep class top.canyie.pine.** { *; }
-keepclassmembers class top.canyie.pine.** { *; }
-keep class com.chaquo.python.** { *; }

-keep class com.exteragram.** { *; }
-keepclassmembers class com.exteragram.** { *; }

-keep class com.google.android.material.progressindicator.** { *; }


-keep public class com.google.android.gms.* { public *; }
-keepnames @com.google.android.gms.common.annotation.KeepName class *
-keepclassmembernames class * {
    @com.google.android.gms.common.annotation.KeepName *;
}

-keep @interface androidx.annotation.Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembers class * { @androidx.annotation.Keep *; }

-keepclassmembers class * extends android.graphics.Path {
    <init>(...);
}
-keepclassmembers,allowobfuscation class * {
    android.graphics.Path *;
    android.graphics.Path[] *;
}

# org.webrtc and org.jni_zero: TMessagesProj_Modules/webrtc/consumer-rules.pro
-keepclasseswithmembers,includedescriptorclasses class org.telegram.messenger.* {
    native <methods>;
}
-keep class org.telegram.messenger.AnimatedFileDrawableStream {
    int read(int, int);
    void cancel();
    boolean isFinishedLoadingFile();
    boolean isCanceled();
    java.lang.String getFinishedFilePath();
}
-keep class org.telegram.messenger.NotificationBadge$* implements org.telegram.messenger.NotificationBadge$Badger {
    <init>();
}
-keep class org.telegram.messenger.camera.* { *; }
-keep class org.telegram.messenger.secretmedia.* { *; }
-keep class org.telegram.messenger.support.* { *; }
-keep class org.telegram.messenger.support.* { *; }
-keep class org.telegram.messenger.time.* { *; }
-keep class org.telegram.messenger.video.* { *; }
-keep class org.telegram.messenger.voip.* { *; }
-keep class org.telegram.SQLite.** { *; }
-keep class org.telegram.tgnet.ConnectionsManager { *; }
-keep class org.telegram.messenger.SharedConfig$ProxyInfo { *; }
-keep class org.telegram.utils.proxy.ProxySettings { *; }
-keep class org.telegram.utils.proxy.ProxySettings$Builder { *; }
-keep class org.telegram.utils.proxy.ProxySettings$Type { *; }
-keep class org.telegram.tgnet.NativeByteBuffer { *; }
-keep class org.telegram.tgnet.RequestTimeDelegate { *; }
-keep class org.telegram.tgnet.RequestDelegate { *; }
-keep class org.telegram.** { *; }
-keep class androidx.media3.decoder.** { *; }
-keep class androidx.media3.muxer.MediaMuxerCompat { *; }
-keep class org.telegram.ui.Stories.recorder.FfmpegAudioWaveformLoader { *; }
-keep class androidx.mediarouter.app.MediaRouteButton { *; }
-keepclassmembers class ** {
    @android.webkit.JavascriptInterface <methods>;
}

-keep class org.telegram.utils.code.highlight.PrismaHighlighter {
    private static native <methods>;
}

# https://developers.google.com/ml-kit/known-issues#android_issues
-keep class com.google.mlkit.nl.languageid.internal.LanguageIdentificationJni { *; }
-keep class org.telegram.utils.twidget.WidgetSandboxNative { *; }
-keepclasseswithmembers,includedescriptorclasses class org.telegram.utils.twidget.WidgetClientNative {
    native <methods>;
}
-keep class org.telegram.utils.twidget.WidgetSandboxBackend { *; }
-keep class org.telegram.utils.twidget.WidgetEngineBackend { *; }
# The app zygote instantiates it by the name in the manifest (android:zygotePreloadName).
-keep class org.telegram.utils.twidget.WidgetEnginePreload { *; }

# Huawei Services
-keep class com.huawei.hianalytics.**{ *; }
-keep class com.huawei.updatesdk.**{ *; }
-keep class com.huawei.hms.**{ *; }

# Don't warn about checkerframework and Kotlin annotations
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**

-keep class io.nano.tex.** {*;}

-keep class org.telegram.tgnet.** { *; }
-keepclassmembers,allowshrinking class org.telegram.tlgen.** { !static <fields>; }

# JLatexMath: macro/atom classes are loaded reflectively by Class.forName
-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }
-dontwarn org.scilab.forge.jlatexmath.**

# Use -keep to explicitly keep any other classes shrinking would remove
-dontoptimize
-dontobfuscate

-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

-dontwarn java.lang.invoke.StringConcatFactory

-dontwarn java.beans.ConstructorProperties
-dontwarn java.beans.Transient

-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }
-dontwarn org.scilab.forge.jlatexmath.**
-keep class org.telegram.tlgen.** { *; }
