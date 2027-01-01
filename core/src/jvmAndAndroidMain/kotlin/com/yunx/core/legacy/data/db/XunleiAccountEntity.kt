package com.yunx.core.legacy.data.db

/** Shared-core projection of a Xunlei account row (Room entity lives in Android storage layer). */
data class XunleiAccountEntity(
    override val id: String = "xunlei",
    val accessToken: String = "",
    val refreshToken: String = "",
    val deviceId: String = "",
    val captchaToken: String = "",
    override val nickname: String = "",
    val authType: String = "",
    override val updatedAt: Long = System.currentTimeMillis(),
    override val isPrimary: Boolean = false,
    override val remark: String = ""
) : MultiAccountEntity
