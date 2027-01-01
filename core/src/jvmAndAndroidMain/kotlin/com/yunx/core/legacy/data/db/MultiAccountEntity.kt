package com.yunx.core.legacy.data.db

/** Shared-core projection of YunX multi-account row metadata. */
interface MultiAccountEntity {
    val id: String
    val nickname: String
    val updatedAt: Long
    val isPrimary: Boolean
    val remark: String
}
