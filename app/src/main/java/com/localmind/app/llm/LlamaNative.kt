package com.localmind.app.llm

/**
 * JNI declarations for the prebuilt llama.cpp bridge taken from the user's LocalMind app
 * (libllama_jni.so). The package and class name are part of the native symbol names: keep them.
 */
fun interface TokenCallback {
    fun onToken(utf8: ByteArray): Boolean
}

object LlamaNative {
    private var initialized = false

    @Synchronized
    fun ensureLoaded(nativeLibraryDir: String) {
        if (initialized) return
        System.loadLibrary("llama_jni")
        nativeInit(nativeLibraryDir)
        initialized = true
    }

    @JvmStatic external fun nativeInit(nativeLibraryDir: String)
    @JvmStatic external fun nativeLastError(): String
    @JvmStatic external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int, nBatch: Int, useMmap: Boolean, gpuLayers: Int): Long
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeStop(handle: Long)
    @JvmStatic external fun nativeGenerate(
        handle: Long, prompt: ByteArray, temperature: Float, topP: Float, topK: Int, minP: Float,
        repeatPenalty: Float, repeatLastN: Int, maxTokens: Int, seed: Int,
        imageRgb: ByteArray?, imageWidth: Int, imageHeight: Int, callback: TokenCallback,
    ): Int
}
