# Kino Bot — keep rules.
#
# Everything the app talks to by name (JNA, Vosk, Porcupine, ML Kit) registers itself through
# reflection or JNI, so none of it may be renamed or removed.

-keep class ai.maytark.kinobot.** { *; }
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class ai.picovoice.** { *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keepclassmembers class * extends com.google.mlkit.common.sdkinternal.MlKitContext { *; }

# No renaming at all: the size win comes from dropping unused code, not from obfuscation,
# and obfuscation is what usually breaks the native/reflective libraries above.
-dontobfuscate
-dontwarn org.vosk.**
-dontwarn com.sun.jna.**
