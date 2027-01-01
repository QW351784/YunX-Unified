package com.yunx.core.legacy.data.db

/** Shared-core projection of an iLanzou account row (Room entity lives in Android storage layer). */
data class ILanzouAccountEntity(
    override val id: String = "ilanzou",
    val appToken: String = "",
    val uuid: String = "",
    val account: String = "",
    val password: String = "",
    val userId: String = "",
    override val nickname: String = "",
    override val updatedAt: Long = System.currentTimeMillis(),
    override val isPrimary: Boolean = false,
    override val remark: String = ""
) : MultiAccountEntity
