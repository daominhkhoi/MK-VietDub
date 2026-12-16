package com.mk.vietdub.engine

/**
 * Cầu nối tới llama.cpp (libmkllama.so) để chạy model dịch HY-MT ngay trên điện thoại.
 * Chuỗi được truyền qua lại dưới dạng byte UTF-8 để không lỗi với chữ Trung/Nhật/Việt.
 */
object LlamaBridge {
    init {
        System.loadLibrary("mkllama")
    }

    private external fun nativeLoad(path: String, nThreads: Int, nCtx: Int): Long
    private external fun nativeFormat(handle: Long, prompt: ByteArray): ByteArray
    private external fun nativeGenerate(
        handle: Long,
        prompt: ByteArray,
        maxTokens: Int,
        temp: Float,
        topK: Int,
        topP: Float,
        repeatPenalty: Float,
        seed: Int,
    ): ByteArray?
    private external fun nativeSystemInfo(): String
    private external fun nativeFree(handle: Long)

    class Model internal constructor(private var handle: Long) : AutoCloseable {
        fun format(prompt: String): String =
            String(nativeFormat(handle, prompt.toByteArray(Charsets.UTF_8)), Charsets.UTF_8)

        fun generate(
            prompt: String,
            maxTokens: Int,
            temp: Float = 0.7f,
            topK: Int = 20,
            topP: Float = 0.6f,
            repeatPenalty: Float = 1.05f,
            seed: Int = 42,
        ): String {
            check(handle != 0L) { "Model đã được giải phóng" }
            val out = nativeGenerate(
                handle, prompt.toByteArray(Charsets.UTF_8), maxTokens,
                temp, topK, topP, repeatPenalty, seed,
            ) ?: return ""
            return String(out, Charsets.UTF_8)
        }

        override fun close() {
            if (handle != 0L) {
                nativeFree(handle)
                handle = 0L
            }
        }
    }

    fun load(path: String, threads: Int, contextSize: Int = 1024): Model {
        val h = nativeLoad(path, threads, contextSize)
        require(h != 0L) { "Không nạp được model dịch: $path" }
        return Model(h)
    }

    fun systemInfo(): String = nativeSystemInfo()
}
