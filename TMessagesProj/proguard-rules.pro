# Modifications Copyright (C) 2026 Ettacent

-dontwarn javax.script.**
-dontwarn org.mvel2.jsr223.**
## NimarkoGram: keep MVEL — reflectively constructed expressions
-keep class org.mvel2.** { *; }
-dontwarn org.mvel2.**
## Keep ported extera classes (synthetic R8-style names with reflection callers).
-keep class app.nimarkogram.messenger.** { *; }
-keep class com.google.firebase.crashlytics.CustomKeysAndValues { public *; }
-keep class com.google.firebase.crashlytics.CustomKeysAndValues$Builder { public *; }
-keep class okhttp3.internal.url._UrlKt { *; }
## NimarkoGram: keep the Xposed bridge — invoked exclusively from Python via
## Chaquopy reflection, so R8/D8 will otherwise inline/elide it. Without this
## hooks silently no-op (no NimarkoBanner draw, no profile decoration, etc).
-keep class de.robv.android.xposed.** { *; }
-keepclassmembers class de.robv.android.xposed.** { *; }
## NimarkoGram: keep Pine ART hook entry points — JNI-reachable and reflection
## targets from Java/Python.
-keep class top.canyie.pine.** { *; }
-keepclassmembers class top.canyie.pine.** { *; }
## NimarkoGram: keep Chaquopy bridge surface used by python entry points.
-keep class com.chaquo.python.** { *; }

## v10.5 RESTORE BROAD KEEP: the v10.4 "surgical" approach (only 5 hand-picked
## classes from internal NG plugins) saved ~32 KB but **broke every third-party
## plugin** that imports the exteraGram-compat shim layer — the shim classes
## themselves had no Java caller, so R8 happily obfuscated/stripped their static
## methods. Symptom: plugins crash with
##   AttributeError: type object 'VibratorUtils' has no attribute 'vibrate'
## (in_app_notifications.plugin reported by user 2026-06-14) and similar for
## AppUtils.getGson, ExteraConfig.inAppVibration, ChatUtils.* — methods exist in
## source but the names/signatures got rewritten by minifier.
##
## The whole point of `com/exteragram/**` in this repo is to be a stable plugin-
## facing API surface. Stripping it defeats the purpose. The 32 KB regression is
## a fair price for plugin compatibility. Plugins shipped by 3rd-party devs
## still expect the legacy paths — we cannot ask every author to rewrite their
## imports overnight.
-keep class com.exteragram.** { *; }
-keepclassmembers class com.exteragram.** { *; }

## Material Components widgets are reached ONLY via Python jclass reflection by exteraGram
## plugins (no Java caller), so R8 strips them in release without this keep.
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
# Both proxy APIs are reflection entry points for Python plugins.
-keep class org.telegram.messenger.SharedConfig$ProxyInfo { *; }
-keep class org.telegram.utils.proxy.ProxySettings { *; }
-keep class org.telegram.utils.proxy.ProxySettings$Builder { *; }
-keep class org.telegram.utils.proxy.ProxySettings$Type { *; }
-keep class org.telegram.tgnet.NativeByteBuffer { *; }
-keep class org.telegram.tgnet.RequestTimeDelegate { *; }
-keep class org.telegram.tgnet.RequestDelegate { *; }
# Plugin compatibility: Python plugins (Chaquopy) import and Pine-hook ARBITRARY org.telegram classes by
# their ORIGINAL names (e.g. `from org.telegram.tgnet.tl import TL_account`, hook `ChatActivityEnterView`).
# R8 can't see these reflection-style uses, so without a broad keep it strips/renames classes a plugin needs
# (nimarkoprivacy broke with "No module named 'org'" after R8 minified away org.telegram.tgnet.tl.TL_account
# once 12.9.0 dropped its last Java reference). Keep the whole tree un-shrunk and un-renamed so practically
# every plugin's imports/hooks resolve. (Subsumes the specific tgnet keeps above; kept for clarity.)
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

# JLatexMath: macro/atom classes are loaded reflectively by Class.forName
-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }
-dontwarn org.scilab.forge.jlatexmath.**

# Use -keep to explicitly keep any other classes shrinking would remove
-dontoptimize
-dontobfuscate

# Plugin reflection robustness: Chaquopy/Pine resolve nested classes (TLRPC$TL_message), read generic
# signatures and annotations at runtime. Preserve the attributes reflection needs so any plugin importing a
# nested TL type / reading annotations resolves correctly.
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# NG: StringConcatFactory absent on Android <26; Kotlin 1.9 + Java 17 target
# emits invokeDynamic for string templates. Desugaring covers runtime; -dontwarn
# silences R8 missing-class check.
-dontwarn java.lang.invoke.StringConcatFactory

# NG: Jackson 2.x's Java7SupportImpl references java.beans.* classes that the
# Android runtime does not ship. The class is reflectively loaded behind a
# Java-version probe, so the references are dead on Android; silence R8.
-dontwarn java.beans.ConstructorProperties
-dontwarn java.beans.Transient

# NG: jlatexmath-android — XML-driven font config and reflective class loading.
-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }
-dontwarn org.scilab.forge.jlatexmath.**
