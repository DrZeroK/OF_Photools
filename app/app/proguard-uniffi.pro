# Rust protocol core (UniFFI + JNA).
# JNA binds native symbols to Kotlin method names and reads Structure fields by reflection,
# so neither JNA nor the generated bindings may be renamed or stripped.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class com.zerok.lighthub.protocol.ffi.** { *; }
# JNA references desktop-only AWT classes that Android never loads.
-dontwarn java.awt.**
