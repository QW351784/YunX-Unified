package com.yunx.core.legacy.util

/** Log bridge for ported network helpers; never logs credentials. */
object CoreLog {
    @Volatile var sink: ((String, String, String) -> Unit)? = null
    fun d(tag: String, msg: String) { sink?.invoke("D", tag, msg) }
    fun w(tag: String, msg: String) { sink?.invoke("W", tag, msg) }
    fun e(tag: String, msg: String) { sink?.invoke("E", tag, msg) }
}
