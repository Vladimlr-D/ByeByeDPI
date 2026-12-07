# Keep JNI methods
-keepclasseswithmembernames class * {
    native <methods>;
}

-keep class io.github.romanvht.byedpi.core.ByeDpiProxy { *; }

-keep,allowoptimization class io.github.romanvht.byedpi.core.TProxyService { *; }
-keep,allowoptimization class io.github.romanvht.byedpi.activities.** { *; }
-keep,allowoptimization class io.github.romanvht.byedpi.services.** { *; }
-keep,allowoptimization class io.github.romanvht.byedpi.receiver.** { *; }

-keep class io.github.romanvht.byedpi.fragments.** {
    <init>();
}

-keep,allowoptimization class io.github.romanvht.byedpi.data.** {
    <fields>;
}

# Keep the stable JSON schema used by foreground checkpoints and DNS history.
-keep,allowoptimization class io.github.romanvht.byedpi.lab.Research** {
    <fields>;
}
-keep,allowoptimization class io.github.romanvht.byedpi.lab.DnsBenchmarkConfig { <fields>; }
-keep,allowoptimization class io.github.romanvht.byedpi.lab.DnsBenchmarkRun { <fields>; }
-keep,allowoptimization class io.github.romanvht.byedpi.lab.DnsEndpoint { <fields>; }
-keep,allowoptimization class io.github.romanvht.byedpi.lab.DnsObservation { <fields>; }
-keep,allowoptimization class io.github.romanvht.byedpi.lab.DnsRoute** { <fields>; }
-keep,allowoptimization enum io.github.romanvht.byedpi.lab.Dns** { *; }
-keep,allowoptimization enum io.github.romanvht.byedpi.lab.ProbeFailure { *; }

-keepattributes Signature
-keepattributes *Annotation*

-repackageclasses 'ru.romanvht'
-renamesourcefileattribute ''
-keepattributes SourceFile,InnerClasses,EnclosingMethod,Signature,RuntimeVisibleAnnotations,*Annotation*,*Parcelable*
-allowaccessmodification
-overloadaggressively
-optimizationpasses 5
-verbose
-dontusemixedcaseclassnames
-adaptclassstrings
-adaptresourcefilecontents **.xml,**.json
-adaptresourcefilenames **.xml,**.json