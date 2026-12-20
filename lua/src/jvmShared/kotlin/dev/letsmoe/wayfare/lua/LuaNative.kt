package dev.letsmoe.wayfare.lua

/**
 * The JNI entry points of `lua/native/wayfare/wf_jni.c`. Results are a status byte (see
 * `wf_runtime.h`) followed by the payload.
 */
internal object LuaNative {
    init {
        loadNativeLibrary()
    }

    @JvmStatic
    external fun create(memoryLimit: Long): Long

    @JvmStatic
    external fun destroy(handle: Long)

    @JvmStatic
    external fun load(
        handle: Long,
        chunkName: String,
        source: ByteArray,
        budget: Long,
    ): ByteArray

    @JvmStatic
    external fun call(
        handle: Long,
        function: String,
        argument: ByteArray,
        budget: Long,
    ): ByteArray
}

/** Loads the native library the way the platform expects. */
internal expect fun loadNativeLibrary()
