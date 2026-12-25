# What a release must not lose or rename, because it is found by name while the
# app runs, where the shrinker cannot see it. Try a change here with
#   BUILD=shrunk scripts/two-device-test.sh

# JNA's native half looks up its own classes, fields and methods.
-keep class com.sun.jna.** { *; }

# iroh's bindings: JNA reads the names of these functions, structures and
# callbacks to match them with the native library.
-keep class computer.iroh.** { *; }

# JNA reads the order of a structure's fields from an annotation.
-keepattributes RuntimeVisible*Annotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod

# JNA can also draw to desktop windows, which Android does not have.
-dontwarn java.awt.**

# Everything else keeps its name too. It costs 50 KB, and a crash report can be
# read as it is.
-dontobfuscate
