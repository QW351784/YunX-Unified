package com.yunx.core.legacy.data.repository

import com.yunx.core.legacy.data.db.ILanzouAccountEntity

/** Shared-core read contract used by the iLanzou resolver; concrete account store is owned by AI-1 account layer. */
interface ILanzouAccountRepository {
    suspend fun getAccount(): ILanzouAccountEntity?
}
