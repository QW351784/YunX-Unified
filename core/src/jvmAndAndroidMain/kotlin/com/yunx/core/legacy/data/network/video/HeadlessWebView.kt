package com.yunx.core.legacy.data.network.video

/** JVM fallback: desktop uses JCEF; AI-2 owns real implementation. */
object HeadlessWebView {
    fun isAvailable(): Boolean = false
    suspend fun loadAndExtract(
        url: String,
        userAgent: String = "",
        readyCheckJs: String = "",
        extractJs: String = "",
        timeoutMs: Long = 8000L,
        extraDocumentStartJs: List<String> = emptyList()
    ): String? = null
}
