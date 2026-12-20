# JNI entry points are looked up by name from C (lua/native/wayfare/wf_jni.c).
-keep class dev.letsmoe.wayfare.lua.LuaNative { *; }
# secp256k1-kmp loads its JNI bindings by class name.
-keep class fr.acinq.secp256k1.** { *; }
