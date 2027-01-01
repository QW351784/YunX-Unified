package com.yunx.core.legacy.util

/** JVM shim for AI-1 parser/network layer; real implementation is owned by stream 5. */
object DiagnosticLog {
    const val DB = "DB"; const val CRYPTO = "CRYPTO"; const val DOWNLOAD = "DOWNLOAD"
    const val WEBVIEW = "WEBVIEW"; const val NETWORK = "NETWORK"; const val OPERATION = "OPERATION"
    @Volatile var enabledForTest: Boolean = false
    fun isEnabled(): Boolean = enabledForTest
    fun log(module: String, event: String, tag: String? = null, code: Any? = null, size: Long? = null, costMs: Long? = null, summary: String? = null) {}
    fun event(module: String, event: String, summary: String? = null) {}
    fun warn(module: String, event: String, summary: String? = null) {}
    fun error(module: String, event: String, code: Any? = null, summary: String? = null) {}
    fun network(method: String, url: String, code: Int? = null, costMs: Long = 0, requestBody: String? = null, responseBody: String? = null, error: String? = null, size: Long? = null, summary: String? = null) {}
    fun webview(event: String, url: String? = null, code: Any? = null, summary: String? = null) {}
}
